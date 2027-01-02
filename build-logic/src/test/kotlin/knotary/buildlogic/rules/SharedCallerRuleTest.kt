package knotary.buildlogic.rules

import kotlin.test.Test
import kotlin.test.assertContains

class SharedCallerRuleTest {
    @Test
    fun `SM-04 documents the app tier exemption`() {
        assertContains(
            charSequence = render(file = supermodulesDag),
            other = "App modules may depend on `shared-*` from any zone",
        )
    }
}
