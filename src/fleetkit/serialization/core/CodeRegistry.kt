package fleetkit.serialization.core

import fleetkit.serialization.entities.fleet.FleetCode
import fleetkit.serialization.entities.member.MemberCode
import fleetkit.serialization.entities.person.PersonCode
import fleetkit.serialization.entities.variant.VariantCode

object CodeRegistry {
    /** Every code starts with this, so ordinary text that happens to begin with a type letter isn't as easily mistaken for one. */
    const val MARKER = '$'
    const val HEADER_LENGTH = 2 // MARKER + typeId

    fun header(typeId: Char): String = "$MARKER$typeId"

    private val all: List<EntityFormat<*>> = listOf(VariantCode, MemberCode, PersonCode, FleetCode)

    init {
        // Catch duplicate type ids early
        check(all.map { it.typeId }.toSet().size == all.size) { "Duplicate Format typeId" }
    }

    private val WS = Regex("\\s+")

    /** Characters a code can contain. This includes the marker and the standard Base64 alphabet. */
    private fun isCodeChar(ch: Char): Boolean =
        ch == MARKER || ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '+' || ch == '/'

    /** Returns the code from pasted text. Gets the last word of the last non-blank line, without any of the surrounding stuff*/
    fun clean(code: String): String =
        code.lines().lastOrNull { it.isNotBlank() }
            ?.trim()?.split(WS)?.last()
            ?.trim { !isCodeChar(it) } ?: ""

    /** Returns the matching format, or null unless the text starts with MARKER followed by a known type id. */
    fun identify(code: String): EntityFormat<*>? {
        val c = clean(code)
        if (c.length <= HEADER_LENGTH || c[0] != MARKER) return null
        return all.firstOrNull { it.typeId == c[1] }
    }

    /**
     * Returns the format whose type id is the first byte, or null.
     *
     * NOTICE! This is a claim, not proof. Any ByteArray whose first byte matches a format's type id will return that format irregardless of if it really is that format.
     */
    fun identify(bytes: ByteArray): EntityFormat<*>? {
        val first = bytes.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        return all.firstOrNull { it.typeId.code == first }
    }

    /** Mod header of any recognized code without decoding its body; null if unrecognized or it has none. */
    fun parseModHeader(code: String): ModHeader? =
        identify(code)?.readModsFromString(code)

    fun parseData(code: String): ConvertibleToEntity<*>? =
        identify(code)?.decodeFromString(code)

    fun parseModHeader(bytes: ByteArray): ModHeader? =
        identify(bytes)?.readModsFromBytes(bytes)

    fun parseData(bytes: ByteArray): ConvertibleToEntity<*>? =
        identify(bytes)?.decodeFromBytes(bytes)

    /**
     * Example usage:
     *
     * when (CodeRegistry.identify(pasted)) {
     *     FleetCode   -> importFleet(FleetCode.decodeFromString(pasted))
     *     MemberCode  -> importMember(MemberCode.decodeFromString(pasted))
     *     VariantCode -> importVariant(VariantCode.decodeFromString(pasted))
     *     PersonCode  -> importPerson(PersonCode.decodeFromString(pasted))
     *     else          -> showError("Unrecognized code")
     * }
     */
}