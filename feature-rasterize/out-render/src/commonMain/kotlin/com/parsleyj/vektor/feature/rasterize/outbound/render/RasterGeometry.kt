package com.parsleyj.vektor.feature.rasterize.outbound.render

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size as CoreSize
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import kotlin.math.roundToInt

internal const val PADDING_EXCEEDED_MESSAGE: String = "padding exceeds canvas dimensions; no content drawn"
internal const val NO_TEXT_MEASURER_MESSAGE: String =
    "no headless TextMeasurer on this platform; text elements are skipped " +
        "(the Vektor composable renders them via rememberTextMeasurer)"

internal data class OutputGeometry(
    val pixelWidth: Int,
    val pixelHeight: Int,
    val fitLeft: Float,
    val fitTop: Float,
    val fitWidth: Float,
    val fitHeight: Float,
)

internal fun computeOutputGeometry(
    width: Int,
    height: Int,
    density: Float,
    paddingLeft: Float,
    paddingTop: Float,
    paddingRight: Float,
    paddingBottom: Float,
): OutputGeometry {
    val pixelWidth = (width * density).roundToInt()
    val pixelHeight = (height * density).roundToInt()
    return OutputGeometry(
        pixelWidth = pixelWidth,
        pixelHeight = pixelHeight,
        fitLeft = paddingLeft,
        fitTop = paddingTop,
        fitWidth = pixelWidth - paddingLeft - paddingRight,
        fitHeight = pixelHeight - paddingTop - paddingBottom,
    )
}

internal fun headlessContentFit(
    document: SvgDocument,
    geo: OutputGeometry,
    density: Float,
    viewOverride: SvgView? = null,
): Affine {
    val origin = Affine.translate(tx = geo.fitLeft, ty = geo.fitTop)
    val viewBox = viewOverride?.viewBox ?: document.root.viewBox
    val par = viewOverride?.preserveAspectRatio ?: document.root.preserveAspectRatio
    return if (viewBox != null) {
        origin *
            viewBoxFit(
                viewBox = viewBox,
                canvas = CoreSize(width = geo.fitWidth, height = geo.fitHeight),
                par = par,
            )
    } else {
        origin * Affine.scale(sx = density, sy = density)
    }
}

internal fun resolveViewById(
    document: SvgDocument,
    viewId: String?,
): SvgView? {
    viewId ?: return null
    return when (val target = document.getElementById(svgId = viewId)) {
        is SvgView -> target

        is SvgStylable,
        is SvgGradient,
        is SvgSolidColor,
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        null,
        -> null
    }
}

internal fun List<Renderable>.containsText(): Boolean {
    var hasText = false
    forEachDrawnNode { node ->
        when (node) {
            is TextLike -> {
                hasText = true
            }

            is Container,
            is PathLike,
            is ImageLike,
            // Slots never carry text to the headless path — rasterize
            // ignores them and draws nothing in their place.
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return hasText
}

internal class IssueCollector(
    private val forward: (SvgIssue) -> Unit,
) {
    private val collected = mutableListOf<SvgIssue>()
    internal val issues: List<SvgIssue> get() = collected.toList()

    internal fun report(issue: SvgIssue) {
        collected += issue
        forward(issue)
    }
}
