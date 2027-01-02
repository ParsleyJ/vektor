package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLengthGroup
import com.parsleyj.vektor.scene.projection.TextPathPlacement
import com.parsleyj.vektor.document.projection.graphemes
import com.parsleyj.vektor.document.projection.internal.domain.ctmOf
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.core.style.internal.domain.foldedColor
import com.parsleyj.vektor.document.style.internal.domain.resolved
import com.parsleyj.vektor.document.style.internal.domain.withLines
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Fraction of the declaring element's `font-size` used as the magnitude of
 * `sub`/`super` baseline shifts (≈ 1/3 em). Values were chosen by SSIM
 * comparison against the reference renderer and should only be changed if
 * SSIM targets are re-evaluated. `sub` applies the fraction as a negative
 * (downward) offset; `super` applies it as a positive (upward) offset.
 */
private const val SUB_FRACTION = 0.333f
private const val SUPER_FRACTION = 0.333f

/** A run between two pieces of text that holds nothing else. */
private const val SPACE: String = " "

/**
 * Resolve a [BaselineShift] to an upward-positive user-unit scalar using
 * [fontSize] as the declaring element's computed font size.
 *
 * Resolution rules:
 * - [BaselineShift.Baseline] → `0f`. Does NOT reset any accumulated shift
 *   from ancestor elements — it contributes nothing, positive or negative.
 * - [BaselineShift.Length] → the stored user-unit value directly.
 * - [BaselineShift.Percentage] → `fraction × fontSize`.
 * - [BaselineShift.Sub] → `−[SUB_FRACTION] × fontSize` (downward, ≈ −1/3 em).
 * - [BaselineShift.Super] → `+[SUPER_FRACTION] × fontSize` (upward, ≈ +1/3 em).
 */
private fun resolveBaselineShift(
    shift: BaselineShift,
    fontSize: Float,
): Float =
    when (shift) {
        is BaselineShift.Baseline -> 0f
        is BaselineShift.Length -> shift.userUnits
        is BaselineShift.Percentage -> shift.fraction * fontSize
        is BaselineShift.Sub -> -SUB_FRACTION * fontSize
        is BaselineShift.Super -> SUPER_FRACTION * fontSize
    }

/**
 * Tspan-tree flattening and the glyph-less bounds estimate. A stateless
 * collaborator of `BasicShapesProjectGeometry` (the projection-stage contract
 * owner). Takes the [SvgDocument] and an [IssueSink] so a `<tref>` run can
 * resolve its href against the id-map and report unresolved/cyclic references;
 * clip stays in the dispatcher (text *clip* is not flattened here).
 */
internal object TextFlattening {
    /**
     * Flatten the tspan tree [runs] (under the element's cascaded [rootStyle])
     * into ordered [ResolvedTextRun]s — each carrying the pen controls of its
     * tspan chain (absolute x/y reset, accumulated dx/dy applied to the chain's
     * FIRST text run) and a fully-folded style (tspan layers replace unset
     * fields over the parent style). Empty text runs are dropped. [start] holds
     * what the `<text>` itself says about the first run.
     */
    internal fun flatten(
        runs: List<SvgTextRun>,
        rootStyle: Style,
        doc: SvgDocument,
        onIssue: IssueSink,
        start: PenCarry = PenCarry(),
        paints: TextPaints = TextPaints(doc = doc, onIssue = onIssue),
    ): List<ResolvedTextRun> =
        mutableListOf<ResolvedTextRun>().also {
            flattenRuns(
                runs = runs,
                parentStyle = rootStyle,
                carry = start,
                accumulatedShift = 0f,
                doc = doc,
                onIssue = onIssue,
                out = it,
                pathPlacement = null,
                href = null,
                paints = paints,
            )
        }

