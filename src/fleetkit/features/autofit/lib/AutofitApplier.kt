package fleetkit.features.autofit.lib

import com.fs.starfarer.api.GameState
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CampaignFleetAPI
import com.fs.starfarer.api.campaign.SectorAPI
import com.fs.starfarer.api.campaign.econ.MarketAPI
import com.fs.starfarer.api.combat.ShipAPI
import com.fs.starfarer.api.combat.ShipVariantAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.loading.VariantSource
import com.fs.starfarer.api.plugins.AutofitPlugin
import com.fs.starfarer.api.plugins.impl.CoreAutofitPlugin
import com.fs.starfarer.api.ui.UIPanelAPI
import com.fs.starfarer.api.util.Misc
import fleetkit.core.config.FTSettings
import fleetkit.core.config.FTVariables
import fleetkit.core.util.DisplayMessage
import fleetkit.core.util.FTMisc.replaceVariantWithVariant
import fleetkit.core.util.FTMisc.sModHandlerTemp
import fleetkit.core.util.FTTxt
import fleetkit.otherMods.starficz.ReflectionUtilsSafe.safeInvoke
import fleetkit.util.api.CampaignUtils.spendStoryPoint
import org.magiclib.util.api.createHullVariant
import org.magiclib.util.api.getModules
import org.magiclib.util.api.getSlotsForModules
import org.magiclib.util.reflection.UIFinder
import java.util.Random

internal object AutofitApplier {

    private const val MEM_UPGRADE_WEAPONS = "\$${FTVariables.PREFIX}A_upgradeWeapons"
    private const val MEM_STRIP_BEFORE_AUTOFIT = "\$${FTVariables.PREFIX}A_stripBeforeAutofit"

    fun applyVariantInRefitScreen(
        baseVariant: ShipVariantAPI,
        loadout: ShipVariantAPI,
        fleetMember: FleetMemberAPI,
        ship: ShipAPI,
        shipDisplay: UIPanelAPI,
        refitPanel: UIPanelAPI,
        allowCargo: Boolean = true,
        allowStorage: Boolean = true,
        allowMarket: Boolean = true,
        allowBlackMarket: Boolean = true,
        applySMods: Boolean = false,
        forceAutofit: Boolean = FTSettings.forceAutofit
    ) {
        val baseVariantContainsModules = baseVariant.getModules().keys.isNotEmpty()
        var appliedSMods = false
        var aborted = false

        shipDisplay.withSuppressedMessages {
            try {
                val result = fitVariant(
                    baseVariant, loadout, fleetMember, ship, shipDisplay,
                    allowCargo, allowStorage, allowMarket, allowBlackMarket, applySMods, forceAutofit
                )
                aborted = result == null
                appliedSMods = result == true
            } catch (e: Exception) {
                DisplayMessage.showError(FTTxt.txt("failed_to_apply_variant"), e)
            }
        }
        if (aborted) return

        shipDisplay.withSuppressedMessages {
            try {
                syncRefitUi(baseVariant, shipDisplay, refitPanel, baseVariantContainsModules, appliedSMods)
            } catch (e: Exception) {
                DisplayMessage.showError("ERROR: " + FTTxt.txt("failed_to_apply_variant"), e)
            }
        }
    }

