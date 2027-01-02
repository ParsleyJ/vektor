package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** UI-06 planted proofs: which test clears a use, and which doesn't. */
class InputParityProofTest {
    @Test
    fun `TS-03 UI-06 only a mouse and touch test of the same composable clears it`(
        @TempDir dir: File,
    ) {
        val screen =
            """
            import androidx.compose.runtime.Composable
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.focus.onFocusChanged
            @Composable fun NoteScreen() { Modifier.onFocusChanged { } }
            """.trimIndent()
        for (module in listOf("feature-x/in-presentation", "feature-y/in-presentation")) {
            writeFixture(root = dir, module = module, path = "Screen.kt", content = screen)
        }
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "NoteScreenTest.kt",
            text = "class NoteScreenTest { fun drive() { NoteScreen(); performMouseInput { } } }",
        )
        writeTest(
            dir = dir,
            module = "feature-y/in-presentation",
            name = "NoteScreenTest.kt",
            text =
                "class NoteScreenTest { fun drive() { NoteScreen(); performMouseInput { }; performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val unproven = InputParityJudgment.unproven(files = files)
        assertEquals(expected = 1, actual = unproven.size)
        assertTrue(actual = "feature-x" in unproven.single().path, message = unproven.single().path)
    }

    @Test
    fun `TS-03 UI-06 mouse and touch in two test functions clear nothing, and a private composable needs its caller`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Screen.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.foundation.hoverable
                @Composable fun NoteScreen() { PrivateRow() }
                @Composable private fun PrivateRow() { Modifier.hoverable() }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "NoteScreenTest.kt",
            text =
                "class NoteScreenTest { fun mouse() { NoteScreen(); performMouseInput { } } " +
                    "fun touch() { NoteScreen(); performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = InputParityJudgment.unproven(files = files).size)
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "NoteScreenDriveTest.kt",
            text =
                "class NoteScreenDriveTest { fun drive() { NoteScreen(); performMouseInput { }; performTouchInput { } } }",
        )
        val proven = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = InputParityJudgment.unproven(files = proven).size)
    }

    @Test
    fun `TS-03 UI-06 a non-private composable caller of a helper in the same module clears it`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Links.kt",
            content =
                """
                import androidx.compose.ui.input.pointer.PointerEventType
                suspend fun PointerInputScope.followMouse() { PointerEventType.Exit }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Tooltips.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                @Composable fun DiagramCanvas() { followMouse() }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "DiagramCanvasTest.kt",
            text =
                "class DiagramCanvasTest { fun drive() { DiagramCanvas(); performMouseInput { }; " +
                    "performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = InputParityJudgment.unproven(files = files).size)
    }

    @Test
    fun `TS-03 UI-06 a composable that reaches a helper through other module functions clears it`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Links.kt",
            content =
                """
                import androidx.compose.ui.focus.onFocusChanged
                fun Modifier.heeding() { Modifier.onFocusChanged { } }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Board.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                private fun drawLinks() { Modifier.heeding() }
                @Composable fun DiagramViewer() { drawLinks() }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-y/in-presentation",
            path = "Other.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                @Composable fun OtherCanvas() { Modifier.heeding() }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "OtherCanvasTest.kt",
            text =
                "class OtherCanvasTest { fun drive() { OtherCanvas(); performMouseInput { }; performTouchInput { } } }",
        )
        val before = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = InputParityJudgment.unproven(files = before).size)
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "DiagramViewerTest.kt",
            text =
                "class DiagramViewerTest { fun drive() { DiagramViewer(); performMouseInput { }; " +
                    "performTouchInput { } } }",
        )
        val after = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = InputParityJudgment.unproven(files = after).size)
    }

    @Test
    fun `TS-03 UI-06 a private composable caller of a helper in the same module clears nothing`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Links.kt",
            content =
                """
                import androidx.compose.foundation.hoverable
                fun Modifier.heeding() { Modifier.hoverable() }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Board.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                @Composable private fun Hidden() { Modifier.heeding() }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "HiddenTest.kt",
            text = "class HiddenTest { fun drive() { Hidden(); performMouseInput { }; performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = InputParityJudgment.unproven(files = files).size)
    }

    @Test
    fun `TS-03 UI-06 a composable that does not call the helper clears nothing`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Links.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.input.pointer.PointerEventType
                @Composable private fun Hidden() { }
                @Composable fun Unrelated() { }
                fun followMouse() { PointerEventType.Exit }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "LinksTest.kt",
            text =
                "class LinksTest { fun drive() { Hidden(); Unrelated(); performMouseInput { }; " +
                    "performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = InputParityJudgment.unproven(files = files).size)
    }

    @Test
    fun `TS-03 UI-06 a use outside any composable stays unproven`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Style.kt",
            content =
                """
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.focus.onFocusEvent
                val style = Modifier.onFocusEvent { }
                """.trimIndent(),
        )
        writeTest(
            dir = dir,
            module = "feature-x/in-presentation",
            name = "StyleTest.kt",
            text = "class StyleTest { fun drive() { performMouseInput { }; performTouchInput { } } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val uses = InputParityJudgment.uses(files = files)
        assertEquals(expected = 1, actual = uses.size)
        assertEquals(expected = null, actual = uses.single().target)
        assertEquals(expected = 1, actual = InputParityJudgment.unproven(files = files).size)
    }
}

/** Plants a test file of [module] under [dir], beside the fixtures `writeFixture` plants. */
private fun writeTest(
    dir: File,
    module: String,
    name: String,
    text: String,
) {
    val file = dir.resolve(relative = "$module/src/commonTest/kotlin/$name")
    file.parentFile.mkdirs()
    file.writeText(text = text)
}
