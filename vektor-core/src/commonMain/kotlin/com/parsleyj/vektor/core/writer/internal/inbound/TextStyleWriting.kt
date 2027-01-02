package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.FontStretch
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.document.style.internal.domain.alignmentBaselineProp
import com.parsleyj.vektor.document.style.internal.domain.baselineShiftProp
import com.parsleyj.vektor.document.style.internal.domain.directionProp
import com.parsleyj.vektor.document.style.internal.domain.dominantBaselineProp
import com.parsleyj.vektor.document.style.internal.domain.fontFamilyProp
import com.parsleyj.vektor.document.style.internal.domain.fontKerningProp
import com.parsleyj.vektor.document.style.internal.domain.fontSizeProp
import com.parsleyj.vektor.document.style.internal.domain.fontStretchProp
import com.parsleyj.vektor.document.style.internal.domain.fontStyleProp
import com.parsleyj.vektor.document.style.internal.domain.fontVariantProp
import com.parsleyj.vektor.document.style.internal.domain.fontWeightProp
import com.parsleyj.vektor.document.style.internal.domain.isolationProp
import com.parsleyj.vektor.document.style.internal.domain.letterSpacingProp
import com.parsleyj.vektor.document.style.internal.domain.mixBlendModeProp
import com.parsleyj.vektor.document.style.internal.domain.textAnchorProp
import com.parsleyj.vektor.document.style.internal.domain.textDecorationProp
import com.parsleyj.vektor.document.style.internal.domain.unicodeBidiProp
import com.parsleyj.vektor.document.style.internal.domain.wordSpacingProp
import com.parsleyj.vektor.document.style.internal.domain.writingModeProp

private const val CAMEL_HUMP_PATTERN: String = "[a-z](?=[A-Z])"
private val CAMEL_HUMP = Regex(pattern = CAMEL_HUMP_PATTERN)
private const val UNDERLINE_KEYWORD: String = "underline"
private const val OVERLINE_KEYWORD: String = "overline"
private const val LINE_THROUGH_KEYWORD: String = "line-through"

// The SVG 1.1 names, which SVG 2 viewers read too. `vertical-lr` is new in CSS.
private const val HORIZONTAL_KEYWORD: String = "lr-tb"
private const val VERTICAL_KEYWORD: String = "tb-rl"

/** The CSS keyword for a constant called [name], which is `UPPER_SNAKE` or `CamelCase`. */
internal fun keyword(name: String): String =
    name.replace(regex = CAMEL_HUMP) { "${it.value}-" }.replace(oldChar = '_', newChar = '-').lowercase()

/** [fraction] as a percentage that the parser's `percent / 100` maps back to it, when there is one. */
internal fun percent(fraction: Float): String =
    "${num(v = nearestThat(guess = fraction * PERCENT_SCALE) { it / PERCENT_SCALE == fraction })}%"

internal fun MutableList<XmlAttribute>.fontAndDecoration(style: Style) {
    attr(name = fontFamilyProp.cssName, value = style.fontFamily)
    attr(name = fontSizeProp.cssName, value = style.fontSize?.let(block = ::num))
    attr(name = fontWeightProp.cssName, value = style.fontWeight?.toString())
    attr(name = fontStyleProp.cssName, value = style.fontStyle?.name?.let(block = ::keyword))
    attr(name = fontStretchProp.cssName, value = style.fontStretch?.let(block = ::fontStretch))
    attr(name = fontVariantProp.cssName, value = style.fontVariant?.name?.let(block = ::keyword))
    attr(name = textAnchorProp.cssName, value = style.textAnchor?.name?.let(block = ::keyword))
    attr(name = textDecorationProp.cssName, value = style.textDecoration?.let(block = ::textDecoration))
    attr(name = letterSpacingProp.cssName, value = style.letterSpacing?.let(block = ::num))
    attr(name = wordSpacingProp.cssName, value = style.wordSpacing?.let(block = ::num))
    attr(name = baselineShiftProp.cssName, value = style.baselineShift?.let(block = ::baselineShift))
}

internal fun MutableList<XmlAttribute>.directionAndBaseline(style: Style) {
    attr(name = directionProp.cssName, value = style.direction?.name?.let(block = ::keyword))
    attr(name = writingModeProp.cssName, value = style.writingMode?.let(block = ::writingMode))
    attr(name = dominantBaselineProp.cssName, value = style.dominantBaseline?.name?.let(block = ::keyword))
    attr(name = alignmentBaselineProp.cssName, value = style.alignmentBaseline?.name?.let(block = ::keyword))
    attr(name = unicodeBidiProp.cssName, value = style.unicodeBidi?.name?.let(block = ::keyword))
}

/** The properties that only CSS has, as declarations, or null when none is set. */
internal fun cssDeclarations(style: Style): String? =
    buildList {
        attr(name = fontKerningProp.cssName, value = style.fontKerning?.name?.let(block = ::keyword))
        attr(name = mixBlendModeProp.cssName, value = style.mixBlendMode?.name?.let(block = ::keyword))
        attr(name = isolationProp.cssName, value = style.isolation?.name?.let(block = ::keyword))
    }.joinToString(separator = "; ") { "${it.name}: ${it.value}" }.ifEmpty { null }

private fun fontStretch(s: FontStretch): String =
    when (s) {
        is FontStretch.Percentage -> {
            percent(fraction = s.fraction)
        }

        is FontStretch.Normal, is FontStretch.UltraCondensed, is FontStretch.ExtraCondensed, is FontStretch.Condensed,
        is FontStretch.SemiCondensed, is FontStretch.SemiExpanded, is FontStretch.Expanded, is FontStretch.ExtraExpanded,
        is FontStretch.UltraExpanded,
        -> {
            // A data object's text is its name.
            keyword(name = s.toString())
        }
    }

private fun textDecoration(d: TextDecoration): String {
    val lines =
        buildList {
            if (d.underline) {
                add(element = UNDERLINE_KEYWORD)
            }
            if (d.overline) {
                add(element = OVERLINE_KEYWORD)
            }
            if (d.lineThrough) {
                add(element = LINE_THROUGH_KEYWORD)
            }
        }
    return lines.joinToString(separator = " ").ifEmpty { NONE_KEYWORD }
}

private fun baselineShift(s: BaselineShift): String =
    when (s) {
        is BaselineShift.Baseline, is BaselineShift.Sub, is BaselineShift.Super -> keyword(name = s.toString())
        is BaselineShift.Length -> num(v = s.userUnits)
        is BaselineShift.Percentage -> percent(fraction = s.fraction)
    }

private fun writingMode(m: WritingMode): String =
    when (m) {
        WritingMode.HORIZONTAL_TB -> HORIZONTAL_KEYWORD
        WritingMode.VERTICAL_RL -> VERTICAL_KEYWORD
        WritingMode.VERTICAL_LR -> keyword(name = m.name)
    }
