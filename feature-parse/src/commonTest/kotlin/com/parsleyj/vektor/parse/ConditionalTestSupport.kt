package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy

// Shared parse helper for the conditional-processing scenario files (split
// from the original SwitchConditionalTest; house rule: no local functions).

/**
 * Parse [xml] with the given [systemLanguages] and [CssPolicy.None]
 * (the public parse function defaults to [CssPolicy.Inline], so these helpers
 * pass [CssPolicy.None] to keep CSS out of the assertion scope).
 */
internal suspend fun parseWith(
    xml: String,
    systemLanguages: List<String> = listOf(element = "en"),
    css: CssPolicy = CssPolicy.None,
) = VektorParser.parse(xml = xml, css = css, systemLanguages = systemLanguages)
