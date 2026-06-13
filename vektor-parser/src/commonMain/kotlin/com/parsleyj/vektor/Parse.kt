package com.parsleyj.vektor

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
 * signature. The issue-04 body is fully synchronous.
 *
 * The parser resolves from the isolated [ParserKoin] container's
 * factory, with the arguments forwarded as Koin parameters.
 *
 * @param xml the SVG source to parse.
 * @param strict when `true`, any [com.parsleyj.vektor.core.Severity.Error]
 *   raised during parsing throws [IllegalArgumentException] instead
 *   of being collected in [ParseResult.issues]. Default is `false`.
 * @param unknown the policy for elements outside the supported SVG
 *   subset. Default [UnknownPolicy.Drop] silently discards them
 *   (with an `Info` issue recorded).
 */
@Suppress("RedundantSuspendModifier")
suspend fun parse(
    xml: String,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
): ParseResult =
    ParserKoin.koin
        .get<SvgParser> { parametersOf(xml, strict, unknown) }
        .parse()
