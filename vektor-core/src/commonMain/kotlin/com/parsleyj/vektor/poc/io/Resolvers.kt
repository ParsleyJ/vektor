package com.parsleyj.vektor.poc.io

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily

interface AssetResolver {
    suspend fun resolveImage(href: String): ImageBitmap?
}

interface DataResolver {
    suspend fun resolveData(uri: String): ByteArray?
}

interface FontFamilyResolver {
    fun resolve(family: String?): FontFamily
}

object DefaultDataResolver : DataResolver {
    override suspend fun resolveData(uri: String): ByteArray? {
        if (!uri.startsWith("data:")) return null
        val comma = uri.indexOf(',')
        if (comma < 0) return null
        val meta = uri.substring(5, comma)
        val payload = uri.substring(comma + 1)
        val isBase64 = meta.endsWith(";base64", ignoreCase = true)
        return if (isBase64) decodeBase64(payload) else percentDecode(payload)
    }

    private fun percentDecode(s: String): ByteArray {
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hi = hex(s[i + 1])
                val lo = hex(s[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out += ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            out += c.code.toByte()
            i++
        }
        return out.toByteArray()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun decodeBase64(s: String): ByteArray {
        val table = IntArray(128) { -1 }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i in alphabet.indices) table[alphabet[i].code] = i
        val cleaned = s.filter { it.code in 0..127 && (table[it.code] >= 0 || it == '=') }
        val out = ArrayList<Byte>((cleaned.length / 4) * 3)
        var i = 0
        while (i + 3 < cleaned.length) {
            val a = table[cleaned[i].code]
            val b = table[cleaned[i + 1].code]
            val c = cleaned[i + 2]
            val d = cleaned[i + 3]
            val cv = if (c == '=') 0 else table[c.code]
            val dv = if (d == '=') 0 else table[d.code]
            val n = (a shl 18) or (b shl 12) or (cv shl 6) or dv
            out += ((n shr 16) and 0xFF).toByte()
            if (c != '=') out += ((n shr 8) and 0xFF).toByte()
            if (d != '=') out += (n and 0xFF).toByte()
            i += 4
        }
        return out.toByteArray()
    }
}

object DefaultFontFamilyResolver : FontFamilyResolver {
    override fun resolve(family: String?): FontFamily {
        val name = family?.split(',')?.firstOrNull()?.trim()?.trim('\'', '"') ?: return FontFamily.Default
        return when (name.lowercase()) {
            "serif" -> FontFamily.Serif
            "sans-serif", "sansserif" -> FontFamily.SansSerif
            "monospace", "mono" -> FontFamily.Monospace
            "cursive" -> FontFamily.Cursive
            else -> FontFamily.Default
        }
    }
}
