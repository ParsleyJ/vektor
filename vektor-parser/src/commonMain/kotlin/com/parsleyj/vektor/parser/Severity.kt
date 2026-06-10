package com.parsleyj.vektor.parser

/**
 * Severity of an issue surfaced by [parse].
 *
 * Ordered informational → fatal. `strict = true` mode throws on any
 * [Error] issue; [Warning] and [Info] are recorded in the
 * [ParseResult.issues] list but never raise.
 */
enum class Severity { Info, Warning, Error }
