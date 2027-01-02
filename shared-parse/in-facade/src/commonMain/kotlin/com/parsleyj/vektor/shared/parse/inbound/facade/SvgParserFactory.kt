package com.parsleyj.vektor.shared.parse.inbound.facade

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy

/**
 * Builds one [SvgParser] per document.
 *
 * The parser takes the per-call options as plain function arguments, so the public
 * parser module can expose them directly without shared mutable state.
 */
public fun interface SvgParserFactory {
    /**
     * Creates a parser for [xml].
     *
     * @param xml the SVG source to parse.
     * @param strict when `true`, any error issue throws [IllegalArgumentException].
     * @param unknown the policy for elements outside the supported SVG subset.
     * @param css how `<style>` blocks are handled.
     * @param systemLanguages BCP-47 language tags used for conditional processing.
     */
    public fun create(
        xml: String,
        strict: Boolean,
        unknown: UnknownPolicy,
        css: CssPolicy,
        systemLanguages: List<String>,
    ): SvgParser
}
