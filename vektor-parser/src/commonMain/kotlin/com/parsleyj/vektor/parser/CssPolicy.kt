package com.parsleyj.vektor.parser

/**
 * How [parse] handles author CSS carried in `<style>` blocks.
 *
 * Author CSS is resolved into each node's own [com.parsleyj.vektor.core.style.Style]
 * DURING parsing, so the downstream model and render pipeline stay unaware of
 * selectors — they only ever see resolved styles.
 *
 * * [None] — no CSS processing at all. `<style>` blocks are dropped like any
 *   other unsupported element (an `Info` issue is recorded). This is the
 *   default and reproduces the historical parser contract byte-for-byte.
 * * [Inline] — inline `<style>` blocks are parsed and their rules matched and
 *   cascaded into each element's resolved style. External stylesheets
 *   (`<?xml-stylesheet?>`, `@import`) are out of scope.
 */
enum class CssPolicy {
    /** No CSS processing; `<style>` is dropped (records an `Info` issue). Default. */
    None,

    /** Process inline `<style>` blocks: match selectors and cascade into resolved styles. */
    Inline,
}
