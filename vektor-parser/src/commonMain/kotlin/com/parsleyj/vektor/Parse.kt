package com.parsleyj.vektor

import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.ParserKoin
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.parser.internal.SvgParser
import org.koin.core.parameter.parametersOf

/**
 * Parse the SVG source [xml] into a [ParseResult].
 *
 * The function is `suspend` so future implementations can offload
 * the work onto a background dispatcher without changing the
 * signature. The current body is fully synchronous — the caller must
 * be in a coroutine scope but will not actually suspend.
 *
 * @param xml the SVG source to parse.
 * @param strict when `true`, any [com.parsleyj.vektor.core.Severity.Error]
 *   raised during parsing throws [IllegalArgumentException] instead
 *   of being collected in [ParseResult.issues]. Default is `false`.
 * @param unknown the policy for elements outside the supported SVG
 *   subset. Default [UnknownPolicy.Drop] silently discards them
 *   (with an `Info` issue recorded).
 * @param css how `<style>` blocks are handled. [CssPolicy.Inline] (the
 *   default since STR-1) parses inline `<style>` blocks and cascades
 *   their rules into each element's resolved style. [CssPolicy.None]
 *   performs no CSS processing — output is byte-identical to pre-CSS
 *   parser output and no selector matching occurs. See [CssPolicy].
 */
@Suppress("RedundantSuspendModifier")
suspend fun parse(
    xml: String,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    css: CssPolicy = CssPolicy.Inline,
): ParseResult =
    ParserKoin.koin
        .get<SvgParser> { parametersOf(xml, strict, unknown, css) }
        .parse()
