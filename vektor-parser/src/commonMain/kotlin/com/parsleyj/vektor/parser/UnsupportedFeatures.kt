package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.SvgIssue

private const val UNKNOWN_ELEMENT_PREFIX = "skipping unsupported element <"
private const val NESTED_SVG_PREFIX = "nested <svg> not yet supported"
private const val URL_FALLBACK_PREFIX = "ignoring url() fallback in "
private const val URL_FALLBACK_SUFFIX = "unsupported until paint servers land"

/**
 * Probes a parsed asset against VeKTor's v1 supported scope, answering
 * "which SVG features in this document are not yet supported?"
 *
 * This is the entry point for user story 43 (validate an asset library
 * before shipping). It lives on [ParseResult] rather than [SvgDocument]
 * because scope-gap issues are recorded on the parse result; `vektor-core`
 * cannot depend on `vektor-parser`.
 *
 * Returns a de-duplicated [Set] of stable `category:name` feature strings
 * for every scope-gap issue found. An empty set means every feature in the
 * document is within VeKTor's supported subset.
 *
 * ### Stable feature vocabulary
 * - `"element:<tag>"` — an unsupported or unknown SVG element by tag name
 *   (e.g. `"element:switch"`, `"element:foreignObject"`).
 * - `"element:svg-nested"` — a nested `<svg>` (VeKTor's root-only constraint).
 * - `"paint:url-fallback"` — a `url()` paint reference with a fallback colour,
 *   before paint servers land.
 *
 * These strings are a **stable API surface** — consumers may compare, store,
 * or allowlist them across releases.
 *
 * ### What is excluded
 * Recovery warnings (unclosed tags, unknown style properties, bad attribute
 * values) and fatal errors are **not** included — those are malformed-input
 * or author-error signals, not scope gaps. An empty set does **not** mean
 * "no issues at all"; call [ParseResult.issues] directly for the full list.
 *
 * ### Usage
 * ```kotlin
 * val result = parse(xml)
 * val unsupported = result.unsupportedFeatures()
 * if (unsupported.isNotEmpty()) {
 *     logger.warn("Asset uses unsupported features: $unsupported")
 * }
 * ```
 */
fun ParseResult.unsupportedFeatures(): Set<String> = issues.mapNotNullTo(mutableSetOf(), ::featureOf)

/**
 * Classifies a single [SvgIssue] as a scope-gap feature identifier, or
 * returns `null` if the issue is not a scope-gap (e.g. it is a bad-value
 * warning or a fatal error).
 */
private fun featureOf(issue: SvgIssue): String? {
    val msg = issue.message
    return when {
        msg.startsWith(NESTED_SVG_PREFIX) -> {
            "element:svg-nested"
        }

        msg.startsWith(UNKNOWN_ELEMENT_PREFIX) -> {
            val tag =
                msg
                    .substringAfter('<')
                    .substringBefore('>')
                    .substringBefore(' ')
                    .trim()
            if (tag == "svg") "element:svg-nested" else "element:$tag"
        }

        msg.startsWith(URL_FALLBACK_PREFIX) && msg.endsWith(URL_FALLBACK_SUFFIX) -> {
            "paint:url-fallback"
        }

        else -> {
            null
        }
    }
}
