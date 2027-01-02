package planted

// These rules leave tests alone: commonTest has the same code.

private const val QUOTED: String = "say \"a\" and \"b\"" // StringShouldBeRawString

internal class Crowded { // TooManyFunctions
    fun stepA(at: Int): Int = at + 1

    fun stepB(at: Int): Int = at + 1

    fun stepC(at: Int): Int = at + 1

    fun stepD(at: Int): Int = at + 1

    fun stepE(at: Int): Int = at + 1

    fun stepF(at: Int): Int = at + 1

    fun stepG(at: Int): Int = at + 1

    fun stepH(at: Int): Int = at + 1

    fun stepI(at: Int): Int = at + 1

    fun stepJ(at: Int): Int = at + 1

    fun stepK(at: Int): Int = at + 1

    fun stepL(at: Int): Int = at + 1
}

// private functions don't count (`ignorePrivate`)
internal class Quiet {
    fun work(at: Int): Int =
        listOf(
            a(at = at), b(at = at), c(at = at), d(at = at), e(at = at), f(at = at),
            g(at = at), h(at = at), i(at = at), j(at = at), k(at = at), l(at = at),
        ).sum()

    private fun a(at: Int): Int = at + 1

    private fun b(at: Int): Int = at + 1

    private fun c(at: Int): Int = at + 1

    private fun d(at: Int): Int = at + 1

    private fun e(at: Int): Int = at + 1

    private fun f(at: Int): Int = at + 1

    private fun g(at: Int): Int = at + 1

    private fun h(at: Int): Int = at + 1

    private fun i(at: Int): Int = at + 1

    private fun j(at: Int): Int = at + 1

    private fun k(at: Int): Int = at + 1

    private fun l(at: Int): Int = at + 1
}

internal abstract class Idle { // AbstractClassCanBeConcreteClass
    fun rest(): String = QUOTED
}

// a parameter with a default value doesn't count
internal fun listed(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int): Int = a + b + c + d + e + f // LongParameterList

internal fun optional(a: Int, b: Int = a, c: Int = a, d: Int = a, e: Int = a, f: Int = a, g: Int = a): Int =
    a + b + c + d + e + f + g
