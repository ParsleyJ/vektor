package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike

/** A picture that is decoded again counts as one element for this many bytes, about what a short element takes. */
private const val BYTES_PER_ELEMENT: Int = 64

/**
 * What the SVG pictures inside one document create, at any depth, beyond what
 * they write themselves. A file can hold many pictures, and a file that shows
 * another many times multiplies with every level.
 *
 * It stands in for the document cache while the pictures are drawn. Every
 * picture is drawn once and its document is new each time, so keeping its tree
 * would never help, and 64 trees do not fit into the memory of an app.
 *
 * One instance serves one outermost call and is not thread-safe.
 *
 * [limit] is the number of elements that each picture may create, and all of
 * them together. When they create more, one Error goes to [onIssue] and the
 * later ones are not drawn. [onLoadFailure] gets the warning for each image
 * inside the pictures whose loading threw.
 */
internal class EmbeddedPictureCount(
    public val limit: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    private val onIssue: (SvgIssue) -> Unit = {},
    private val onLoadFailure: (SvgIssue) -> Unit = onIssue,
) : DocumentProjectionCache {
    override val keepsTrees: Boolean = false

    private val payloads = mutableSetOf<Int>()
    private val errors = mutableSetOf<String>()
    private var createdElements = 0L

    /** Whether the picture written as [bytes] may still be drawn. */
    public fun admits(bytes: ByteArray): Boolean {
        if (createdElements <= limit && !payloads.add(bytes.contentHashCode())) {
            charge(1L + bytes.size / BYTES_PER_ELEMENT)
        }
        return createdElements <= limit
    }

    /** Passes on an Error about a picture, each text once: a part of the picture is missing. */
    public fun report(issue: SvgIssue) {
        if (issue.severity == Severity.Error && errors.add(issue.message)) {
            onIssue(SvgIssue(Severity.Error, "in an embedded SVG picture: ${issue.message}", source = null))
        }
    }

    /** Passes on the warning about an image inside a picture whose loading threw. */
    public fun reportLoadFailure(issue: SvgIssue) {
        onLoadFailure(issue)
    }

    /** Always `null`: every picture is projected. */
    override fun get(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): List<Renderable>? = null

    /** Counts [tree] and does not keep it. */
    override fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean,
        fontResolver: Any?,
    ) {
        charge((elementsOf(tree) - writtenElements(key.document)).coerceAtLeast(0L))
    }

    private fun charge(elements: Long) {
        val isFirstOver = createdElements <= limit && createdElements + elements > limit
        createdElements += elements
        if (isFirstOver) {
            onIssue(
                SvgIssue(
                    Severity.Error,
                    "embedded SVG pictures create more than $limit elements (maxCreatedElements); the later ones are not drawn",
                    source = null,
                ),
            )
        }
    }
}

private fun writtenElements(document: SvgDocument): Long {
    var elements = 0L
    document.walk { elements++ }
    return elements
}

/** The elements of [tree] with those of its masks, clip paths, patterns and filters. */
private fun elementsOf(tree: List<Renderable>): Long =
    tree.sumOf { node ->
        1L +
            when (node) {
                is Container -> elementsOf(node.children) + elementsOfEffects(node)
                is PathLike -> elementsOf(node.fill) + elementsOf(node.stroke?.paint) + elementsOf(node.clip)
                is ImageLike -> elementsOf(node.clip)
                is TextLike -> elementsOf(node.clip)
                is SlotMarker -> 0L
            }
    }

private fun elementsOfEffects(node: Container): Long {
    val fragments =
        node.effect
            ?.nodes
            .orEmpty()
            .map { it.op }
            .filterIsInstance<RenderEffectSpec.ImageFragment>()
    return elementsOf(node.clip) +
        elementsOf(node.viewportFill) +
        elementsOf(node.mask?.content.orEmpty()) +
        fragments.sumOf { elementsOf(it.content) }
}

private fun elementsOf(clip: ClipDefinition?): Long =
    if (clip == null) {
        0L
    } else {
        clip.children.sumOf { 1L + elementsOf(it.intersect) } + elementsOf(clip.intersect)
    }

private fun elementsOf(paint: ResolvedPaint?): Long =
    when (paint) {
        is ResolvedPaint.Pattern -> elementsOf(paint.tile)

        is ResolvedPaint.Solid,
        is ResolvedPaint.Gradient,
        ResolvedPaint.None,
        null,
        -> 0L
    }
