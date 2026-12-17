package fleetkit.serialization.entities.legacy

import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.Format
import fleetkit.serialization.entities.variant.DataVariant

/** FROZEN: DO NOT EDIT */
object VariantCodeV1 : Format<DataVariant.ParsedVariantData> {
    override val typeId = 'v'
    override val version = 1
    override fun sync(c: Codec, d: DataVariant.ParsedVariantData?): DataVariant.ParsedVariantData =
        DataVariant.ParsedVariantData(
            hullId = c.str(d?.hullId),
            variantId = c.str(d?.variantId),
            displayName = c.str(d?.displayName),
            fluxCapacitors = c.int(d?.fluxCapacitors),
            fluxVents = c.int(d?.fluxVents),
            tags = c.strList(d?.tags),
            hullMods = c.strSet(d?.hullMods),
            permaMods = c.strSet(d?.permaMods),
            sMods = c.strSet(d?.sMods),
            sModdedBuiltIns = c.strSet(d?.sModdedBuiltIns),
            suppressedMods = c.strSet(d?.suppressedMods),
            wings = c.strList(d?.wings),
            weaponGroups = c.list(d?.weaponGroups) { WeaponGroupCodeV1.sync(c, it) },
            moduleVariants = c.map(d?.moduleVariants) { c.nested { sync(c, it) } }
        )
}
