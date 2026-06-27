package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SourceLoc
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.UnknownPolicy
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The id/style/transform triple shared by every stylable SVG element.
 * Read together at the handler top via [ParseContext.readCommonStylable] —
 * the single place that names the load-bearing ordering invariant: these
 * attributes MUST be read while this element's START event is current,
 * because recursing into children / skipping to the end tag advances the
 * cursor past it.
 */
internal data class StylableAttrs(
    val id: String?,
    val style: Style,
    val transform: Affine,
)

/**
 * The CSS-cascade ingredients captured for a stylable element while its
 * START event is current.
 *
 * Carried from [ParseContext.readCommonStylable] to [ParseContext.recordMatchKeyFor]
 * (leaf elements) or [ParseContext.recordContainerMatchKey] (containers) as a
 * single-use snapshot. `internal` (not `private`) so container handlers can
 * take it via [ParseContext.takePendingMatchInfo] before recursing into children,
 * preventing child capture from overwriting the container's own entry.
 */
internal class PendingMatchInfo(
    val svgId: String?,
    val classes: List<String>,
    val rawAttributes: Map<String, String>,
    val presentationStyle: Style,
    val inlineDeclarations: List<StyleDeclaration>,
)

/**
 * Carries the shared, mutable parser state across the table-driven
 * element handlers: the [XmlPull] cursor, the accumulated [SvgIssue]
 * sink, the [StyleAttributeReader], the parse config, and the raw
 * source (for `<metadata>` slicing and source-location mapping).
 *
 * Element handlers receive a `ParseContext` explicitly rather than
 * closing over parser fields; the context exposes the shared
 * attribute-reading / issue-recording / cursor helpers as members.
 *
 * Gotcha: handlers must read this element's attributes while the START
 * event is still current — recursing into children or skipping advances
 * the cursor past it.
 */
