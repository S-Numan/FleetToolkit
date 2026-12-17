package fleetkit.features.filters.injection

import com.fs.starfarer.api.EveryFrameScript
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CoreUITabId
import com.fs.starfarer.api.ui.CustomPanelAPI
import com.fs.starfarer.api.ui.UIPanelAPI
import fleetkit.features.filters.filterPanels.FleetFilterPanel
import fleetkit.features.filters.filterPanels.FleetFilterPanel.Companion.removePreviousIfAny
import fleetkit.util.reflection.InternalReflectionMisc
import org.magiclib.util.api.getActualCurrentTab
import org.magiclib.util.reflection.boxed.BoxedFleetTab

internal class CampaignFleetScreenFilter : EveryFrameScript {
    override fun isDone(): Boolean {
        return false
    }

    override fun runWhilePaused(): Boolean {
        return true
    }

    var prevFleetPanel: UIPanelAPI? = null
    var filterPanel: FleetFilterPanel? = null

    override fun advance(amount: Float) {
        if (!Global.getSector()!!.isPaused) return

        val campaignState = Global.getSector()!!.campaignUI
        if (campaignState.getActualCurrentTab() != CoreUITabId.FLEET) {
            if (prevFleetPanel != null)
                prevFleetPanel = null
            if (filterPanel != null) {
                removePreviousIfAny()
                filterPanel = null
            }
            return
        }

        val fleetTab = BoxedFleetTab.get() ?: return
        val fleetPanel = fleetTab.fleetPanel ?: return

        //On the fleet panel first appearing or being replaced (e.g. switching between buy and sell, re-opening the fleet panel, etc)
        if (filterPanel == null || prevFleetPanel !== fleetPanel) {
            val fleetSidePanel = InternalReflectionMisc.getFleetSidePanel(fleetTab) ?: return

            val existing = fleetSidePanel.childrenCopy2
                .filter { (it as? CustomPanelAPI)?.plugin is FleetFilterPanel }

            val current = filterPanel
            if (current != null && existing.any { (it as CustomPanelAPI).plugin === current }) {
                //Reuse it if possible.
                current.switchFleetTab(fleetTab)
            } else {
                existing.forEach { fleetSidePanel.removeComponent(it) }
                filterPanel = FleetFilterPanel(20f, fleetTab, fleetSidePanel)
            }

            prevFleetPanel = fleetPanel
        }
    }
}