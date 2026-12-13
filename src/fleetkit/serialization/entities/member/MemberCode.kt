package fleetkit.serialization.entities.member

import com.fs.starfarer.api.fleet.FleetMemberAPI
import fleetkit.core.util.FTTxt
import fleetkit.serialization.content.ModVersionData
import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.EntityFormat
import fleetkit.serialization.core.ModHeader
import fleetkit.serialization.entities.legacy.MemberCodeV1
import fleetkit.serialization.entities.person.PersonCode
import fleetkit.serialization.entities.variant.VariantCode
import fleetkit.util.api.MemberUtils
import org.magiclib.util.MagicLookup

object MemberCode : EntityFormat<DataMember.ParsedMemberData> {
    override val typeId = 'm'
    override val version = 2
    override val legacy = listOf(MemberCodeV1) // version 1 layout, frozen
    override fun sync(c: Codec, d: DataMember.ParsedMemberData?) = DataMember.ParsedMemberData(
        variantData = c.opt(d?.variantData, VariantCode),
        personData = c.opt(d?.personData, PersonCode),
        shipName = c.str(d?.shipName),
        cr = c.optFloat2(d?.cr),
        hullFraction = c.optFloat2(d?.hullFraction),
        isMothballed = c.bool(d?.isMothballed),
        isFlagship = c.bool(d?.isFlagship),
        id = c.optStr(d?.id)
    )

    override fun defaultMods(data: DataMember.ParsedMemberData): ModHeader =
        ModHeader(MemberUtils.getAllSourceModsFromMember(data).map { ModVersionData(it.id, it.name, it.version) })

    /** If [mods] is null, it will automatically be generated */
    override fun encodeToString(data: DataMember.ParsedMemberData, withPrepend: Boolean, mods: ModHeader?): String {
        val mods = mods ?: defaultMods(data)
        val output = super.encodeToString(data, withPrepend = false, mods)
        if (!withPrepend || output.isEmpty()) {
            return output
        } else {
            val shipName = data.shipName
            val displayName = data.variantData?.displayName ?: "null"
            val hullName = MagicLookup.getHullSpec(data.variantData?.hullId ?: "")?.hullName ?: "null"

            val readable = if (data.personData != null) {
                val personName = data.personData.first + if (data.personData.last.isNotEmpty()) " " + data.personData.last else ""
                FTTxt.txt(
                    "shipReadableWithPerson",
                    shipName,
                    displayName,
                    hullName,
                    personName
                )
            } else {
                FTTxt.txt(
                    "shipReadableNoPerson",
                    shipName,
                    displayName,
                    hullName
                )
            }

            return "$readable | ${mods.describe()}\n$output"
        }
    }
    fun encodeToString(member: FleetMemberAPI, withPrepend: Boolean = true) =
        encodeToString(DataMember.getMemberDataFromMember(member), withPrepend)
}