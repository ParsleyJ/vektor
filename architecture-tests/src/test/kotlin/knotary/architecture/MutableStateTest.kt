package knotary.architecture

import kotlin.test.Test

class MutableStateTest {
    @Test
    fun `ST-01 mutable state lives for one operation or has a named owner`() {
        assertNone(
            rule =
                "ST-01: Mutable state lives for one operation, or it has a named owner. " +
                    "If a value has no written type and isn't mutable, write its type. " +
                    "A type that names a working class counts as mutable, also inside another one: Rule<Work>",
            offences = MutableStateChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/03-state-and-cookbook.md",
        )
    }
}
