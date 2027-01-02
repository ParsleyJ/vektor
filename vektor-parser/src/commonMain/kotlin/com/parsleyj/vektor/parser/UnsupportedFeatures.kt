package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.SvgIssue

/**
 * Probes a parsed asset against VeKTor's supported scope, answering
 * "which SVG features in this document are not yet supported?"
 *
 * This is the entry point for user story 43 (validate an asset library
 * before shipping). It lives on [ParseResult] rather than [SvgDocument]
 * because scope-gap issues are recorded on the parse result; `vektor-core`
 * cannot depend on `vektor-parser`.
 *
 * Returns the distinct [SvgIssue.unsupportedFeature] names of [ParseResult.issues],
 * in the order of the issues: stable `category:name` strings. The message text plays
 * no part. An empty set means that no element was skipped as unsupported in the places
 * where the field is set. It does not promise that everything is drawn, see below.
 *
 * ### Stable feature vocabulary
 * - `"element:<tag>"` — an unsupported or unknown SVG element by tag name
 *   (e.g. `"element:foreignObject"`). A tag name longer than
 *   60 characters is abbreviated, as it is in the issue message.
 *
 * These strings are a **stable API surface** — consumers may compare, store,
 * or allowlist them across releases.
 *
 * ### What is excluded
 * Recovery issues (unclosed tags, bad attribute values) and fatal errors are
 * **not** included — those are malformed-input or author-error signals, not scope
 * gaps. Unknown filter primitives, unknown children of text elements, unknown CSS
 * filter functions and unknown style properties are reported as issues, but have no
 * feature name and are not included either. An empty set does **not** mean
 * "no issues at all"; call [ParseResult.issues] directly for the full list.
 *
 * ### Usage
 * ```kotlin
 * val result = VektorParser.parse(xml)
 * val unsupported = result.unsupportedFeatures()
 * if (unsupported.isNotEmpty()) {
 *     logger.warn("Asset uses unsupported features: $unsupported")
 * }
 * ```
 */
public fun ParseResult.unsupportedFeatures(): Set<String> =
    issues.mapNotNullTo(destination = mutableSetOf()) {
        it.unsupportedFeature
    }
