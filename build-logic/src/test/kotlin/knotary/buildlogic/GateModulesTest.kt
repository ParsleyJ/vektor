package knotary.buildlogic

import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test

/** GV-01 on the modules of the knotary { } block: which hold production code, and which the checks leave out. */
class GateModulesTest : GateRepository() {
    @BeforeEach
    fun `a project with Knotary and its modules on main, and a branch`() {
        git("init", "--quiet", "--initial-branch=main")
        write(path = "README.md", text = "a project")
        commitOnMain()
        copyGate()
        write(path = ".claude/rules/04-verification.md", text = "- **GV-01 — Rule-Change Isolation**")
        write(path = "gradle.properties", text = "knotary.version=2.2\n")
        declare(block = BLOCK, modules = TSV)
        write(path = "core-id/Id.kt", text = "class Id")
        commitOnMain()
        git("switch", "--quiet", "-c", "work")
    }

    @Test
    fun `the folders of declared modules hold production code, those of test helpers don't`() {
        write(path = "gate.sh", text = repository.resolve(relative = "gate.sh").readText() + "\n# changed\n")
        write(path = "helpers/src/Pixels.kt", text = "class Pixels")
        write(path = "paint-demo/notes.txt", text = "not a module")
        assertPasses()
        write(path = "paint/src/Brush.kt", text = "class Brush")
        write(path = "paint-demo/shared/src/Demo.kt", text = "class Demo")
        assertFails("paint/src/Brush.kt", "paint-demo/shared/src/Demo.kt", "gate.sh")
        git("checkout", "--quiet", "gate.sh")
        assertPasses()
        write(path = "checks/src/OwnRules.kt", text = "class OwnRules")
        assertFails("checks/src/OwnRules.kt")
    }

    @Test
    fun `a module that the checks leave out from now on is a change to the rules`() {
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        val core = "    module(\":core-id\") { packageName(\"ids\")"
        declare(
            block = "$BLOCK\n$core; foundation(\"text\") } // not TESTING",
            modules = "$TSV:core-id\tpackage=ids\tfoundation=text\n",
        )
        assertPasses()
        for (tier in listOf("VERIFICATION", "TESTING")) {
            val word = tier.lowercase()
            declare(block = "$BLOCK\n$core; tier(SupermoduleTier.$tier) }", modules = "$TSV:core-id\ttier=$word\n")
            assertFails("module :core-id tier=$word")
        }
        declare(
            block = BLOCK.replace(oldValue = "TESTING", newValue = "VERIFICATION"),
            modules = TSV.replace(oldValue = "tier=testing", newValue = "tier=verification"),
        )
        assertFails("module :helpers tier=verification")
    }

    @Test
    fun `more settings for a test helper change no rule`() {
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        declare(
            block = BLOCK.replace(oldValue = "TESTING) }", newValue = "TESTING); foundation(\"clock\") }"),
            modules = TSV.replace(oldValue = "tier=testing", newValue = "tier=testing\tfoundation=clock"),
        )
        assertPasses()
    }

    @Test
    fun `a module call over several lines is read whole`() {
        git("switch", "--quiet", "main")
        val helpers = "    module(\":helpers\") {\n        tier(SupermoduleTier.TESTING)\n    }"
        declare(block = BLOCK.replace(oldValue = HELPERS, newValue = helpers), modules = TSV)
        commitOnMain()
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        assertPasses()
        val notes = helpers.replace(oldValue = ":helpers", newValue = ":shared-notes")
        declare(
            block = BLOCK.replace(oldValue = HELPERS, newValue = notes),
            modules = TSV.replace(oldValue = ":helpers", newValue = ":shared-notes"),
        )
        assertFails("module :shared-notes tier=testing")
    }

    @Test
    fun `on the base a tier counts only inside tier(…)`() {
        git("switch", "--quiet", "main")
        val core = "    module(\":core-id\") { packageName(\"ids\") }\n    val later = SupermoduleTier.TESTING"
        declare(block = "$BLOCK\n$core", modules = "$TSV:core-id\tpackage=ids\n")
        commitOnMain()
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        declare(
            block = "$BLOCK\n    module(\":core-id\") { packageName(\"ids\"); tier(SupermoduleTier.TESTING) }",
            modules = "$TSV:core-id\tpackage=ids\ttier=testing\n",
        )
        assertFails("module :core-id tier=testing")
    }

    @Test
    fun `on the base a tier counts also with its constant imported`() {
        git("switch", "--quiet", "main")
        val block = BLOCK.replace(oldValue = "tier(SupermoduleTier.TESTING)", newValue = "tier(TESTING)")
        write(path = BUILD, text = "import knotary.buildlogic.SupermoduleTier.TESTING\n\nknotary {\n$block\n}\n")
        commitOnMain()
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        assertPasses()
    }
}
