// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for every setter below (same limitation handled in
// BuildDsl.kt).
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor

/**
 * Receiver scope of the `style { ... }` builder block: accumulates a
 * single [Style] as the context setters ([fill], [stroke], ...) fold
 * their argument into [current]. Each setter overwrites its field, so
 * the last write to a given field wins.
 */
@VektorDsl
class StyleScope internal constructor() {
    internal var current: Style = Style()
}

/**
 * Build a [Style] declaratively: `style { fill(red); strokeWidth(2f) }`.
 * Every field the [block] does not set stays `null` (unset), matching
 * the `Style()` "nothing specified" baseline.
 *
 * TODO(C8): instantiate a [StyleScope], run [block] against it with
 *   `with(scope) { block() }` (the BuildDsl `XScope(); with(s) { block() }`
 *   idiom), and return `scope.current`. Empty block must yield `Style()`.
 */
fun style(block: context(StyleScope) () -> Unit): Style = TODO("C8: StyleScope")

// TODO(C8): every setter below must `scope.current = scope.current.copy(<field> = <value>)`.
//   fill/stroke's Color overloads auto-wrap into Paint.Solid(color); their Paint
//   overloads assign the paint directly. strokeDashArray collects the vararg into a
//   persistentList. All setters are last-write-wins per field.

context(scope: StyleScope)
fun fill(paint: Paint): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fill(color: Color): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun stroke(paint: Paint): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun stroke(color: Color): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeWidth(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeLineCap(value: StrokeLineCap): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeLineJoin(value: StrokeLineJoin): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeMiterLimit(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeDashArray(vararg values: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeDashOffset(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fillOpacity(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun strokeOpacity(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun opacity(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fillRule(value: FillRule): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun color(value: Color): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun clipPath(value: String): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun clipRule(value: FillRule): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun filter(value: String): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fontFamily(value: String): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fontSize(value: Float): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fontWeight(value: Int): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun fontStyle(value: FontStyle): Unit = TODO("C8: StyleScope")

context(scope: StyleScope)
fun textAnchor(value: TextAnchor): Unit = TODO("C8: StyleScope")
