package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.VectorEffect
import kotlinx.collections.immutable.toPersistentList

/**
 * Receiver scope of the `style { ... }` builder block: accumulates a
 * single [Style] as the context setters ([fill], [stroke], ...) fold
 * their argument into [current]. Each setter overwrites its field, so
 * the last write to a given field wins.
 */
@VektorDsl
public class StyleScope internal constructor() {
    internal var current: Style = Style()
}

/**
 * Build a [Style] declaratively: `style { fill(red); strokeWidth(2f) }`.
 * Every field the [block] does not set stays `null` (unset), matching
 * the `Style()` "nothing specified" baseline.
 *
 * Instantiates a [StyleScope], runs [block] against it, and returns
 * `scope.current`. An empty block yields `Style()`.
 */
public fun style(block: context(StyleScope) () -> Unit): Style {
    val scope = StyleScope()
    with(receiver = scope) { block() }
    return scope.current
}

/**
 * Sets `fill` to an arbitrary [paint] — a flat colour ([Paint.Solid]), a
 * `url(#id)` paint-server reference ([Paint.Ref]), or [Paint.None] for an
 * explicitly unpainted interior. Last write to `fill` wins.
 *
 * For the common flat-colour case prefer the [Color] overload
 * (`fill(rgb(255, 0, 0))`), which wraps the colour for you.
 *
 * **Gotcha:** leaving `fill` unset is not the same as `fill(Paint.None)`.
 * Unset means "inherit", and resolves to solid black at the cascade root;
 * [Paint.None] actively suppresses the fill on this element and its heirs.
 */
context(scope: StyleScope)
public fun fill(paint: Paint) {
    scope.current = scope.current.copy(fill = paint)
}

/**
 * Sets `fill` to a solid [color] (`Paint.Solid(color)`). Auto-wraps the
 * [Color] into [Paint.Solid]; last write to `fill` wins.
 *
 * **Footgun:** `rgb`, `rgba`, `hex`, and `color` are helper functions that
 * return a [Color] value — pass that value into this setter:
 * `fill(rgb(255, 0, 0))`, `fill(hex("#3498db"))`.
 * A bare `rgb(255, 0, 0)` without a wrapping call discards the returned
 * [Color]; `fill` stays `null`.
 */
context(scope: StyleScope)
public fun fill(color: Color) {
    scope.current = scope.current.copy(fill = Paint.Solid(color = color))
}

/**
 * Sets `stroke` to an arbitrary [paint] — a flat colour ([Paint.Solid]), a
 * `url(#id)` paint-server reference ([Paint.Ref]), or [Paint.None] for an
 * unstroked outline. Last write to `stroke` wins.
 *
 * For the common flat-colour case prefer the [Color] overload
 * (`stroke(rgb(0, 0, 0))`), which wraps the colour for you.
 *
 * **Gotcha:** a stroke paint alone does not draw a visible outline — the
 * initial `stroke-width` is `1` user unit, so pair this with
 * [strokeWidth] whenever the shape is scaled.
 */
context(scope: StyleScope)
public fun stroke(paint: Paint) {
    scope.current = scope.current.copy(stroke = paint)
}

/**
 * Sets `stroke` to a solid [color] (`Paint.Solid(color)`). Auto-wraps the
 * [Color] into [Paint.Solid]; last write to `stroke` wins.
 *
 * **Footgun:** `rgb`, `rgba`, `hex`, and `color` helpers return a [Color]
 * value — pass it into this setter: `stroke(rgb(0, 0, 0))`.
 * A bare helper call without wrapping discards the value; `stroke` stays `null`.
 */
context(scope: StyleScope)
public fun stroke(color: Color) {
    scope.current = scope.current.copy(stroke = Paint.Solid(color = color))
}

/**
 * Sets `stroke-width` to [value], in user units. Last write wins.
 *
 * Unset inherits, resolving to `1` at the cascade root. The width is
 * measured in the element's own user space, so an ancestor `transform`
 * that scales the shape scales the stroke with it.
 */
context(scope: StyleScope)
public fun strokeWidth(value: Float) {
    scope.current = scope.current.copy(strokeWidth = value)
}

/**
 * Sets `stroke-linecap` — the shape drawn at each open subpath endpoint.
 * Last write wins; unset inherits, resolving to [StrokeLineCap.Butt].
 *
 * [StrokeLineCap.Round] and [StrokeLineCap.Square] extend the drawn
 * outline half a stroke width past the endpoint, so they enlarge the
 * shape's painted bounds.
 */
context(scope: StyleScope)
public fun strokeLineCap(value: StrokeLineCap) {
    scope.current = scope.current.copy(strokeLineCap = value)
}

