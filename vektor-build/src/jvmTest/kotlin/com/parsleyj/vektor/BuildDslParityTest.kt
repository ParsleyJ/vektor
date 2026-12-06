package com.parsleyj.vektor

import com.parsleyj.vektor.build.ContainerScope
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Signature-parity guard for the build DSL (issue #279): every `context(ContainerScope)`
 * builder must mirror a `Build.*` factory parameter-for-parameter (the generated twins), so a
 * parameter added to one side and not the other fails here instead of compiling silently.
 */
class BuildDslParityTest {
    @Test
    fun `the twin set is exactly the DslTwin factories`() {
        assertEquals(TWINS, builders().map { it.name }.toSortedSet())
    }

    @Test
    fun `every ContainerScope builder mirrors a Build factory`() {
        val factories = Build::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) }
        val missing = builders().filter { b -> factories.none { f -> mirrors(b, f) } }
        assertEquals(emptyList(), missing.map(::describe), "DSL builders with no matching Build factory")
    }
}

private val TWINS =
    sortedSetOf(
        "circle",
        "rect",
        "ellipse",
        "line",
        "polygon",
        "polyline",
        "path",
        "image",
        "text",
        "use",
        "filter",
        "title",
        "desc",
        "metadata",
        "g",
        "defs",
        "symbol",
        "marker",
        "clipPath",
        "linearGradient",
        "radialGradient",
    )

private fun builders(): List<Method> =
    Class
        .forName("com.parsleyj.vektor.build.BuildDslKt")
        .declaredMethods
        .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
        .filter { it.parameterTypes.firstOrNull() == ContainerScope::class.java }
        // image(String) is a convenience overload over the DSL image(ImageRef), not a twin.
        .filterNot { it.name == "image" && it.parameterTypes[1] == String::class.java }

private fun mirrors(
    builder: Method,
    factory: Method,
): Boolean =
    builder.name == factory.name &&
        builder.returnType == factory.returnType &&
        builder.parameterTypes.drop(1) == factory.parameterTypes.toList()

private fun describe(m: Method): String = "${m.name}(${m.parameterTypes.joinToString { it.simpleName }})"
