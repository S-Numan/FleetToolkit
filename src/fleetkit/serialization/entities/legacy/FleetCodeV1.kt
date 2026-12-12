package fleetkit.serialization.entities.fleet

import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.Format
import fleetkit.serialization.entities.fleet.sic.SecondInCommandCodeV1
import fleetkit.serialization.entities.member.MemberCodeV1
import fleetkit.serialization.entities.person.PersonCodeV1

/** FROZEN: DO NOT EDIT */
object FleetCodeV1 : Format<DataFleet.ParsedFleetData> {
    override val typeId = 'f'
    override val version = 1
    override fun sync(c: Codec, d: DataFleet.ParsedFleetData?) = DataFleet.ParsedFleetData(
        fleetName = c.optStr(d?.fleetName),
        aggression = c.int(d?.aggression),
        factionID = c.optStr(d?.factionID),
        commanderIfNoFlagship = c.opt(d?.commanderIfNoFlagship) { PersonCodeV1.sync(c, it) },
        members = c.list(d?.members) { MemberCodeV1.sync(c, it) },
        idleOfficers = c.list(d?.idleOfficers) { PersonCodeV1.sync(c, it) },
        memKeys = c.map(d?.memKeys) { c.any(it) },
        secondInCommandData = c.opt(d?.secondInCommandData) { SecondInCommandCodeV1.sync(c, it) }
    )
}
