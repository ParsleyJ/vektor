package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontData
import java.io.File
import java.nio.ByteBuffer
import android.graphics.fonts.Font as AndroidFont
import android.graphics.fonts.FontFamily as AndroidFontFamily

private const val TEMP_FONT_PREFIX: String = "vektor-font-"
private const val TEMP_FONT_SUFFIX: String = ".ttf"
private const val SAFE_IDENTITY_PATTERN: String = "[^A-Za-z0-9._-]"
private const val UNSAFE_IDENTITY_REPLACEMENT: String = "_"
private const val MAX_IDENTITY_LENGTH: Int = 48

private val unsafeIdentity: Regex = Regex(pattern = SAFE_IDENTITY_PATTERN)

/**
 * Build the family with the face's own (upright, normal) weight and slant: Compose compares the
 * requested text weight/slant with those and synthesizes the missing bold or italic.
 */
internal actual fun fontFamilyOf(
    data: FontData,
    weight: FontWeight,
    style: FontStyle,
): FontFamily {
    val bytes = data.toByteArray()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        FontFamily(typeface = typefaceFromBytes(bytes = bytes))
    } else {
        FontFamily(Font(file = temporaryFontFile(identity = data.identity, bytes = bytes)))
    }
}

/** Build a typeface straight from font bytes; `ByteBuffer` fonts exist from API 29. */
@RequiresApi(Build.VERSION_CODES.Q)
private fun typefaceFromBytes(bytes: ByteArray): Typeface {
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(bytes.size)
    buffer.put(bytes)
    buffer.flip()
    val font = AndroidFont.Builder(buffer).build()
    val family = AndroidFontFamily.Builder(font).build()
    return Typeface.CustomFallbackBuilder(family).build()
}

/** Below API 29 font bytes can only be loaded from a file, so copy them to a temporary one. */
private fun temporaryFontFile(
    identity: String,
    bytes: ByteArray,
): File {
    val safeIdentity =
        identity
            .replace(
                regex = unsafeIdentity,
                replacement = UNSAFE_IDENTITY_REPLACEMENT,
            ).take(n = MAX_IDENTITY_LENGTH)
    val file: File = File.createTempFile("$TEMP_FONT_PREFIX$safeIdentity-", TEMP_FONT_SUFFIX)
    file.writeBytes(array = bytes)
    file.deleteOnExit()
    return file
}
