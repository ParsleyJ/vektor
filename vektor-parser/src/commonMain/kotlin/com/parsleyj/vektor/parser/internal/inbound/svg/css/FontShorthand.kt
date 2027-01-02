package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontFamily
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontSize
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStretch
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStyle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontVariant
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontWeight
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength

internal const val FONT_PROPERTY: String = "font"
private const val FONT_FAMILY_PROPERTY: String = "font-family"
private const val FONT_STYLE_PROPERTY: String = "font-style"
private const val FONT_VARIANT_PROPERTY: String = "font-variant"
private const val FONT_WEIGHT_PROPERTY: String = "font-weight"
private const val FONT_STRETCH_PROPERTY: String = "font-stretch"
private const val FONT_KERNING_PROPERTY: String = "font-kerning"
private const val NORMAL: String = "normal"
private const val AUTO: String = "auto"
private const val SIZE_END: Char = '/'

/** What can stand before the size, in any order, each at most once or as `normal`. */
private val FONT_FACE_PROPERTIES: Map<String, (String) -> Any?> =
    mapOf(
        FONT_STYLE_PROPERTY to ::parseSvgFontStyle,
        FONT_VARIANT_PROPERTY to ::parseSvgFontVariant,
        FONT_WEIGHT_PROPERTY to ::parseSvgFontWeight,
        FONT_STRETCH_PROPERTY to ::parseFontStretchKeyword,
    )

/** This declaration, or the longhands it stands for when it is a readable `font`. An unreadable one stays, to be reported. */
internal fun StyleDeclaration.longhands(): List<StyleDeclaration> =
    if (property == FONT_PROPERTY) {
        fontLonghands(font = value)?.map { copy(property = it.key, value = it.value) } ?: listOf(element = this)
    } else {
        listOf(element = this)
    }

/**
 * The font properties that [font] sets: `[style || variant || weight || stretch]? size [/ line-height]? family`.
 * What it leaves out gets its initial value. The line height is checked and then dropped. `null` when it cannot be
 * read; the names of system fonts, such as `caption`, cannot.
 */
private fun fontLonghands(font: String): Map<String, String>? {
    if (clearsProperty(raw = font)) {
        return (FONT_FACE_PROPERTIES.keys + FONT_KERNING_PROPERTY + FONT_SIZE_PROPERTY + FONT_FAMILY_PROPERTY)
            .associateWith {
                font
            }
    }
    val longhands = mutableMapOf(FONT_KERNING_PROPERTY to AUTO)
    var normals = 0
    var rest = font.trim()
    var word = firstWord(text = rest)
    while (true) {
        val property = FONT_FACE_PROPERTIES.entries.firstOrNull { it.value(word) != null }?.key ?: break
        if (word == NORMAL) {
            normals++
        } else if (longhands.put(key = property, value = word) != null) {
            return null
        }
        rest = rest.drop(n = word.length).trimStart()
        word = firstWord(text = rest)
    }
    if (longhands.size - 1 + normals > FONT_FACE_PROPERTIES.size) {
        return null
    }
    for (property in FONT_FACE_PROPERTIES.keys) {
        longhands.getOrPut(key = property) { NORMAL }
    }
    val size = word.substringBefore(delimiter = SIZE_END)
    val family = withoutLineHeight(text = rest.drop(n = size.length).trimStart())
    if (parseSvgFontSize(raw = size) == null || family == null || parseSvgFontFamily(raw = family) == null ||
        family.first().isDigit()
    ) {
        return null
    }
    longhands[FONT_SIZE_PROPERTY] = size
    longhands[FONT_FAMILY_PROPERTY] = family
    return longhands
}

private fun firstWord(text: String): String = text.takeWhile { !it.isWhitespace() }.lowercase()

/**
 * The family that follows the size, without the `/ line-height` part when there is one.
 * `null` when the line height is neither `normal` nor a non-negative number, length or percentage.
 */
private fun withoutLineHeight(text: String): String? {
    if (!text.startsWith(char = SIZE_END)) {
        return text
    }
    val afterSlash = text.drop(n = 1).trimStart()
    val lineHeight = afterSlash.takeWhile { !it.isWhitespace() }
    val family = afterSlash.drop(n = lineHeight.length).trimStart()
    return if (isValidLineHeight(word = lineHeight)) {
        family
    } else {
        null
    }
}

/** A line height is valid as `normal` or a non-negative number, length or percentage. */
private fun isValidLineHeight(word: String): Boolean {
    if (word.lowercase() == NORMAL) {
        return true
    }
    val length = parseSvgLength(raw = word) ?: return false
    return length.value >= 0f
}

/** A percentage stands for the size here. */
private fun parseFontStretchKeyword(word: String): Any? =
    if (word.endsWith(char = '%')) {
        null
    } else {
        parseSvgFontStretch(raw = word)
    }
