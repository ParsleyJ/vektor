package knotary.buildlogic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

/**
 * K-01 and LB-04: `explicitApi()`, which Knotary's KMP plugins turn on, refuses a public declaration that names
 * no visibility, and compiles one that declares what is public and what stays internal.
 */
class ExplicitApiTest {
    @Test
    fun `TS-03 K-01 explicitApi refuses a public declaration without its visibility`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "kit")
        val source = "kit/src/commonMain/kotlin/planted/Answer.kt"
        project.write(path = source, text = "package planted\n\nfun answer(): Int = 42\n")

        val failed = project.gradle(":kit:compileKotlinDesktop").buildAndFail()
        assertTrue(
            actual = "explicit api" in failed.output.lowercase(),
            message = failed.output,
        )

        project.write(path = source, text = "package planted\n\npublic fun answer(): Int = 42\n")
        project.gradle(":kit:compileKotlinDesktop").build()
    }

    @Test
    fun `TS-03 LB-04 explicitApi makes a kit declare what is public and what stays internal`(
        @TempDir dir: File,
    ) {
        val project = TestProject(dir = dir, "kit")
        val source = "kit/src/commonMain/kotlin/planted/Brush.kt"
        project.write(path = source, text = "package planted\n\nclass Brush {\n    fun draw(): Int = 1\n}\n")

        val failed = project.gradle(":kit:compileKotlinDesktop").buildAndFail()
        assertTrue(
            actual = "explicit api" in failed.output.lowercase(),
            message = failed.output,
        )

        project.write(
            path = source,
            text =
                "package planted\n\npublic class Brush {\n    internal fun mix(): Int = 1\n\n" +
                    "    public fun draw(): Int = 2\n}\n",
        )
        project.gradle(":kit:compileKotlinDesktop").build()
    }
}
