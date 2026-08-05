// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for every setter below (same limitation handled in
// BuildDsl.kt).
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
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
    with(scope) { block() }
    return scope.current
}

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
    scope.current = scope.current.copy(fill = Paint.Solid(color))
}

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
    scope.current = scope.current.copy(stroke = Paint.Solid(color))
}

context(scope: StyleScope)
public fun strokeWidth(value: Float) {
    scope.current = scope.current.copy(strokeWidth = value)
}

context(scope: StyleScope)
public fun strokeLineCap(value: StrokeLineCap) {
    scope.current = scope.current.copy(strokeLineCap = value)
}

context(scope: StyleScope)
public fun strokeLineJoin(value: StrokeLineJoin) {
    scope.current = scope.current.copy(strokeLineJoin = value)
}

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

context(scope: StyleScope)
public fun strokeDashOffset(value: Float) {
    scope.current = scope.current.copy(strokeDashOffset = value)
}

context(scope: StyleScope)
public fun fillOpacity(value: Float) {
    scope.current = scope.current.copy(fillOpacity = value)
}

context(scope: StyleScope)
public fun strokeOpacity(value: Float) {
    scope.current = scope.current.copy(strokeOpacity = value)
}

context(scope: StyleScope)
public fun opacity(value: Float) {
    scope.current = scope.current.copy(opacity = value)
}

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
 * [ClipPathValue] (issue #168). CSS `<basic-shape>` clip-paths have no
 * builder setter yet; add one when the shapes land.
 */
context(scope: StyleScope)
public fun clipPath(value: String) {
    scope.current = scope.current.copy(clipPath = ClipPathValue.Ref(value))
}

context(scope: StyleScope)
public fun clipRule(value: FillRule) {
    scope.current = scope.current.copy(clipRule = value)
}

/**
 * Sets `filter` to the `url(#id)` reference [value] (the bare id).
 *
 * The DSL setter still takes a `String` id — every call site references a
 * `<filter>` element by id — and wraps it as [FilterValue.Ref] now that
 * [Style.filter] is a [FilterValue] (issue #206). Inline CSS filter
 * functions ([FilterValue.Inline]) have no builder setter yet; add one when
 * the desugar lands.
 */
context(scope: StyleScope)
public fun filter(value: String) {
    scope.current = scope.current.copy(filter = FilterValue.Ref(value))
}

context(scope: StyleScope)
public fun fontFamily(value: String) {
    scope.current = scope.current.copy(fontFamily = value)
}

context(scope: StyleScope)
public fun fontSize(value: Float) {
    scope.current = scope.current.copy(fontSize = value)
}

context(scope: StyleScope)
public fun fontWeight(value: Int) {
    scope.current = scope.current.copy(fontWeight = value)
}

context(scope: StyleScope)
public fun fontStyle(value: FontStyle) {
    scope.current = scope.current.copy(fontStyle = value)
}

context(scope: StyleScope)
public fun textAnchor(value: TextAnchor) {
    scope.current = scope.current.copy(textAnchor = value)
}
