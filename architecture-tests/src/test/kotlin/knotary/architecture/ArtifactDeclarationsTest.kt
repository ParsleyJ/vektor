package knotary.architecture

import knotary.buildlogic.ModuleDeclarations
import knotary.buildlogic.artifactBase
import kotlin.test.Test
import kotlin.test.assertEquals

class ArtifactDeclarationsTest {
    @Test
    fun `architecture checks read configured artifact names`() {
        val declarations =
            ModuleDeclarations.parse(text = ": mode=library artifact-prefix=acme-\n:lib-parse artifact-name=parse")
        assertEquals(expected = "acme-parse", actual = declarations.artifactBase(path = ":lib-parse"))
        assertEquals(expected = "acme-core-model", actual = declarations.artifactBase(path = ":core-model"))
    }
}
