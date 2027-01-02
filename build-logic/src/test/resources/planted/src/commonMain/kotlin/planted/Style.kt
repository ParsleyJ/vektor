package planted

import kotlinx.coroutines.flow.* // WildcardImport
import kotlin.reflect.KClass // ForbiddenImport

internal const val WEEK: Int = 7

public object glyph_data { // ClassNaming
    public const val wide_space: Int = 480
}

public fun numbers(days: Int): Int {
    val weeks = days / 7
    return weeks * 2 + days / WEEK + 3 // MagicNumber
}

public fun fortnight(): Int = numbers(days = 14)

public fun fees(items: List<Int>): List<Int> {
    val fees = items.map { it * 37 } // MagicNumberInProperty
    return fees
}

internal val WEEKDAYS: List<Int> = listOf(5, 2)

internal val Ordered.span: Int
    get() = numbers(days = 2) * 37 // MagicNumberInProperty

internal val scaled: (Int) -> Int = { it * 37 } // MagicNumberInProperty

internal val twice: (Int) -> Int = { numbers(days = it * 2) }

internal val turned: (Double) -> Double = { it * 0.5 + 100 + 180 + 360 - 1 }

internal val back: (Int) -> Int = { it * -2 } // MagicNumberInProperty

internal val fixed: Int
    get() = 37

internal val week: () -> Int = { 7 }

internal val later: Int by lazy { numbers(days = 2) * 37 } // MagicNumberInProperty

internal val soon: Int by lazy { 7 }

internal val first: Int
    get() = WEEKDAYS.map { 37 }.first() // MagicNumberInProperty

internal val Ordered.fee: Int
    get() {
        if (last() > WEEK) {
            return 37
        }
        return 37 // MagicNumberInProperty
    }

internal val counter: Any =
    object {
        init {
            if (numbers(days = 2) > 37) { // MagicNumberInProperty
                println(message = WEEK)
            }
        }

        fun next(step: Int = 37): Int = numbers(days = step)

        fun later(): Int = numbers(days = 2) * 37 // MagicNumberInProperty

        override fun equals(other: Any?): Boolean = other === this

        override fun hashCode(): Int = numbers(days = 2) * 37
    }

public fun ifs(on: Boolean) {
    if (on) println(message = on) // MandatoryBraces
    if (on) {
        println(message = on)
    }
}

public fun loops(on: StateFlow<Boolean>) {
    for (i in 0..1)
        println(message = i) // MandatoryBraces
    for (i in 0..1) println(message = i) // MandatoryBraces
    for (i in 0..1) { println(message = i) } // MandatoryBraces
    while (on.value) println(message = on) // MandatoryBraces
    while (on.value) { println(message = on) // MandatoryBraces
    }
    do println(message = on) while (on.value) // MandatoryBraces
    do { // MandatoryBraces
        println(message = on) } while (on.value)
    while (on.value) { // a note
        println(message = on)
    }
    do {
        println(message = on)
    } while (on.value)
    listOf(0, 1).forEach { println(message = it) }
}

public class Ordered(private val start: Int) {
    private val next: Int = start + 1

    public fun last(): Int = next + start
}

public class Disordered(private val start: Int) {
    public fun last(): Int = next + start

    private val next: Int = start + 1 // ClassOrdering
}

public fun type(of: KClass<*>): String = of.toString()

public fun guards(text: String): String? {
    val some = text.takeIf { it.isEmpty() } // ForbiddenMethodCall
    val other = text.takeUnless { it.isEmpty() } // ForbiddenMethodCall
    return some ?: other ?: text.ifEmpty { null }
}
