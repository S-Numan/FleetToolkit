package fleetkit.features.autofit.lib

import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CargoAPI
import com.fs.starfarer.api.campaign.CoreUIAPI
import com.fs.starfarer.api.campaign.FactionAPI
import com.fs.starfarer.api.campaign.SubmarketPlugin
import com.fs.starfarer.api.campaign.econ.MarketAPI
import com.fs.starfarer.api.campaign.econ.SubmarketAPI
import com.fs.starfarer.api.combat.ShipAPI
import com.fs.starfarer.api.combat.ShipVariantAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.loading.FighterWingSpecAPI
import com.fs.starfarer.api.loading.WeaponSlotAPI
import com.fs.starfarer.api.loading.WeaponSpecAPI
import com.fs.starfarer.api.plugins.AutofitPlugin
import com.fs.starfarer.api.ui.UIPanelAPI
import com.fs.starfarer.campaign.econ.Submarket
import com.fs.starfarer.coreui.refit.FighterPickerDialog
import com.fs.starfarer.coreui.refit.WeaponPickerDialog
import com.fs.starfarer.loading.specs.BaseWeaponSpec
import com.fs.starfarer.loading.specs.FighterWingSpec
import fleetkit.otherMods.starficz.ReflectionUtilsSafe.safeInvoke

internal class FTPlayerAutofitDelegate(
    private val fleetMember: FleetMemberAPI,
    private val faction: FactionAPI,
    private val ship: ShipAPI,
    private val coreUI: CoreUIAPI,
    private val shipDisplay: UIPanelAPI
) : AutofitPlugin.AutofitPluginDelegate {

    private val fighters = ArrayList<FighterPickerDialog.o>()
    private val weapons = ArrayList<WeaponPickerDialog.o>()

    private val hullmods: MutableList<String> =
        if (Global.getSettings().isInCampaignState) faction.knownHullMods.toMutableList()
        else Global.getSettings().allHullModSpecs.mapTo(ArrayList()) { it.id }

    // When this is null, the source is assumed to be from the player cargo
    private var currentMarket: MarketAPI? = null

    fun setMarket(market: MarketAPI) {
        currentMarket = market
    }

    override fun fitFighterInSlot(index: Int, fighter: AutofitPlugin.AvailableFighter, variant: ShipVariantAPI) {
        val entry = fighter as FighterPickerDialog.o
        // CoreAutofitPlugin skips entries with quantity <= 0, so the delegate has to count them down.
        entry.quantity--
        shipDisplay.safeInvoke("insertInFighterSlot", index, entry, false, variant)
    }

    override fun clearFighterSlot(index: Int, variant: ShipVariantAPI) {
        shipDisplay.safeInvoke("clearFighterSlot", index, variant)
    }

    override fun fitWeaponInSlot(slot: WeaponSlotAPI, weapon: AutofitPlugin.AvailableWeapon, variant: ShipVariantAPI) {
        val entry = weapon as WeaponPickerDialog.o
        entry.quantity--
        shipDisplay.safeInvoke("insertInSlot", slot, entry, false, variant)
    }

    override fun clearWeaponSlot(slot: WeaponSlotAPI, variant: ShipVariantAPI) {
        shipDisplay.safeInvoke("clearSlot", slot, variant)
    }

    override fun getAvailableWeapons(): List<AutofitPlugin.AvailableWeapon> = weapons.toList()

    override fun getAvailableFighters(): List<AutofitPlugin.AvailableFighter> = fighters.toList()

    fun addAvailableWeapon(weaponSpec: WeaponSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?) {
        if (submarket != null && !isBuyable(submarket, CargoAPI.CargoItemType.WEAPONS, weaponSpec.weaponId)) return

        val entry = WeaponPickerDialog.o(
            count,
            cargo,
            weaponSpec as BaseWeaponSpec,
            weaponSpec.weaponId,
            submarket as? Submarket,
            coreUI
        )

        if (submarket == null) {
            weapons.add(0, entry) // Player cargo first
        } else {
            // setPrice applies the submarket tariff and rounds; free-transfer submarkets end up at 0.
            entry.setPrice(weaponSpec.baseValue * shipWeaponBuyPriceMult)
            weapons.add(entry)
        }
    }

    fun addAvailableFighter(fighterSpec: FighterWingSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?) {
        if (submarket != null && !isBuyable(submarket, CargoAPI.CargoItemType.FIGHTER_CHIP, fighterSpec.id)) return

        val entry = FighterPickerDialog.o(
            count,
            cargo,
            fighterSpec as FighterWingSpec,
            fighterSpec.id,
            submarket as? Submarket,
            coreUI
        )

        if (submarket == null) {
            fighters.add(0, entry)
        } else {
            entry.setPrice(fighterSpec.baseValue * shipWeaponBuyPriceMult)
            fighters.add(entry)
        }
    }

    private val shipWeaponBuyPriceMult: Float
        get() = Global.getSettings().getFloat("shipWeaponBuyPriceMult")

    private fun isBuyable(submarket: SubmarketAPI, type: CargoAPI.CargoItemType, id: String): Boolean {
        val stack = Global.getFactory().createCargoStack(type, id, null)
        return !submarket.plugin.isIllegalOnSubmarket(stack, SubmarketPlugin.TransferAction.PLAYER_BUY)
    }

    override fun isPriority(weapon: WeaponSpecAPI): Boolean = false
    override fun isPriority(wing: FighterWingSpecAPI): Boolean = false

    override fun getAvailableHullmods(): MutableList<String> = hullmods

    override fun syncUIWithVariant(variant: ShipVariantAPI) {}

    override fun getShip(): ShipAPI = ship
    override fun getFaction(): FactionAPI = faction
    override fun getMarket(): MarketAPI? = currentMarket
    override fun getFleetMember(): FleetMemberAPI = fleetMember

    override fun isAllowSlightRandomization(): Boolean = false
    override fun isPlayerCampaignRefit(): Boolean = true

    override fun canAddRemoveHullmodInPlayerCampaignRefit(modId: String): Boolean {
        val spec = Global.getSettings().getHullModSpec(modId) ?: return false
        return spec.effect.canBeAddedOrRemovedNow(ship, currentMarket, coreUI.tradeMode)
    }
}