    /**
     * Flatten an [SvgText] element, honouring its per-character coordinate
     * lists. Dispatches between two modes:
     *
     * - **Whole-run mode** (the scalar-only path): no element in the tree
     *   carries a multi-value coordinate list, `rotate` or `textLength`.
     *   Delegates to [flatten] without inspecting the text's characters.
     * - **Per-character mode:** each grapheme becomes a [ResolvedTextRun],
     *   with its `x`/`y`/`dx`/`dy`/`rotate` looked up at its first code point
     *   from the innermost enclosing element with an applicable value.
     *   All enclosing counters advance per code point. A grapheme with an
     *   absolute inline position opens a new anchor chunk downstream in layout.
     *
     * **Known limitation (documented):** per-character mode measures each
     * grapheme separately, so kerning and ligatures between graphemes are lost —
     * the same trade resvg makes for positioned characters (an addressed
     * index inside a ligature breaks the ligature).
     *
     * [viewport] is what the percentages of a `textLength` measure.
     */
    internal fun flatten(
        text: SvgText,
        doc: SvgDocument,
        onIssue: IssueSink,
        paints: TextPaints = TextPaints(doc = doc, onIssue = onIssue),
        viewport: Size? = null,
    ): FlattenedText {
        val rootEngages =
            text.xList.size > 1 ||
                text.yList.size > 1 ||
                text.dxList.size > 1 ||
                text.dyList.size > 1 ||
                text.rotate.isNotEmpty() ||
                text.textLength != null
        val isVertical = text.style.resolved().writingMode != WritingMode.HORIZONTAL_TB
        if (!rootEngages && !anyRunEngagesPerCharacter(runs = text.runs)) {
            val start = PenCarry(dx = text.dxList.firstOrNull() ?: 0f, dy = text.dyList.firstOrNull() ?: 0f)
            val runs =
                flatten(
                    runs = text.runs,
                    rootStyle = text.style,
                    doc = doc,
                    onIssue = onIssue,
                    start = start,
                    paints = paints,
                )
            val spaces = runs.indices.filter { runs[it].content == SPACE }.toSet()
            return FlattenedText(
                runs = withoutLineEndSpaces(runs = runs, spaces = spaces, isVertical = isVertical),
                lengthGroups = persistentListOf(),
            )
        }
        val rootCtx =
            CharPositioning(
                x = text.xList,
                y = text.yList,
                dx = text.dxList,
                dy = text.dyList,
                rotate = text.rotate,
            )
        val groups = mutableListOf<TextLengthGroup>()
        val viewportRef = viewport?.width ?: 0f
        val rootGroup =
            text.textLength?.let {
                groups +=
                    TextLengthGroup(
                        targetLength =
                            it.resolve(
                                ctx =
                                    LengthContext(
                                        viewportRefLength = viewportRef,
                                        fontSize = text.style.resolved().fontSize,
                                    ),
                            ),
                        adjust = text.lengthAdjust,
                    )
                groups.lastIndex
            }
        val spaces = mutableSetOf<Int>()
        val runs =
            mutableListOf<ResolvedTextRun>().also {
                flattenRunsPerChar(
                    runs = text.runs,
                    parentStyle = text.style,
                    stack = mutableListOf(rootCtx),
                    accumulatedShift = 0f,
                    doc = doc,
                    onIssue = onIssue,
                    out = it,
                    spaces = spaces,
                    pathPlacement = null,
                    groups = groups,
                    currentGroup = rootGroup,
                    viewportRef = viewportRef,
                    paints = paints,
                    positioning = GraphemePositioning(),
                )
            }
        return FlattenedText(
            runs = withoutLineEndSpaces(runs = runs, spaces = spaces, isVertical = isVertical),
            lengthGroups = groups.toPersistentList(),
        )
    }

    /** The per-element flatten result: ordered runs plus the `textLength` groups they index. */
    internal data class FlattenedText(
        val runs: List<ResolvedTextRun>,
        val lengthGroups: kotlinx.collections.immutable.ImmutableList<TextLengthGroup>,
    )

    /**
     * Pen controls pending for the NEXT emitted text run: a tspan's x/y/dx/dy
     * attach to the first character inside it, so the walk carries them until a
     * non-empty [SvgTextRun.Text] consumes them.
     */
    internal class PenCarry(
        internal var x: Float? = null,
        internal var y: Float? = null,
        internal var dx: Float = 0f,
        internal var dy: Float = 0f,
    )

