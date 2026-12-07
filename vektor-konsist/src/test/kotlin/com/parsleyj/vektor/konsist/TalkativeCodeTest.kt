@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER") // Konsist PSI adapter in loadSources.

package com.parsleyj.vektor.konsist

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.core.declaration.KoFileDeclarationCore
import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement
import org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

public class TalkativeCodeTest {
    @Test
    public fun `K-02 explicit null and interop handling`(): Unit = verify("K-02", ::nullBoundaries)

    @Test
    public fun `K-03 named Boolean literals`(): Unit = verify("K-03", ::booleanArguments)

    @Test
    public fun `K-04 specific read-only collection returns`(): Unit = verify("K-04", ::collectionReturns)

    @Test
    public fun `K-05 no tuples in API signatures`(): Unit = verify("K-05", ::tupleSignatures)

    @Test
    public fun `K-07 named literals`(): Unit = verify("K-07", ::magicLiterals)

    @Test
    public fun `K-08 no domain destructuring`(): Unit = verify("K-08", ::destructuring)

    @Test
    public fun `K-09 positive Booleans and no inverted guards`(): Unit = verify("K-09", ::positiveBooleans)

    @Test
    public fun `K-10 multiline control flow blocks`(): Unit = verify("K-10", ::controlFlowBlocks)

    @Test
    public fun `K-11 named operations`(): Unit = verify("K-11", ::customOperators)

    @Test
    public fun `K-12 ordered class members`(): Unit = verify("K-12", ::memberOrder)

    @Test
    public fun `K-13 lean companions`(): Unit = verify("K-13", ::companionContents)

    @Test
    public fun `K-14 no reflection imports`(): Unit = verify("K-14", ::reflectionImports)

    @Test
    public fun `K-15 narrow nonempty catches`(): Unit = verify("K-15", ::exceptionHandlers)

    @Test
    public fun `K-16 structured concurrency`(): Unit = verify("K-16", ::coroutineGlobals)

    @Test
    public fun `K-17 injected time randomness and IDs`(): Unit = verify("K-17", ::nondeterministicGlobals)
}

internal data class Source(
    internal val path: String,
    internal val psi: KtFile,
)

internal data class Finding(
    internal val element: PsiElement,
    internal val reason: String,
    internal val identity: String = tokens(element),
)

private val repository: File = File(System.getProperty("user.dir"))

// Konsist owns scope discovery and parsing. This adapter exposes the parsed tree for
// expression-level checks that its declaration API does not expose.
private fun loadSources(): List<Source> {
    val paths =
        System
            .getProperty("konsist.modules")
            .split(',')
            .flatMap { module ->
                val sourceSets =
                    File(repository, "$module/src")
                        .listFiles()
                        .orEmpty()
                        .filter { it.isDirectory && (it.name == "main" || it.name.endsWith("Main")) }
                val files = sourceSets.flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
                assertTrue(files.isNotEmpty(), "No Kotlin main sources found for $module")
                files.map { it.relativeTo(repository).invariantSeparatorsPath }
            }.toSet()
    val sources =
        Konsist.scopeFromFiles(paths).files.map { file ->
            val absolutePath = repository.resolve(file.path)
            Source(absolutePath.relativeTo(repository).invariantSeparatorsPath, (file as KoFileDeclarationCore).ktFile)
        }
    assertEquals(paths, sources.map { it.path }.toSet(), "Konsist scope differs from discovered main sources")
    sources.forEach { source ->
        val errors = source.psi.collectDescendantsOfType<PsiErrorElement>()
        assertTrue(errors.isEmpty(), "Could not parse ${source.path}: ${errors.map { it.errorDescription }}")
    }
    return sources.sortedBy { it.path }
}

private val sources: List<Source> by lazy(::loadSources)

private fun verify(
    rule: String,
    inspect: (Source) -> List<Finding>,
) {
    val baseline = File(repository, "config/konsist/$rule.txt")
    val findings =
        sources
            .flatMap { source ->
                val counts = mutableMapOf<String, Int>()
                inspect(source).sortedBy { it.element.textOffset }.map { finding ->
                    val base = "${source.path}:${declarationKey(finding.element)}:${finding.reason}@${digest(finding.identity)}"
                    val occurrence = counts.getOrDefault(base, 0) + 1
                    counts[base] = occurrence
                    val line =
                        source.psi.text
                            .take(finding.element.textOffset)
                            .count { it == '\n' } + 1
                    "$base#$occurrence" to line
                }
            }.toMap()
    if (System.getProperty("konsist.update").toBoolean()) {
        if (findings.isNotEmpty() || baseline.exists()) {
            baseline.parentFile.mkdirs()
            baseline.writeText(findings.keys.sorted().joinToString("") { "$it\n" })
        }
        return
    }

    val lines = if (baseline.exists()) baseline.readLines() else emptyList()
    val expected = lines.toSet()
    assertEquals(expected.sorted(), lines, "$rule baseline must be sorted with no duplicate keys")
    val added = findings.keys - expected
    val stale = expected - findings.keys
    assertTrue(
        added.isEmpty() && stale.isEmpty(),
        buildString {
            appendLine("$rule baseline mismatch (${added.size} new; ${stale.size} stale)")
            added.sorted().forEach { appendLine("New at line ${findings[it]}: $it") }
            stale.sorted().forEach { appendLine("Remove stale entry: $it") }
        },
    )
}

internal fun tokens(element: PsiElement): String =
    when {
        element is PsiWhiteSpace || element is PsiComment -> ""
        element.firstChild == null -> element.text
        else -> generateSequence(element.firstChild) { it.nextSibling }.joinToString("\u0000", transform = ::tokens)
    }

private fun declarationKey(element: PsiElement): String =
    element.parentsWithSelf
        .filterIsInstance<KtNamedDeclaration>()
        .mapNotNull { declaration ->
            val name = declaration.name ?: return@mapNotNull null
            if (declaration is KtNamedFunction) {
                val receiver =
                    declaration.receiverTypeReference
                        ?.text
                        ?.let { "$it." }
                        .orEmpty()
                val params = declaration.valueParameters.joinToString(",") { it.typeReference?.text.orEmpty() }
                "$receiver$name($params)"
            } else {
                name
            }
        }.toList()
        .asReversed()
        .joinToString("/")
        .replace(Regex("\\s+"), "")
        .ifEmpty { "<file>" }

private fun digest(text: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()), 0, 8)
