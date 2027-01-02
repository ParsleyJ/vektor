package knotary.buildlogic

import knotary.buildlogic.rules.knotaryRules
import org.junit.jupiter.api.Assumptions

/** Skips a library-mode test in a project that removed the optional `library` pack. */
internal fun assumeLibraryPack() {
    Assumptions.assumeTrue("library" in knotaryRules, "runs only when the library pack is selected")
}
