package com.parsleyj.vektor.document.style

/**
 * The `baseline-shift` presentation attribute: a vertical offset applied to an
 * element's text baseline relative to its parent's baseline.
 *
 * A sum type is used because [Sub], [Super], and [Percentage] are font-relative
 * — their user-unit magnitude cannot be determined until the element's computed
 * `font-size` is known at layout time. Only [Length] carries a pre-resolved
 * user-unit scalar; it is the sole arm that can be emitted from the parser
 * without further font-size context.
 *
 * Positive shift = upward (superscript direction); negative = downward
 * (subscript direction). The initial value is [Baseline] (no shift).
 *
 * **Gotcha:** `baseline-shift` is NOT inherited. Each element's own authored
 * value is the only input to the cascade; parent values do not propagate to
 * children. Cumulative nesting effects come from the explicit accumulation
 * walk in `TextFlattening`, not from the cascade.
 *
 * @see com.parsleyj.vektor.scene.projection.ResolvedTextRun.baselineShift
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.BASELINE_SHIFT
 */
public sealed interface BaselineShift {
    /**
     * No shift — the element's baseline aligns with its parent's.
     *
     * This is the SVG initial value for `baseline-shift`. When encountered
     * during accumulation, it contributes `0` to the running shift total;
     * it does NOT reset a previously accumulated shift from an ancestor.
     */
    public data object Baseline : BaselineShift

    /**
     * Shift to the subscript baseline (downward).
     *
     * The exact user-unit offset is `−SUB_FRACTION × fontSize` of the
     * declaring element, resolved at layout time. The fraction is
     * approximately 1/3 em, SSIM-tuned.
     */
    public data object Sub : BaselineShift

    /**
     * Shift to the superscript baseline (upward).
     *
     * The exact user-unit offset is `+SUPER_FRACTION × fontSize` of the
     * declaring element, resolved at layout time. The fraction is
     * approximately 1/3 em, SSIM-tuned.
     */
    public data object Super : BaselineShift

    /**
     * An explicit `<length>` raise in user units (positive = upward).
     *
     * Unlike [Sub], [Super], and [Percentage], this arm carries an
     * already-resolved user-unit scalar and requires no further font-size
     * context at layout time.
     *
     * @property userUnits the vertical raise in user units; negative shifts downward.
     */
    public data class Length(
        val userUnits: Float,
    ) : BaselineShift

    /**
     * A `<percentage>` raise expressed as a fraction of the element's own
     * `font-size` (positive = upward).
     *
     * Resolution: `fraction × fontSize` at layout time. A value of `0.5f`
     * represents `50%` (raise by half the em square); `−0.25f` represents `−25%`.
     *
     * **Gotcha:** [fraction] is the raw CSS percentage divided by 100 — the
     * parser stores `50%` as `0.5f`, not `50f`.
     *
     * @property fraction the percentage as a decimal fraction (e.g. `0.5` for 50%).
     */
    public data class Percentage(
        val fraction: Float,
    ) : BaselineShift
}
