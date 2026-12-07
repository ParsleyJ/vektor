package com.parsleyj.vektor.parser

/**
 * How [com.parsleyj.vektor.VektorParser.parse] handles author CSS carried in `<style>` blocks.
 *
 * Author CSS is resolved into each node's own [com.parsleyj.vektor.core.style.Style]
 * during parsing, so the downstream model and render pipeline stay unaware of
 * selectors — they only ever see resolved styles.
 *
 * * [None] — no CSS processing at all. `<style>` blocks are dropped like any
 *   other unsupported element (an `Info` issue is recorded). Use as an
 *   explicit opt-out when the document is known not to carry author CSS.
 * * [Inline] — inline `<style>` blocks are parsed and their rules matched and
 *   cascaded into each element's resolved style at parse time. External
 *   stylesheets (`<?xml-stylesheet?>`, `@import`) are out of scope. This is
 *   the default, matching AndroidSVG/browser behavior.
 */
public enum class CssPolicy {
    /** No CSS processing; `<style>` is dropped (records an `Info` issue). */
    None,

    /** Process inline `<style>` blocks: match selectors and cascade into resolved styles. The default. */
    Inline,
}