/**
 * Sets `stroke-linejoin` — the shape drawn where two stroked segments
 * meet. Last write wins; unset inherits, resolving to
 * [StrokeLineJoin.Miter].
 *
 * With [StrokeLineJoin.Miter], sharp corners are cut back to a bevel once
 * they exceed [strokeMiterLimit].
 */
context(scope: StyleScope)
public fun strokeLineJoin(value: StrokeLineJoin) {
    scope.current = scope.current.copy(strokeLineJoin = value)
}

/**
 * Sets `stroke-miterlimit` — the ratio of miter length to stroke width
 * beyond which a [StrokeLineJoin.Miter] corner degrades to a bevel.
 * Last write wins; unset inherits, resolving to `4`.
 *
 * Only meaningful together with [StrokeLineJoin.Miter]; it is ignored for
 * round and bevel joins.
 */
context(scope: StyleScope)
public fun strokeMiterLimit(value: Float) {
    scope.current = scope.current.copy(strokeMiterLimit = value)
}

/**
 * Sets `strokeDashArray` from a vararg of floats, collecting them into an
 * immutable persistent list. Last write wins.
 */
context(scope: StyleScope)
public fun strokeDashArray(vararg values: Float) {
    scope.current = scope.current.copy(strokeDashArray = values.toList().toPersistentList())
}

/**
 * Sets `stroke-dashoffset` — how far into the dash pattern the first dash
 * starts, in user units. Last write wins; unset inherits, resolving to `0`.
 *
 * Has no visible effect unless [strokeDashArray] is also set. Animating
 * this value is the usual "draw the outline" trick.
 */
context(scope: StyleScope)
public fun strokeDashOffset(value: Float) {
    scope.current = scope.current.copy(strokeDashOffset = value)
}

/**
 * Sets `fill-opacity` — an alpha multiplier applied to the fill paint
 * alone. Last write wins; unset inherits, resolving to `1`.
 *
 * This composes with, rather than replaces, the alpha already carried by
 * the fill [Color] and by [opacity]. Use it to fade an interior while
 * leaving the outline solid.
 */
context(scope: StyleScope)
public fun fillOpacity(value: Float) {
    scope.current = scope.current.copy(fillOpacity = value)
}

/**
 * Sets `stroke-opacity` — an alpha multiplier applied to the stroke paint
 * alone. Last write wins; unset inherits, resolving to `1`.
 *
 * The stroke counterpart of [fillOpacity]; it likewise composes with the
 * stroke colour's own alpha and with [opacity].
 */
context(scope: StyleScope)
public fun strokeOpacity(value: Float) {
    scope.current = scope.current.copy(strokeOpacity = value)
}

/**
 * Sets `opacity` — an alpha multiplier applied to the element's fully
 * rendered output. Last write wins; unset resolves to `1`.
 *
 * **Gotcha:** this is not the same as setting [fillOpacity] and
 * [strokeOpacity] together. Group opacity composites the element (or the
 * whole group subtree) to an offscreen layer first, so overlapping
 * children fade as one image instead of showing through each other.
 */
context(scope: StyleScope)
public fun opacity(value: Float) {
    scope.current = scope.current.copy(opacity = value)
}

/**
 * Sets `fill-rule` — the winding rule deciding which regions of a
 * self-intersecting path count as interior. Last write wins; unset
 * inherits, resolving to [FillRule.NonZero].
 *
 * Choose [FillRule.EvenOdd] for the classic "hole punched by an inner
 * subpath regardless of its direction" behaviour. For `<clipPath>`
 * children the analogous knob is [clipRule], not this one.
 */
context(scope: StyleScope)
public fun fillRule(value: FillRule) {
    scope.current = scope.current.copy(fillRule = value)
}

/**
 * Sets the CSS `color` property to [value]. Used for text/currentColor
 * inheritance; last write wins.
 *
 * **Footgun:** `rgb`, `rgba`, `hex`, and the top-level `color(css: String)`
 * helper all return a [Color] value — pass that value in here:
 * `color(color("red"))`, `color(rgb(255, 0, 0))`.
 * A bare `color("red")` call inside a `style { }` block binds the top-level
 * string helper, not this setter; the returned [Color] is silently discarded
 * and the `color` field stays `null`.
 */
context(scope: StyleScope)
public fun color(value: Color) {
    scope.current = scope.current.copy(color = value)
}

/**
 * Sets `clip-path` to the `url(#id)` reference [value] (the bare id).
 *
 * The DSL setter still takes a `String` id — every call site references
 * a `<clipPath>` element by id, the only form GREEN-implemented today —
 * and wraps it as [ClipPathValue.Ref] now that [Style.clipPath] is a
 * [ClipPathValue]. CSS `<basic-shape>` clip-paths have no
 * builder setter yet; add one when the shapes land.
 */
