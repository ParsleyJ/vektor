package com.parsleyj.vektor.document.style

/**
 * The authored value of the `mask` presentation property on a stylable
 * element — either a reference to a `<mask>` element or the explicit
 * `none` keyword.
 *
 * **Null vs [None] distinction:** `null` on [Style.mask] means UNSET —
 * the property was never authored on this element and the effective value
 * is inherited from the cascade (which for `mask` is a non-inherited
 * property, so unset → no mask). [None] means `mask:none` was EXPLICITLY
 * authored, which actively defeats any value that might otherwise cascade
 * in from a CSS rule at lower specificity. The projection treats both
 * `null` and [None] as "no mask applies", but the cascade must preserve
 * the distinction.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * @see Style.mask
 */
public sealed interface MaskValue {
    /**
     * `url(#id)`: reference the `<mask>` element whose SVG string id
     * matches the bare fragment [id] (without `#`).
     *
     * The projection resolves [id] via the document's mask index; a
     * missing or wrong-type id yields no-mask (lenient, no issue emitted).
     */
    public data class Ref(
        /** The bare SVG id fragment (no leading `#`). */
        val id: String,
    ) : MaskValue

    /**
     * `mask:none` authored explicitly: no mask applies, AND any `mask`
     * value that would otherwise have cascaded in from a CSS rule is
     * suppressed. Distinct from a `null` [Style.mask], which simply means
     * the property was never authored on this element.
     */
    public data object None : MaskValue
}
