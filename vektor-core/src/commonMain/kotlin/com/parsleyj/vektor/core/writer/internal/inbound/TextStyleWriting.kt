package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.core.style.WritingMode
import com.parsleyj.vektor.core.style.internal.domain.alignmentBaselineProp
import com.parsleyj.vektor.core.style.internal.domain.baselineShiftProp
import com.parsleyj.vektor.core.style.internal.domain.directionProp
import com.parsleyj.vektor.core.style.internal.domain.dominantBaselineProp
import com.parsleyj.vektor.core.style.internal.domain.fontFamilyProp
import com.parsleyj.vektor.core.style.internal.domain.fontKerningProp
import com.parsleyj.vektor.core.style.internal.domain.fontSizeProp
import com.parsleyj.vektor.core.style.internal.domain.fontStretchProp
import com.parsleyj.vektor.core.style.internal.domain.fontStyleProp
import com.parsleyj.vektor.core.style.internal.domain.fontVariantProp
import com.parsleyj.vektor.core.style.internal.domain.fontWeightProp
import com.parsleyj.vektor.core.style.internal.domain.isolationProp
import com.parsleyj.vektor.core.style.internal.domain.letterSpacingProp
import com.parsleyj.vektor.core.style.internal.domain.mixBlendModeProp
import com.parsleyj.vektor.core.style.internal.domain.textAnchorProp
import com.parsleyj.vektor.core.style.internal.domain.textDecorationProp
import com.parsleyj.vektor.core.style.internal.domain.unicodeBidiProp
import com.parsleyj.vektor.core.style.internal.domain.wordSpacingProp
import com.parsleyj.vektor.core.style.internal.domain.writingModeProp

private const val CAMEL_HUMP_PATTERN: String = "[a-z](?=[A-Z])"
private val CAMEL_HUMP = Regex(CAMEL_HUMP_PATTERN)
private const val UNDERLINE_KEYWORD: String = "underline"
private const val OVERLINE_KEYWORD: String = "overline"
private const val LINE_THROUGH_KEYWORD: String = "line-through"

// The SVG 1.1 names, which SVG 2 viewers read too. `vertical-lr` is new in CSS.
private const val HORIZONTAL_KEYWORD: String = "lr-tb"
private const val VERTICAL_KEYWORD: String = "tb-rl"

/** The CSS keyword for a constant called [name], which is `UPPER_SNAKE` or `CamelCase`. */
internal fun keyword(name: String): String = name.replace(CAMEL_HUMP) { "${it.value}-" }.replace('_', '-').lowercase()

/** [fraction] as a percentage that the parser's `percent / 100` maps back to it, when there is one. */
internal fun percent(fraction: Float): String = "${num(nearestThat(fraction * PERCENT_SCALE) { it / PERCENT_SCALE == fraction })}%"

internal fun MutableList<XmlAttribute>.fontAndDecoration(style: Style) {
    attr(fontFamilyProp.cssName, style.fontFamily)
    attr(fontSizeProp.cssName, style.fontSize?.let(::num))
    attr(fontWeightProp.cssName, style.fontWeight?.toString())
    attr(fontStyleProp.cssName, style.fontStyle?.name?.let(::keyword))
    attr(fontStretchProp.cssName, style.fontStretch?.let(::fontStretch))
    attr(fontVariantProp.cssName, style.fontVariant?.name?.let(::keyword))
    attr(textAnchorProp.cssName, style.textAnchor?.name?.let(::keyword))
    attr(textDecorationProp.cssName, style.textDecoration?.let(::textDecoration))
    attr(letterSpacingProp.cssName, style.letterSpacing?.let(::num))
    attr(wordSpacingProp.cssName, style.wordSpacing?.let(::num))
    attr(baselineShiftProp.cssName, style.baselineShift?.let(::baselineShift))
}

internal fun MutableList<XmlAttribute>.directionAndBaseline(style: Style) {
    attr(directionProp.cssName, style.direction?.name?.let(::keyword))
    attr(writingModeProp.cssName, style.writingMode?.let(::writingMode))
    attr(dominantBaselineProp.cssName, style.dominantBaseline?.name?.let(::keyword))
    attr(alignmentBaselineProp.cssName, style.alignmentBaseline?.name?.let(::keyword))
    attr(unicodeBidiProp.cssName, style.unicodeBidi?.name?.let(::keyword))
}

/** The properties that only CSS has, as declarations, or null when none is set. */
internal fun cssDeclarations(style: Style): String? =
    buildList {
        attr(fontKerningProp.cssName, style.fontKerning?.name?.let(::keyword))
        attr(mixBlendModeProp.cssName, style.mixBlendMode?.name?.let(::keyword))
        attr(isolationProp.cssName, style.isolation?.name?.let(::keyword))
    }.joinToString("; ") { "${it.name}: ${it.value}" }.ifEmpty { null }

private fun fontStretch(s: FontStretch): String =
    when (s) {
        is FontStretch.Percentage -> {
            percent(s.fraction)
        }

        is FontStretch.Normal, is FontStretch.UltraCondensed, is FontStretch.ExtraCondensed, is FontStretch.Condensed,
        is FontStretch.SemiCondensed, is FontStretch.SemiExpanded, is FontStretch.Expanded, is FontStretch.ExtraExpanded,
        is FontStretch.UltraExpanded,
        -> {
            // A data object's text is its name.
            keyword(s.toString())
        }
    }

private fun textDecoration(d: TextDecoration): String {
    val lines =
        buildList {
            if (d.underline) {
                add(UNDERLINE_KEYWORD)
            }
            if (d.overline) {
                add(OVERLINE_KEYWORD)
            }
            if (d.lineThrough) {
                add(LINE_THROUGH_KEYWORD)
            }
        }
    return lines.joinToString(" ").ifEmpty { NONE_KEYWORD }
}

private fun baselineShift(s: BaselineShift): String =
    when (s) {
        is BaselineShift.Baseline, is BaselineShift.Sub, is BaselineShift.Super -> keyword(s.toString())
        is BaselineShift.Length -> num(s.userUnits)
        is BaselineShift.Percentage -> percent(s.fraction)
    }

private fun writingMode(m: WritingMode): String =
    when (m) {
        WritingMode.HORIZONTAL_TB -> HORIZONTAL_KEYWORD
        WritingMode.VERTICAL_RL -> VERTICAL_KEYWORD
        WritingMode.VERTICAL_LR -> keyword(m.name)
    }
