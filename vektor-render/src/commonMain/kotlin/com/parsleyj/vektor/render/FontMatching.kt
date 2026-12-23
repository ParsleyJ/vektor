package com.parsleyj.vektor.render

import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.forEachNode
import com.parsleyj.vektor.render.internal.outbound.matchFontFamily
import com.parsleyj.vektor.render.internal.outbound.toComposeFontStyle
import com.parsleyj.vektor.core.style.FontStyle as SvgFontStyle

/** Report named-family misses that end in generic or default fallback, once per declaration, before drawing. */
public fun reportUnresolvedFonts(
    tree: List<Renderable>,
    fontResolver: FontResolver,
    onIssue: (SvgIssue) -> Unit,
) {
    val declarations = LinkedHashSet<Triple<String?, Int, SvgFontStyle>>()
    tree.forEachNode(descendMaskContent = true) { node ->
        when (node) {
            is TextLike -> {
                node.runs.forEach { run ->
                    val style = run.style
                    declarations += Triple(style.fontFamily, style.fontWeight, style.fontStyle)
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
        val match = matchFontFamily(raw, FontWeight(weight), style.toComposeFontStyle(), fontResolver)
        if (match.missed.isNotEmpty() && !match.stoppedOnNamed) {
            val tried = match.missed.joinToString { "\"$it\"" }
            onIssue(
                SvgIssue(
                    Severity.Warning,
                    "font-family \"$raw\" (weight $weight, ${style.name.lowercase()}): no named family resolved by " +
                        "the FontResolver (tried $tried); text uses a generic or the platform default face",
                    null,
                ),
            )
        }
    }
}