    /**
     * One element's per-character positioning lists plus its running consumed
     * counter. The counter advances for EVERY character emitted
     * inside the element's subtree, whether or not this element supplied that
     * character's value — SVG addresses characters by index relative to each
     * declaring element.
     */
    private class CharPositioning(
        val x: List<Float>,
        val y: List<Float>,
        val dx: List<Float>,
        val dy: List<Float>,
        val rotate: List<Float>,
    ) {
        var consumed: Int = 0
    }

    /** True when [runs] contains an element whose lists or length demand per-character flattening. */
    private fun anyRunEngagesPerCharacter(runs: List<SvgTextRun>): Boolean =
        runs.any { run ->
            when (run) {
                is SvgTextRun.Tspan -> {
                    run.textLength != null ||
                        run.xList.size > 1 ||
                        run.yList.size > 1 ||
                        run.dxList.size > 1 ||
                        run.dyList.size > 1 ||
                        run.rotate.isNotEmpty() ||
                        anyRunEngagesPerCharacter(runs = run.runs)
                }

                is SvgTextRun.TextPath -> {
                    anyRunEngagesPerCharacter(runs = run.runs)
                }

                is SvgTextRun.Text -> {
                    false
                }

                is SvgTextRun.Tref -> {
                    false
                }
            }
        }

    /**
     * Per-character sibling of [flattenRuns]: walks the same tree with the
     * same style-fold and baseline-shift accumulation, but positions each
     * grapheme by its starting code point in the [stack] of enclosing
     * [CharPositioning] contexts instead of a [PenCarry].
     *
     * A tspan with EMPTY lists still contributes a context built from its
     * scalar `x`/`y`/`dx`/`dy` (single-entry lists), so single-value tspans
     * keep their reset/shift semantics inside per-character mode.
     *
     * [spaces] collects the positions in [out] of the runs that are only a space.
     */
    private fun flattenRunsPerChar(
        runs: List<SvgTextRun>,
        parentStyle: Style,
        stack: MutableList<CharPositioning>,
        accumulatedShift: Float,
        doc: SvgDocument,
        onIssue: IssueSink,
        out: MutableList<ResolvedTextRun>,
        spaces: MutableSet<Int>,
        resolving: Set<String> = emptySet(),
        pathPlacement: TextPathPlacement? = null,
        groups: MutableList<TextLengthGroup> = mutableListOf(),
        currentGroup: Int? = null,
        viewportRef: Float = 0f,
        href: String? = null,
        paints: TextPaints,
        positioning: GraphemePositioning,
    ) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> {
                    if (run.content == SPACE) {
                        spaces += out.size
                    }
                    emitCharacters(
                        content = run.content,
                        style = paints.styleOf(style = parentStyle),
                        stack = stack,
                        accumulatedShift = accumulatedShift,
                        out = out,
                        pathPlacement = pathPlacement,
                        currentGroup = currentGroup,
                        href = href,
                        positioning = positioning,
                    )
                }

