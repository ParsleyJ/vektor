package planted

import kotlin.test.Test
import kotlin.test.assertEquals

class StyleTest {
    @Test
    fun casts() {
        val thing: Any = sample()
        assertEquals(expected = 43, actual = numbers(days = 42))
        assertEquals("a", thing as String) // NamedCallArguments UnsafeAs
    }
}

private fun sample(text: String = "a"): String = text
