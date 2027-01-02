package com.parsleyj.vektor.document

import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic

/**
 * How [com.parsleyj.vektor.parse.VektorParser.parse] handles author CSS carried in `<style>` blocks.
 *
 * Author CSS is resolved into each node's own [com.parsleyj.vektor.document.style.Style]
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
 *
 * Media conditions, such as those of `@media` rules, are checked against a screen in light mode with the
 * size of the drawing, or against the [MediaSituation] given to `CssPolicy.Inline(media = …)`.
 *
 * To know whether a policy reads CSS, compare it with [None]: there are many that do.
 */
@ConsistentCopyVisibility
public data class CssPolicy private constructor(
    internal val media: MediaSituation?,
) {
    /** The media situation the CSS is checked against, or `null` under [None]. */
    @InternalVektorApi
    public fun mediaOrNull(): MediaSituation? = media

    /** The two policies, and the way to the second one for another [MediaSituation]. */
    public companion object {
        /** No CSS processing; `<style>` is dropped (records an `Info` issue). */
        @JvmField
        public val None: CssPolicy = CssPolicy(media = null)

        /** Process inline `<style>` blocks: match selectors and cascade into resolved styles. The default. */
        @JvmField
        public val Inline: CssPolicy = CssPolicy(media = MediaSituation())

        /** As the constant [Inline], with media conditions checked against [media]. */
        @JvmStatic
        @Suppress("ktlint:standard:function-naming")
        public fun Inline(media: MediaSituation): CssPolicy = CssPolicy(media = media)
    }
}
