package fleetkit.features.hotkeyHandler

import com.fs.graphics.util.Fader
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CampaignFleetAPI
import com.fs.starfarer.api.campaign.CampaignUIAPI
import com.fs.starfarer.api.campaign.CoreUITabId
import com.fs.starfarer.api.campaign.FleetDataAPI
import com.fs.starfarer.api.campaign.SectorAPI
import com.fs.starfarer.api.characters.PersonAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import com.fs.starfarer.api.fleet.FleetMemberType
import com.fs.starfarer.api.impl.campaign.FleetEncounterContext
import com.fs.starfarer.api.impl.campaign.ids.Factions
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes
import com.fs.starfarer.api.input.InputEventAPI
import com.fs.starfarer.api.ui.UIComponentAPI
import com.fs.starfarer.api.ui.UIPanelAPI
import com.fs.starfarer.api.util.Misc
import com.fs.starfarer.campaign.fleet.FleetMember
import fleetkit.core.config.FTSettings
import fleetkit.core.config.FTSettings.randomPastedCosmetics
import fleetkit.core.config.FTVariables
import fleetkit.core.integration.plugin.ModPlugin
import fleetkit.core.util.DisplayMessage
import fleetkit.core.util.DisplayMessage.showMessage
import fleetkit.core.util.FTMisc
import fleetkit.core.util.FTTxt
import fleetkit.features.autofit.shipDirectory.ShipDirectoryService.doesLoadoutExist
import fleetkit.features.commanderShuttle.CommanderShuttle
import fleetkit.features.hotkeyHandler.HotkeyHandlerDialogs.createDevModeDialog
import fleetkit.otherMods.starficz.ReflectionUtils.getFieldsMatching
import fleetkit.otherMods.starficz.ReflectionUtils.getMethodsMatching
import fleetkit.otherMods.starficz.ReflectionUtilsSafe.safeInvoke
import fleetkit.otherMods.starficz.findChildWithMethod
import fleetkit.serialization.content.MissingContent
import fleetkit.serialization.entities.fleet.DataFleet
import fleetkit.serialization.entities.fleet.DataFleet.getFleetDataFromFleet
import fleetkit.serialization.entities.fleet.DataFleet.toParsedData
import fleetkit.serialization.entities.fleet.FleetJson.saveFleetToJson
import fleetkit.serialization.entities.fleet.FleetSettings
import fleetkit.serialization.entities.member.DataMember
import fleetkit.serialization.entities.member.DataMember.buildMemberFull
import fleetkit.serialization.entities.person.DataPerson
import fleetkit.serialization.entities.person.DataPerson.buildPersonFull
import fleetkit.serialization.entities.variant.DataVariant
import fleetkit.serialization.entities.variant.DataVariant.buildVariantFull
import fleetkit.serialization.io.ClipboardIO
import fleetkit.ui.customPanel.DialogUtils
import fleetkit.ui.customPanel.patterns.DialogPanel
import fleetkit.util.api.MemberUtils.randomizeMemberCosmetics
import fleetkit.util.api.PersonUtils
import fleetkit.util.lib.ClipboardUtil
import fleetkit.util.reflection.InternalReflectionMisc
import org.magiclib.util.api.getActualCurrentTab
import org.magiclib.util.reflection.UIFinder
import org.magiclib.util.reflection.boxed.BoxedFleetTab
import org.magiclib.util.reflection.boxed.BoxedRefitTab
import java.awt.Color
import kotlin.math.max
import kotlin.math.min

internal object ClipboardHotkeyHandlerUtils {

