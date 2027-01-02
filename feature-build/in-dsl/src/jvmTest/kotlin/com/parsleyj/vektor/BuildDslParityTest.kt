package com.parsleyj.vektor

import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.document.Build
import kotlinx.collections.immutable.ImmutableList
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Signature-parity guard for the build DSL: every `context(ContainerScope)`
 * builder must mirror a `Build.*` factory parameter-for-parameter (the generated twins), so a
 * parameter added to one side and not the other fails here instead of compiling silently.
 */
class BuildDslParityTest {
    @Test
    fun `the twin set is exactly the DslTwin factories`() {
        assertEquals(expected = TWINS.sorted(), actual = builders().map { it.name }.sorted())
    }

    @Test
    fun `the detached set is exactly the DetachedBlock factories`() {
        assertEquals(expected = DETACHED.sorted(), actual = detachedForms().map { it.name }.sorted())
    }

    @Test
    fun `every detached form is its list factory with the list swapped for a block`() {
        val factories = Build::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) }
        val missing = detachedForms().filter { d -> factories.none { f -> detachedFrom(detached = d, factory = f) } }
        assertEquals(
            expected = emptyList(),
            actual = missing.map(transform = ::describe),
            message = "detached forms with no matching list factory",
        )
    }

    @Test
    fun `every ContainerScope builder mirrors a Build factory or detached form`() {
        val factories = Build::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) }
        // Both twins, detached forms and Build extensions carry one leading JVM parameter (scope / Build receiver).
        val missing =
            builders().filter { b ->
                factories.none { f -> mirrors(builder = b, factory = f) } &&
                    detachedForms().none { d -> sameShape(builder = b, detached = d) } &&
                    buildExtensions().none { e -> sameShape(builder = b, detached = e) }
            }
        assertEquals(
            expected = emptyList(),
            actual = missing.map(transform = ::describe),
            message = "DSL builders with no matching Build factory",
        )
    }
}

private val TWINS =
    listOf(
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

private val DETACHED =
    listOf("g", "defs", "symbol", "marker", "clipPath", "text", "linearGradient", "radialGradient", "svg")

/** The generated `Build.name(..., block)` extensions (receiver first, block last). */
private fun detachedForms(): List<Method> =
    Class
        .forName("com.parsleyj.vektor.BuildDetachedKt")
        .declaredMethods
        .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }

/** The hand-written `Build` extensions in the DSL package (receiver first). */
private fun buildExtensions(): List<Method> =
    Class
        .forName("com.parsleyj.vektor.build.BuildScopesKt")
        .declaredMethods
        .filter {
            Modifier.isPublic(it.modifiers) && !it.isSynthetic && it.parameterTypes.firstOrNull() == Build::class.java
        }

/** [detached] is [factory] minus one `ImmutableList` parameter, plus the `Build` receiver and a trailing block. */
private fun detachedFrom(
    detached: Method,
    factory: Method,
): Boolean {
    val dParams = detached.parameterTypes.toList()
    val fParams = factory.parameterTypes.toList()
    return detached.name == factory.name &&
        detached.returnType == factory.returnType &&
        dParams.first() == Build::class.java &&
        fParams.indices.any { listIndex ->
            fParams[listIndex] == ImmutableList::class.java &&
                dParams.drop(n = 1).dropLast(n = 1) == fParams.filterIndexed { i, _ -> i != listIndex }
        }
}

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
        builder.parameterTypes.drop(n = 1) == factory.parameterTypes.toList()

private fun sameShape(
    builder: Method,
    detached: Method,
): Boolean =
    builder.name == detached.name &&
        builder.returnType == detached.returnType &&
        builder.parameterTypes.drop(n = 1) == detached.parameterTypes.drop(n = 1)

private fun describe(m: Method): String = "${m.name}(${m.parameterTypes.joinToString { it.simpleName }})"
