package com.parsleyj.vektor.core.style

/**
 * The `dominant-baseline` property (issue #195, TXT-9): which font baseline
 * the pen's `y` anchors. **Inherited.** Initial: [AUTO] (the alphabetic
 * baseline in horizontal writing).
 *
 * The renderer approximates the named baselines from the measured layout's
 * ascent/descent (Compose exposes no full baseline table — a documented
 * approximation, see the render seam).
 */
enum class DominantBaseline {
    /** The writing-system default — alphabetic for horizontal text. */
    AUTO,

    /** Use the same baseline the parent uses (approximated as AUTO). */
    USE_SCRIPT,

    /** No baseline shift relative to the parent (approximated as AUTO). */
    NO_CHANGE,

    /** Reset to the parent's baseline table size (approximated as AUTO). */
    RESET_SIZE,

    /** The ideographic (CJK bottom) baseline. */
    IDEOGRAPHIC,

    /** The alphabetic baseline (the Latin default). */
    ALPHABETIC,

    /** The hanging (Indic top) baseline. */
    HANGING,

    /** The mathematical baseline (≈ centre of the math axis). */
    MATHEMATICAL,

    /** Centred on the em box (SVG 1.1 `central`). */
    CENTRAL,

    /** Centred on the x-height (`middle`). */
    MIDDLE,

    /** The top edge of the em box (`text-before-edge` / CSS `text-top`). */
    TEXT_BEFORE_EDGE,

    /** The bottom edge of the em box (`text-after-edge` / CSS `text-bottom`). */
    TEXT_AFTER_EDGE,
}

/**
 * The `alignment-baseline` property (issue #195, TXT-9): which baseline of
 * THIS run aligns to the parent's dominant baseline. **Not inherited.**
 * Initial: [BASELINE] (align to the parent's dominant baseline as-is).
 */
enum class AlignmentBaseline {
    /** Align this run's dominant baseline to the parent's (the default). */
    BASELINE,

    /** Align to the parent's text-before-edge. */
    BEFORE_EDGE,

    /** Align to the parent's text-top. */
    TEXT_BEFORE_EDGE,

    /** Centre on the parent's x-height (`middle`). */
    MIDDLE,

    /** Centre on the parent's em box (`central`). */
    CENTRAL,

    /** Align to the parent's text-after-edge. */
    AFTER_EDGE,

    /** Align to the parent's text-bottom. */
    TEXT_AFTER_EDGE,

    /** Align this run's ideographic baseline. */
    IDEOGRAPHIC,

    /** Align this run's alphabetic baseline. */
    ALPHABETIC,

    /** Align this run's hanging baseline. */
    HANGING,

    /** Align this run's mathematical baseline. */
    MATHEMATICAL,
}

/**
 * The `lengthAdjust` attribute of `<text>`/`<tspan>` (issue #200, TXT-10):
 * how the delta between the natural advance and an authored `textLength`
 * is absorbed.
 */
enum class LengthAdjust {
    /** Distribute the delta between glyphs (the lacuna). */
    SPACING,

    /** Additionally scale each glyph horizontally. */
    SPACING_AND_GLYPHS,
}
