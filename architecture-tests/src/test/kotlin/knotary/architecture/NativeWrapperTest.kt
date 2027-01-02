package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import com.lemonappdev.konsist.api.provider.KoConstructorProvider
import com.lemonappdev.konsist.api.provider.KoPropertyProvider
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Core (ST-03, LP-03): `Any` is no type for a contract, only for what a native wrapper hides. */
internal object NativeWrapperChecks {
    private val contracts = setOf(Zone.DOMAIN, Zone.IN_FACADE)

    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files.filter { ScopeHelpers.classifyFile(file = it)?.zone in contracts }.flatMap { file ->
            val functions = file.functions(includeNested = true, includeLocal = false).filter { isShown(function = it) }
            val classes =
                file
                    .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                    .filter { ScopeHelpers.isPublic(declaration = it) }
            val aliases = file.typeAliases.filter { ScopeHelpers.isPublic(declaration = it) }
            val renamed = file.imports.filter { it.name == "kotlin.Any" }.mapNotNull { it.alias?.name }
            val any = (renamed + "Any").joinToString(separator = "|", prefix = """\b(""", postfix = """)\b""").toRegex()
            val seen =
                functions.flatMap { fn -> typesOf(function = fn).map { "'$it' in '${fn.name}'" } } +
                    aliases.map { "'${it.type.text}' in '${it.name}'" } +
                    shownProperties(of = file).map { "'$it'" } +
                    classes.flatMap { cls -> shownBy(declaration = cls).map { "'$it' in '${cls.name}'" } }
            val closed = classes.filter { isClosedClass(declaration = it) }
            (
                seen.filter { any.containsMatchIn(input = it) } +
                    closed.map { "'${it.name}' has to be an interface in :domain" }
            ).map { Offence(path = ScopeHelpers.relPath(file = file), what = "ST-03 $it") }
        } + NativeWrapperUseChecks.check(files = files)

    private fun isShown(function: KoFunctionDeclaration): Boolean =
        ScopeHelpers.isPublic(declaration = function) && !(function.name == "equals" && function.hasOverrideModifier)

    private fun typesOf(function: KoFunctionDeclaration): List<String> =
        function.parameters.map { it.type.text } +
            listOfNotNull(function.receiverType?.text, function.returnType?.text)

    /** Without the content of a native wrapper: the one thing that it shows. */
    private fun shownBy(declaration: KoClassAndInterfaceAndObjectDeclaration): Set<String> {
        val parameters =
            (declaration as? KoConstructorProvider)
                ?.constructors
                .orEmpty()
                .filter { ScopeHelpers.isPublic(declaration = it) }
                .flatMap { it.parameters }
                .map { "${it.name}: ${it.type.text}" }
        return shownProperties(of = declaration) + parameters - contentOf(declaration = declaration)
    }

    /** An `object` wraps nothing: it exists once. */
    internal fun contentOf(declaration: KoClassAndInterfaceAndObjectDeclaration): Set<String> {
        val properties = shownProperties(of = declaration)
        val isWrapper = declaration !is KoObjectDeclaration && properties.size == 1
        return properties.filter { isWrapper && it.endsWith(suffix = ": Any") }.toSet()
    }

    /** `:domain` has no mutable state, so a class there can't know whether it's closed. */
    private fun isClosedClass(declaration: KoClassAndInterfaceAndObjectDeclaration): Boolean =
        declaration is KoClassDeclaration &&
            ScopeHelpers.classifyFile(file = declaration.containingFile)?.zone == Zone.DOMAIN &&
            contentOf(declaration = declaration).isNotEmpty() &&
            declaration.parents().any { it.name == "AutoCloseable" }

    private fun shownProperties(of: KoPropertyProvider): Set<String> =
        of
            .properties(includeNested = false)
            .filter { ScopeHelpers.isPublic(declaration = it) }
            .map { listOfNotNull(it.receiverType?.text, "${it.name}: ${it.type?.text.orEmpty()}") }
            .map { it.joinToString(separator = ".") }
            .toSet()
}

class NativeWrapperTest {
    @Test
    fun `ST-03 domain and facade show Any only as the content of a native wrapper`() {
        assertNone(
            rule = "ST-03: Any in :domain and :in-facade only as the one visible property of a native wrapper",
            offences = NativeWrapperChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/03-state-and-cookbook.md",
        )
    }

