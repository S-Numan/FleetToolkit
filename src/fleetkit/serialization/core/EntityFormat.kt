package fleetkit.serialization.core

/** A top-level format whose codes carry an optional [ModHeader] (game version + required mods). */
interface EntityFormat<T : ConvertibleToEntity<*>> : Format<T> {

    // The plain versions must use the same layout, so they go through the mod header too.
    override fun encodeToString(data: T): String = encodeToString(data, true, defaultMods(data))
    override fun decodeFromString(code: String): T? = decodeFromStringWithMods(code)?.data
    override fun encodeToBytes(data: T): ByteArray = encodeToBytes(data, defaultMods(data))
    override fun decodeFromBytes(bytes: ByteArray): T? = decodeFromBytesWithMods(bytes)?.data

    /**
     * The mod header to be embedded when the caller passes none. This is typically built from the mods the data's content comes from.
     */
    fun defaultMods(data: T): ModHeader? = null

    /**
     * Returns an empty string on failure
     *
     * @param withPrepend Add a description line for the user, a line break, then the code. Safe to paste back into [decodeFromString].
     * @param mods to embed the game version and required mods.
     */
    fun encodeToString(data: T, withPrepend: Boolean = true, mods: ModHeader? = defaultMods(data)): String {
        val output = encodeStringWith(data) { it.optModHeader(mods) }
        return if (output.isNotEmpty() && withPrepend && mods != null)
            data.javaClass.simpleName + " " + mods.describe() + "\n" + output
        else
            output
    }

    /** Raw bytes with [mods] embedded. if [mods] is null, [defaultMods] is used. Empty array on failure. */
    fun encodeToBytes(data: T, mods: ModHeader? = defaultMods(data)): ByteArray {
        val m = mods ?: defaultMods(data)
        return encodeBytesWith(data) { it.optModHeader(m) }
    }

    fun decodeFromStringWithMods(code: String): Decoded<T>? =
        decodeStringWith(code) { it.optModHeader(null) }?.let { (data, mods) -> Decoded(data, mods) }

    fun decodeFromBytesWithMods(bytes: ByteArray): Decoded<T>? =
        decodeBytesWith(bytes) { it.optModHeader(null) }?.let { (data, mods) -> Decoded(data, mods) }

    /** Reads only the mod header (null if the code has none). Use it to warn about missing mods before importing. */
    fun readModsFromString(code: String): ModHeader? =
        readHeaderStringWith(code) { it.optModHeader(null) }

    /** Like [readModsFromString], but for raw bytes. */
    fun readModsFromBytes(bytes: ByteArray): ModHeader? =
        readHeaderBytesWith(bytes) { it.optModHeader(null) }
}