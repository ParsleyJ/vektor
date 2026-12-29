package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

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
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.MediaSituation
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.COLOR_INTERPOLATION_PROPERTY
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_SYSTEM_LANGUAGE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.LIST_SEPARATORS
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SCALE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.STYLE_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.WHITESPACE_RUN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.along
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.finiteOrNull
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.measuredWith
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColorInterpolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPathData
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.toUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CssRule
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementContext
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementMatchKey
import com.parsleyj.vektor.parser.internal.inbound.svg.css.OpenElements
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleDeclaration
import com.parsleyj.vektor.parser.internal.inbound.svg.css.cascadedDeclarations
import com.parsleyj.vektor.parser.internal.inbound.svg.css.clearsProperty
import com.parsleyj.vektor.parser.internal.inbound.svg.css.fontSizeOf
import com.parsleyj.vektor.parser.internal.inbound.svg.css.matchAndMerge
import com.parsleyj.vektor.parser.internal.inbound.svg.css.warnUnreadable
import com.parsleyj.vektor.parser.internal.inbound.svg.elementFeature
import com.parsleyj.vektor.parser.internal.inbound.svg.issueName
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue
import com.parsleyj.vektor.parser.internal.inbound.svg.readDataAttributes
import com.parsleyj.vektor.parser.internal.inbound.svg.readEffectAttribute
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.SourceMap
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlPull
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * How many levels of nesting are read, the root `<svg>` being the first; what
 * lies deeper is skipped. Reading, projecting, drawing and writing all recurse
 * over the tree, and with all effects on every level drawing takes more than
 * half of a 1 MB stack at this depth.
 */
internal const val MAX_NESTING_LEVELS: Int = 256

/** The property a `currentColor` stands for. */
internal const val COLOR_PROPERTY: String = "color"

/**
 * The id/style/transform shared by every stylable SVG element, plus the
 * CSS match info and conditional attrs captured alongside them.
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
    /** CSS match ingredients; `null` unless [CssPolicy.Inline]. */
    val matchInfo: MatchInfo? = null,
    /** Conditional-processing attrs; `null` when the element carries none. */
    val conditional: ConditionalProcessing? = null,
)

/**
 * The CSS-cascade ingredients captured for a stylable element while its
 * START event is current. Returned inside [StylableAttrs] by
 * [ParseContext.readCommonStylable] and committed by [ParseContext.record].
 */
