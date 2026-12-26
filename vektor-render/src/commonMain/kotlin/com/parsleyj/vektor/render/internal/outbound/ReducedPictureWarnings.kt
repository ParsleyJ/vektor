package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.childNodes

private const val REDUCED_PICTURE_PREFIX: String = "Embedded picture reduced"

/** Whether [issue] reports a successful reduction rather than an asset load failure. */
internal fun isPictureReductionIssue(issue: SvgIssue): Boolean = issue.message.startsWith(REDUCED_PICTURE_PREFIX)

/** Report each reference to a reduced bitmap, including references that share the same bitmap. */
internal fun reportReducedPictures(
    document: SvgDocument,
    onIssue: (SvgIssue) -> Unit,
) {
    document.walk { node ->
        when {
            node is SvgImage -> {
                reportReducedPicture(node.href, onIssue)
            }

            node is SvgPattern -> {
                reportReducedTilePictures(node.tile, onIssue)
            }

            node is SvgFilter -> {
                node.primitives.filterIsInstance<FilterPrimitive.Image>().forEach {
                    reportReducedPicture(
                        it.image,
                        onIssue,
                    )
                }
            }
        }
    }
}

private fun reportReducedTilePictures(
    nodes: List<SvgNode>,
    onIssue: (SvgIssue) -> Unit,
) {
    for (node in nodes) {
        if (node is SvgImage) {
            reportReducedPicture(node.href, onIssue)
        }
        reportReducedTilePictures(node.childNodes, onIssue)
    }
}

private fun reportReducedPicture(
    ref: ImageRef,
    onIssue: (SvgIssue) -> Unit,
) {
    val key = (ref as? ImageRef.Resolved)?.key as? BitmapKey ?: return
    val original = key.reducedFrom ?: return
    val bitmap = key.bitmap
    onIssue(
        SvgIssue(
            Severity.Warning,
            "$REDUCED_PICTURE_PREFIX from ${original.width}×${original.height} to ${bitmap.width}×${bitmap.height} pixels",
            source = null,
        ),
    )
}
