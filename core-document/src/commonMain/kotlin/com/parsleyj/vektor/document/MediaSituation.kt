package com.parsleyj.vektor.document

/**
 * What the media conditions in a file are checked against: those of `@media` rules and of the `media`
 * attribute of `<style>`. The default is a screen in light mode with the size of the drawing.
 *
 * They are checked once, while the file is parsed, and the document keeps only the result. For another
 * situation, parse the file again:
 *
 * ```kotlin
 * val light = VektorParser.parse(xml).doc
 * val dark = VektorParser.parse(xml, css = CssPolicy.Inline(media = MediaSituation(isDark = true))).doc
 * ```
 *
 * An SVG file that the drawing shows as an `<image>` is always read with the default situation.
 *
 * The conditions that can be checked are the media types, `width` and `height` with their `min-` and `max-`
 * forms, `orientation` and `prefers-color-scheme`, combined with `not`, `only`, `and` and commas. The rules
 * under any other condition are skipped, with a `Warning` issue.
 *
 * @property isPrint whether the drawing is for paper, `@media print`, and not for a screen, `@media screen`.
 * @property isDark whether `prefers-color-scheme` is `dark`, and not `light`.
 * @property width the width in user units (CSS pixels), zero or more. `null` stands for that of the drawing:
 *   from the `width` and `height` of its root `<svg>`, else from its `viewBox`. A file with neither has no
 *   width, so a condition about it can't be checked.
 * @property height the height, as [width].
 * @throws IllegalArgumentException when [width] or [height] is negative or not a number.
 */
public data class MediaSituation(
    val isPrint: Boolean = false,
    val isDark: Boolean = false,
    val width: Float? = null,
    val height: Float? = null,
) {
    init {
        require(value = width == null || width >= 0f) { "width must be zero or more, was $width" }
        require(value = height == null || height >= 0f) { "height must be zero or more, was $height" }
    }
}
