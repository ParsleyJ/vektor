package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike

/** Ids come from the document and can be long; a warning quotes this much of one. */
private const val MAX_QUOTED_ID_LENGTH = 60

private const val GROUP_KIND = "group"
private const val IMAGE_KIND = "image"
private const val TEXT_KIND = "text"

/**
 * Warn that [child], projected to [lowered], does not take part in the
 * `<clipPath>` with the id [clipId] because it is neither a shape nor text. A child that would
 * draw nothing changes nothing by being skipped, so it gives no warning, and
 * no child gives more than one per walk.
 */
internal fun reportSkippedClipChild(
    child: SvgNode,
    lowered: Renderable,
    clipId: String,
    scope: ProjectionScope,
) {
    val kind = skippedKindOf(node = lowered)
    if (kind == null || !drawsSomething(node = lowered)) {
        return
    }
    val name = child.id?.let { id -> " \"${id.take(n = MAX_QUOTED_ID_LENGTH)}\"" }.orEmpty()
    val issue =
        SvgIssue(
            severity = Severity.Warning,
            message = "<clipPath> \"${clipId.take(
                n = MAX_QUOTED_ID_LENGTH,
            )}\" ignores its $kind child$name: only shapes and text can clip",
            source = null,
        )
    scope.onIssue.report(issue = WalkIssue(issue = issue, about = child.nodeId))
}

/** What the warning calls [node], or `null` for one that needs no warning. */
private fun skippedKindOf(node: Renderable): String? =
    when (node) {
        is Container -> GROUP_KIND

        is ImageLike -> IMAGE_KIND

        is TextLike -> TEXT_KIND

        is PathLike,
        is SlotMarker,
        -> null
    }

/** Whether [node] holds a visible leaf. */
private fun drawsSomething(node: Renderable): Boolean =
    when (node) {
        is Container -> node.children.any { child -> drawsSomething(node = child) }
        is PathLike -> node.visible
        is ImageLike -> node.visible
        is TextLike -> node.runs.any { run -> run.style.visible }
        is SlotMarker -> false
    }
