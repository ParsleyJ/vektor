package com.parsleyj.vektor.compose

import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode
import com.parsleyj.vektor.infra.draw.assembly.matchFontFamily
import com.parsleyj.vektor.infra.draw.assembly.toComposeFontStyle
import com.parsleyj.vektor.document.style.FontStyle as SvgFontStyle

private const val DATA_SCHEME = "data:"
private const val ONE_NAME = "1 name"
private const val NAMES_LABEL = " names"

/** Report named-family misses that end in generic or default fallback, once per declaration, before drawing. */
public fun reportUnresolvedFonts(
    tree: List<Renderable>,
    fontResolver: FontResolver,
    onIssue: (SvgIssue) -> Unit,
) {
    val declarations = LinkedHashSet<Triple<String?, Int, SvgFontStyle>>()
    tree.forEachDrawnNode { node ->
        when (node) {
            is TextLike -> {
                node.runs.forEach { run ->
                    val style = run.style
                    declarations += Triple(first = style.fontFamily, second = style.fontWeight, third = style.fontStyle)
                }
            }

            is Container, is ImageLike, is PathLike, is SlotMarker -> {
                Unit
            }
        }
    }
    for (declaration in declarations) {
        val raw = declaration.first
        val weight = declaration.second
        val style = declaration.third
        val match =
            matchFontFamily(
                raw = raw,
                weight = FontWeight(weight = weight),
                style = style.toComposeFontStyle(),
                resolver = fontResolver.asFontLookup(),
            )
        if (match.missed.isNotEmpty() && !match.stoppedOnNamed) {
            val family: String = raw?.issueValue().orEmpty()
            // The names are pieces of [raw]: a data URI in it can be cut across them.
            val tried =
                when {
                    !raw.orEmpty().contains(other = DATA_SCHEME, ignoreCase = true) -> {
                        match.missed.joinToString { "\"$it\"" }.issueValue()
                    }

                    match.missed.size == 1 -> {
                        ONE_NAME
                    }

                    else -> {
                        match.missed.size.toString() + NAMES_LABEL
                    }
                }
            onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message =
                        "font-family \"$family\" (weight $weight, ${style.name.lowercase()}): no named family resolved by " +
                            "the FontResolver (tried $tried); text uses a generic or the platform default face",
                    source = null,
                ),
            )
        }
    }
}

private const val PREVIEW_LIMIT = 60

/** How much of a value is read: the preview, and room for a media type that starts inside it. */
private const val HEAD_LIMIT = 120
private const val MISSING_TYPE = "(no media type)"
private const val LENGTH_UNIT = "characters"

/** The start of a data URI: its scheme in any case, then its media type as group 1, empty when there is none. */
private const val DATA_URI_PATTERN = """\bdata:\s*([a-z-]+/[a-z0-9.+_-]*)?"""
private val DATA_URI: Regex = Regex(pattern = DATA_URI_PATTERN, option = RegexOption.IGNORE_CASE)

/**
 * This text of the file as a message may quote it: whole up to 60 characters, else its start and its length.
 * Of a data URI, which can sit inside a longer text, only the media type shows: the rest is the user's data.
 * A scheme written with CSS escapes (`dat\61:`) is not recognised: such a text is only cut.
 */
private fun String.issueValue(): String {
    val dataUri = DATA_URI.find(input = take(n = HEAD_LIMIT))
    if (dataUri == null && length <= PREVIEW_LIMIT) {
        return this
    }
    val preview =
        if (dataUri == null) {
            this
        } else {
            take(n = dataUri.range.first).trimStart() + DATA_SCHEME + dataUri.groupValues[1].ifEmpty { MISSING_TYPE }
        }
    return "${preview.cut()} ($length $LENGTH_UNIT)"
}

/** This text, or its first 60 characters and an ellipsis when it is longer; never half of a surrogate pair. */
private fun String.cut(): String =
    when {
        length <= PREVIEW_LIMIT -> this
        this[PREVIEW_LIMIT - 1].isHighSurrogate() -> take(n = PREVIEW_LIMIT - 1) + '…'
        else -> take(n = PREVIEW_LIMIT) + '…'
    }
