package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.svgDocOf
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
 * [tileChildren]), the [definitions] its tile refers to, and a probe rect that
 * references it via `fill="url(#pat)"`.
 * The rect occupies (10, 20, 40, 30) so OBB assertions match the [resolvePat]
 * default [bounds].
 */
internal fun docWithPattern(
    width: Length? = Length(value = 10f, unit = LengthUnit.USER),
    height: Length? = Length(value = 10f, unit = LengthUnit.USER),
    x: Length? = null,
    y: Length? = null,
    patternUnits: PatternUnits? = null,
    patternContentUnits: PatternContentUnits? = null,
    patternTransform: Affine? = null,
    href: String? = null,
    id: String = "pat",
    tileChildren: List<SvgNode> = emptyList(),
    definitions: List<SvgNode> = emptyList(),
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
            style = Style(fill = Paint.Ref(id = id)),
        )
    return svgDocOf(
        *definitions.toTypedArray(),
        pat,
        refRect,
        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
    )
}

internal data class PatternResolution(
    val paint: ResolvedPaint,
    val issues: List<SvgIssue>,
)

/**
 * Resolve `url(#[refId])` from [doc] against [bounds] and collect issues.
 */
internal fun resolvePat(
    doc: SvgDocument,
    refId: String = "pat",
    bounds: Rect = Rect(x = 10f, y = 20f, width = 40f, height = 30f),
    alpha: Float = 1f,
    visited: Set<String> = emptySet(),
): PatternResolution {
    val issues = IssueRecorder()
    val paint =
        PaintProjection.projectPaint(
            paint = Paint.Ref(id = refId),
            currentColor = TestColors.BLACK,
            alpha = alpha,
            bounds = bounds,
            references = ReferenceResolution(doc = doc, visited = visited, onIssue = issues),
        )
    return PatternResolution(paint = paint, issues = issues.issues)
}
