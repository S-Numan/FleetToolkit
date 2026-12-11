package fleetkit.serialization.entities.fleet

import com.fs.starfarer.api.campaign.CampaignFleetAPI
import com.fs.starfarer.api.campaign.FleetDataAPI
import fleetkit.core.util.FTTxt
import fleetkit.serialization.content.ModVersionData
import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.EntityFormat
import fleetkit.serialization.core.ModHeader
import fleetkit.serialization.entities.fleet.sic.SecondInCommandCode
import fleetkit.serialization.entities.member.MemberCode
import fleetkit.serialization.entities.person.PersonCode
import fleetkit.util.api.FleetUtils

// Composite: embeds PersonFormat and MemberFormat. Bump this version whenever either changes.
object FleetCode : EntityFormat<DataFleet.ParsedFleetData> {
    override val typeId = 'f'
    override val version = 1
    override fun sync(c: Codec, d: DataFleet.ParsedFleetData?) = DataFleet.ParsedFleetData(
        fleetName = c.optStr(d?.fleetName),
        aggression = c.int(d?.aggression),
        factionID = c.optStr(d?.factionID),
        commanderIfNoFlagship = c.opt(d?.commanderIfNoFlagship, PersonCode),
        members = c.list(d?.members, MemberCode),
        idleOfficers = c.list(d?.idleOfficers, PersonCode),
        memKeys = c.map(d?.memKeys) { c.any(it) },
        secondInCommandData = c.opt(d?.secondInCommandData, SecondInCommandCode)
    )
    /** Mods embedded when the caller passes none: the ones the data's content comes from. */
    override fun defaultMods(data: DataFleet.ParsedFleetData): ModHeader =
        ModHeader(FleetUtils.getAllSourceModsFromFleet(data).map { ModVersionData(it.id, it.name, it.version) })

    /** If [mods] is null, it will automatically be generated */
    override fun encodeToString(data: DataFleet.ParsedFleetData, withPrepend: Boolean, mods: ModHeader?): String {
        val mods = mods ?: defaultMods(data)
        val output = super.encodeToString(data, withPrepend = false, mods)
        if (!withPrepend) {
            return output
        } else {
            // To get the fleet dp, we have to create an entire fleet temporarily. This is to count stats like officer skills and/or commander skills.
            val resolvedFleetData = DataFleet.createCampaignFleetFromData(data, settings = FleetSettings(includeIdleOfficers = false, includeMemKeys = false)).fleetData

            val dp = resolvedFleetData.membersListCopy.sumOf { it.deploymentPointsCost.toDouble() }

            val fleetName = data.fleetName ?: "Fleet"
            val readable = FTTxt.txt("fleet_summary", fleetName, dp.toInt(), data.members.size)

            return "$readable | ${mods.describe()}\n$output"
        }
    }
    fun encodeToString(data: FleetDataAPI, withPrepend: Boolean = true) =
        encodeToString(DataFleet.getFleetDataFromFleet(data), withPrepend)
    fun encodeToString(data: CampaignFleetAPI, withPrepend: Boolean = true) =
        encodeToString(data.fleetData, withPrepend)
}