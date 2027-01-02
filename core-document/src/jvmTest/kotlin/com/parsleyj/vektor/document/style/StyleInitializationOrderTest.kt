package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import com.parsleyj.vektor.document.style.internal.domain.strokeDashArrayProp
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [Style.INITIAL] is built from the presentation-property table, and the table from
 * [SvgInitialValues]. The JVM initialises each of these classes on first use, so the
 * order depends on what a program touches first. Each entry point is touched first in a
 * fresh JVM and must leave the same complete table and initial style behind.
 */
class StyleInitializationOrderTest {
    @Test
    fun `every first entry point leaves the same complete table and initial style`() {
        val expected = describeStyleTable()
        for (entryPoint in StyleEntryPoint.entries) {
            assertEquals(
                expected = expected,
                actual = describeInFreshJvm(entryPoint = entryPoint),
                message = "touched first: $entryPoint",
            )
        }
    }
}

private enum class StyleEntryPoint(
    val touch: () -> Any,
) {
    INITIAL_STYLE(touch = { Style.INITIAL }),
    TABLE(touch = { presentationProps }),
    PROPERTY_NAMES(touch = { Style.presentationPropertyNames }),
    SINGLE_ROW(touch = { strokeDashArrayProp }),
    INITIAL_VALUES(touch = { SvgInitialValues.STROKE_DASH_ARRAY }),
}

/** Entry point of the fresh JVM: touches the named entry point, then prints the table. */
fun main(arguments: Array<String>) {
    StyleEntryPoint.valueOf(value = arguments.single()).touch()
    println(message = describeStyleTable())
}

private fun describeStyleTable(): String =
    presentationProps.joinToString(
        separator = "\n",
        prefix = "${Style.presentationPropertyNames}\n",
    ) { row -> "${row.cssName}: default ${row.resolvedDefault}, initial ${row.get(Style.INITIAL)}" }

private fun describeInFreshJvm(entryPoint: StyleEntryPoint): String {
    val process =
        ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp",
            System.getProperty("java.class.path"),
            "com.parsleyj.vektor.document.style.StyleInitializationOrderTestKt",
            entryPoint.name,
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    val description =
        process.inputStream
            .bufferedReader()
            .readText()
            .trim()
    assertEquals(
        expected = 0,
        actual = process.waitFor(),
        message = "exit code of the JVM that touched $entryPoint first",
    )
    return description
}
