package knotary.buildlogic

import kotlin.test.Test

class GateLibraryNamesTest : GateRepository() {
    @Test
    fun `app mode still treats a declared core named lib as production`() {
        git("init", "--quiet", "--initial-branch=main")
        copyGate()
        write(path = ".claude/rules/04-verification.md", text = "- **GV-01** original")
        write(path = "gradle.properties", text = "knotary.version=2.2\n")
        declare(block = """module(":lib-paint") { tier(SupermoduleTier.CORE) }""", modules = ":lib-paint tier=core\n")
        write(path = "lib-paint/Code.kt", text = "class Code")
        commitOnMain()
        git("switch", "--quiet", "-c", "work")
        write(path = ".claude/rules/04-verification.md", text = "- **GV-01** changed")
        write(path = "lib-paint/Code.kt", text = "class Code(val n: Int)")
        assertFails(".claude/rules/04-verification.md", "lib-paint/Code.kt")
    }
}
