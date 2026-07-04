package com.parsleyj.vektor.core.style

/**
 * The `writing-mode` property (issue #205, TXT-12): the block-flow
 * direction of `<text>` layout. **Inherited.** Initial: [HORIZONTAL_TB].
 *
 * The SVG 1.1 legacy keywords fold onto the CSS values at parse time:
 * `lr`/`lr-tb`/`rl`/`rl-tb` → [HORIZONTAL_TB] (inline direction is the
 * separate `direction` property), `tb`/`tb-rl` → [VERTICAL_RL].
 * Applies to `<text>` elements only — a tspan-level value changes
 * nothing mid-element (SVG 1.1 §10.7.2).
 */
enum class WritingMode {
    /** Horizontal lines, top-to-bottom block flow (the initial). */
    HORIZONTAL_TB,

    /** Vertical lines, right-to-left block flow (`vertical-rl`, `tb`, `tb-rl`). */
    VERTICAL_RL,

    /** Vertical lines, left-to-right block flow (`vertical-lr`). */
    VERTICAL_LR,
}