                is SvgTextRun.Tspan -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    val childStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    val ownShift = run.style.baselineShift
                    val ownFontSize = childStyle.fontSize ?: parentStyle.fontSize ?: SvgInitialValues.FONT_SIZE
                    val ownResolved =
                        if (ownShift != null) {
                            resolveBaselineShift(shift = ownShift, fontSize = ownFontSize)
                        } else {
                            0f
                        }
                    // A tspan textLength opens its own adjustment group for the
                    // characters it covers (innermost wins).
                    val childGroup =
                        run.textLength?.let {
                            groups +=
                                TextLengthGroup(
                                    targetLength =
                                        it.resolve(
                                            ctx =
                                                LengthContext(
                                                    viewportRefLength = viewportRef,
                                                    fontSize = ownFontSize,
                                                ),
                                        ),
                                    adjust = run.lengthAdjust,
                                )
                            groups.lastIndex
                        } ?: currentGroup
                    stack += positioningFor(run = run)
                    flattenRunsPerChar(
                        runs = run.runs,
                        parentStyle = childStyle,
                        stack = stack,
                        accumulatedShift = accumulatedShift + ownResolved,
                        doc = doc,
                        onIssue = onIssue,
                        out = out,
                        spaces = spaces,
                        resolving = resolving,
                        pathPlacement = pathPlacement,
                        groups = groups,
                        currentGroup = childGroup,
                        viewportRef = viewportRef,
                        href = run.href ?: href,
                        paints = paints,
                        positioning = positioning,
                    )
                    stack.removeAt(index = stack.lastIndex)
                }

                is SvgTextRun.Tref -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    if (run.href in resolving) {
                        onIssue.report(
                            issue =
                                SvgIssue(
                                    severity = Severity.Warning,
                                    message = "tref cycle detected: '${run.href.issueValue()}' is already being resolved",
                                    source = null,
                                ),
                        )
                        continue
                    }
                    val target = doc.textById(svgId = run.href) ?: continue
                    val content = extractTextContent(runs = target.runs, doc = doc, resolving = resolving + run.href)
                    if (content.isEmpty()) {
                        continue
                    }
                    val trefStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    stack +=
                        CharPositioning(
                            x = run.x?.let { listOf(element = it) } ?: emptyList(),
                            y = run.y?.let { listOf(element = it) } ?: emptyList(),
                            dx =
                                if (run.dx != 0f) {
                                    listOf(element = run.dx)
                                } else {
                                    emptyList()
                                },
                            dy =
                                if (run.dy != 0f) {
                                    listOf(element = run.dy)
                                } else {
                                    emptyList()
                                },
                            rotate = emptyList(),
                        )
                    emitCharacters(
                        content = content,
                        style = paints.styleOf(style = trefStyle),
                        stack = stack,
                        accumulatedShift = accumulatedShift,
                        out = out,
                        pathPlacement = pathPlacement,
                        currentGroup = currentGroup,
                        href = href,
                        positioning = positioning,
                    )
                    stack.removeAt(index = stack.lastIndex)
                }

                is SvgTextRun.TextPath -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    val childStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    val resolvedPlacement =
                        resolveTextPathPlacement(
                            href = run.href,
                            startOffset = run.startOffset,
                            doc = doc,
                            onIssue = onIssue,
                            viewportMemo = paints.viewportMemo,
                        )
                    flattenRunsPerChar(
                        runs = run.runs,
                        parentStyle = childStyle,
                        stack = stack,
                        accumulatedShift = accumulatedShift,
                        doc = doc,
                        onIssue = onIssue,
                        out = out,
                        spaces = spaces,
                        resolving = resolving,
                        pathPlacement = resolvedPlacement,
                        groups = groups,
                        currentGroup = currentGroup,
                        viewportRef = viewportRef,
                        href = href,
                        paints = paints,
                        positioning = positioning,
                    )
                }
            }
        }
    }

    /** Build a tspan's [CharPositioning]: full lists, or single-entry lists from the scalars. */
    private fun positioningFor(run: SvgTextRun.Tspan): CharPositioning =
        CharPositioning(
            x = run.xList.ifEmpty { run.x?.let { listOf(element = it) } ?: emptyList() },
            y = run.yList.ifEmpty { run.y?.let { listOf(element = it) } ?: emptyList() },
            dx =
                run.dxList.ifEmpty {
                    if (run.dx != 0f) {
                        listOf(element = run.dx)
                    } else {
                        emptyList()
                    }
                },
            dy =
                run.dyList.ifEmpty {
                    if (run.dy != 0f) {
                        listOf(element = run.dy)
                    } else {
                        emptyList()
                    }
                },
            rotate = run.rotate,
        )

    /**
     * Emit one [ResolvedTextRun] per grapheme of [content]. Position it with its
     * first code point's values, and carry the other relative offsets to the
     * next grapheme. Advance every context's counter for each code point.
     *
     * `rotate` differs from the coordinate lists (SVG 1.1 §10.5): the LAST
     * value persists for characters beyond the list length, from the innermost
     * element that declares a `rotate` at all.
     */
    private fun emitCharacters(
        content: String,
        style: ResolvedTextStyle,
        stack: List<CharPositioning>,
        accumulatedShift: Float,
        out: MutableList<ResolvedTextRun>,
        pathPlacement: TextPathPlacement?,
        currentGroup: Int?,
        href: String?,
        positioning: GraphemePositioning,
    ) {
        if (content.isEmpty()) {
            return
        }
        val innermostFirst = stack.asReversed()
        for (grapheme in graphemes(text = content)) {
            var xVal: Float? = null
            var yVal: Float? = null
            var dxVal: Float? = null
            var dyVal: Float? = null
            var rotVal: Float? = null
            for (ctx in innermostFirst) {
                if (xVal == null) {
                    xVal = ctx.x.getOrNull(index = ctx.consumed)
                }
                if (yVal == null) {
                    yVal = ctx.y.getOrNull(index = ctx.consumed)
                }
                if (dxVal == null) {
                    dxVal = ctx.dx.getOrNull(index = ctx.consumed)
                }
                if (dyVal == null) {
                    dyVal = ctx.dy.getOrNull(index = ctx.consumed)
                }
                if (rotVal == null && ctx.rotate.isNotEmpty()) {
                    rotVal = ctx.rotate[minOf(a = ctx.consumed, b = ctx.rotate.size - 1)]
                }
            }
            out +=
                ResolvedTextRun(
                    content = grapheme,
                    x = xVal,
                    y = yVal,
                    dx = (dxVal ?: 0f) + positioning.dx,
                    dy = (dyVal ?: 0f) + positioning.dy,
                    baselineShift = accumulatedShift,
                    style = style,
                    textPath = pathPlacement,
                    rotate = rotVal,
                    lengthGroup = currentGroup,
                    href = href,
                )
            positioning.consume(cluster = grapheme, contexts = innermostFirst)
        }
    }

    /** Relative offsets on interior code points are pending until the next grapheme. */
    private class GraphemePositioning {
        var dx = 0f
            private set
        var dy = 0f
            private set

        fun consume(
            cluster: String,
            contexts: List<CharPositioning>,
        ) {
            dx = 0f
            dy = 0f
            contexts.forEach { it.consumed++ }
            for (index in 1 until cluster.length) {
                if (cluster[index].isLowSurrogate() && cluster[index - 1].isHighSurrogate()) {
                    continue
                }
                dx += contexts.firstNotNullOfOrNull { it.dx.getOrNull(index = it.consumed) } ?: 0f
                dy += contexts.firstNotNullOfOrNull { it.dy.getOrNull(index = it.consumed) } ?: 0f
                contexts.forEach { it.consumed++ }
            }
        }
    }

    /**
     * Walk the tspan tree, accumulating `baseline-shift` across nested tspans
     * and emitting [ResolvedTextRun]s into [out].
     *
     * [accumulatedShift] is the sum of all ancestor tspan shifts (upward-positive
     * user units) passed down from [flatten]. For each [SvgTextRun.Tspan],
     * its OWN [BaselineShift] is resolved against ITS OWN computed `fontSize`
     * and ADDED onto [accumulatedShift] before recursing — this is cumulative
     * accumulation, not replacement. A tspan with no `baseline-shift` set
     * (own shift is `null`) contributes `0`; the parent's accumulated shift
     * still propagates through to its descendants. Each [SvgTextRun.Text] node
     * carries the full running total as [ResolvedTextRun.baselineShift].
     *
     * **Gotcha:** [BaselineShift.Baseline] contributes `0` and does NOT reset
     * the accumulated shift — an explicit `baseline-shift="baseline"` on a
     * nested tspan still inherits its parent's accumulated shift.
     *
     * **Gotcha:** accumulation starts at `0f` at the `<text>` root (seeded
     * in [flatten]) and the root element's own `baseline-shift` is NOT folded
     * in — so a `baseline-shift` authored directly on `<text>` shifts NO run
     * (including the text element's own direct-child text). Currently honors
     * `baseline-shift` only on `<tspan>`, matching the reference renderer; the
     * accumulated total grows purely from the tspans descended into.
     */
    private fun flattenRuns(
        runs: List<SvgTextRun>,
        parentStyle: Style,
        carry: PenCarry,
        accumulatedShift: Float,
        doc: SvgDocument,
        onIssue: IssueSink,
        out: MutableList<ResolvedTextRun>,
        resolving: Set<String> = emptySet(),
        pathPlacement: TextPathPlacement? = null,
        href: String? = null,
        paints: TextPaints,
    ) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> {
                    if (run.content.isEmpty()) {
                        continue
                    }
                    out +=
                        ResolvedTextRun(
                            content = run.content,
                            x = carry.x,
                            y = carry.y,
                            dx = carry.dx,
                            dy = carry.dy,
                            baselineShift = accumulatedShift,
                            style = paints.styleOf(style = parentStyle),
                            textPath = pathPlacement,
                            href = href,
                        )
                    carry.x = null
                    carry.y = null
                    carry.dx = 0f
                    carry.dy = 0f
                }

                is SvgTextRun.Tspan -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    if (run.x != null) {
                        carry.x = run.x
                    }
                    if (run.y != null) {
                        carry.y = run.y
                    }
                    carry.dx += run.dx
                    carry.dy += run.dy
                    val childStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    // Resolve this tspan's own baseline-shift against its own
                    // resolved fontSize (not the parent's). A null own shift
                    // contributes 0 (baseline adds nothing, does not reset).
                    val ownShift = run.style.baselineShift
                    val ownFontSize = childStyle.fontSize ?: parentStyle.fontSize ?: SvgInitialValues.FONT_SIZE
                    val ownResolved =
                        if (ownShift != null) {
                            resolveBaselineShift(shift = ownShift, fontSize = ownFontSize)
                        } else {
                            0f
                        }
                    flattenRuns(
                        runs = run.runs,
                        parentStyle = childStyle,
                        carry = carry,
                        accumulatedShift = accumulatedShift + ownResolved,
                        doc = doc,
                        onIssue = onIssue,
                        out = out,
                        resolving = resolving,
                        pathPlacement = pathPlacement,
                        href = run.href ?: href,
                        paints = paints,
                    )
                }

                is SvgTextRun.Tref -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    if (run.href in resolving) {
                        onIssue.report(
                            issue =
                                SvgIssue(
                                    severity = Severity.Warning,
                                    message = "tref cycle detected: '${run.href.issueValue()}' is already being resolved",
                                    source = null,
                                ),
                        )
                        continue
                    }
                    val target = doc.textById(svgId = run.href) ?: continue
                    val content = extractTextContent(runs = target.runs, doc = doc, resolving = resolving + run.href)
                    if (content.isEmpty()) {
                        continue
                    }
                    if (run.x != null) {
                        carry.x = run.x
                    }
                    if (run.y != null) {
                        carry.y = run.y
                    }
                    carry.dx += run.dx
                    carry.dy += run.dy
                    val trefStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    out +=
                        ResolvedTextRun(
                            content = content,
                            x = carry.x,
                            y = carry.y,
                            dx = carry.dx,
                            dy = carry.dy,
                            baselineShift = accumulatedShift,
                            style = paints.styleOf(style = trefStyle),
                            textPath = pathPlacement,
                            href = href,
                        )
                    carry.x = null
                    carry.y = null
                    carry.dx = 0f
                    carry.dy = 0f
                }

                is SvgTextRun.TextPath -> {
                    if (run.style.display == Display.None) {
                        continue
                    }
                    val childStyle = foldRunStyle(parent = parentStyle, own = run.style)
                    val resolvedPlacement =
                        resolveTextPathPlacement(
                            href = run.href,
                            startOffset = run.startOffset,
                            doc = doc,
                            onIssue = onIssue,
                            viewportMemo = paints.viewportMemo,
                        )
                    flattenRuns(
                        runs = run.runs,
                        parentStyle = childStyle,
                        carry = carry,
                        accumulatedShift = accumulatedShift,
                        doc = doc,
                        onIssue = onIssue,
                        out = out,
                        resolving = resolving,
                        pathPlacement = resolvedPlacement,
                        href = href,
                        paints = paints,
                    )
                }
            }
        }
    }

    /**
     * Resolve a `<textPath>` run's [href] against [doc]'s path index and
     * compose the referenced path's geometry and transform into a
     * [TextPathPlacement].
     *
     * On success: returns a [TextPathPlacement] carrying the referenced path's
     * [PathData], its own [Affine] transform about its `transform-origin`,
     * and the [startOffset]. On
     * resolution failure (empty href, unknown id, or the id refers to a non-path
     * element): emits an [Severity.Info] issue via [onIssue] and returns `null`
     * so child runs fall back to the straight baseline (matching resvg behaviour).
     */
    private fun resolveTextPathPlacement(
        href: String,
        startOffset: Length,
        doc: SvgDocument,
        onIssue: IssueSink,
        viewportMemo: ViewportLookup,
    ): TextPathPlacement? {
        if (href.isEmpty()) {
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Info,
                        message = "textPath has no href; laying child runs on straight baseline",
                        source = null,
                    ),
            )
            return null
        }
        val svgPath = doc.pathById(svgId = href)
        if (svgPath == null) {
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Info,
                        message = "textPath href '#${href.issueValue()}' did not resolve to a <path>; laying child runs on straight baseline",
                        source = null,
                    ),
            )
            return null
        }
        return TextPathPlacement(
            path = svgPath.d,
            pathTransform = ctmOf(node = svgPath, viewport = viewportMemo.around(nodeId = svgPath.nodeId)),
            startOffset = startOffset,
        )
    }

    /**
     * Layer a tspan's own style over the parent run context — replacement per
     * field, restricted to the properties a text run renders with. The tspan's
     * own `opacity` is not drawn.
     */
    private fun foldRunStyle(
        parent: Style,
        own: Style,
    ): Style =
        Style(
            fill = own.fill ?: parent.fill,
            color = foldedColor(own = own.color, inherited = parent.color),
            fillOpacity = own.fillOpacity ?: parent.fillOpacity,
            stroke = own.stroke ?: parent.stroke,
            strokeOpacity = own.strokeOpacity ?: parent.strokeOpacity,
            strokeWidth = own.strokeWidth ?: parent.strokeWidth,
            strokeLineCap = own.strokeLineCap ?: parent.strokeLineCap,
            strokeLineJoin = own.strokeLineJoin ?: parent.strokeLineJoin,
            strokeMiterLimit = own.strokeMiterLimit ?: parent.strokeMiterLimit,
            strokeDashArray = own.strokeDashArray ?: parent.strokeDashArray,
            strokeDashOffset = own.strokeDashOffset ?: parent.strokeDashOffset,
            paintOrder = own.paintOrder ?: parent.paintOrder,
            // vector-effect applies to the <text>, not to its parts.
            vectorEffect = parent.vectorEffect,
            fontFamily = own.fontFamily ?: parent.fontFamily,
            fontSize = own.fontSize ?: parent.fontSize,
            fontWeight = own.fontWeight ?: parent.fontWeight,
            fontStyle = own.fontStyle ?: parent.fontStyle,
            textAnchor = own.textAnchor ?: parent.textAnchor,
            textDecoration = parent.textDecoration,
            letterSpacing = own.letterSpacing ?: parent.letterSpacing,
            wordSpacing = own.wordSpacing ?: parent.wordSpacing,
            visibility = own.visibility ?: parent.visibility,
            // direction IS inherited: own wins, else the parent run's value propagates.
            direction = own.direction ?: parent.direction,
            // unicode-bidi is NOT inherited: own value only (null = NORMAL via initial).
            unicodeBidi = own.unicodeBidi,
            // dominant-baseline IS inherited; alignment-baseline is own-only.
            dominantBaseline = own.dominantBaseline ?: parent.dominantBaseline,
            alignmentBaseline = own.alignmentBaseline,
        ).withLines(own = own.textDecoration, around = parent.textDecoration)

    /** Lower a run context [style] to the no-nulls [ResolvedTextStyle]. */
    private fun TextPaints.styleOf(style: Style): ResolvedTextStyle {
        val resolved = style.resolved()
        val paint = of(style = style)
        return ResolvedTextStyle(
            fontFamily = resolved.fontFamily,
            fontSize = resolved.fontSize,
            fontWeight = resolved.fontWeight,
            fontStyle = resolved.fontStyle,
            textAnchor = resolved.textAnchor,
            textDecoration = lines(style = style),
            letterSpacing = resolved.letterSpacing,
            wordSpacing = resolved.wordSpacing,
            direction = resolved.direction,
            unicodeBidi = resolved.unicodeBidi,
            dominantBaseline = resolved.dominantBaseline,
            alignmentBaseline = resolved.alignmentBaseline,
            fill = paint.fill,
            stroke = paint.stroke,
            paintOrder = resolved.paintOrder,
            visible = resolved.visibility == Visibility.Visible,
        )
    }
}