internal class ParseContext(
    val xml: String,
    val strict: Boolean,
    val unknown: UnknownPolicy,
    // Trailing defaulted (= today's behavior) so existing three-arg call sites
    // compile unchanged.
    val css: CssPolicy = CssPolicy.None,
) {
    val pull: XmlPull = XmlPull(xml)
    private val issues: MutableList<SvgIssue> = mutableListOf()
    val styleReader: StyleAttributeReader =
        StyleAttributeReader(pull::attribute) { message ->
            recordIssue(Severity.Warning, message, currentLoc())
        }

    // --- author-CSS accumulators ---
    //
    // Populated only under [CssPolicy.Inline]; the [CssPolicy.None] path never
    // touches them, so they stay empty and the cascade is a no-op (see
    // [com.parsleyj.vektor.parser.internal.applyCssCascade]).

    /**
     * Rules captured from all inline `<style>` blocks in source order.
     * Empty when [css] is [CssPolicy.None] — the cascade is a no-op in that case.
     */
    val cssRules: MutableList<CssRule> = mutableListOf()

    /**
     * Per-node CSS match facts, keyed by [NodeId], captured while each
     * stylable element's START event is current.
     * Empty when [css] is [CssPolicy.None].
     */
    val matchKeys: MutableMap<NodeId, ElementMatchKey> = mutableMapOf()

    /**
     * Accumulated across all `<style>` blocks — the next [CssRule.sourceOrder]
     * to assign. Advanced by [handleStyle] callers via [advanceCssSourceOrder].
     */
    private var cssSourceOrder: Int = 0

    /** The next [CssRule.sourceOrder] to assign, without advancing the counter. */
    fun peekCssSourceOrder(): Int = cssSourceOrder

    /** Advance the global CSS source-order counter by [n] (one per emitted rule). */
    fun advanceCssSourceOrder(n: Int) {
        cssSourceOrder += n
    }

    /**
     * Pending [ElementMatchKey] ingredients captured by [readCommonStylable]
     * while a stylable element's START event is current. Consumed by
     * [recordMatchKeyFor] immediately after the element is built (so
     * [NodeId] is known). Reset to `null` after each consume.
     *
     * Only populated when [css] is [CssPolicy.Inline].
     */
    private var pendingMatchInfo: PendingMatchInfo? = null

    /**
     * Record the match ingredients for the current element while its START
     * event is still current. Called from [readCommonStylable] when CSS
     * processing is active. Consumed by [recordMatchKeyFor].
     */
    private fun capturePendingMatchInfo(
        svgId: String?,
        classes: List<String>,
        rawAttributes: Map<String, String>,
        presentationStyle: Style,
        inlineDeclarations: List<StyleDeclaration>,
    ) {
        pendingMatchInfo =
            PendingMatchInfo(
                svgId = svgId,
                classes = classes,
                rawAttributes = rawAttributes,
                presentationStyle = presentationStyle,
                inlineDeclarations = inlineDeclarations,
            )
    }

    /**
     * Associate the [pendingMatchInfo] captured by [readCommonStylable] with
     * the built node's [nodeId] and [tag], writing into [matchKeys].
     * No-op when [css] is [CssPolicy.None] or no pending info is available.
     * Must be called immediately after the element is built (while [pendingMatchInfo]
     * is still fresh for this element).
     */
    fun recordMatchKeyFor(
        nodeId: NodeId,
        tag: String,
    ) {
        val info = pendingMatchInfo ?: return
        pendingMatchInfo = null
        if (css == CssPolicy.None) return
        matchKeys[nodeId] = buildMatchKey(tag, info)
    }

    /**
     * Take the [PendingMatchInfo] that [readCommonStylable] captured for the
     * current element, clearing the slot so that children parsed subsequently
     * can use the same slot for their own match info.
     *
     * Container handlers call this immediately after [readCommonStylable]
     * (via [parseContainer]) so that children parsed inside
     * [parseContainerChildren] do not overwrite the container's own pending
     * info. The returned snapshot is then committed via
     * [recordContainerMatchKey] once the container node's [NodeId] is known.
     *
     * Returns `null` when [css] is [CssPolicy.None] (no-op path).
     */
    fun takePendingMatchInfo(): PendingMatchInfo? {
        val info = pendingMatchInfo ?: return null
        pendingMatchInfo = null
        return info
    }

    /**
     * Write a previously-taken [PendingMatchInfo] (from [takePendingMatchInfo])
     * into [matchKeys] for a container node that has just been built.
     *
     * No-op when [info] is `null` (css=None path) or [css] is [CssPolicy.None].
     */
    fun recordContainerMatchKey(
        nodeId: NodeId,
        tag: String,
        info: PendingMatchInfo?,
    ) {
        if (info == null || css == CssPolicy.None) return
        matchKeys[nodeId] = buildMatchKey(tag, info)
    }

    // --- issue sink ---

    /** Append a parse [SvgIssue] to the sink at [source]. */
    fun recordIssue(
        severity: Severity,
        message: String,
        source: SourceLoc?,
    ) {
        issues.add(SvgIssue(severity, message, source))
    }

    /** Immutable view of the accumulated issues, for `SvgParser.finalize`. */
    fun issuesSnapshot(): List<SvgIssue> = issues.toList()

    /** First [Severity.Error] issue (if any), for strict-mode finalize. */
    fun firstError(): SvgIssue? = issues.firstOrNull { it.severity == Severity.Error }

    // --- cursor-derived helpers ---

    /** Source location of the current cursor event. */
    fun currentLoc(): SourceLoc = sourceLocFor(xml, pull.eventOffset)

    /** Human-readable description of the current cursor event, for issue messages. */
    fun describeCurrent(): String =
        when (pull.event) {
            XmlEvent.START -> "<${pull.name}>"
            XmlEvent.END -> "</${pull.name}>"
            XmlEvent.TEXT -> "text"
            XmlEvent.EOF -> "end of input"
        }

    /**
     * Consume tokens until the matching `</[startName]>` is reached.
     * Tracks nested-open count so nested same-named tags are handled
     * correctly.
     */
    fun skipToMatchingEnd(startName: String) {
        var depth = 1
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> {
                    if (!pull.selfClose) depth++
                }

                XmlEvent.END -> {
                    depth--
                    if (depth == 0) return
                }

                else -> {}
            }
        }
    }

    // --- attribute readers ---

    /** Read this element's presentation + `style=""` surface into a [Style]. */
    fun readStyleAttrs(): Style = styleReader.read()

    /**
     * Read a presentation attribute by [name], apply [parse], and warn on failure.
     * Returns `null` when the attribute is absent, when the value is `inherit`, or
     * when [parse] returns `null` (the last case records a `Warning` with the
     * canonical phrasing `could not parse $name="$raw"; treating as unset`).
     *
     * This is the single funnel for every NON-style attribute read — geometry/float,
     * length, viewBox, preserveAspectRatio, clipPathUnits, gradientTransform,
     * gradientUnits, spreadMethod, color, text coords, and stop offset/color/opacity
     * all route through here. Callers keep their own `?: DEFAULT` fallback; the
     * funnel never substitutes a default itself.
     *
     * Gotcha: `inherit` short-circuits BEFORE [parse] and unsets WITHOUT a warning;
     * only a genuine parse failure warns. Style-declaration values are a separate
     * funnel ([coerceDecl]); `transform` ([readTransformAttr]) and the valid-prefix
     * readers ([readPathDataAttr]) deliberately do not use this contract.
     */
    fun <T> readAttr(
        name: String,
        parse: (String) -> T?,
    ): T? {
        val raw = pull.attribute(name) ?: return null
        if (isInherit(raw)) return null
        return parse(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse $name=\"$raw\"; treating as unset",
                source = currentLoc(),
            )
            null
        }
    }

    /**
     * Coerce a CSS style-declaration [value] for [name], apply [parse], and warn
     * on failure. Returns `null` on `inherit` or when [parse] returns `null`
     * (warning recorded in the last case).
     */
    fun <T> coerceDecl(
        name: String,
        value: String,
        parse: (String) -> T?,
    ): T? {
        if (isInherit(value)) return null
        return parse(value) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse $name: $value; treating as unset",
                source = currentLoc(),
            )
            null
        }
    }

    /**
     * Read the `transform` attribute of the current element. Returns
     * [Affine.identity] when absent. On a parse error the WHOLE
     * attribute is ignored with a warning (no valid-prefix recovery —
     * see `parseSvgTransform`), so the element renders untransformed.
     */
    fun readTransformAttr(): Affine {
        val raw = pull.attribute("transform") ?: return Affine.identity()
        return parseSvgTransform(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse transform=\"$raw\"; ignoring the attribute",
                source = currentLoc(),
            )
            Affine.identity()
        }
    }

    /**
     * Read the SVG `id=` attribute of the current element verbatim.
     * Any non-empty string is a legal id at this layer; uniqueness is
     * resolved at lookup (first occurrence wins).
     */
    fun readIdAttr(): String? = pull.attribute("id")

    /**
     * Read the current element's `class` attribute as its whitespace-separated
     * tokens, in source order. Returns an empty list when the attribute is
     * absent or blank. Used to build an [ElementMatchKey] for author-CSS matching.
     */
    fun readClassAttr(): List<String> =
        pull
            .attribute("class")
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    /**
     * Collect all raw attribute name→value pairs from the current START event
     * into a map. Used to populate [ElementMatchKey.rawAttributes] so attribute
     * selectors (`[attr]`, `[attr=value]`) can match against the element's
     * actual attributes at cascade time.
     */
    fun readRawAttributes(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (i in 0 until pull.attributeCount) {
            result[pull.attributeName(i)] = pull.attributeValue(i)
        }
        return result
    }

    /**
     * Read the common id/style/transform of the current element's START.
     * The single funnel for the "read presentation attrs while START is
     * current" ordering invariant — call it at the TOP of a stylable
     * handler, before any cursor-advancing operation.
     *
     * Read ORDER is preserved exactly: id, then style (the full
     * presentation + `style=""` surface via [StyleAttributeReader]), then
     * transform — so the relative ordering of any warnings these reads
     * emit is unchanged.
     *
     * Under [CssPolicy.Inline], also captures the split presentation /
     * inline style and the `class` tokens into [pendingMatchInfo] so
     * [recordMatchKeyFor] can record the [ElementMatchKey] once the
     * element's [NodeId] is known (after the [Build] call).
     */
    fun readCommonStylable(): StylableAttrs {
        val id = readIdAttr()
        val style = readStyleAttrs()
        val transform = readTransformAttr()
        if (css == CssPolicy.Inline) {
            val classes = readClassAttr()
            val rawAttributes = readRawAttributes()
            val presentationStyle = styleReader.readPresentationOnly()
            val inlineDeclarations = styleReader.readInlineDeclarations()
            capturePendingMatchInfo(id, classes, rawAttributes, presentationStyle, inlineDeclarations)
        }
        return StylableAttrs(id = id, style = style, transform = transform)
    }

    /** Read a length-valued presentation attribute [name]. */
    fun readLengthAttr(name: String): Length? = readAttr(name, ::parseSvgLength)

    /** Read `href` with the legacy `xlink:href` spelling as fallback. */
    fun readHrefAttr(): String? = pull.attribute("href") ?: pull.attribute("xlink:href")

    /**
     * Read the `d` attribute of the current `<path>`. A missing
     * attribute is valid (empty path, renders nothing). A malformed
     * value keeps the VALID PREFIX with a warning, per SVG §9.5.4 —
     * render up to but not including the first errored command.
     */
    fun readPathDataAttr(): PathData {
        val raw = pull.attribute("d") ?: return PathData(persistentListOf())
        val parsed = parseSvgPathData(raw)
        if (!parsed.complete) {
            recordIssue(
                Severity.Warning,
                "malformed path data; rendering the first " +
                    "${parsed.data.commands.size} command(s)",
                source = currentLoc(),
            )
        }
        return parsed.data
    }

    /** Record a Warning if [value] for [name] is negative. */
    fun warnIfNegative(
        name: String,
        value: Float,
    ) {
        if (value < 0f) {
            recordIssue(
                Severity.Warning,
                "negative $name=\"$value\"; element will not render",
                source = currentLoc(),
            )
        }
    }

    // --- the recursion driver + dispatch ---

    /**
     * The shared container pattern: read the common id/style/transform of
     * the current START, then (unless self-closing) recurse into [name]'s
     * children, and hand both to [build]. Collapses the five container
     * handlers (`<svg>`/`<g>`/`<defs>`/`<symbol>`/`<clipPath>`) onto one body.
     *
     * Ordering responsibility stays with the caller: parseContainer reads
     * id/style/transform (via [readCommonStylable]), then children; it never
     * reads an element-specific attr. So any element-specific read that can
     * emit a warning — `<svg>`/`<symbol>` viewBox & preserveAspectRatio,
     * `<clipPath>` clipPathUnits (`<symbol>` overflow never warns) — MUST be
     * done by the caller BEFORE invoking parseContainer, or its warning would
     * move after the common triple's. Issue ordering is part of the public
     * `ParseResult.issues` contract, so this is load-bearing, not cosmetic.
     */
    fun <T : SvgNode> parseContainer(
        name: String,
        build: (children: PersistentList<SvgNode>, common: StylableAttrs) -> T,
    ): T {
        val common = readCommonStylable()
        // Take the container's pending match info BEFORE parsing children.
        // Children each capture their own pending info into the same single-slot
        // field; without taking it here the slot is overwritten and the container
        // itself would never get a matchKey entry, breaking child/descendant selectors.
        val containerMatchInfo = takePendingMatchInfo()
        val children: List<SvgNode> =
            if (pull.selfClose) emptyList() else parseContainerChildren(name)
        val node = build(children.toPersistentList(), common)
        recordContainerMatchKey(node.nodeId, name, containerMatchInfo)
        return node
    }

    /** Recurse the container [parentName]'s children, dispatching each START. */
    fun parseContainerChildren(parentName: String): List<SvgNode> {
        val out = mutableListOf<SvgNode>()
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> {
                    out.addAll(parseStartTag())
                }

                XmlEvent.END -> {
                    if (pull.name == parentName) return out
                    recordIssue(
                        Severity.Warning,
                        "unexpected </${pull.name}> inside <$parentName>",
                        source = currentLoc(),
                    )
                    return out
                }

                XmlEvent.TEXT -> { /* ignore whitespace and text between elements */ }

                XmlEvent.EOF -> {
                    break
                }
            }
        }
        recordIssue(
            Severity.Warning,
            "reached end of input without closing <$parentName>",
            source = currentLoc(),
        )
        return out
    }

    /**
     * Handle an unrecognised START under the configured [UnknownPolicy]:
     * drop (skip to matching END) or recurse into children. The "name not
     * in the dispatch table" path — i.e. the former `else` arm.
     */
    fun handleUnknownStart(): List<SvgNode> {
        val name = pull.name
        val isSelfClose = pull.selfClose
        recordIssue(
            Severity.Info,
            "skipping unsupported element <$name>",
            source = currentLoc(),
        )
        return when (unknown) {
            UnknownPolicy.Drop -> {
                if (!isSelfClose) skipToMatchingEnd(name)
                emptyList()
            }

            UnknownPolicy.RecurseChildren -> {
                if (isSelfClose) {
                    emptyList()
                } else {
                    parseContainerChildren(name)
                }
            }
        }
    }

    /**
     * Dispatch the current START via the [elementHandlers] table: a name
     * not in the table falls through to [handleUnknownStart] (the former
     * `else` arm; `pull.name` is a String, so a `Map.get ?: …` default is
     * the correct shape — not a sealed-`when` else).
     *
     * `<style>` is NOT in the dispatch table (keeping the table at its
     * stable 20-entry count that [ParseDispatchTest] pins), but is handled
     * here explicitly before the table lookup so [handleStyle] can capture
     * the block's text under [CssPolicy.Inline] without emitting an unknown-
     * element Info issue on that path.
     */
    fun parseStartTag(): List<SvgNode> {
        if (pull.name == "style") return handleStyle(this)
        val handler = elementHandlers[pull.name] ?: return handleUnknownStart()
        return handler.handle(this)
    }
}

/**
 * Build an [ElementMatchKey] from a [PendingMatchInfo] snapshot and the
 * element's [tag] name. Shared by [ParseContext.recordMatchKeyFor] and
 * [ParseContext.recordContainerMatchKey], which are the two commit sites
 * for pending match info.
 */
private fun buildMatchKey(
    tag: String,
    info: PendingMatchInfo,
): ElementMatchKey =
    ElementMatchKey(
        tag = tag,
        svgId = info.svgId,
        classes = info.classes,
        rawAttributes = info.rawAttributes,
        presentationStyle = info.presentationStyle,
        inlineDeclarations = info.inlineDeclarations,
    )
