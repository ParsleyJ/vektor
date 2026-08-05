package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.fail

// =============================================================================
// Shared fixture helpers for the Pattern*Test scenario files (split from the
// original PatternResolutionTest; house rule: no local functions).
// =============================================================================

/**
 * Build a [SvgDocument] containing a `<pattern id="pat">` node (with
 * [tileChildren]) and a probe rect that references it via `fill="url(#pat)"`.
 * The rect occupies (10, 20, 40, 30) so OBB assertions match the [resolvePat]
 * default [bounds].
 */
internal fun docWithPattern(
    width: Length? = Length(10f, LengthUnit.USER),
    height: Length? = Length(10f, LengthUnit.USER),
    x: Length? = null,
    y: Length? = null,
    patternUnits: PatternUnits? = null,
    patternContentUnits: PatternContentUnits? = null,
    patternTransform: Affine? = null,
    href: String? = null,
    id: String = "pat",
    tileChildren: List<SvgNode> = emptyList(),
): SvgDocument {
    val pat =
        Build.pattern(
            id = id,
            tile = tileChildren.toPersistentList(),
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
            href = href,
        )
    val refRect =
        Build.rect(
            x = 10f,
            y = 20f,
            width = 40f,
            height = 30f,
            style = Style(fill = Paint.Ref(id)),
        )
    return SvgDocument.wrap(
        Build.svg(
            viewBox = Rect(0f, 0f, 200f, 100f),
            children = persistentListOf(pat, refRect),
        ),
    )
}

/**
 * Resolve `url(#[refId])` from [doc] against [bounds] and collect issues.
 */
internal fun resolvePat(
    doc: SvgDocument,
    refId: String = "pat",
    bounds: Rect = Rect(10f, 20f, 40f, 30f),
    alpha: Float = 1f,
    visited: Set<String> = emptySet(),
): Pair<ResolvedPaint, List<SvgIssue>> {
    val issues = mutableListOf<SvgIssue>()
    val paint =
        PaintProjection.resolvePaint(
            paint = Paint.Ref(refId),
            currentColor = TestColors.BLACK,
            alpha = alpha,
            doc = doc,
            bounds = bounds,
            onIssue = { issues += it },
            visited = visited,
        )
    return paint to issues
}

/**
 * Narrow a [Renderable] to [Container] with a clear failure message.
 * Exhaustive over the sealed hierarchy — no `else`.
 */
internal fun asContainer(node: Renderable): Container =
    when (node) {
        is Container -> node

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail("expected Container, got ${node::class.simpleName}")
    }

/**
 * Narrow a [Renderable] to [PathLike] with a clear failure message.
 * Exhaustive over the sealed hierarchy — no `else`.
 */
internal fun asPathLike(node: Renderable): PathLike =
    when (node) {
        is PathLike -> node

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail("expected PathLike, got ${node::class.simpleName}")
    }