    inline fun hotkeySafe(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            DisplayMessage.showError(
                FTTxt.txt("mod_hotkey_failed", ModPlugin.getModName()),
                e
            )
        }
    }

    fun requireCheatsOrWarn(): Boolean {
        if (!FTSettings.cheatsEnabled()) {
            showMessage(
                FTTxt.txt("enable_cheats_to_use", ModPlugin.getModName()),
                Color.YELLOW
            )
            return false
        }
        return true
    }

    fun Fader.isHovered(): Boolean = isFadingIn || brightness == 1f

    //
    // Require reflection
    //

    fun handleCaptainPickerMouseEvents(
        event: InputEventAPI,
        captainPicker: UIPanelAPI
    ): Unit = hotkeySafe {
        val officers =
            captainPicker.safeInvoke("getListOfficers")
                ?.safeInvoke("getItems") as? MutableList<*> ?: return

        val hoverOfficer = officers.firstNotNullOfOrNull { officer ->
            val selector = officer?.safeInvoke("getSelector") as? UIComponentAPI ?: return@firstNotNullOfOrNull null
            val fader = selector.safeInvoke("getMouseoverHighlightFader") as? Fader
                ?: return@firstNotNullOfOrNull null

            if (fader.isHovered()) {
                val parent = selector.parent
                    ?: return@firstNotNullOfOrNull null

                parent.safeInvoke("getPerson") as? PersonAPI

            } else null
        } ?: return

        ClipboardHotkeyHandlerUtils.personClick(event, hoverOfficer)
    }

    fun handleFleetMouseEvents(
        event: InputEventAPI
    ): Unit = hotkeySafe {
        val memberUI = InternalReflectionMisc.getMemberUIHoveredInFleetTabLowerPanel() ?: return

        val member =
            memberUI.getFieldsMatching(type = FleetMember::class.java)
                .firstOrNull()
                ?.get(memberUI) as? FleetMemberAPI ?: return

        val portraitPanel = memberUI.safeInvoke("getPortraitButton") ?: return
        val portraitFader = portraitPanel.safeInvoke("getMouseoverHighlightFader") as? Fader ?: return

        if (!portraitFader.isHovered()) {
            ClipboardHotkeyHandlerUtils.memberClick(event, member)
        } else {
            member.captain?.let {
                ClipboardHotkeyHandlerUtils.personClick(event, it)
            }
        }
    }

    fun handleRefitMouseEvents(event: InputEventAPI): Unit = hotkeySafe {
        val refitTab = UIFinder.getRefitTab() ?: return
        val children = refitTab.safeInvoke("getChildrenCopy") as? MutableList<*> ?: return

        val thing = children.lastOrNull {
            it?.getMethodsMatching("getFleetMemberIndex") != null
        } ?: return

        if (thing.getMethodsMatching("getOfficerAndCRDisplay").isEmpty()) return

        val officerCRDisplay = thing.safeInvoke("getOfficerAndCRDisplay") as? UIPanelAPI ?: return
        val displayChildren = officerCRDisplay.safeInvoke("getChildrenCopy") as? List<*> ?: return

        val officerPanel = displayChildren.firstOrNull {
            it?.getMethodsMatching(name = "getBar")?.isEmpty() ?: true &&
                    it?.getMethodsMatching(name = "getMouseoverHighlightFader")?.isNotEmpty() ?: false
        } ?: return

        val fader = officerPanel.safeInvoke("getMouseoverHighlightFader") as? Fader ?: return

        if (!fader.isHovered()) return

        val member = thing.safeInvoke("getMember") as? FleetMemberAPI ?: return

        member.captain?.let {
            ClipboardHotkeyHandlerUtils.personClick(event, it)
        }
    }

    fun handleUIFleetCopy(sector: SectorAPI, isShiftDown: Boolean = false): Boolean {
        val playerFleet = sector.playerFleet?.fleetData ?: return false

        val settings = FleetSettings().apply {
            includeIdleOfficers = false
        }

        val fleetTab = BoxedFleetTab.get()
        val fleetToCopy = fleetTab?.getFleetData() ?: playerFleet
        val uiShowsSubmarketFleet = fleetToCopy !== playerFleet

        hotkeySafe {
            val fleetGrid = fleetTab?.fleetPanel
                ?.findChildWithMethod("removeItem")
                ?: return false

            @Suppress("UNCHECKED_CAST")
            val items = fleetGrid.safeInvoke("getItems") as? List<UIPanelAPI?> ?: return false

            val visibleMemberIds = buildSet {
                for (item in items) {
                    val member = item?.safeInvoke("getMember") as? FleetMemberAPI
                    member?.id?.let(::add)
                }
            }

            for (member in fleetToCopy.membersListCopy) {
                if (member.id !in visibleMemberIds) {
                    settings.excludeMembersWithID.add(member.id)
                }
            }
        }

        val key = if (isShiftDown) {
            val json = saveFleetToJson(fleetToCopy, settings)
            ClipboardUtil.setClipboardText(json.toString(4))
            when {
                settings.excludeMembersWithID.isEmpty() && !uiShowsSubmarketFleet -> "copied_entire_fleet_to_clipboard"
                settings.excludeMembersWithID.isEmpty() -> "copied_entire_submarket_to_clipboard"
                !uiShowsSubmarketFleet -> "copied_visible_fleet_to_clipboard"
                else -> "copied_visible_submarket_to_clipboard"
            }
        } else {
            val comp = fleetToCopy.toParsedData().toCode()
            ClipboardUtil.setClipboardText(comp)
            when {
                settings.excludeMembersWithID.isEmpty() && !uiShowsSubmarketFleet -> "copied_entire_fleet_to_clipboard_compressed"
                settings.excludeMembersWithID.isEmpty() -> "copied_entire_submarket_to_clipboard_compressed"
                !uiShowsSubmarketFleet -> "copied_visible_fleet_to_clipboard_compressed"
                else -> "copied_visible_submarket_to_clipboard_compressed"
            }
        }

        showMessage(FTTxt.txt(key))

        return true
    }

    //
    // Require reflection
    //

    fun handleSaveTransfer(event: InputEventAPI, ui: CampaignUIAPI) {
        if (Global.getSettings().isShowingCodex || DialogUtils.isModalPanelOpen()) return

        if (ui.getActualCurrentTab() == null &&
            ui.currentInteractionDialog == null
        ) {
            event.consume()
            HotkeyHandlerDialogs.createSaveTransferDialog()
        }
    }

    fun handleCreateOfficer(event: InputEventAPI, ui: CampaignUIAPI) {
        if (Global.getSettings().isShowingCodex || DialogUtils.isModalPanelOpen()) return

        if (ui.getActualCurrentTab() == CoreUITabId.FLEET ||
            (ui.getActualCurrentTab() == null && ui.currentInteractionDialog == null)
        ) {
            event.consume()
            if (!requireCheatsOrWarn()) return
            HotkeyHandlerDialogs.createOfficerCreatorDialog()
        }
    }

    fun handleDevModeHotkey(event: InputEventAPI) {
        if (Global.getSettings().isShowingCodex || DialogUtils.isModalPanelOpen()) return

        event.consume()
        createDevModeDialog()
    }

    fun handleInteractionCopy(ui: CampaignUIAPI, isAltDown: Boolean = false, isShiftDown: Boolean = false): Boolean {
        val interaction = ui.currentInteractionDialog

        val battle = (interaction?.plugin?.context as? FleetEncounterContext)?.battle

        val fleet = if (battle != null && !isAltDown) {
            battle.nonPlayerCombined
        } else {
            interaction?.interactionTarget as? CampaignFleetAPI
        }

        fleet?.let { fleetToCopy ->
            val txt = if (isShiftDown) {
                val json = saveFleetToJson(
                    fleetToCopy,
                    FleetSettings().apply {
                        memberSettings.personSettings.handleXpAndPoints = false
                    }
                )

                ClipboardUtil.setClipboardText(json.toString(4))

                if (!isAltDown && (battle?.nonPlayerSide?.size ?: 1) > 1)
                    FTTxt.txt("copied_interaction_fleet_with_supporting_to_clipboard")
                else
                    FTTxt.txt("copied_interaction_fleet_to_clipboard")
            } else {
                val comp = fleetToCopy.fleetData.toParsedData(
                    settings = FleetSettings().apply {
                        memberSettings.personSettings.handleXpAndPoints = false
                    }
                ).toCode()
                ClipboardUtil.setClipboardText(comp)

                if (!isAltDown && (battle?.nonPlayerSide?.size ?: 1) > 1)
                    FTTxt.txt("copied_interaction_fleet_with_supporting_to_clipboard_compressed")
                else
                    FTTxt.txt("copied_interaction_fleet_to_clipboard_compressed")
            }

            showMessage(txt)

            return true
        }
        return false
    }

    fun handleRefitPaste(): Boolean {
        val missing = MissingContent()

        var data = ClipboardIO.loadDataFromClipboard(missing) ?: return false

        if (data is DataMember.ParsedMemberData && data.variantData != null) {
            data = data.variantData
        }
        if (data !is DataVariant.ParsedVariantData) {
            showMessage(FTTxt.txt("data_valid_but_no_variant"), Color.YELLOW)
            return true
        }

        val variant = buildVariantFull(data, missing = missing)

        if (missing.hullIds.isNotEmpty()) {
            showMessage(
                FTTxt.txt("failed_to_import_loadout", missing.hullIds.first()),
                Color.YELLOW
            )
            return true
        }

        if (!FTSettings.cheatsEnabled()) {
            val blockReason = FTMisc.getBlockReasonType(variant)
            if (blockReason == FTMisc.BlockReasonType.Restricted || blockReason == FTMisc.BlockReasonType.Cosmic) {
                showMessage(
                    FTTxt.txt("cannot_import_loadout_hull_restricted"),
                    Color.YELLOW
                )
                return true
            }

            if (blockReason == FTMisc.BlockReasonType.UnknownHull) {
                showMessage(
                    FTTxt.txt("cannot_import_loadout_unknown_hull"),
                    Color.YELLOW
                )
                return true
            }
            if (blockReason == FTMisc.BlockReasonType.UnknownContents) {
                showMessage(
                    FTTxt.txt("cannot_import_loadout_unknown_elements"),
                    Color.YELLOW
                )
                return true
            }
        }

        val loadoutExists = doesLoadoutExist(FTSettings.defaultPrefix, variant)

        if (!loadoutExists) {
            HotkeyHandlerDialogs.createImportLoadoutDialog(variant, missing)
        } else {
            showMessage(
                FTTxt.txt("loadout_already_exists", variant.hullSpec.hullName),
                variant.hullSpec.hullName,
                Misc.getHighlightColor()
            )
        }

        return true
    }

    fun handleRefitCopy(isShiftDown: Boolean): Boolean {
        val baseVariant = BoxedRefitTab.get()?.getCurrentVariant() ?: return false

        ClipboardIO.saveToClipboard(baseVariant, isShiftDown)
        return true
    }

    fun personClick(event: InputEventAPI, person: PersonAPI) {

        if (event.isLMBDownEvent) {
            if (event.isCtrlDown) {
                ClipboardIO.saveToClipboard(person, event.isShiftDown)
                event.consume()
            }
        }
        if (event.isRMBDownEvent) {
            if (person.isPlayer) {
                val isShuttle = Global.getSector()!!.playerFleet.fleetData.membersListCopy.find { it.captain === person }?.variant?.hasHullMod(FTVariables.COMMAND_SHUTTLE_ID) == true

                /*if (event.isLMBDownEvent && isShuttle) { // Eat attempt to open captain picker dialog for shuttle. The shuttle is player only
                    event.consume()
                    return
                }*/

                when {
                    isShuttle -> {
                        if (Global.getSector()?.playerFleet?.fleetSizeCount == 1)
                            showMessage(FTTxt.txt("cannot_remove_last_ship_in_fleet"), Color.YELLOW)
                        else
                            CommanderShuttle.removePlayerShuttle()
                    }

                    FTSettings.unassignPlayer() -> {
                        CommanderShuttle.addPlayerShuttle()
                    }

                    else -> {
                        showMessage(
                            FTTxt.txt("enable_unassign_player", ModPlugin.getModName()),
                            Color.YELLOW
                        )
                    }
                }

                Global.getSoundPlayer().playUISound("ui_button_pressed", 1f, 1f)
                event.consume()
            }
        }
    }

    fun memberClick(event: InputEventAPI, member: FleetMemberAPI) {
        if (event.isCtrlDown) {
            ClipboardIO.saveToClipboard(member, event.isShiftDown)
            event.consume()
        }
    }

    fun pasteFleet(
        data: Any,
        missing: MissingContent = MissingContent()
    ): DialogPanel? {
        require(data is DataFleet.ParsedFleetData || data is DataMember.ParsedMemberData || data is DataVariant.ParsedVariantData || data is DataPerson.ParsedPersonData)

        var newData = data
        if (newData !is DataFleet.ParsedFleetData) {
            fun hackTogetherFleet(member: FleetMemberAPI) {
                val fleet = Global.getFactory().createEmptyFleet(Factions.NEUTRAL, FleetTypes.TASK_FORCE, true)
                fleet.fleetData.addFleetMember(member)
                if (!member.captain.isDefault) {
                    fleet.fleetData.addOfficer(member.captain)
                    fleet.commander = member.captain
                }
                //fleet.fleetData.setFlagship(member)

                newData = getFleetDataFromFleet(fleet)
            }
            when (newData) {
                is DataMember.ParsedMemberData -> {
                    val member = buildMemberFull(newData as DataMember.ParsedMemberData)
                    hackTogetherFleet(member)
                }
                is DataVariant.ParsedVariantData -> {
                    val member = Global.getSettings().createFleetMember(FleetMemberType.SHIP, buildVariantFull(newData as DataVariant.ParsedVariantData))
                    hackTogetherFleet(member)
                }
                is DataPerson.ParsedPersonData -> {
                    showMessage(FTTxt.txt("campaign_officer_spawn"), Color.YELLOW)
                    return null
                }
                else -> {
                    showMessage(FTTxt.txt("data_valid_but_no_campaign_paste"), Color.YELLOW)
                    return null
                }
            }
        }

        return HotkeyHandlerDialogs.pasteFleetDialog(newData as DataFleet.ParsedFleetData, missing)
    }

    fun pasteIntoPlayerFleetPanel(
        data: Any,
        missing: MissingContent = MissingContent()
    ) {
        val playerFleet = Global.getSector()!!.playerFleet.fleetData

        var uiShowsSubmarketFleet = false

        val fleetTab = BoxedFleetTab.get()
        val fleetToAddTo = fleetTab?.getFleetData() ?: playerFleet
        if (fleetToAddTo !== playerFleet)
            uiShowsSubmarketFleet = true

        when (data) {
            is DataPerson.ParsedPersonData -> {
                // Officer
                val person = buildPersonFull(data, missing = missing)

                if (randomPastedCosmetics) {
                    PersonUtils.randomizePersonCosmetics(person, playerFleet.fleet.faction)
                }
                if (!person.isAICore) {
                    playerFleet.addOfficer(person)
                    UIFinder.getCaptainPickerDialog()?.safeInvoke("recreate")
                    showMessage(FTTxt.txt("added_officer_to_fleet"))
                } else {
                    showMessage(FTTxt.txt("no_ai_core_officer"))
                }
            }

            is DataVariant.ParsedVariantData -> {
                // Variant
                val variant = buildVariantFull(data, missing = missing)

                if (missing.hullIds.size > 1) {
                    missing.reportMissingContentIfAny(FTTxt.txt("could_not_find_hullid_when_variant", missing.hullIds.first()))
                    return
                }

                val member = Global.getSettings().createFleetMember(FleetMemberType.SHIP, variant)

                if (randomPastedCosmetics)
                    randomizeMemberCosmetics(member, fleetToAddTo)

                fleetToAddTo.addFleetMember(member)
                if (!uiShowsSubmarketFleet) {
                    // Player fleet only
                    addNeededCrewToFleetIfBelowMaxCapacity(fleetToAddTo, member)
                }

                val shipName = variant.hullSpec.hullName

                val message = if (uiShowsSubmarketFleet)
                    FTTxt.txt("added_ship_to_submarket", shipName)
                else
                    FTTxt.txt("added_ship_to_fleet", shipName)

                showMessage(message, shipName, Misc.getHighlightColor())

                fleetTab?.updateFleetPanelContents()
            }

            is DataMember.ParsedMemberData -> {
                // Fleet member
                val member = buildMemberFull(data, missing = missing)

                if (missing.hullIds.size > 1) {
                    missing.reportMissingContentIfAny(FTTxt.txt("could_not_find_hullid_when_member", missing.hullIds.first()))
                    return
                }

                if (randomPastedCosmetics)
                    randomizeMemberCosmetics(member, fleetToAddTo)

                fleetToAddTo.addFleetMember(member)
                if (!member.captain.isDefault && !member.captain.isAICore && !uiShowsSubmarketFleet)
                    fleetToAddTo.addOfficer(member.captain)
                if (!uiShowsSubmarketFleet) {
                    // Player fleet only
                    addNeededCrewToFleetIfBelowMaxCapacity(fleetToAddTo, member)
                }

                val shipName = member.hullSpec.hullName
                val message = if (uiShowsSubmarketFleet) {
                    if (member.captain.isDefault) {
                        FTTxt.txt("added_ship_to_submarket", shipName)
                    } else {
                        if (member.captain.faction.id != "tahlan_allmother") {
                            member.captain.memoryWithoutUpdate.set(FTVariables.STORED_OFFICER_TAG, true)
                            member.captain.memoryWithoutUpdate.set(Misc.CAPTAIN_UNREMOVABLE, true)
                        }
                        FTTxt.txt("added_ship_to_submarket_with_officer", shipName)
                    }
                } else {
                    if (member.captain.isDefault) {
                        FTTxt.txt("added_ship_to_fleet", shipName)
                    } else {
                        FTTxt.txt("added_ship_to_fleet_with_officer", shipName)
                    }
                }

                showMessage(message, shipName, Misc.getHighlightColor())

                fleetTab?.updateFleetPanelContents()
            }

            else -> {
                showMessage(FTTxt.txt("data_valid_but_not_fleet_member_variant_person"), Color.YELLOW)
            }
        }

        missing.reportMissingContentIfAny()
    }

    private fun addNeededCrewToFleetIfBelowMaxCapacity(
        fleetToAddTo: FleetDataAPI,
        member: FleetMemberAPI
    ) {
        val cargo = fleetToAddTo.fleet.cargo
        val fleetNeededCrew = max(0f, fleetToAddTo.minCrew - fleetToAddTo.fleet.cargo.totalCrew)
        val memberNeededCrew = min(member.minCrew, fleetNeededCrew)
        val crewToAdd = min(memberNeededCrew.toInt(), cargo.freeCrewSpace)
        if (crewToAdd > 0)
            cargo.addCrew(crewToAdd)
    }
}