internal class MatchInfo(
    internal val svgId: String?,
    internal val classes: List<String>,
    internal val rawAttributes: Map<String, String>,
    internal val presentationStyle: Style,
    internal val inlineDeclarations: List<StyleDeclaration>,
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
    internal val xml: String,
    internal val strict: Boolean,
    internal val unknown: UnknownPolicy,
    // Trailing defaulted (= today's behavior) so existing three-arg call sites
    // compile unchanged.
    internal val css: CssPolicy = CssPolicy.None,
    // Trailing defaulted (= the resvg-aligned `["en"]` default) so existing
    // call sites that omit it compile unchanged. The user-facing system
    // languages against which `systemLanguage` conditionals are matched at
    // prune time.
    internal val systemLanguages: List<String> = listOf(DEFAULT_SYSTEM_LANGUAGE),
    // The rules of every style sheet, when an earlier reading of the same file collected them.
    private val allRules: List<CssRule>? = null,
) {
    internal val pull: XmlPull = XmlPull(xml) { message -> recordIssue(Severity.Error, message, source = currentLoc()) }
    private val issues: MutableList<SvgIssue> = mutableListOf()
    private val sourceMap = SourceMap(xml)

    /**
     * The parse-time viewport stack: innermost last. Seeded by
     * the root `<svg>`, pushed/popped around each nested `<svg>`'s children.
     * See [currentViewport]/[pushViewport]/[popViewport]/[readCoordAttr].
     */
    private val viewportStack = ArrayDeque<Size>()

    /** Levels of the built tree that are open at the cursor, the root `<svg>` included. */
    private var openLevels = 1
    private var isDepthReported = false

    /**
     * What media conditions are checked against, with the size of the drawing once the root element is read;
     * `null` under [CssPolicy.None].
     */
    internal var media: MediaSituation? = css.media
    internal val styleReader: StyleAttributeReader =
        StyleAttributeReader(pull::attribute) { message ->
            recordIssue(Severity.Warning, message, currentLoc())
        }

    // --- author-CSS accumulators ---
    //
    // Populated only under [CssPolicy.Inline]; the [CssPolicy.None] path never
    // touches them, so they stay empty and the cascade is a no-op (see
    // [com.parsleyj.vektor.parser.internal.inbound.svg.applyCssCascade]).

    private val capturedCssRules: MutableList<CssRule> = mutableListOf()
    private val capturedContexts: MutableMap<NodeId, ElementContext> = mutableMapOf()
    internal val openElements: OpenElements = OpenElements()

    /** The font sizes of the element at the cursor, and its viewport. */
    private val fontSizes =
        FontSizes(
            ofElement = { fontSizeOf(openElements.currentContext, sizingRulesToTake()) },
            ofParent = { openElements.currentContext.parent?.let { fontSizeOf(it, sizingRulesToTake()) } ?: DEFAULT_FONT_SIZE },
            ofViewport = ::currentViewport,
        )

    /** The fewest rules that were known when an element that is no node of the tree took its own. */
    private var fewestRulesUsed = Int.MAX_VALUE

    /** The rules that set a font size, of all that are known. */
    private val sizingRules: MutableList<CssRule> = allRules.orEmpty().filterTo(mutableListOf()) { rule -> rule.setsFontSize }

    /** The fewest [sizingRules] that were known when a length was measured with a font size. */
    private var fewestSizingRulesUsed = Int.MAX_VALUE

    /**
     * Rules captured from all inline `<style>` blocks in source order.
     * Empty when [css] is [CssPolicy.None] — the cascade is a no-op in that case.
     */
    internal val cssRules: List<CssRule> get() = capturedCssRules

    /**
     * Per-node CSS match facts, keyed by [NodeId], captured while each
     * stylable element's START event is current.
     * Empty when [css] is [CssPolicy.None].
     */
    internal val elementContexts: Map<NodeId, ElementContext> get() = capturedContexts

    /**
     * Accumulated across all `<style>` blocks — the next [CssRule.sourceOrder]
     * to assign. Advanced by [handleStyle] callers via [advanceCssSourceOrder].
     */
    private var cssSourceOrder: Int = 0

    // --- conditional-processing accumulators ---
    //
    // Side-band capture of the conditional-processing attributes
    // (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and of which
    // groups originate from a `<switch>`. Mirrors the CSS [elementContexts] pattern:
    // no new SvgNode field, no new sealed subtype, so no exhaustive `when` is
    // touched. Populated by [record] (and the gradient path) and by
    // [parseSwitch]; consumed by `applyConditionalProcessing` after the cascade.

    private val capturedConditionals: MutableMap<NodeId, ConditionalProcessing> = mutableMapOf()
    private val capturedDataAttrs: MutableMap<NodeId, ImmutableMap<String, String>> = mutableMapOf()
    private val capturedEffectAttrs: MutableMap<NodeId, String> = mutableMapOf()
    private val capturedSwitchGroups: MutableSet<NodeId> = mutableSetOf()

    /**
     * Per-node conditional-processing attributes, keyed by [NodeId], captured
     * while each element's START event is current. Sparse — only nodes that
     * carry at least one conditional attribute are recorded. Consumed by
     * `applyConditionalProcessing` after the CSS cascade.
     */
    internal val conditionalAttrs: Map<NodeId, ConditionalProcessing> get() = capturedConditionals

    /**
     * Per-node `data-*` maps (ADR-0025), keyed by [NodeId], captured while each
     * element's START event is current. Sparse: only elements that carry at
     * least one `data-*` attribute are recorded. Applied to the built root by
     * `applyDataAttributes` before the CSS cascade.
     */
    internal val dataAttrs: Map<NodeId, ImmutableMap<String, String>> get() = capturedDataAttrs

    /**
     * Per-node shader-effect names (`vk:effect`, ADR-0037), keyed by [NodeId],
     * captured while each element's START event is current. Sparse: only
     * elements whose effect attribute's prefix is bound to the VeKTor
     * namespace are recorded. Applied to the built root by
     * `applyEffectAttributes` before the CSS cascade.
     */
    internal val effectAttrs: Map<NodeId, String> get() = capturedEffectAttrs

    /**
     * The [NodeId]s of transparent groups that were lowered from a `<switch>`
     * element (see [parseSwitch]). [applyConditionalProcessing] selects the
     * first passing child of each of these groups; non-switch groups are left
     * untouched.
     */
    internal val switchGroups: Set<NodeId> get() = capturedSwitchGroups

    /** Append the rules from an inline style block in source order. */
    internal fun recordCssRules(rules: List<CssRule>) {
        capturedCssRules.addAll(rules)
        if (allRules == null) {
            rules.filterTo(sizingRules) { rule -> rule.setsFontSize }
        }
    }

    /** Record the authored data attributes for a parsed node. */
    internal fun recordDataAttrs(
        nodeId: NodeId,
        attributes: ImmutableMap<String, String>,
    ) {
        capturedDataAttrs[nodeId] = attributes
    }

    /** Record the authored shader-effect name for a parsed node. */
    internal fun recordEffectAttr(
        nodeId: NodeId,
        effect: String,
    ) {
        capturedEffectAttrs[nodeId] = effect
    }

    /**
     * Whether a style sheet follows an element that needed its rules while it was read: one that is no node
     * of the tree, or one with a length in `em` or `ex` when the sheet sets font sizes. The file must then be
     * read again, [with all rules][withAllRules].
     */
    internal fun missedRules(): Boolean =
        allRules == null && (fewestRulesUsed < capturedCssRules.size || fewestSizingRulesUsed < sizingRules.size)

    /** The rules known now, for an element that takes them while it is read. */
    internal fun rulesToTake(): List<CssRule> {
        fewestRulesUsed = minOf(fewestRulesUsed, capturedCssRules.size)
        return allRules ?: capturedCssRules
    }

    /** The [length] of an attribute of the current element, in user units if it is one of `em` or `ex`. */
    internal fun measuredWithFont(length: Length): Length? = length.measuredWith(fontSizes)

    /**
     * A context to read the same file again, in which the rules collected here are known from the start. It
     * keeps the [media] they were checked against: a size in `em` could be another one with these rules.
     */
    internal fun withAllRules(): ParseContext =
        ParseContext(xml, strict, unknown, css, systemLanguages, cssRules).also { context -> context.media = media }

    /** The next [CssRule.sourceOrder] to assign, without advancing the counter. */
    internal fun peekCssSourceOrder(): Int = cssSourceOrder

    /** Advance the global CSS source-order counter by [n] (one per emitted rule). */
    internal fun advanceCssSourceOrder(n: Int) {
        cssSourceOrder += n
    }

    /**
     * Commit the CSS-cascade and conditional-processing ingredients that
     * [readCommonStylable] captured into [common] for the element just built
     * as [nodeId] with tag [tag].
     *
     * Lifecycle: capture (in [readCommonStylable], while the
     * element's START is current) -> build (the handler constructs the node,
     * so its [NodeId] is known) -> record (this call). The captured values
     * travel as the return value, so ParseContext keeps no per-element slot:
     * a handler that drops its element simply never calls [record], and
     * nothing stale can leak onto a later sibling.
     *
     * The conditional attrs are always committed; the match key only when
     * captured (under [CssPolicy.Inline]).
     */
    internal fun record(
        nodeId: NodeId,
        tag: String,
        common: StylableAttrs,
    ) {
        recordConditionalFor(nodeId, common.conditional)
        val info = common.matchInfo ?: return
        capturedContexts[nodeId] = openElements.contextOf(buildMatchKey(tag, info), currentViewport())
    }

    /**
     * Record the conditional-processing attributes [cp] for the element built
     * as [nodeId]. No-op when [cp] is `null` (the element carried none of the
     * three conditional attributes), so the map stays sparse.
     *
     * Called from [record] and from the gradient common-attr path.
     */
    internal fun recordConditionalFor(
        nodeId: NodeId,
        cp: ConditionalProcessing?,
    ) {
        if (cp == null) {
            return
        }
        capturedConditionals[nodeId] = cp
    }

    /**
     * Mark the group built as [nodeId] as originating from a `<switch>`, so
     * [applyConditionalProcessing] treats it as a switch group
     * (first-passing-child selection) rather than a plain transparent group.
     */
    internal fun markSwitchGroup(nodeId: NodeId) {
        capturedSwitchGroups.add(nodeId)
    }

    /**
     * Read this element's conditional-processing attributes
     * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) while its START
     * event is current, returning a [ConditionalProcessing] when at least one is
     * present, or `null` when ALL three are absent (so the caller can skip the
     * record and keep [conditionalAttrs] sparse).
     *
     * `requiredFeatures` and `requiredExtensions` are whitespace-separated lists,
     * `systemLanguage` is a comma-separated one (SVG 1.1 §5.8.3-5.8.5). An absent
     * attribute stays `null` (always passes), distinct from a present-but-empty list.
     */
    internal fun readConditionalAttrs(): ConditionalProcessing? {
        val requiredFeatures = pull.attribute("requiredFeatures")?.split(WHITESPACE_RUN)?.toTokens()
        val requiredExtensions = pull.attribute("requiredExtensions")?.split(WHITESPACE_RUN)?.toTokens()
        val systemLanguage = pull.attribute("systemLanguage")?.split(',')?.toTokens()
        if (requiredFeatures == null && requiredExtensions == null && systemLanguage == null) {
            return null
        }
        return ConditionalProcessing(
            requiredFeatures = requiredFeatures,
            requiredExtensions = requiredExtensions,
            systemLanguage = systemLanguage,
        )
    }

    // --- issue sink ---

    /** Append a parse [SvgIssue] to the sink at [source]; name the [unsupportedFeature] when it reports one. */
    internal fun recordIssue(
        severity: Severity,
        message: String,
        source: SourceLoc?,
        unsupportedFeature: String? = null,
    ) {
        issues.add(SvgIssue(severity, message, source, unsupportedFeature))
    }

    /** Record that the current START event is a child that [parentName] does not take, and that it is skipped. */
    internal fun recordUnsupportedChild(parentName: String) {
        recordIssue(
            Severity.Info,
            "skipping unsupported element <${pull.name.issueName()}> inside <$parentName>",
            source = currentLoc(),
            unsupportedFeature = pull.name.elementFeature(),
        )
    }

    /** Immutable view of the accumulated issues, for `SvgParser.finalize`. */
    internal fun issuesSnapshot(): List<SvgIssue> = issues.toList()

    /** First [Severity.Error] issue (if any), for strict-mode finalize. */
    internal fun firstError(): SvgIssue? = issues.firstOrNull { it.severity == Severity.Error }

    // --- cursor-derived helpers ---

    /** Source location of the current cursor event. */
    internal fun currentLoc(): SourceLoc = sourceMap.locationOf(pull.eventOffset)

    /** Human-readable description of the current cursor event, for issue messages. */
    internal fun describeCurrent(): String =
        when (pull.event) {
            XmlEvent.START -> "<${pull.name.issueName()}>"
            XmlEvent.END -> "</${pull.name.issueName()}>"
            XmlEvent.TEXT -> "text"
            XmlEvent.EOF -> "end of input"
        }

    /**
     * Consume tokens until the matching `</[startName]>` is reached.
     * Tracks nested-open count so nested same-named tags are handled
     * correctly.
     */
    internal fun skipToMatchingEnd(startName: String) {
        var depth = 1
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> {
                    if (!pull.selfClose) {
                        depth++
                    }
                }

                XmlEvent.END -> {
                    depth--
                    if (depth == 0) {
                        return
                    }
                }

                else -> {}
            }
        }
    }

    // --- attribute readers ---

    /**
     * Read the [Style] of a text run, the only stylable element that is no node of the tree: its
     * presentation attributes, its `style=""` and the rules that match it.
     */
    internal fun readStyleAttrs(): Style {
        val presentation = styleReader.readPresentationOnly(fontSizes)
        val declarations = styleReader.readInlineDeclarations()
        val style = styleReader.readInlineOnto(presentation, declarations, tag = null, fontSizes)
        val rules = rulesToTake()
        if (rules.isEmpty()) {
            return style
        }
        val key = openElements.current.copy(presentationStyle = presentation, inlineDeclarations = declarations)
        val warn: (String) -> Unit = { message -> recordIssue(Severity.Warning, message, currentLoc()) }
        return matchAndMerge(rules, openElements.contextOf(key, currentViewport()), styleReader, warn)?.style ?: style
    }

    /**
     * Read the declarations that apply to the current element, weakest first: of the rules that match it and
     * of its `style=""`. For the elements that are no nodes of the tree and have no [Style] either, such as
     * a gradient stop: they take their few properties with [readColor] and [readOpacity].
     */
    internal fun readDeclarations(): List<StyleDeclaration> {
        val declarations = styleReader.readInlineDeclarations()
        val rules = rulesToTake()
        if (rules.isEmpty()) {
            return declarations
        }
        val key = openElements.current.copy(inlineDeclarations = declarations)
        return cascadedDeclarations(rules, openElements.contextOf(key, currentViewport())).map { it.declaration }
    }

    /**
     * Read the colour property [name] of an element without a [Style]: from its presentation attribute, then
     * from the [declarations] that [readDeclarations] gave, the last readable one of which wins. A keyword that
     * [clearsProperty] unsets it. A value that cannot be read is reported and changes nothing.
     */
    internal fun readColor(
        name: String,
        declarations: List<StyleDeclaration>,
    ): Color? = readProperty(readAttr(name, ::parseSvgColor), name, declarations, StyleDeclaration::readColor)

    /** Read the opacity property [name], as [readColor] does a colour. */
    internal fun readOpacity(
        name: String,
        declarations: List<StyleDeclaration>,
    ): Float? = readProperty(readAttr(name, ::parseSvgOpacity), name, declarations, StyleDeclaration::readOpacity)

    /** Read `color-interpolation`, as [readColor] does a colour. */
    internal fun readColorInterpolation(declarations: List<StyleDeclaration>): ColorInterpolation? =
        readProperty(
            readAttr(COLOR_INTERPOLATION_PROPERTY, ::parseSvgColorInterpolation),
            COLOR_INTERPOLATION_PROPERTY,
            declarations,
        ) { declaration -> parseSvgColorInterpolation(declaration.value) }

    /**
     * Read a presentation attribute by [name], apply [parse], and warn on failure.
     * Returns `null` when the attribute is absent, when the value [clearsProperty], or
     * when [parse] returns `null` (the last case records a `Warning` with the
     * canonical phrasing `could not parse $name="$raw"; treating as unset`, [raw] bounded by [issueValue]).
     *
     * This is the single funnel for every NON-style attribute read — geometry/float,
     * length, viewBox, preserveAspectRatio, clipPathUnits, gradientTransform,
     * gradientUnits, spreadMethod, color, text coords, and stop offset/color/opacity
     * all route through here. Callers keep their own `?: DEFAULT` fallback; the
     * funnel never substitutes a default itself.
     *
     * Gotcha: a keyword that [clearsProperty] short-circuits BEFORE [parse] and unsets WITHOUT a warning;
     * only a genuine parse failure warns. A property that declarations can set too
     * goes through [readColor] or [readOpacity]; `transform` ([readTransformAttr]) and the valid-prefix
     * readers ([readPathDataAttr]) deliberately do not use this contract.
     */
    internal fun <T> readAttr(
        name: String,
        parse: (String) -> T?,
    ): T? {
        val raw = pull.attribute(name) ?: return null
        if (clearsProperty(raw)) {
            return null
        }
        return parse(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse $name=\"${raw.issueValue()}\"; treating as unset",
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
    internal fun readTransformAttr(): Affine {
        val raw = pull.attribute("transform") ?: return Affine.identity()
        return parseSvgTransform(raw) ?: run {
            recordIssue(
                Severity.Warning,
                "could not parse transform=\"${raw.issueValue()}\"; ignoring the attribute",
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
    internal fun readIdAttr(): String? = pull.attribute("id")

    /**
     * Read the current element's `class` attribute as its whitespace-separated
     * tokens, in source order. Returns an empty list when the attribute is
     * absent or blank. Used to build an [ElementMatchKey] for author-CSS matching.
     */
    internal fun readClassAttr(): List<String> =
        pull
            .attribute("class")
            ?.split(WHITESPACE_RUN)
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    /**
     * Collect all raw attribute name→value pairs from the current START event
     * into a map. Used to populate [ElementMatchKey.rawAttributes] so attribute
     * selectors (`[attr]`, `[attr=value]`) can match against the element's
     * actual attributes at cascade time.
     */
    internal fun readRawAttributes(): Map<String, String> {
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
     * Also captures the conditional-processing attrs and, under
     * [CssPolicy.Inline], the split presentation / inline style and the
     * `class` tokens into the returned [StylableAttrs]; the handler hands it
     * to [record] once the element's [NodeId] is known (after the [Build]
     * call). Both style surfaces are read, and reported on, once: here.
     */
    internal fun readCommonStylable(): StylableAttrs {
        val id = readIdAttr()
        val presentation = styleReader.readPresentationOnly(fontSizes)
        val declarations = styleReader.readInlineDeclarations()
        val tag =
            if (css != CssPolicy.None) {
                pull.name
            } else {
                null
            }
        val style = styleReader.readInlineOnto(presentation, declarations, tag, fontSizes)
        val transform = readTransformAttr()
        // Conditional-processing attrs are always captured (not CSS-gated).
        val conditional = readConditionalAttrs()
        val matchInfo =
            if (css != CssPolicy.None) {
                MatchInfo(
                    svgId = id,
                    classes = openElements.current.classes,
                    rawAttributes = openElements.current.rawAttributes,
                    presentationStyle = presentation,
                    inlineDeclarations = declarations,
                )
            } else {
                null
            }
        return StylableAttrs(id, style, transform, matchInfo, conditional)
    }

    /**
     * Read a length-valued presentation attribute [name], with `em` and `ex` of the element's font size and
     * a percentage of a known [percentReference] in user units. One too large to hold is as unreadable as a
     * bad number.
     */
    internal fun readLengthAttr(
        name: String,
        percentReference: Float? = null,
    ): Length? = readAttr(name) { raw -> parseSvgLength(raw)?.let { measured(it, percentReference) } }

    // --- the parse-time viewport stack ---

    /**
     * The innermost established viewport size, or `null` when none is known
     * (a root `<svg>` with neither `viewBox` nor absolute `width`/`height`).
     * Percentage shape coordinates and nested-`<svg>` geometry resolve
     * against it — the PARENT viewport, per SVG §7.10.
     */
    internal fun currentViewport(): Size? = viewportStack.lastOrNull()

    /**
     * Establish [size] as the current viewport for the children about to be
     * parsed. The root `<svg>` seeds the stack (its `viewBox`, else its
     * absolute `width`/`height`); each nested `<svg>` pushes its own
     * viewport (its `viewBox`, else its resolved size) around its
     * children's parse, and a `<symbol>` its `viewBox`. Every push MUST be paired with a [popViewport].
     */
    internal fun pushViewport(size: Size) {
        viewportStack.addLast(size)
    }

    /** Undo the matching [pushViewport] once the element's children are parsed. */
    internal fun popViewport() {
        viewportStack.removeLastOrNull()
    }

    /**
     * Read a coordinate attribute [name] in user units. `%` scales the [axis]
     * reference of [currentViewport] (SVG §7.10 — width for x-coordinates,
     * height for y-coordinates, the normalized diagonal for radii).
     */
    internal fun readCoordAttr(
        name: String,
        axis: ViewportAxis,
    ): Float? {
        val reference = viewportLength(axis)
        val length = readLengthAttr(name, reference) ?: return null
        return coordinates(name, listOf(length)).firstOrNull()
    }

    /**
     * Read a list of coordinates like [readCoordAttr]. What stands before the
     * first unreadable one counts, with a warning.
     */
    internal fun readCoordListAttr(
        name: String,
        axis: ViewportAxis,
    ): List<Float> {
        val reference = viewportLength(axis)
        val lengths = readListAttr(name) { token -> parseSvgLength(token)?.let { measured(it, reference) } }
        return coordinates(name, lengths)
    }

    /**
     * Read the whitespace/comma-separated list [name], each value with [parse].
     * What stands before the first unreadable value counts, with a warning.
     */
    internal fun <T : Any> readListAttr(
        name: String,
        parse: (String) -> T?,
    ): List<T> {
        val tokens = readAttr(name) { raw -> raw.split(LIST_SEPARATORS).filter { it.isNotEmpty() } }.orEmpty()
        val values = tokens.map(parse).takeWhile { it != null }.filterNotNull()
        if (values.size < tokens.size) {
            recordIssue(
                Severity.Warning,
                "could not parse ${quoted(name)}; using the first ${values.size} value(s)",
                source = currentLoc(),
            )
        }
        return values
    }

    /** Read `href` with the legacy `xlink:href` spelling as fallback. */
    internal fun readHrefAttr(): String? = pull.attribute("href") ?: pull.attribute("xlink:href")

    /**
     * Read the `d` attribute of the current `<path>`. A missing
     * attribute is valid (empty path, renders nothing). A malformed
     * value keeps the VALID PREFIX with a warning, per SVG §9.5.4 —
     * render up to but not including the first errored command.
     */
    internal fun readPathDataAttr(): PathData {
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
     * Like every other parser diagnostic, it quotes that text in bounded form
     * ([issueValue]).
     *
     * Gotcha: [name] must be the attribute [value] was read from, still on the
     * current element. If it has no text to quote the warning is still recorded,
     * naming the attribute without a value.
     */
    internal fun warnIfNegative(
        name: String,
        value: Float,
    ) {
        if (value < 0f) {
            recordIssue(
                Severity.Warning,
                "negative ${quoted(name)}; element will not render",
                source = currentLoc(),
            )
        }
    }

    // --- the recursion driver + dispatch ---

    /**
     * Read the child element whose START is current with [read] — or, when it
     * lies deeper than [MAX_NESTING_LEVELS], skip it with everything in it.
     *
     * Every reader that descends from an element into its children goes through
     * here, so none of them can overflow the stack on a deeply nested file.
     * It is inline, like the functions it calls, to put fewer frames on the stack for each level.
     */
    internal inline fun <T> readChildElement(crossinline read: () -> List<T>): List<T> {
        if (openLevels >= MAX_NESTING_LEVELS) {
            reportTooDeep()
            if (!pull.selfClose) {
                skipToMatchingEnd(pull.name)
            }
            return emptyList()
        }
        return descend(levels = 1) { readElement(read) }
    }

    /**
     * Run [read], which reads the element whose START is current and what it contains, with that element
     * known to the selectors that are matched meanwhile, as the ancestor of what it contains and as the
     * preceding sibling of the next element, and to the lengths that are measured with its font size.
     */
    internal inline fun <T> readElement(crossinline read: () -> T): T {
        openElement()
        val result = read()
        openElements.close()
        return result
    }

    /** Run [read] with [levels] more levels of the built tree open around the cursor. */
    internal inline fun <T> descend(
        levels: Int,
        crossinline read: () -> T,
    ): T {
        openLevels += levels
        val result = read()
        openLevels -= levels
        return result
    }

    /** Record that content below [MAX_NESTING_LEVELS] was skipped, once per document. */
    internal fun reportTooDeep() {
        if (isDepthReported) {
            return
        }
        isDepthReported = true
        recordIssue(
            Severity.Error,
            "nested more than $MAX_NESTING_LEVELS levels deep; everything below that level is skipped",
            source = currentLoc(),
        )
    }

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
    internal fun <T : SvgNode> parseContainer(
        name: String,
        build: (children: PersistentList<SvgNode>, common: StylableAttrs) -> T,
    ): T {
        val common = readCommonStylable()
        val children: List<SvgNode> =
            if (pull.selfClose) {
                emptyList()
            } else {
                parseContainerChildren()
            }
        val node = build(children.toPersistentList(), common)
        record(node.nodeId, name, common)
        return node
    }

    /**
     * Recurse the current container's children, dispatching each START.
     * [finishChildren] receives the built nodes and whether any child element was authored.
     */
    internal fun parseContainerChildren(
        finishChildren: (children: List<SvgNode>, hasChildElements: Boolean) -> List<SvgNode> = { children, _ -> children },
    ): List<SvgNode> {
        val out = mutableListOf<SvgNode>()
        var hasChildElements = false
        while (pull.next() != XmlEvent.EOF) {
            when (pull.event) {
                XmlEvent.START -> {
                    hasChildElements = true
                    out.addAll(readChildElement(::parseStartTag))
                }

                XmlEvent.END -> {
                    return finishChildren(out, hasChildElements)
                }

                XmlEvent.TEXT -> { /* ignore whitespace and text between elements */ }

                XmlEvent.EOF -> {
                    break
                }
            }
        }
        return finishChildren(out, hasChildElements)
    }

    /**
     * Handle an unrecognised START under the configured [UnknownPolicy]:
     * drop (skip to matching END) or recurse into children. The "name not
     * in the dispatch table" path — i.e. the former `else` arm.
     */
    internal fun handleUnknownStart(): List<SvgNode> {
        val name = pull.name
        val isSelfClose = pull.selfClose
        recordIssue(
            Severity.Info,
            "skipping unsupported element <${name.issueName()}>",
            source = currentLoc(),
            unsupportedFeature = name.elementFeature(),
        )
        return when (unknown) {
            UnknownPolicy.Drop -> {
                if (!isSelfClose) {
                    skipToMatchingEnd(name)
                }
                emptyList()
            }

            UnknownPolicy.RecurseChildren -> {
                if (isSelfClose) {
                    emptyList()
                } else {
                    parseContainerChildren()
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
    internal fun parseStartTag(): List<SvgNode> {
        if (pull.name == STYLE_ELEMENT) {
            return handleStyle(this)
        }
        val handler = elementHandlers[pull.name] ?: return handleUnknownStart()
        val data = readDataAttributes()
        val effect = readEffectAttribute()
        val nodes = handler.handle(this, handler.name)
        if (data.isNotEmpty()) {
            nodes.forEach { recordDataAttrs(it.nodeId, data) }
        }
        if (effect != null) {
            nodes.forEach { recordEffectAttr(it.nodeId, effect) }
        }
        return nodes
    }

    private fun <T> readProperty(
        attribute: T?,
        name: String,
        declarations: List<StyleDeclaration>,
        read: (StyleDeclaration) -> T?,
    ): T? {
        var value = attribute
        for (declaration in declarations.filter { it.property == name }) {
            val declared = read(declaration)
            if (declared != null || clearsProperty(declaration.value)) {
                value = declared
            } else {
                warnUnreadable(declaration, reason = "") { message -> recordIssue(Severity.Warning, message, currentLoc()) }
            }
        }
        return value
    }

    /** The rules known now that set a font size, for a length that is measured while its element is read. */
    private fun sizingRulesToTake(): List<CssRule> {
        fewestSizingRulesUsed = minOf(fewestSizingRulesUsed, sizingRules.size)
        return sizingRules
    }

    private fun openElement() {
        openElements.open(
            ElementMatchKey(
                tag = pull.name,
                svgId = readIdAttr(),
                classes = readClassAttr(),
                rawAttributes = readRawAttributes(),
                presentationStyle = Style(),
                inlineDeclarations = emptyList(),
            ),
        )
    }

    /**
     * The [length] of an attribute of the current element, in user units when it depends on the font size or
     * is a percentage of a known [percentReference]; `null` when it is then too large to hold.
     */
    private fun measured(
        length: Length,
        percentReference: Float?,
    ): Length? =
        if (length.unit == LengthUnit.PERCENT && percentReference != null) {
            finiteOrNull(length.value / PERCENT_SCALE * percentReference)?.let { Length(it, LengthUnit.USER) }
        } else {
            length.measuredWith(fontSizes)
        }

    /** The attribute [name] and its text as a warning quotes them; the name alone when it is not there. */
    private fun quoted(name: String): String = pull.attribute(name)?.let { """$name="${it.issueValue()}"""" } ?: name

    private fun viewportLength(axis: ViewportAxis): Float? = currentViewport()?.along(axis)

    /** The [measured] [lengths] of attribute [name] in user units, up to the first percentage without a reference. */
    private fun coordinates(
        name: String,
        lengths: List<Length>,
    ): List<Float> {
        val known = lengths.takeWhile { it.unit != LengthUnit.PERCENT }
        if (known.size < lengths.size) {
            recordIssue(
                Severity.Warning,
                "${quoted(name)} needs a viewport size, which the document does not give; treating as unset",
                source = currentLoc(),
            )
        }
        return known.mapNotNull { length -> length.toUserUnits { fontSizes.own } }
    }
}

/** The parts of a list attribute, trimmed and without the empty ones. */
private fun List<String>.toTokens(): PersistentList<String> = map { it.trim() }.filter { it.isNotEmpty() }.toPersistentList()

/**
 * Build an [ElementMatchKey] from a [MatchInfo] snapshot and the
 * element's [tag] name. Used by [ParseContext.record].
 */
private fun buildMatchKey(
    tag: String,
    info: MatchInfo,
): ElementMatchKey =
    ElementMatchKey(
        tag = tag,
        svgId = info.svgId,
        classes = info.classes,
        rawAttributes = info.rawAttributes,
        presentationStyle = info.presentationStyle,
        inlineDeclarations = info.inlineDeclarations,
    )

/**
 * Read the colour property [name] as [ParseContext.readColor] does, and settle a `currentColor`: it is the element's
 * own `color` when it has one, else [outerColor], the `color` of the definition around it. It stays
 * [Color.CurrentColor] when neither is a finished colour: then the elements around the definition decide, which only
 * the cascade knows.
 */
internal fun readColorOrOwn(
    ctx: ParseContext,
    name: String,
    declarations: List<StyleDeclaration>,
    outerColor: Color? = null,
): Color? =
    when (val color = ctx.readColor(name, declarations)) {
        is Color.Resolved,
        null,
        -> {
            color
        }

        Color.CurrentColor -> {
            when (val own = ctx.readColor(COLOR_PROPERTY, declarations)) {
                is Color.Resolved -> own

                Color.CurrentColor,
                null,
                -> outerColor ?: color
            }
        }
    }
