package android.util

/** Windows stand-in for android.util.Base64 (the flags the shared code uses). */
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        val s = enc.encodeToString(input)
        // Android's DEFAULT wraps at 76 characters and ends with a newline.
        return if (flags and NO_WRAP != 0) s else s.chunked(76).joinToString("\n", postfix = "\n")
    }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray(Charsets.US_ASCII)

    /** Lenient like Android's: ignores whitespace, accepts both alphabets and missing padding. */
    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray {
        var s = str.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/').trimEnd('=')
        while (s.length % 4 != 0) s += "="
        return java.util.Base64.getDecoder().decode(s)
    }

    @JvmStatic
    fun decode(input: ByteArray, flags: Int): ByteArray = decode(String(input, Charsets.US_ASCII), flags)
}
