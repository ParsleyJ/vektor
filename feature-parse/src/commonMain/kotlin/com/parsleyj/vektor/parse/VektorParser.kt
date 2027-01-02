package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.MediaSituation
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory

private const val DEFAULT_SYSTEM_LANGUAGE: String = "en"

/**
 * The `:feature-parse` entry point: turns SVG source into a [ParseResult].
 *
 * Use the default instance through the companion, `VektorParser.parse(xml)`.
 * The constructor is internal; collaborators are injected by the module's
 * factory.
 */
public open class VektorParser internal constructor(
    private val parsers: SvgParserFactory,
) {
    /**
     * Parse the SVG source [xml] into a [ParseResult].
     *
     * The function is `suspend` so future implementations can offload
     * the work onto a background dispatcher without changing the
     * signature. The current body is fully synchronous — the caller must
     * be in a coroutine scope but will not actually suspend.
     *
     * Threading/ownership: parsing runs synchronously on the caller's
     * coroutine context — no dispatcher is installed here — so callers
     * that need background parsing must dispatch it themselves. The
     * returned [ParseResult] (its immutable document and issue list) is
     * owned by the caller and safe to hand to another thread.
     *
     * Conditional processing (`<switch>`, `requiredFeatures`,
     * `requiredExtensions`, `systemLanguage`) is resolved at parse time
     * against the supplied [systemLanguages] list (ADR-0012).
     *
     * @param xml the SVG source to parse.
     * @param strict when `true`, any [com.parsleyj.vektor.document.Severity.Error]
     *   raised during parsing throws [IllegalArgumentException] instead
     *   of being collected in [ParseResult.issues]. Default is `false`.
     * @param unknown the policy for elements outside the supported SVG
     *   subset. Default [UnknownPolicy.Drop] silently discards them
     *   (with an `Info` issue recorded).
     * @param css how `<style>` blocks are handled. [CssPolicy.Inline] (the
     *   default) parses inline `<style>` blocks and cascades their rules into
     *   each element's resolved style. [CssPolicy.None] performs no CSS
     *   processing: `<style>` is dropped and no selector matching occurs.
     *   See [CssPolicy]. Media conditions, such as `@media print`, are checked
     *   now, against a screen in light mode with the size of the drawing.
     *   Override with `CssPolicy.Inline(media = …)` for dark mode, print or
     *   another size, see [MediaSituation].
     * @param systemLanguages BCP-47 primary-subtag tags used for
     *   `<switch>`/conditional-processing selection (ADR-0012). An element's
     *   `systemLanguage` attribute passes when any of its tags prefix-matches
     *   any entry here (case-insensitive primary-subtag comparison). Defaults
     *   to `["en"]`. Override for i18n host environments.
     */
    @Suppress("RedundantSuspendModifier")
    public suspend fun parse(
        xml: String,
        strict: Boolean = false,
        unknown: UnknownPolicy = UnknownPolicy.Drop,
        css: CssPolicy = CssPolicy.Inline,
        systemLanguages: List<String> = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
    ): ParseResult {
        val outcome =
            parsers
                .create(
                    xml = xml,
                    strict = strict,
                    unknown = unknown,
                    css = css,
                    systemLanguages = systemLanguages,
                ).parse()
        return ParseResult(doc = outcome.doc, issues = outcome.issues)
    }

    /** The default parser. */
    public companion object Default : VektorParser(parsers = SvgParseAssembly.parserFactory())
}