    /** Returns null if the fit was aborted, otherwise returns whether any s-mods were applied. */
    private fun fitVariant(
        baseVariant: ShipVariantAPI,
        loadout: ShipVariantAPI,
        fleetMember: FleetMemberAPI,
        ship: ShipAPI,
        shipDisplay: UIPanelAPI,
        allowCargo: Boolean,
        allowStorage: Boolean,
        allowMarket: Boolean,
        allowBlackMarket: Boolean,
        applySMods: Boolean,
        forceAutofit: Boolean
    ): Boolean? {
        baseVariant.source = VariantSource.REFIT

        if (baseVariant.getModules().keys != loadout.getModules().keys) {
            DisplayMessage.showError("Module slots between loadout and base variant's do not match. Stopping autofit to prevent crash.")
            return null
        }

        if (Global.getCurrentState() != GameState.CAMPAIGN) {
            replaceVariantWithVariant(baseVariant, loadout, false, FTSettings.dontForceClearDMods, FTSettings.dontForceClearSMods)
            return false
        }

        val sector = Global.getSector() ?: return null
        val coreUI = UIFinder.getCoreUI() ?: return null

        val delegate = FTPlayerAutofitDelegate(fleetMember, sector.playerFaction, ship, coreUI, shipDisplay)
        sector.campaignUI?.currentInteractionDialog?.interactionTarget?.market?.let { delegate.setMarket(it) }

        val auto = CoreAutofitPlugin(fleetMember.fleetData.commander).apply {
            random = Random()
            setChecked(CoreAutofitPlugin.STRIP, false) // Stripping is done manually below
        }
        val stripBeforeFit = readFleetSettings(fleetMember.fleetData?.fleet, auto, forceAutofit)

        // Strip first so the removed items return to cargo and are available to the autofit plugin, and so a forced autofit doesn't erase what is currently on the ship.
        stripVariant(baseVariant, loadout, auto, delegate, stripBeforeFit)
        baseVariant.getModules().forEach { (slot, baseModule) ->
            val loadoutModule = loadout.getModuleVariant(slot) ?: throw IllegalStateException("Loadout module variant missing for slot $slot")
            stripVariant(baseModule, loadoutModule, auto, delegate, stripBeforeFit)
        }

        if (forceAutofit) {
            replaceVariantWithVariant(baseVariant, loadout, false, FTSettings.dontForceClearDMods, FTSettings.dontForceClearSMods)
            return false
        }

        collectAvailableItems(delegate, sector, coreUI, allowCargo, allowStorage, allowMarket, allowBlackMarket)

        val appliedSMods = applySMods && applyRequestedSMods(ship, baseVariant, loadout, delegate.market)

        auto.doFit(baseVariant, loadout, 0, delegate)
        fitModuleHullmods(baseVariant, loadout, auto, delegate)

        if (auto.creditCost > 0) {
            val creditString = Misc.getDGSCredits(auto.creditCost.toFloat())
            DisplayMessage.showMessage(
                FTTxt.txt("autofit_confirmed_purchased", creditString),
                creditString, Misc.getHighlightColor()
            )
        }
        return appliedSMods
    }

    /** Applies fleet-memory overrides to [auto] and returns whether the ship should be stripped first. */
    internal fun readFleetSettings(fleet: CampaignFleetAPI?, auto: CoreAutofitPlugin, forceAutofit: Boolean): Boolean {
        val memory = fleet?.memoryWithoutUpdate ?: return true
        if (memory.contains(MEM_UPGRADE_WEAPONS))
            auto.setChecked(CoreAutofitPlugin.UPGRADE, memory.getBoolean(MEM_UPGRADE_WEAPONS))
        if (memory.contains(MEM_STRIP_BEFORE_AUTOFIT) && !forceAutofit)
            return memory.getBoolean(MEM_STRIP_BEFORE_AUTOFIT)
        return true
    }

    internal fun stripVariant(
        variant: ShipVariantAPI,
        variantTo: ShipVariantAPI,
        auto: CoreAutofitPlugin,
        delegate: AutofitPlugin.AutofitPluginDelegate,
        strip: Boolean
    ) {
        if (strip) {
            // Only strip weapons/wings that aren't already where the loadout wants them.
            variant.nonBuiltInWeaponSlots
                .mapNotNull { variant.getSlot(it) }
                .filter { variant.getWeaponId(it.id) != variantTo.getWeaponId(it.id) }
                .forEach { auto.clearWeaponSlot(it, delegate, variant) }

            variant.wings.indices
                .filter { !variant.hullSpec.isBuiltInWing(it) && variant.getWingId(it) != variantTo.getWingId(it) }
                .forEach { auto.clearFighterSlot(it, delegate, variant) }

            variant.nonBuiltInHullmods
                .filter { delegate.canAddRemoveHullmodInPlayerCampaignRefit(it) }
                .forEach { variant.removeMod(it) }
        }
        variant.numFluxCapacitors = 0
        variant.numFluxVents = 0
    }

    internal fun collectAvailableItems(
        delegate: FTAutofitDelegate,
        sector: SectorAPI,
        coreUI: com.fs.starfarer.api.campaign.CoreUIAPI,
        allowCargo: Boolean,
        allowStorage: Boolean,
        allowMarket: Boolean,
        allowBlackMarket: Boolean
    ) {
        val settings = Global.getSettings()

        delegate.market?.submarketsCopy?.forEach { submarket ->
            val plugin = submarket.plugin
            if (plugin.isHidden || !plugin.isEnabled(coreUI) || !plugin.showInCargoScreen()) return@forEach
            if (!allowMarket && !plugin.isFreeTransfer) return@forEach
            if (!allowBlackMarket && plugin.isBlackMarket) return@forEach
            if (!allowStorage && plugin.isFreeTransfer) return@forEach

            submarket.cargo.weapons.forEach {
                delegate.addAvailableWeapon(settings.getWeaponSpec(it.item), it.count, submarket.cargo, submarket)
            }
            submarket.cargo.fighters.forEach {
                delegate.addAvailableFighter(settings.getFighterWingSpec(it.item), it.count, submarket.cargo, submarket)
            }
        }

        if (allowCargo) {
            val cargo = sector.playerFleet.cargo
            cargo.weapons.forEach { delegate.addAvailableWeapon(settings.getWeaponSpec(it.item), it.count, cargo, null) }
            cargo.fighters.forEach { delegate.addAvailableFighter(settings.getFighterWingSpec(it.item), it.count, cargo, null) }
        }
    }

