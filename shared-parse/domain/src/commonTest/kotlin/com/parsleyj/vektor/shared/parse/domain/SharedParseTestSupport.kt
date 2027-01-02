package com.parsleyj.vektor.shared.parse.domain

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy

/**
 * Parses [xml] with the parser defaults: lenient, [UnknownPolicy.Drop], [CssPolicy.Inline] and `["en"]`.
 *
 * The public `VektorParser.parse` delegates to the same [SvgParser]; parser-internal tests use this
 * helper because the shared module cannot depend on the public feature module.
 */
internal suspend fun parseSvg(
    xml: String,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    css: CssPolicy = CssPolicy.Inline,
    systemLanguages: List<String> = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
): ParseOutcome =
    SvgParser(
        xml = xml,
        strict = strict,
        unknown = unknown,
        css = css,
        systemLanguages = systemLanguages,
    ).parse()
