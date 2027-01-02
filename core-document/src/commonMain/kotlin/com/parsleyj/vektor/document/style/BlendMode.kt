package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The Porter-Duff/CSS blending operator used to composite an element
 * against the backdrop already painted beneath it (`mix-blend-mode`).
 *
 * **CSS-only.** Unlike most SVG paint properties, `mix-blend-mode` is a
 * pure CSS property — it has NO presentation-attribute form. It takes
 * effect only via a `style=""` declaration or a CSS stylesheet rule; a
 * bare `mix-blend-mode="multiply"` attribute is NOT honoured (it is
 * skipped by the presentation-attribute surface). See
 * [com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.MIX_BLEND_MODE].
 *
 * **NOT inherited.** Only the element's own authored value applies; the
 * cascade resolves it own-only (the [BaselineShift]/`transform-origin`
 * precedent), and it is NOT seeded in [Style.INITIAL]. The resolved
 * boundary ([ResolvedStyle.mixBlendMode]) defaults `null` → [Normal].
 *
 * Initial value: [Normal] (plain source-over alpha compositing — no
 * blending).
 *
 * **Note — non-separable modes:** the four non-separable HSL modes
 * ([Hue], [Saturation], [Color], [Luminosity]) mix whole-pixel HSL
 * components rather than per-channel, and their rendered result may
 * DIVERGE across backends (skiko vs. Android `RenderEffect`); the
 * separable modes ([Multiply] … [Exclusion]) are portable.
 *
 * @see SvgInitialValues.MIX_BLEND_MODE
 * @see ResolvedStyle.mixBlendMode
 */
public enum class BlendMode {
    /** Plain source-over alpha compositing — no blending. The initial value. */
    Normal,

    /** Multiply backdrop and source channels (darkening). */
    Multiply,

    /** Inverse-multiply (screen) the channels (lightening). */
    Screen,

    /** [Multiply] on dark backdrop, [Screen] on light backdrop. */
    Overlay,

    /** Per-channel minimum of backdrop and source. */
    Darken,

    /** Per-channel maximum of backdrop and source. */
    Lighten,

    /** Brighten the backdrop to reflect the source. */
    ColorDodge,

    /** Darken the backdrop to reflect the source. */
    ColorBurn,

    /** [Multiply]/[Screen] keyed on the SOURCE channel ([Overlay] with operands swapped). */
    HardLight,

    /** A softer [HardLight]. */
    SoftLight,

    /** Absolute per-channel difference of backdrop and source. */
    Difference,

    /** Like [Difference] but with lower contrast. */
    Exclusion,

    /** Non-separable: source hue, backdrop saturation and luminosity. */
    Hue,

    /** Non-separable: source saturation, backdrop hue and luminosity. */
    Saturation,

    /** Non-separable: source hue and saturation, backdrop luminosity. */
    Color,

    /** Non-separable: source luminosity, backdrop hue and saturation. */
    Luminosity,
}
