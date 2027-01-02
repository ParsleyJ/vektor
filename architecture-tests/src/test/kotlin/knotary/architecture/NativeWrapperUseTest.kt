package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeWrapperUseTest {
    @Test
    fun `TS-03 ST-03 catches filling and opening a native wrapper outside in and out zones`(
        @TempDir dir: File,
    ) {
        plantWrappers(dir = dir, module = "infra-art/in-facade", packageName = FACADE_PACKAGE)
        plantDraw(dir = dir)
        plantAlias(dir = dir)
        val found =
            NativeWrapperUseChecks.check(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
            )
        assertEquals(
            expected =
                listOf(
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 6",
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 7",
                    "ST-03 'NativePixels' is filled outside :in-* and :out-* at line 8",
                    "ST-03 'NativePixels' is filled outside :in-* and :out-* at line 9",
                    "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 11",
                    "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 12",
                    "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 13",
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 14",
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 15",
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 5",
                    "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 5",
                ).sorted(),
            actual = found.map { offence -> offence.what }.sorted(),
        )
        assertEquals(
            expected = setOf("Draw.kt", "Alias.kt"),
            actual = found.map { offence -> offence.path.substringAfterLast(delimiter = '/') }.toSet(),
        )
    }

    @Test
    fun `TS-03 ST-03 allows in, out, delegation and passing a wrapper on`(
        @TempDir dir: File,
    ) {
        plantWrappers(dir = dir, module = "infra-art/domain", packageName = DOMAIN_PACKAGE)
        plantFacadeHandle(dir = dir)
        plantOffender(dir = dir, module = "infra-art/in-facade", packageName = FACADE_PACKAGE)
        plantOffender(dir = dir, module = "infra-art/in-presentation", packageName = PRESENTATION_PACKAGE)
        plantOffender(dir = dir, module = "infra-art/out-raster", packageName = RASTER_PACKAGE)
        plantRootPasses(dir = dir)
        plantSameNamedImport(dir = dir)
        val found =
            NativeWrapperUseChecks.check(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
            )
        assertEquals(expected = emptyList(), actual = found.map { offence -> "${offence.path}: ${offence.what}" })
    }

    /** The cookbook's pair has one property name: each use is one offence, and so is each line. */
    @Test
    fun `TS-03 ST-03 reports one place once`(
        @TempDir dir: File,
    ) {
        plantWrappers(dir = dir, module = "infra-art/domain", packageName = DOMAIN_PACKAGE)
        plantFacadeHandle(dir = dir)
        writeFixture(
            root = dir,
            module = "infra-art",
            path = "knotary/infra/art/assembly/Both.kt",
            content =
                """
                package knotary.infra.art.assembly

                import knotary.infra.art.domain.NativeCanvas
                import knotary.infra.art.inbound.facade.NativeCanvasHandle

                internal fun same(a: NativeCanvasHandle, b: NativeCanvas): Boolean = a.canvas == b.canvas
                """.trimIndent(),
        )
        assertEquals(
            expected = listOf(element = "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 6"),
            actual = found(dir = dir).map { offence -> offence.what },
        )
    }

    @Test
    fun `TS-03 ST-03 leaves a flat UI kit alone`(
        @TempDir dir: File,
    ) {
        plantFacadeHandle(dir = dir)
        for (module in listOf("paint", "plain")) {
            writeFixture(
                root = dir,
                module = module,
                path = "$module/kit/Wrap.kt",
                content =
                    """
                    package $module.kit

                    import knotary.infra.art.inbound.facade.NativeCanvasHandle

                    internal fun wrap(canvas: Any): NativeCanvasHandle = NativeCanvasHandle(canvas = canvas)
                    internal fun unwrap(handle: NativeCanvasHandle): Any = handle.canvas
                    """.trimIndent(),
            )
        }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ":paint tier=infra ui-kit\n:plain tier=infra")
        assertEquals(
            expected =
                listOf(
                    "plain: ST-03 'NativeCanvasHandle' is filled outside :in-* and :out-* at line 5",
                    "plain: ST-03 'NativeCanvasHandle' is opened outside :in-* and :out-* at line 6",
                ),
            actual =
                found(dir = dir).map { offence ->
                    "${offence.path.substringBefore(delimiter = "/src/").substringAfterLast(delimiter = '/')}: " +
                        offence.what
                },
        )
    }

    @Test
    fun `TS-03 ST-03 a same-named import hides the wrapper of its own package`(
        @TempDir dir: File,
    ) {
        plantWrappers(dir = dir, module = "infra-art/domain", packageName = DOMAIN_PACKAGE)
        plantSameNamedImport(dir = dir)
        writeFixture(
            root = dir,
            module = "infra-art/domain",
            path = "knotary/infra/art/domain/Shadowed.kt",
            content =
                """
                package knotary.infra.art.domain

                import knotary.infra.art.outbound.other.NativeCanvas

                internal fun shadowed(): Any = NativeCanvas(canvas = Any()).canvas
                """.trimIndent(),
        )
        assertEquals(expected = emptyList(), actual = found(dir = dir).map { offence -> offence.what })
    }

    private fun found(dir: File): List<Offence> =
        NativeWrapperUseChecks.check(files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files)

    private fun plantDraw(dir: File) {
        writeFixture(
            root = dir,
            module = "infra-art",
            path = "knotary/infra/art/assembly/Draw.kt",
            content =
                """
                package knotary.infra.art.assembly

                import knotary.infra.art.inbound.facade.NativeCanvas
                import knotary.infra.art.inbound.facade.NativePixels

                internal fun fill(): NativeCanvas = NativeCanvas(canvas = Any())
                internal val reference: () -> NativeCanvas = ::NativeCanvas
                internal class Heir(override val bitmap: Any) : NativePixels
                internal val anonymous: NativePixels = object : NativePixels { override val bitmap: Any = Any() }
                internal class Passes(private val pixels: NativePixels) : NativePixels by pixels
                internal fun open(wrapper: NativeCanvas): Any = wrapper.canvas
                internal fun maybe(wrapper: NativeCanvas?): Any? = wrapper?.canvas
                internal val pick = { wrapper: NativeCanvas -> wrapper::canvas }
                internal class CanvasHeir : NativeCanvas(canvas = Any())
                internal fun typed(): Any = NativeCanvas<Int>(canvas = Any())
                """.trimIndent(),
        )
    }

    private fun plantAlias(dir: File) {
        writeFixture(
            root = dir,
            module = "infra-art",
            path = "knotary/infra/art/assembly/Alias.kt",
            content =
                """
                package knotary.infra.art.assembly

                import knotary.infra.art.inbound.facade.NativeCanvas as Surface

                internal fun alias(): Any = Surface(canvas = Any()).canvas
                """.trimIndent(),
        )
    }

    private fun plantFacadeHandle(dir: File) {
        writeFixture(
            root = dir,
            module = "infra-art/in-facade",
            path = "knotary/infra/art/inbound/facade/Handles.kt",
            content =
                """
                package knotary.infra.art.inbound.facade

                import knotary.infra.art.domain.NativeCanvas

                public class NativeCanvasHandle(public val canvas: Any)

                public fun NativeCanvasHandle.toDomain(): NativeCanvas = NativeCanvas(canvas = canvas)
                """.trimIndent(),
        )
    }

    private fun plantRootPasses(dir: File) {
        writeFixture(
            root = dir,
            module = "infra-art",
            path = "knotary/infra/art/assembly/Draw.kt",
            content =
                """
                package knotary.infra.art.assembly

                import knotary.infra.art.domain.NativeCanvas
                import knotary.infra.art.domain.NativePixels
                import knotary.infra.art.inbound.facade.NativeCanvasHandle
                import knotary.infra.art.inbound.facade.toDomain

                internal fun draw(canvas: NativeCanvasHandle): NativeCanvas = canvas.toDomain()
                internal class Delegates(pixels: NativePixels) : NativePixels by pixels
                internal fun delegated(pixels: NativePixels): NativePixels = object : NativePixels by pixels { }
                internal fun passes(canvas: NativeCanvas): NativeCanvas = canvas

                // NativeCanvas(canvas = Any()).canvas
                /* object : NativePixels { } ::NativeCanvas ::canvas */
                internal val text: String = "NativeCanvas(canvas = Any()).canvas ::NativeCanvas ::canvas"
                """.trimIndent(),
        )
    }

    private fun plantSameNamedImport(dir: File) {
        writeFixture(
            root = dir,
            module = "infra-art/out-other",
            path = "knotary/infra/art/outbound/other/OtherCanvas.kt",
            content =
                """
                package knotary.infra.art.outbound.other

                public class NativeCanvas(public val canvas: Any)
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "infra-art",
            path = "knotary/infra/art/assembly/Other.kt",
            content =
                """
                package knotary.infra.art.assembly

                import knotary.infra.art.outbound.other.NativeCanvas

                internal fun other(): Any = NativeCanvas(canvas = Any()).canvas
                """.trimIndent(),
        )
    }

    @Test
    fun `TS-03 ST-03 reads a wrapper in its own package and ignores its declaration`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "infra-art/domain",
            path = "knotary/infra/art/domain/NativeCanvas.kt",
            content =
                """
                package knotary.infra.art.domain

                public class NativeCanvas(public val canvas: Any)
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "infra-art/domain",
            path = "knotary/infra/art/domain/UsesCanvas.kt",
            content =
                """
                package knotary.infra.art.domain

                internal fun fill(): NativeCanvas = NativeCanvas(canvas = Any())
                internal fun open(wrapper: NativeCanvas): Any = wrapper.canvas
                """.trimIndent(),
        )
        val found =
            NativeWrapperChecks.check(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
            )
        assertEquals(
            expected =
                listOf(
                    "ST-03 'NativeCanvas' is filled outside :in-* and :out-* at line 3",
                    "ST-03 'NativeCanvas' is opened outside :in-* and :out-* at line 4",
                ),
            actual = found.map { offence -> offence.what },
        )
    }

    private fun plantWrappers(
        dir: File,
        module: String,
        packageName: String,
    ) {
        writeFixture(
            root = dir,
            module = module,
            path = "${packageName.replace(oldChar = '.', newChar = '/')}/Wrappers.kt",
            content =
                """
                package $packageName

                public interface NativePixels {
                    public val bitmap: Any
                }

                public class NativeCanvas(public val canvas: Any)
                """.trimIndent(),
        )
    }

    private fun plantOffender(
        dir: File,
        module: String,
        packageName: String,
    ) {
        writeFixture(
            root = dir,
            module = module,
            path = "${packageName.replace(oldChar = '.', newChar = '/')}/Use.kt",
            content =
                """
                package $packageName

                import knotary.infra.art.domain.NativeCanvas
                import knotary.infra.art.domain.NativePixels

                internal fun use(wrapper: NativeCanvas): Any = NativeCanvas(canvas = wrapper.canvas).canvas
                internal class Heir(override val bitmap: Any) : NativePixels
                internal val anonymous: NativePixels = object : NativePixels { override val bitmap: Any = Any() }
                internal class Delegates(pixels: NativePixels) : NativePixels by pixels
                """.trimIndent(),
        )
    }

    private companion object {
        const val DOMAIN_PACKAGE: String = "knotary.infra.art.domain"
        const val FACADE_PACKAGE: String = "knotary.infra.art.inbound.facade"
        const val PRESENTATION_PACKAGE: String = "knotary.infra.art.inbound.presentation"
        const val RASTER_PACKAGE: String = "knotary.infra.art.outbound.raster"
    }
}
