package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.paint.Color

/** Largest value of an 8-bit colour channel, the divisor that normalises channels to `[0, 1]`. */
private const val CHANNEL_MAX: Float = 255f

/** Leading marker of a hex colour string. */
private const val HEX_PREFIX: String = "#"

/**
 * Constructs an opaque [Color.Resolved] from 0..255 integer RGB channels.
 *
 * Channels are divided by 255 to normalise them to the `[0, 1]` range
 * required by [Color.Resolved]. Alpha is always 1 (fully opaque).
 * For a transparent variant see [rgba].
 */
public fun rgb(
    r: Int,
    g: Int,
    b: Int,
): Color.Resolved = Color.Resolved(r = r / CHANNEL_MAX, g = g / CHANNEL_MAX, b = b / CHANNEL_MAX, a = 1f)

/**
 * Constructs a [Color.Resolved] from 0..255 integer RGB channels and a 0..1 alpha.
 *
 * RGB channels are divided by 255; alpha is taken as-is in the `[0, 1]` range.
 * For a fully opaque shorthand see [rgb].
 */
public fun rgba(
    r: Int,
    g: Int,
    b: Int,
    a: Float,
): Color.Resolved = Color.Resolved(r = r / CHANNEL_MAX, g = g / CHANNEL_MAX, b = b / CHANNEL_MAX, a = a)

/**
 * Parses a hex color string, tolerating a missing leading `#`.
 *
 * Accepts `#rgb`, `#rrggbb` (and their `#rgba`/`#rrggbbaa` variants), as well
 * as the bare forms without the leading `#` (e.g. `"f00"`, `"ff0000"`).
 * Delegates to [Color.parse] after prepending `#` when absent.
 *
 * Throws [IllegalArgumentException] if the value cannot be parsed.
 */
public fun hex(value: String): Color =
    requireNotNull(
        value =
            Color.parse(
                input =
                    if (value.startsWith(prefix = HEX_PREFIX)) {
                        value
                    } else {
                        HEX_PREFIX + value
                    },
            ),
    ) {
        "not a valid hex color: $value"
    }

/**
 * Parses any CSS Level-3 color string via [Color.parse].
 *
 * Accepts named colors (`"red"`), `rgb()`/`rgba()`, `hsl()`/`hsla()`, hex
 * strings, and the `"currentColor"` keyword (returns [Color.CurrentColor]).
 * Keyword matching is case-insensitive; surrounding whitespace is ignored.
 *
 * Throws [IllegalArgumentException] on unparseable input — use [Color.parse]
 * directly if you need a nullable result instead.
 */
public fun color(css: String): Color =
    requireNotNull(value = Color.parse(input = css)) { "not a valid CSS color: $css" }
