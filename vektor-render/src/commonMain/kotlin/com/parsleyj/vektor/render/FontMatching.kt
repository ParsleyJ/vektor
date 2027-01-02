package com.parsleyj.vektor.render

import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode
import com.parsleyj.vektor.render.internal.domain.issueValue
import com.parsleyj.vektor.infra.draw.assembly.matchFontFamily
import com.parsleyj.vektor.infra.draw.assembly.toComposeFontStyle
import com.parsleyj.vektor.render.internal.outbound.asFontLookup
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
            val family = raw?.issueValue()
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
