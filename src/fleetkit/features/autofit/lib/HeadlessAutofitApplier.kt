package fleetkit.features.autofit.lib

import com.fs.starfarer.api.GameState
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode
import com.fs.starfarer.api.campaign.CoreUIAPI
import com.fs.starfarer.api.campaign.CoreUITabId
import com.fs.starfarer.api.campaign.econ.MarketAPI
import com.fs.starfarer.api.campaign.listeners.ListenerUtil
import com.fs.starfarer.api.combat.ShipVariantAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.loading.VariantSource
import com.fs.starfarer.api.plugins.impl.CoreAutofitPlugin
import com.fs.starfarer.api.ui.HintPanelAPI
import com.fs.starfarer.api.ui.UIPanelAPI
import com.fs.starfarer.api.util.Misc
import fleetkit.core.config.FTSettings
import fleetkit.core.util.DisplayMessage
import fleetkit.core.util.FTMisc.replaceVariantWithVariant
import fleetkit.core.util.FTTxt
import org.magiclib.util.api.getActualCurrentTab
import org.magiclib.util.api.getModules
import java.util.Random

internal object HeadlessAutofitApplier {

    /**
     * Autofits [member] to [loadout] without the refit screen. Don't call this while the refit screen is open!
     *
     * @param market market to buy and use storage from. If null, player cargo only.
     * @param isDocked if false, apply the "field refit" CR penalty.
     * @return Returns true if the autofit was successful.
     */
    fun applyVariant(
        member: FleetMemberAPI,
        loadout: ShipVariantAPI,
        market: MarketAPI? = Global.getSector()?.campaignUI?.currentInteractionDialog?.interactionTarget?.market,
        tradeMode: CoreUITradeMode = if (market == null) CoreUITradeMode.NONE else CoreUITradeMode.OPEN,
        isDocked: Boolean = market != null,
        allowCargo: Boolean = true,
        allowStorage: Boolean = true,
        allowMarket: Boolean = true,
        allowBlackMarket: Boolean = true,
        applySMods: Boolean = false,
        forceAutofit: Boolean = FTSettings.forceAutofit
    ): Boolean {
        if (Global.getCurrentState() != GameState.CAMPAIGN) return false
        val sector = Global.getSector() ?: return false
        if (sector.campaignUI.getActualCurrentTab() == CoreUITabId.REFIT) {
            Global.getLogger(this.javaClass).warn("applyVariant ran while refit screen was open. Avoid doing this.")
            return false
        }

        // Use a working clone of the variant. The old variant must stay intact for the CR cost, and because stock variants are shared.
        val working = member.variant.clone()
        working.source = VariantSource.REFIT
        working.stationModules.keys.toList().forEach { slot ->
            val module = working.getModuleVariant(slot) ?: return@forEach
            working.setModuleVariant(slot, module.clone().apply { source = VariantSource.REFIT })
        }

        if (working.getModules().keys != loadout.getModules().keys) {
            DisplayMessage.showError("Module slots between loadout and base variant's do not match. Stopping autofit to prevent crash.")
            return false
        }

        var success = false
        var changed = false
        try {
            // This ship is never added to combat, it is only created because hull-mod checks need a ShipAPI.
            val ship = Global.getCombatEngine().createFXDrone(working.clone())
            ship.setVariantForHullmodCheckOnly(working)

            val delegate = FTHeadlessAutofitDelegate(
                member, sector.playerFaction, ship, market, tradeMode, sector.playerFleet.cargo
            )
            val commander = member.fleetData?.commander ?: sector.playerPerson
            val auto = CoreAutofitPlugin(commander).apply {
                random = Random()
                setChecked(CoreAutofitPlugin.STRIP, false) // Stripping is done manually below
            }
            val stripBeforeFit = AutofitApplier.readFleetSettings(member.fleetData?.fleet, auto, forceAutofit) // TODO: decide whether this should be done inside the refit screen. These toggles are from the refit screen.

            changed = true
            AutofitApplier.stripVariant(working, loadout, auto, delegate, stripBeforeFit)
            working.getModules().forEach { (slot, module) ->
                val target = loadout.getModuleVariant(slot) ?: throw IllegalStateException("Loadout module variant missing for slot $slot")
                AutofitApplier.stripVariant(module, target, auto, delegate, stripBeforeFit)
            }

            if (forceAutofit) {
                replaceVariantWithVariant(working, loadout, false, FTSettings.dontForceClearDMods, FTSettings.dontForceClearSMods)
            } else {
                // Update submarkets to stock them. The refit screen normally does this, but as this isn't the refit screen we do it ourselves.
                market?.submarketsCopy?.forEach { it.plugin.updateCargoPrePlayerInteraction() }

                val panel = Global.getSettings().createCustom(0f, 0f, null)
                val tradeUI = object : CoreUIAPI, UIPanelAPI by panel {
                    override fun getTradeMode(): CoreUITradeMode = tradeMode
                    override fun getHintPanel(): HintPanelAPI? = null
                }
                AutofitApplier.collectAvailableItems(
                    delegate, sector, tradeUI, allowCargo, allowStorage, allowMarket, allowBlackMarket
                )

                if (applySMods) AutofitApplier.applyRequestedSMods(ship, working, loadout, market)

                auto.doFit(working, loadout, 0, delegate)
                AutofitApplier.fitModuleHullmods(working, loadout, auto, delegate)

                if (delegate.creditsSpent > 0f) {
                    val credits = Misc.getDGSCredits(delegate.creditsSpent)
                    DisplayMessage.showMessage(
                        FTTxt.txt("autofit_confirmed_purchased", credits),
                        credits, Misc.getHighlightColor()
                    )
                }
            }
            success = true
        } catch (e: Exception) {
            DisplayMessage.showError(FTTxt.txt("failed_to_apply_variant"), e)
        } finally {
            // Cargo items may have already been moved, so save even after a failure to avoid losing things.
            if (changed) {
                member.setVariant(working, !isDocked, true)
                ListenerUtil.reportFleetMemberVariantSaved(member, market.takeIf { isDocked })
                member.fleetData?.setSyncNeeded()
            }
        }
        return success
    }
}