    /** `:domain` keeps no `var`, so whether the wrapper is closed is known in `:out-*`. */
    @Test
    fun `ST-03 a native wrapper fits ST-01`(
        @TempDir dir: File,
    ) {
        val pixels =
            """
            /** A decoded picture. The engine closes it after the upload. */
            public interface NativePixels : AutoCloseable {
                public val bitmap: Any
            }
            """
        val decoder =
            """
            internal class SkiaPixels(override val bitmap: Bitmap) : NativePixels {
                private var isClosed: Boolean = false
                override fun close() { if (!isClosed) { isClosed = true; bitmap.close() } }
            }
            """
        val canvas =
            """
            /** Belongs to the screen, which draws into it only during the call. */
            public class NativeCanvas(public val canvas: Any)
            """
        plant(root = dir, module = "infra-art/domain", code = pixels)
        plant(root = dir, module = "infra-art/out-raster", code = decoder)
        plant(root = dir, module = "infra-art/in-facade", code = canvas)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = NativeWrapperChecks.check(files = files) + MutableStateChecks.check(files = files)
        assertEquals(expected = emptyList(), actual = found.map { it.what })
    }

    @Test
    fun `TS-03 ST-03 catches Any in every other place of a signature`(
        @TempDir dir: File,
    ) {
        plant(root = dir, module = "infra-art/domain", code = "import kotlin.Any as Thing\n${PLANTED.trimIndent()}")
        plant(root = dir, module = "infra-art/out-raster", code = PLANTED)
        plant(root = dir, module = "infra-art/in-facade", code = "public fun open(): kotlin.Any = 1")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = NativeWrapperChecks.check(files = files)
        assertEquals(
            expected =
                listOf(
                    "ST-03 '(Any) -> Unit' in 'each'",
                    "ST-03 'Any' in 'Handle'",
                    "ST-03 'Any' in 'draw'",
                    "ST-03 'Any' in 'reveal'",
                    "ST-03 'Any' in 'with'",
                    "ST-03 'Any.size: Int'",
                    "ST-03 'List<Any?>' in 'read'",
                    "ST-03 'Thing' in 'alias'",
                    "ST-03 'content: Any' in 'Shared'",
                    "ST-03 'content: Any?' in 'Maybe'",
                    "ST-03 'kotlin.Any' in 'open'",
                    "ST-03 'other: Any' in 'Wrapper'",
                    "ST-03 'payload: Any' in 'Event'",
                    "ST-03 'secret: Any' in 'Closed'",
                    "ST-03 'top: Map<String, Any>'",
                ),
            actual = found.map { it.what }.sorted(),
        )
        assertEquals(
            expected = setOf("domain", "in-facade"),
            actual =
                found
                    .map {
                        it.path
                            .substringBefore(
                                delimiter = "/src/",
                            ).substringAfterLast(delimiter = '/')
                    }.toSet(),
        )
    }

    @Test
    fun `TS-03 ST-03 a wrapper that somebody closes is an interface in domain`(
        @TempDir dir: File,
    ) {
        val pixels = "public class NativePixels(public val bitmap: Any, private val free: () -> Unit) : AutoCloseable"
        val canvas = "public class NativeCanvas(public val canvas: Any)"
        plant(root = dir, module = "infra-art/domain", code = "$pixels\n$canvas\npublic class Log : AutoCloseable")
        plant(root = dir, module = "infra-art/in-facade", code = pixels)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = NativeWrapperChecks.check(files = files).map { it.what }
        assertEquals(
            expected = listOf(element = "ST-03 'NativePixels' has to be an interface in :domain"),
            actual = found,
        )
    }

    private fun plant(
        root: File,
        module: String,
        code: String,
    ) {
        writeFixture(
            root = root,
            module = module,
            path = "Planted.kt",
            content = "package planted\n${code.trimIndent()}",
        )
    }

    private companion object {
        const val PLANTED: String =
            """
            public val top: Map<String, Any> = emptyMap()
            private val own: Any = 1
            public typealias Handle = Any
            /** Any plan. */
            public typealias Plans = List<String>
            public val Any.size: Int get() = 1
            public fun alias(thing: Thing) = Unit
            public object Shared { public val content: Any = 1 }
            public interface Engine<R : Any> {
                public fun draw(canvas: Any, plan: Plan): Boolean
                public fun read(): List<Any?>
                public fun <T : Any> Any.with(next: T): T
                public fun each(draw: (Any) -> Unit)
            }
            public class Event(public val name: String, public val payload: Any)
            public class Closed(private val secret: Any)
            public class Maybe(public val content: Any?)
            public class Wrapper(public val content: Any, other: Any) {
                public fun reveal(): Any = content
                override fun equals(other: Any?): Boolean = false
            }
            internal class Inside(public val name: String, public val payload: Any)
            """
    }
}
