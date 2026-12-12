package fleetkit.serialization.entities.member

import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.Format
import fleetkit.serialization.entities.person.PersonCodeV1
import fleetkit.serialization.entities.variant.VariantCodeV1

/** FROZEN: DO NOT EDIT */
object MemberCodeV1 : Format<DataMember.ParsedMemberData> {
    override val typeId = 'm'
    override val version = 1
    override fun sync(c: Codec, d: DataMember.ParsedMemberData?) = DataMember.ParsedMemberData(
        variantData = c.opt(d?.variantData) { VariantCodeV1.sync(c, it) },
        personData = c.opt(d?.personData) { PersonCodeV1.sync(c, it) },
        shipName = c.str(d?.shipName),
        cr = c.optFloat2(d?.cr),
        hullFraction = c.optFloat2(d?.hullFraction),
        isMothballed = c.bool(d?.isMothballed),
        isFlagship = c.bool(d?.isFlagship),
        id = c.optStr(d?.id)
    )
}
