package fleetkit.features.autofit.lib

import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode
import com.fs.starfarer.api.campaign.CargoAPI
import com.fs.starfarer.api.campaign.FactionAPI
import com.fs.starfarer.api.campaign.SubmarketPlugin
import com.fs.starfarer.api.campaign.econ.MarketAPI
import com.fs.starfarer.api.campaign.econ.SubmarketAPI
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI
import com.fs.starfarer.api.combat.MutableShipStatsAPI
import com.fs.starfarer.api.combat.ShipAPI
import com.fs.starfarer.api.combat.ShipVariantAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.loading.FighterWingSpecAPI
import com.fs.starfarer.api.loading.WeaponSlotAPI
import com.fs.starfarer.api.loading.WeaponSpecAPI
import com.fs.starfarer.api.plugins.AutofitPlugin
import java.util.IdentityHashMap

/** This autofit delegate moves cargo and credits without a refit screen. */
internal class FTHeadlessAutofitDelegate(
    private val fleetMember: FleetMemberAPI,
    private val faction: FactionAPI,
    private val ship: ShipAPI,
    private val market: MarketAPI?,
    private val tradeMode: CoreUITradeMode,
    private val playerCargo: CargoAPI
) : FTAutofitDelegate {

    private class Offer(
        val cargo: CargoAPI,
        val market: SubmarketAPI?,
        val unitPrice: Float,
        var count: Int
    )

    private class Weapon(val weapon: WeaponSpecAPI, val offer: Offer) : AutofitPlugin.AvailableWeapon {
        override fun getId(): String = weapon.weaponId
        override fun getSpec(): WeaponSpecAPI = weapon
        override fun getPrice(): Float = offer.unitPrice
        override fun getSource(): CargoAPI = offer.cargo
        override fun getSubmarket(): SubmarketAPI? = offer.market
        override fun getQuantity(): Int = offer.count
        override fun setQuantity(quantity: Int) { offer.count = quantity }
        override fun getOPCost(stats: MutableCharacterStatsAPI?, shipStats: MutableShipStatsAPI?): Float =
            weapon.getOrdnancePointCost(stats, shipStats)
    }

    private class Fighter(val wing: FighterWingSpecAPI, val offer: Offer) : AutofitPlugin.AvailableFighter {
        override fun getId(): String = wing.id
        override fun getWingSpec(): FighterWingSpecAPI = wing
        override fun getPrice(): Float = offer.unitPrice
        override fun getSource(): CargoAPI = offer.cargo
        override fun getSubmarket(): SubmarketAPI? = offer.market
        override fun getQuantity(): Int = offer.count
        override fun setQuantity(quantity: Int) { offer.count = quantity }
    }

    private val weapons = ArrayList<Weapon>()
    private val fighters = ArrayList<Fighter>()

    // The fitted contents of this delegate, so clearing/undoing the fitted contents moves them back to their original source
    private val fittedWeapons = IdentityHashMap<ShipVariantAPI, MutableMap<String, Weapon>>()
    private val fittedFighters = IdentityHashMap<ShipVariantAPI, MutableMap<Int, Fighter>>()

    private val hullmods: MutableList<String> = faction.knownHullMods.toMutableList()

    /** Credits paid during this autofit. */
    var creditsSpent = 0f
        private set

    override fun addAvailableWeapon(weaponSpec: WeaponSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?) {
        if (submarket != null && !isBuyable(submarket, CargoAPI.CargoItemType.WEAPONS, weaponSpec.weaponId)) return
        val entry = Weapon(weaponSpec, Offer(cargo, submarket, price(weaponSpec.baseValue, submarket), count))
        if (submarket == null) weapons.add(0, entry) else weapons.add(entry) // Player cargo first
    }

    override fun addAvailableFighter(fighterSpec: FighterWingSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?) {
        if (submarket != null && !isBuyable(submarket, CargoAPI.CargoItemType.FIGHTER_CHIP, fighterSpec.id)) return
        val entry = Fighter(fighterSpec, Offer(cargo, submarket, price(fighterSpec.baseValue, submarket), count))
        if (submarket == null) fighters.add(0, entry) else fighters.add(entry)
    }

    // Same formula as the refit screen's picker entries.
    private fun price(baseValue: Float, submarket: SubmarketAPI?): Float {
        if (submarket == null || submarket.plugin.isFreeTransfer) return 0f
        val mult = Global.getSettings().getFloat("shipWeaponBuyPriceMult")
        return Math.round(baseValue * mult * (1f + submarket.plugin.tariff)).toFloat()
    }

    private fun isBuyable(submarket: SubmarketAPI, type: CargoAPI.CargoItemType, id: String): Boolean {
        val stack = Global.getFactory().createCargoStack(type, id, null)
        return !submarket.plugin.isIllegalOnSubmarket(stack, SubmarketPlugin.TransferAction.PLAYER_BUY)
    }

    private fun pay(price: Float) {
        if (price <= 0f) return
        playerCargo.credits.subtract(price)
        creditsSpent += price
    }

    private fun refund(price: Float) {
        if (price <= 0f) return
        playerCargo.credits.add(price)
        creditsSpent -= price
    }

    override fun fitWeaponInSlot(slot: WeaponSlotAPI, weapon: AutofitPlugin.AvailableWeapon, variant: ShipVariantAPI) {
        val entry = weapon as Weapon
        clearWeaponSlot(slot, variant)
        if (entry.source.getNumWeapons(entry.id) <= 0 || entry.price > playerCargo.credits.get()) return

        entry.source.removeWeapons(entry.id, 1)
        entry.quantity--
        pay(entry.price)
        variant.addWeapon(slot.id, entry.id)
        fittedWeapons.getOrPut(variant) { HashMap() }[slot.id] = entry
    }

    override fun clearWeaponSlot(slot: WeaponSlotAPI, variant: ShipVariantAPI) {
        if (slot.isBuiltIn || slot.isDecorative) return
        val id = variant.getWeaponId(slot.id) ?: return
        variant.clearSlot(slot.id)

        val entry = fittedWeapons[variant]?.remove(slot.id)
        if (entry == null) {
            playerCargo.addWeapons(id, 1)
        } else {
            entry.source.addWeapons(id, 1)
            entry.quantity++
            refund(entry.price)
        }
    }

    override fun fitFighterInSlot(index: Int, fighter: AutofitPlugin.AvailableFighter, variant: ShipVariantAPI) {
        val entry = fighter as Fighter
        clearFighterSlot(index, variant)
        if (entry.source.getNumFighters(entry.id) <= 0 || entry.price > playerCargo.credits.get()) return

        entry.source.removeFighters(entry.id, 1)
        entry.quantity--
        pay(entry.price)
        variant.setWingId(index, entry.id)
        fittedFighters.getOrPut(variant) { HashMap() }[index] = entry
    }

    override fun clearFighterSlot(index: Int, variant: ShipVariantAPI) {
        if (variant.hullSpec.isBuiltInWing(index)) return
        val id = variant.getWingId(index)
        if (id.isNullOrEmpty()) return
        variant.setWingId(index, "")

        val entry = fittedFighters[variant]?.remove(index)
        if (entry == null) {
            playerCargo.addFighters(id, 1)
        } else {
            entry.source.addFighters(id, 1)
            entry.quantity++
            refund(entry.price)
        }
    }

    override fun getAvailableWeapons(): List<AutofitPlugin.AvailableWeapon> = weapons.toList()
    override fun getAvailableFighters(): List<AutofitPlugin.AvailableFighter> = fighters.toList()
    override fun getAvailableHullmods(): MutableList<String> = hullmods

    override fun isPriority(weapon: WeaponSpecAPI): Boolean = false
    override fun isPriority(wing: FighterWingSpecAPI): Boolean = false
    override fun syncUIWithVariant(variant: ShipVariantAPI) {}

    override fun getShip(): ShipAPI = ship
    override fun getFaction(): FactionAPI = faction
    override fun getMarket(): MarketAPI? = market
    override fun getFleetMember(): FleetMemberAPI = fleetMember

    override fun isAllowSlightRandomization(): Boolean = false
    override fun isPlayerCampaignRefit(): Boolean = true

    override fun canAddRemoveHullmodInPlayerCampaignRefit(modId: String): Boolean {
        val spec = Global.getSettings().getHullModSpec(modId) ?: return false
        return spec.effect.canBeAddedOrRemovedNow(ship, market, tradeMode)
    }
}