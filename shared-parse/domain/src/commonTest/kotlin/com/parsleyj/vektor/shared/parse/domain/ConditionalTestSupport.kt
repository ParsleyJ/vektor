package com.parsleyj.vektor.shared.parse.domain

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy

// Shared parse helper for the conditional-processing scenario files (split
// from the original SwitchConditionalTest; house rule: no local functions).

/**
 * Parse [xml] with [SvgParser] using the given [systemLanguages] and
 * [CssPolicy.None] (the [parse] top-level function defaults to [CssPolicy.Inline],
 * so these tests use [SvgParser] directly to keep CSS out of the assertion scope).
 */
internal suspend fun parseWith(
    xml: String,
    systemLanguages: List<String> = listOf(element = "en"),
    css: CssPolicy = CssPolicy.None,
) = SvgParser(
    xml = xml,
    strict = false,
    unknown = UnknownPolicy.Drop,
    css = css,
    systemLanguages = systemLanguages,
).parse()