/**
 * [runs] without those of the [spaces] that end a line. A file with each line of a text in a `<tspan>`
 * of its own has white space between the lines, which must not move a centred line nor carry its
 * underline on. A line ends before a run with a position of its own along the line, and at both ends
 * of a path. A space that moves the pen, as in an empty line, leaves an empty run with its moves.
 */
private fun withoutLineEndSpaces(
    runs: List<ResolvedTextRun>,
    spaces: Set<Int>,
    isVertical: Boolean,
): List<ResolvedTextRun> =
    runs.mapIndexedNotNull { i, run ->
        val next = runs.getOrNull(index = i + 1)
        when {
            i !in spaces || next == null || !endsLine(run = run, next = next, isVertical = isVertical) -> run
            run.x == null && run.y == null && run.dx == 0f && run.dy == 0f -> null
            else -> run.copy(content = "")
        }
    }

private fun endsLine(
    run: ResolvedTextRun,
    next: ResolvedTextRun,
    isVertical: Boolean,
): Boolean {
    val position =
        if (isVertical) {
            next.y
        } else {
            next.x
        }
    return position != null || next.textPath !== run.textPath
}

/**
 * Concatenate the plain character data from [runs] into a single string,
 * recursing into [SvgTextRun.Tspan] children and resolving nested
 * [SvgTextRun.Tref] references against [doc].
 *
 * [resolving] is the set of `<tref>` hrefs currently being resolved
 * (cycle guard): a [SvgTextRun.Tref] whose href is already in [resolving]
 * is silently skipped. Only character data is collected — tspan STYLE and
 * pen controls are deliberately dropped (the outer tref's own style wins).
 */
private fun extractTextContent(
    runs: List<SvgTextRun>,
    doc: SvgDocument,
    resolving: Set<String>,
): String {
    val sb = StringBuilder()
    for (run in runs) {
        when (run) {
            is SvgTextRun.Text -> {
                sb.append(run.content)
            }

            is SvgTextRun.Tspan -> {
                sb.append(extractTextContent(runs = run.runs, doc = doc, resolving = resolving))
            }

            is SvgTextRun.Tref -> {
                if (run.href in resolving) {
                    continue
                }
                val target = doc.textById(svgId = run.href) ?: continue
                sb.append(extractTextContent(runs = target.runs, doc = doc, resolving = resolving + run.href))
            }

            // A textPath contributes its nested child runs' character data,
            // recursing exactly like a Tspan (its own href references the path
            // GEOMETRY, never character data).
            is SvgTextRun.TextPath -> {
                sb.append(extractTextContent(runs = run.runs, doc = doc, resolving = resolving))
            }
        }
    }
    return sb.toString()
}