context(scope: StyleScope)
public fun clipPath(value: String) {
    scope.current = scope.current.copy(clipPath = ClipPathValue.Ref(id = value))
}

/**
 * Sets `clip-rule` — the winding rule used when the element is a child of
 * a `<clipPath>` and its geometry is interpreted as a clip region. Last
 * write wins; unset inherits, resolving to [FillRule.NonZero].
 *
 * **Gotcha:** this applies to the shapes *inside* a `clipPath { ... }`,
 * not to the element being clipped. Setting it on a normally painted
 * shape has no effect — that shape wants [fillRule].
 */
context(scope: StyleScope)
public fun clipRule(value: FillRule) {
    scope.current = scope.current.copy(clipRule = value)
}

/**
 * Sets `filter` to the `url(#id)` reference [value] (the bare id).
 *
 * The DSL setter still takes a `String` id — every call site references a
 * `<filter>` element by id — and wraps it as [FilterValue.Ref] now that
 * [Style.filter] is a [FilterValue]. Inline CSS filter
 * functions ([FilterValue.Inline]) have no builder setter yet; add one when
 * the desugar lands.
 */
context(scope: StyleScope)
public fun filter(value: String) {
    scope.current = scope.current.copy(filter = FilterValue.Ref(id = value))
}

/**
 * Sets `font-family` to the face name [value]. Last write wins; unset
 * inherits, resolving to the platform's default face.
 *
 * **Gotcha:** unlike the other text properties this one has no portable
 * non-null initial value — "unset" genuinely means "whatever the host
 * platform picks", which differs across the JVM, Android, iOS, and the
 * browser. Name a face explicitly whenever the rendering must match
 * across targets.
 */
context(scope: StyleScope)
public fun fontFamily(value: String) {
    scope.current = scope.current.copy(fontFamily = value)
}

/**
 * Sets `font-size` to [value], in user units. Last write wins; unset
 * inherits, resolving to `16`.
 *
 * This is also the reference length for `em` units elsewhere in the
 * document, so changing it on a group shifts every `em`-relative length
 * resolved beneath it.
 */
context(scope: StyleScope)
public fun fontSize(value: Float) {
    scope.current = scope.current.copy(fontSize = value)
}

/**
 * Sets `font-weight` to the numeric CSS weight [value] (`100`-`900`,
 * where `400` is regular and `700` is bold). Last write wins; unset
 * inherits, resolving to `400`.
 *
 * The keyword forms (`bold`, `normal`, `bolder`, `lighter`) belong to the
 * SVG/CSS source syntax; the DSL takes the resolved number directly.
 */
context(scope: StyleScope)
public fun fontWeight(value: Int) {
    scope.current = scope.current.copy(fontWeight = value)
}

/**
 * Sets `font-style` — upright or slanted text. Last write wins; unset
 * inherits, resolving to [FontStyle.NORMAL].
 *
 * SVG's `oblique` keyword lowers to [FontStyle.ITALIC]; there is no
 * separate synthesised-slant mode.
 */
context(scope: StyleScope)
public fun fontStyle(value: FontStyle) {
    scope.current = scope.current.copy(fontStyle = value)
}

/**
 * Sets `text-anchor` — how a text chunk is positioned horizontally
 * relative to its own `x`. Last write wins; unset inherits, resolving to
 * [TextAnchor.START].
 *
 * This moves the glyphs around the anchor point rather than moving the
 * anchor, so it is the usual way to centre ([TextAnchor.MIDDLE]) or
 * right-align ([TextAnchor.END]) a label on a fixed coordinate.
 */
context(scope: StyleScope)
public fun textAnchor(value: TextAnchor) {
    scope.current = scope.current.copy(textAnchor = value)
}

/**
 * Sets `paint-order` from a vararg of [PaintOrderSlot]s — the sequence in
 * which the shape's fill, stroke, and markers are painted — collecting them
 * into an immutable persistent list. Last write wins; unset inherits,
 * resolving to the canonical `FILL, STROKE, MARKERS` order.
 */
context(scope: StyleScope)
public fun paintOrder(vararg slots: PaintOrderSlot) {
    scope.current = scope.current.copy(paintOrder = slots.toList().toPersistentList())
}

/**
 * Sets `vector-effect` — a coordinate effect that decouples part of the
 * element's rendering from the current transform. Last write wins; unset
 * resolves to [VectorEffect.None].
 */
context(scope: StyleScope)
public fun vectorEffect(value: VectorEffect) {
    scope.current = scope.current.copy(vectorEffect = value)
}
