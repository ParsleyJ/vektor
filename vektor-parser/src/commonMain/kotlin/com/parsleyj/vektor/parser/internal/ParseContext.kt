package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SourceLoc
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.ConditionalProcessing
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.UnknownPolicy
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.sqrt

/**
 * The viewport reference axis for percentage coordinate resolution
 * (SVG §7.10): x-coordinates and widths scale the viewport WIDTH,
 * y-coordinates and heights the HEIGHT, radii/other distances the
 * normalized diagonal `sqrt((w² + h²) / 2)`.
 */
internal enum class ViewportAxis {
    /** x-coordinates and widths → viewport width. */
    HORIZONTAL,

    /** y-coordinates and heights → viewport height. */
    VERTICAL,

    /** Radii and other distances → `sqrt((w² + h²) / 2)`. */
    DIAGONAL,
}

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
 * Shared, mutable parser state threaded through all element handlers for a
 * single `parse()` call: the XML cursor, the parse config, the issue sink,
 * the style reader, and the side-band capture maps for CSS and conditional
 * processing.
 *
 * Gotcha: any attribute read for the current element MUST happen while that
 * element's START event is still current — recursing into children or skipping
 * to the end tag advances the cursor past the current start position.
 */
internal class ParseContext(
    val xml: String,
    val strict: Boolean,
    val unknown: UnknownPolicy,
    // Trailing defaulted (= today's behavior) so existing three-arg call sites
    // compile unchanged.
    val css: CssPolicy = CssPolicy.None,
    // Trailing defaulted (= the resvg-aligned `["en"]` default) so existing
    // call sites that omit it compile unchanged. The user-facing system
    // languages against which `systemLanguage` conditionals are matched at
    // prune time (issue #176).
    val systemLanguages: List<String> = listOf("en"),
) {
    val pull: XmlPull = XmlPull(xml)
    private val issues: MutableList<SvgIssue> = mutableListOf()

    /**
     * The parse-time viewport stack (issue #179): innermost last. Seeded by
     * the root `<svg>`, pushed/popped around each nested `<svg>`'s children.
     * See [currentViewport]/[pushViewport]/[popViewport]/[readCoordAttr].
     */
    private val viewportStack = ArrayDeque<Size>()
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
     * Pending [ConditionalProcessing] captured by [readCommonStylable] (and the
     * gradient common-attr path) while the current element's START is current,
     * committed to [conditionalAttrs] by [recordMatchKeyFor] /
     * [recordContainerMatchKey] / [recordConditionalLeaf] once the [NodeId] is
     * known. Reset after each commit. `null` when the element carried no
     * conditional attribute.
     *
     * Captured unconditionally (independent of [css], unlike [pendingMatchInfo])
     * because conditional processing is always active, not CSS-gated.
     */
    private var pendingConditional: ConditionalProcessing? = null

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
        // Commit the conditional-processing attrs FIRST — they are captured
        // independently of [css], so this must run before the css=None early
        // return below, or a conditional attr on a leaf would be lost whenever
        // CSS is off.
        commitPendingConditional(nodeId)
        val info = pendingMatchInfo ?: return
        pendingMatchInfo = null
        if (css == CssPolicy.None) return
        matchKeys[nodeId] = buildMatchKey(tag, info)
    }

    /**
     * Commit any [pendingConditional] captured for the current element to
     * [conditionalAttrs] under [nodeId], clearing the slot. Shared by the leaf
     * commit ([recordMatchKeyFor]) and the container commit
     * ([recordContainerMatchKey]); no-op when nothing was captured.
     */
    private fun commitPendingConditional(nodeId: NodeId) {
        val cp = pendingConditional
        pendingConditional = null
        recordConditionalFor(nodeId, cp)
    }

    /**
     * Take the [pendingConditional] captured for the current container element,
     * clearing the slot so children parsed subsequently use it for their own
     * conditional attrs. Mirrors [takePendingMatchInfo]; the container handler
     * commits the returned value via [recordContainerConditional] once its
     * [NodeId] is known.
     */
    fun takePendingConditional(): ConditionalProcessing? {
        val cp = pendingConditional
        pendingConditional = null
        return cp
    }

    /**
     * Commit a previously-taken conditional value (from [takePendingConditional])
     * to [conditionalAttrs] under [nodeId]. No-op when [cp] is `null`.
     */
    fun recordContainerConditional(
        nodeId: NodeId,
        cp: ConditionalProcessing?,
    ) {
        recordConditionalFor(nodeId, cp)
    }

    /**
     * Discard any [pendingConditional] captured by [readCommonStylable] for the
     * current element, without committing it. Call this on every early-return
     * drop path (e.g. `<use>`/`<image>` with no href) so the slot is never left
     * stale for a subsequent sibling to mis-attribute.
     */
    fun clearPendingConditional() {
        pendingConditional = null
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

    // --- conditional-processing accumulators (issue #176) ---
    //
    // Side-band capture of the conditional-processing attributes
    // (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and of which
    // groups originate from a `<switch>`. Mirrors the CSS [matchKeys] pattern:
    // no new SvgNode field, no new sealed subtype, so no exhaustive `when` is
    // touched. Populated by [readCommonStylable] (the funnel) and by
    // [parseSwitch]; consumed by `applyConditionalProcessing` after the cascade.

    /**
     * Per-node conditional-processing attributes, keyed by [NodeId], captured
     * while each element's START event is current. Sparse — only nodes that
     * carry at least one conditional attribute are recorded. Consumed by
     * `applyConditionalProcessing` after the CSS cascade.
     */
    val conditionalAttrs: MutableMap<NodeId, ConditionalProcessing> = mutableMapOf()

    /**
     * Per-node `data-*` maps (ADR-0025), keyed by [NodeId], captured while each
     * element's START event is current. Sparse: only elements that carry at
     * least one `data-*` attribute are recorded. Applied to the built root by
     * `applyDataAttributes` before the CSS cascade.
     */
    val dataAttrs: MutableMap<NodeId, ImmutableMap<String, String>> = mutableMapOf()

    /**
     * The [NodeId]s of transparent groups that were lowered from a `<switch>`
     * element (see [parseSwitch]). [applyConditionalProcessing] selects the
     * first passing child of each of these groups; non-switch groups are left
     * untouched.
     */
    val switchGroups: MutableSet<NodeId> = mutableSetOf()

    /**
     * Record the conditional-processing attributes [cp] for the element built
     * as [nodeId]. No-op when [cp] is `null` (the element carried none of the
     * three conditional attributes), so the map stays sparse.
     *
     * Called from [readCommonStylable] (and the gradient common-attr path)
     * at the same commit sites as [recordMatchKeyFor]/[recordContainerMatchKey].
     */
    fun recordConditionalFor(
        nodeId: NodeId,
        cp: ConditionalProcessing?,
    ) {
        if (cp == null) return
        conditionalAttrs[nodeId] = cp
    }

    /**
     * Mark the group built as [nodeId] as originating from a `<switch>`, so
     * [applyConditionalProcessing] treats it as a switch group
     * (first-passing-child selection) rather than a plain transparent group.
     */
    fun markSwitchGroup(nodeId: NodeId) {
        switchGroups.add(nodeId)
    }

    /**
     * Read this element's conditional-processing attributes
     * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) while its START
     * event is current, returning a [ConditionalProcessing] when at least one is
     * present, or `null` when ALL three are absent (so the caller can skip the
     * record and keep [conditionalAttrs] sparse).
     *
     * Each attribute is tokenised on whitespace; an absent attribute stays
     * `null` (always passes), distinct from a present-but-empty list.
     *
     * Tokenisation uses whitespace splitting, which covers the SVG 1.1 §5.8.1
     * grammar for all three attributes (`requiredFeatures` is space-separated;
     * `requiredExtensions`/`systemLanguage` accept space or comma — whitespace
     * split handles the common cases in practice; the oracle suite passes).
     */
    fun readConditionalAttrs(): ConditionalProcessing? {
        val requiredFeatures = readConditionalTokens("requiredFeatures")
        val requiredExtensions = readConditionalTokens("requiredExtensions")
        val systemLanguage = readConditionalTokens("systemLanguage")
        if (requiredFeatures == null && requiredExtensions == null && systemLanguage == null) {
            return null
        }
        return ConditionalProcessing(
            requiredFeatures = requiredFeatures,
            requiredExtensions = requiredExtensions,
            systemLanguage = systemLanguage,
        )
    }

    /**
     * Tokenise a single conditional-processing attribute [name] on whitespace,
     * dropping empty tokens. Returns `null` when the attribute is absent (the
     * "always passes" state), or a (possibly empty) [PersistentList] otherwise.
     */
    private fun readConditionalTokens(name: String): PersistentList<String>? {
        val raw = pull.attribute(name) ?: return null
        return raw
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .toPersistentList()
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
        // Capture conditional-processing attrs into the pending slot (always
        // active — not CSS-gated). Committed alongside the match-key by
        // recordMatchKeyFor / recordContainerMatchKey once the NodeId is known.
        pendingConditional = readConditionalAttrs()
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

    // --- the parse-time viewport stack (issue #179) ---

    /**
     * The innermost established viewport size, or `null` when none is known
     * (a root `<svg>` with neither `viewBox` nor absolute `width`/`height`).
     * Percentage shape coordinates and nested-`<svg>` geometry resolve
     * against it — the PARENT viewport, per SVG §7.10.
     */
    fun currentViewport(): Size? = viewportStack.lastOrNull()

    /**
     * Establish [size] as the current viewport for the children about to be
     * parsed. The root `<svg>` seeds the stack (its `viewBox`, else its
     * absolute `width`/`height`); each nested `<svg>` pushes its own
     * viewport (its `viewBox`, else its resolved size) around its
     * children's parse. Every push MUST be paired with a [popViewport].
     */
    fun pushViewport(size: Size) {
        viewportStack.addLast(size)
    }

    /** Undo the matching [pushViewport] once the element's children are parsed. */
    fun popViewport() {
        viewportStack.removeLastOrNull()
    }

    /**
     * Read a coordinate attribute [name] resolved against the current
     * viewport (issue #179): `%` scales the [axis] reference of
     * [currentViewport] (SVG §7.10 — width for x-coordinates, height for
     * y-coordinates, the normalized diagonal for radii); bare numbers and
     * `px` pass through. Other units (physical, font-relative) return
     * `null` — the caller's default applies, preserving the pre-#179
     * behaviour those fixtures pin (`shapes/rect/mm-values` et al stay
     * red until a units issue picks them up).
     */
    fun readCoordAttr(
        name: String,
        axis: ViewportAxis,
    ): Float? {
        val length = readLengthAttr(name) ?: return null
        return when (length.unit) {
            LengthUnit.USER, LengthUnit.PX -> {
                length.value
            }

            LengthUnit.PERCENT -> {
                val viewport = currentViewport() ?: return null
                val ref =
                    when (axis) {
                        ViewportAxis.HORIZONTAL -> {
                            viewport.width
                        }

                        ViewportAxis.VERTICAL -> {
                            viewport.height
                        }

                        ViewportAxis.DIAGONAL -> {
                            sqrt((viewport.width * viewport.width + viewport.height * viewport.height) / 2f)
                        }
                    }
                length.value / 100f * ref
            }

            else -> {
                null
            }
        }
    }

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

    /**
     * Record a Warning when the current element's [name] attribute resolved
     * to the negative [value].
     *
     * The message quotes the AUTHORED text of [name], never [value]: `Float`
     * rendering is target-dependent (JVM `-1.0` vs Kotlin/JS `-1`, and JS
     * evaluates `Float` arithmetic in double precision, so a percentage-
     * resolved value can differ in the digits themselves). `ParseResult.issues`
     * is a public contract, so its message text must not vary by target.
     * Quoting raw author text is also what every other parser diagnostic does
     * ([readAttr], [coerceDecl], [readTransformAttr]) — this is the one that
     * used to differ.
     *
     * Gotcha: [name] must be the attribute [value] was read from, still on the
     * current element. If it has no text to quote the warning is still recorded,
     * naming the attribute without a value.
     */
    fun warnIfNegative(
        name: String,
        value: Float,
    ) {
        if (value < 0f) {
            val quoted = pull.attribute(name)?.let { """$name="$it"""" } ?: name
            recordIssue(
                Severity.Warning,
                "negative $quoted; element will not render",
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
        // Likewise for the conditional-processing slot — take it before recursing
        // so a child's conditional attrs do not overwrite the container's own.
        val containerConditional = takePendingConditional()
        val children: List<SvgNode> =
            if (pull.selfClose) emptyList() else parseContainerChildren(name)
        val node = build(children.toPersistentList(), common)
        recordContainerMatchKey(node.nodeId, name, containerMatchInfo)
        recordContainerConditional(node.nodeId, containerConditional)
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
        val data = readDataAttributes()
        val nodes = handler.handle(this, handler.name)
        if (data.isNotEmpty()) nodes.forEach { dataAttrs[it.nodeId] = data }
        return nodes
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
