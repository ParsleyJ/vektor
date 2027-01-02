package knotary.buildlogic.detekt

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** `tools/calls.sh`: a name can make a call go to another function, and the code still compiles. */
class CallsTest {
    @TempDir
    lateinit var project: File

    @Test
    fun `calls that go to another function after detektFix show up, the others don't`() {
        val source = File(project, "src/Calls.kt").apply { parentFile.mkdirs() }
        source.writeText(
            text =
                """
                class Widget {
                    fun line(s: String = "", n: Int = 0) = println(s + n)
                    fun perm(b: String, a: Int) = println(b + a)
                    inline fun wide(s: String = "", n: Int = 0) = n + 1
                }
                fun Widget.line(n: Int) = println(n)
                fun plain(n: Int) = println(n)
                inline fun Widget.wide(n: Int) = n + 2
                inline fun copied(n: Int) = n + 1

                fun moves() = Widget().line(1)
                fun movesInlined() = Widget().wide(1)
                fun stays() {
                    copied(1)
                    Widget().perm("b", 1)
                    plain(1)
                }
                """.trimIndent(),
        )
        val before = calls()
        DetektCli(dir = source.parentFile, config = "knotary:\n  NamedCallArguments:\n    active: true\n").fix()
        assertContains(charSequence = source.readText(), other = "Widget().line(n = 1)")
        assertContains(charSequence = source.readText(), other = "plain(n = 1)")
        val changed =
            (calls() - before.toSet()).groupBy(keySelector = {
                it.split(" | ")[1]
            }, valueTransform = { it.split(" | ")[2] })
        assertEquals(
            expected = setOf("public static final void moves();", "public static final int movesInlined();"),
            actual = changed.keys,
        )
        assertEquals(
            expected =
                listOf(element = "Method Widget.line\$default:(LWidget;Ljava/lang/String;IILjava/lang/Object;)V"),
            actual = changed.values.first(),
        )
        assertContains(iterable = changed.values.last(), element = "inlined s\$iv Ljava/lang/String;")
    }

    @Test
    fun `without compiled classes it fails`() {
        assertContains(charSequence = run(SCRIPT), other = "no compiled classes")
    }

    @Test
    fun `a class that javap can't read is an error, also next to one that it can`() {
        File(project, "src/Good.kt").apply { parentFile.mkdirs() }.writeText(text = "fun good() = println()")
        assertContains(charSequence = calls().first(), other = "println")
        File(project, "build/Broken.class").writeText(text = "no class")
        assertContains(
            charSequence = run("bash", "-c", "$SCRIPT > calls.txt; echo exit $?"),
            other = "Broken.class\nexit 1",
        )
    }

    @Test
    fun `no javap is an error`() {
        File(project, "javap").apply { writeText(text = "#!/bin/sh\nexit 127\n") }.setExecutable(true)
        assertContains(
            charSequence = run("bash", "-c", "PATH=.:\$PATH $SCRIPT; echo exit $?"),
            other = "javap doesn't run; it is part of the JDK\nexit 1",
        )
    }

    private fun calls(): List<String> {
        val classpath = System.getProperty("knotary.detektClasspath")
        val stdlib =
            classpath
                .split(File.pathSeparator)
                .filter { "kotlin-stdlib" in it }
                .joinToString(separator = File.pathSeparator)
        val compiler = "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler"
        run(
            "java",
            "-cp",
            classpath,
            compiler,
            "-no-stdlib",
            "-cp",
            stdlib,
            "-d",
            "$project/build/classes",
            "$project/src",
        )
        return run(SCRIPT).lines()
    }

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).directory(project).redirectErrorStream(true).start()
        return process.inputStream
            .bufferedReader()
            .readText()
            .also { process.waitFor() }
    }

    private companion object {
        val SCRIPT: String = "${System.getProperty("knotary.repository")}/tools/calls.sh"
    }
}
