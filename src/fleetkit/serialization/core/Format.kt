package fleetkit.serialization.core

import com.fs.starfarer.api.Global

interface Format<T : Any> {
    val typeId: Char
    val version: Int

    /**
     * Stores frozen copies of older layouts of this format, so encodes made with them still decode.
     *
     * This exists as a result of my unfortunate choices and now being unable to change them.
     */
    val legacy: List<Format<T>> get() = emptyList()

    /** Not intended for use outside [Format] and [Codec]. */
    fun forVersion(ver: Int): Format<T>? =
        if (ver == version) this else legacy.firstOrNull { it.version == ver }

    fun sync(c: Codec, d: T?): T

    /** Returns an empty string on failure */
    fun encodeToString(data: T): String = encodeStringWith(data) { }

    fun decodeFromString(code: String): T? = decodeStringWith(code) { }?.first

    /**
     * Raw-bytes counterpart of [encodeToString]. Returns an empty array on failure (a valid payload is never empty).
     *
     * The first byte is always [typeId]
     */
    fun encodeToBytes(data: T): ByteArray = encodeBytesWith(data) { }

    /** Raw-bytes counterpart of [decodeFromString]. Null on failure. */
    fun decodeFromBytes(bytes: ByteArray): T? = decodeBytesWith(bytes) { }?.first

    /**
     * Not intended for use outside sub-interfaces.
     *
     * Building block for [encodeToString]. [header] writes extra data between the version and the body (nothing in a plain Format).
     * Subinterfaces use it to add their own header; don't call it from outside.
     */
    fun encodeStringWith(data: T, header: (Codec) -> Unit): String {
        try {
            return "${CodeRegistry.header(typeId)}${BinaryPack.pack(writeBytes(data, header))}"
        } catch (e: Exception) {
            Global.getLogger(this.javaClass).error("Failed to encode", e)
        }
        return ""
    }

    /**
     * Not intended for use outside sub-interfaces.
     *
     * Building block for [encodeToBytes]; same [header] contract as [encodeStringWith]. Empty array on failure.
     */
    fun encodeBytesWith(data: T, header: (Codec) -> Unit): ByteArray {
        try {
            return byteArrayOf(typeId.code.toByte()) + writeBytes(data, header)
        } catch (e: Exception) {
            Global.getLogger(this.javaClass).error("Failed to encode", e)
        }
        return ByteArray(0)
    }

    /**
     * Not intended for use outside sub-interfaces.
     *
     * Building block for [decodeFromString]. [header] reads whatever [encodeStringWith]'s header wrote and returns it.
     */
    fun <H> decodeStringWith(code: String, header: (Codec) -> H): Pair<T, H>? {
        try {
            return readBytes(unpackCode(code), header)
        } catch (e: Exception) {
            logDecodeFailure("Failed to decode", e)
        }
        return null
    }

    /**
     * Not intended for use outside sub-interfaces.
     *
     * Building block for [decodeFromBytes]; same [header] contract as [decodeStringWith].
     */
    fun <H> decodeBytesWith(bytes: ByteArray, header: (Codec) -> H): Pair<T, H>? {
        try {
            return readBytes(stripTypeId(bytes), header)
        } catch (e: Exception) {
            logDecodeFailure("Failed to decode", e)
        }
        return null
    }

    /**
     * Not intended for use outside sub-interfaces.
     *
     * Reads only the header (null on failure), without decoding the body.
     */
    fun <H> readHeaderStringWith(code: String, header: (Codec) -> H): H? {
        try {
            return header(openCodec(unpackCode(code)).second)
        } catch (e: Exception) {
            logDecodeFailure("Failed to decode", e)
        }
        return null
    }

    /** Like [readHeaderStringWith], but for raw bytes. */
    fun <H> readHeaderBytesWith(bytes: ByteArray, header: (Codec) -> H): H? {
        try {
            return header(openCodec(stripTypeId(bytes)).second)
        } catch (e: Exception) {
            logDecodeFailure("Failed to decode", e)
        }
        return null
    }

    // Throwing core of the encode functions; the public ones above decide how to report failure.
    private fun writeBytes(data: T, header: (Codec) -> Unit): ByteArray {
        val out = ByteBuffers.Out()
        val c = Codec(out)
        c.int(version)
        header(c)
        sync(c, data)
        return out.toByteArray()
    }

    // Throwing core of the decode functions.
    private fun <H> readBytes(bytes: ByteArray, header: (Codec) -> H): Pair<T, H> {
        val (input, c, reader) = openCodec(bytes)
        val h = header(c)
        val result = reader.sync(c, null)
        // Raw deflate has no checksum; leftover bytes mean a mistyped or mismatched code
        check(input.remaining() == 0) { "Corrupt data: trailing bytes" }
        return result to h
    }

    private fun stripTypeId(bytes: ByteArray): ByteArray {
        check(bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) == typeId.code) { "Wrong data type: expected '$typeId'" }
        return bytes.copyOfRange(1, bytes.size)
    }

    private fun unpackCode(code: String): ByteArray {
        val clean = CodeRegistry.clean(code)
        check(clean.startsWith(CodeRegistry.header(typeId))) { "Wrong data type: expected '$typeId'" }
        return BinaryPack.unpack(clean.substring(CodeRegistry.HEADER_LENGTH))
    }

    // Reads the leading version and picks the format that understands it.
    private fun openCodec(bytes: ByteArray): Triple<ByteBuffers.In, Codec, Format<T>> {
        val input = ByteBuffers.In(bytes)
        val c = Codec(input)
        val ver = c.int(null)
        val reader = forVersion(ver) ?: error("Unsupported version $ver")
        return Triple(input, c, reader)
    }

    @Suppress("SameParameterValue")
    private fun logDecodeFailure(what: String, e: Exception) {
        val log = Global.getLogger(this.javaClass)
        log.warn("$what: ${e.message}")
        log.debug("$what (stack trace)", e)
    }
}