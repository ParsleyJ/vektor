package com.parsleyj.vektor

import com.parsleyj.vektor.build.ContainerScope
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signature-parity guard for the build DSL (issue #279): every `context(ContainerScope)`
 * builder must mirror a `Build.*` factory parameter-for-parameter (the generated twins), so a
 * parameter added to one side and not the other fails here instead of compiling silently.
 */
class BuildDslParityTest {
    @Test
    fun `every ContainerScope builder mirrors a Build factory`() {
        val factories = Build::class.java.declaredMethods.filter { Modifier.isPublic(it.modifiers) }
        val builders =
            Class
                .forName("com.parsleyj.vektor.build.BuildDslKt")
                .declaredMethods
                .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
                .filter { it.parameterTypes.firstOrNull() == ContainerScope::class.java }
                // image(String) is a convenience overload over the DSL image(ImageRef), not a twin.
                .filterNot { it.name == "image" && it.parameterTypes[1] == String::class.java }
        assertTrue(builders.size >= 20, "expected the generated twins, found ${builders.map { it.name }}")
        val missing = builders.filter { b -> factories.none { f -> mirrors(b, f) } }
        assertEquals(emptyList(), missing.map(::describe), "DSL builders with no matching Build factory")
    }
}

private fun mirrors(
    builder: Method,
    factory: Method,
): Boolean =
    builder.name == factory.name &&
        builder.returnType == factory.returnType &&
        builder.parameterTypes.drop(1) == factory.parameterTypes.toList()

private fun describe(m: Method): String = "${m.name}(${m.parameterTypes.joinToString { it.simpleName }})"
