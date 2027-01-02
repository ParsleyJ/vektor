package planted

// The code of commonMain's OnlyProduction.kt. No rule finds anything in a test.

private const val QUOTED_TEST: String = "say \"a\" and \"b\""

internal class CrowdedTest {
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

internal abstract class IdleTest {
    fun rest(): String = QUOTED_TEST
}

internal fun spoken(text: String?): String = "text $text"
