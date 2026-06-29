package com.parsleyj.vektor.parser

/**
 * How [parse] handles author CSS carried in `<style>` blocks.
 *
 * Author CSS is resolved into each node's own [com.parsleyj.vektor.core.style.Style]
 * during parsing, so the downstream model and render pipeline stay unaware of
 * selectors — they only ever see resolved styles.
 *
 * * [None] — no CSS processing at all. `<style>` blocks are dropped like any
 *   other unsupported element (an `Info` issue is recorded). Output is
 *   byte-identical to the pre-STR-1 parser. Use as an explicit opt-out when
 *   the document is known not to carry author CSS.
 * * [Inline] — inline `<style>` blocks are parsed and their rules matched and
 *   cascaded into each element's resolved style at parse time. External
 *   stylesheets (`<?xml-stylesheet?>`, `@import`) are out of scope. This is
 *   the default (since STR-1), matching AndroidSVG/browser behavior.
 */
enum class CssPolicy {
    /** No CSS processing; `<style>` is dropped (records an `Info` issue). Explicit opt-out from STR-1 default. */
    None,

    /** Process inline `<style>` blocks: match selectors and cascade into resolved styles. Default since STR-1. */
    Inline,
}