    /** Returns true if s-mods were applied. sModHandlerTemp validates everything up front. */
    internal fun applyRequestedSMods(ship: ShipAPI, baseVariant: ShipVariantAPI, loadout: ShipVariantAPI, market: MarketAPI?): Boolean {
        val (sModsToApply, bonusXpToGrant) = sModHandlerTemp(ship, baseVariant, loadout, market)
        if (sModsToApply.isEmpty()) return false

        sModsToApply.forEach { modId ->
            if (baseVariant.hullSpec.builtInMods.contains(modId)) {
                baseVariant.sModdedBuiltIns.add(modId)
            } else {
                baseVariant.addPermaMod(modId, true)
            }
        }

        spendStoryPoint(sModsToApply.size, bonusXpToGrant)
        return true
    }

    /**
     * For some reason, base-game autofit does not fit hull-mods into modules. I'm not sure why. So it has to be done ourselves.
     *
     * Note: this clears and refits module hullmods/vents/caps regardless of the "strip before autofit" setting.
     */
    internal fun fitModuleHullmods(
        baseVariant: ShipVariantAPI,
        loadout: ShipVariantAPI,
        auto: CoreAutofitPlugin,
        delegate: AutofitPlugin.AutofitPluginDelegate
    ) {
        loadout.getModules().forEach { (slot, loadoutModule) ->
            val baseModule = baseVariant.getModuleVariant(slot) ?: return@forEach
            baseModule.numFluxVents = 0
            baseModule.numFluxCapacitors = 0
            baseModule.clearHullMods()
            auto.addVentsAndCaps(baseModule, loadoutModule, 1f)
            auto.addHullmods(baseModule, delegate, *loadoutModule.nonBuiltInHullmods.toTypedArray())
        }
    }

    private fun syncRefitUi(
        baseVariant: ShipVariantAPI,
        shipDisplay: UIPanelAPI,
        refitPanel: UIPanelAPI,
        baseVariantContainsModules: Boolean,
        appliedSMods: Boolean
    ) {
        if (appliedSMods) {
            // Prevent undo. Refunding s-mods is difficult.
            refitPanel.safeInvoke("saveCurrentVariant")
            refitPanel.safeInvoke("setEditedSinceSave", false)
        }

        if (baseVariantContainsModules && baseVariant.safeInvoke("getModuleVariants") == null) {
            DisplayMessage.showError(
                "Modules were null. Remaking modules to avoid game crash.",
                "\nHULLID: ${baseVariant.hullSpec.hullId}\nSourceMod: ${baseVariant.hullSpec.sourceMod.name}"
            )
            baseVariant.safeInvoke("setModuleVariants", mutableMapOf<String, Any>())

            val template = baseVariant.hullSpec.createHullVariant()
            baseVariant.hullSpec.getSlotsForModules().forEach { slot ->
                // Source must be REFIT or the game removes the module.
                baseVariant.setModuleVariant(slot, template.getModuleVariant(slot).clone().apply { source = VariantSource.REFIT })
            }
        }

        refitPanel.safeInvoke("syncWithCurrentVariant")
        try {
            shipDisplay.safeInvoke("updateModules")
        } catch (e: Exception) {
            DisplayMessage.showError(
                "MODULE ERROR: Game has probably already crashed." +
                        "\nHULLID: ${baseVariant.hullSpec.hullId}\nSourceMod: ${baseVariant.hullSpec.sourceMod.name}", e
            )
        }
        shipDisplay.safeInvoke("updateButtonPositionsToZoomLevel")
    }

    private inline fun UIPanelAPI.withSuppressedMessages(block: () -> Unit) {
        safeInvoke("setSuppressMessages", true)
        try {
            block()
        } finally {
            safeInvoke("setSuppressMessages", false)
        }
    }
}