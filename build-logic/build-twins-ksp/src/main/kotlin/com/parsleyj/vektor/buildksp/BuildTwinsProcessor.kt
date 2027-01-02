package com.parsleyj.vektor.buildksp

import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.FileLocation
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.Location
import com.google.devtools.ksp.symbol.NonExistLocation
import java.io.File

private const val TWIN = "com.parsleyj.vektor.build.internal.inbound.DslTwin"
private const val PACKAGE = "com.parsleyj.vektor.build"
private const val BUILD_PACKAGE = "com.parsleyj.vektor"
private const val MARKER_PACKAGE = "com.parsleyj.vektor.build.internal.inbound"
private const val DETACHED_ANNOTATION = "DetachedBlock"
private const val DETACHED = "$MARKER_PACKAGE.$DETACHED_ANNOTATION"
private const val COLLECTED_PARAMETER_ARG = "param"
private const val FRESH_SCOPE_ARG = "scope"
private const val GENERATE_TWIN_ARG = "twin"
private const val TWIN_OPT_OUT = "false"
private const val BLOCK_PARAMETER = "block"
private const val CONTEXT_TYPE_PREFIX = "context("
private const val IMPORT_PREFIX = "import "
private const val DETACHED_FILE = "BuildDetached"
private const val TWIN_FILE = "BuildDslTwins"

// Twins share the BuildDslKt JVM facade with the hand-written BuildDsl.kt, so moving them into
// a generated file does not move their JVM ABI.
private const val JVM_FACADE = "@file:kotlin.jvm.JvmMultifileClass\n@file:kotlin.jvm.JvmName(\"BuildDslKt\")\n\n"

/** Entry point KSP discovers through `META-INF/services`. */
public class BuildTwinsProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        BuildTwinsProcessor(codeGenerator = environment.codeGenerator, logger = environment.logger)
}

/** One generated function: its name, `name` to `Type = default` parameter texts, return type. */
private class Signature(
    val name: String,
    val params: List<Pair<String, String>>,
    val ret: String,
)

/**
 * Generates, from the hand-written factories in `Build.kt`:
 * - `BuildDetached.kt`: for every list-overload factory annotated with `@DetachedBlock`, its
 *   detached-block form `Build.name(..., block)` as an extension on `Build`: the factory's
 *   parameters minus the collected list one, plus a trailing `block` run in a fresh scope whose
 *   same-named list fills that parameter.
 * - `BuildDslTwins.kt`: for every `@DslTwin` factory and every `@DetachedBlock(twin = true)`
 *   detached form, a `context(scope: ContainerScope)` twin with the identical parameter list that
 *   calls it and appends the result to the scope. A `block` parameter gains the `= {}` default.
 *
 * KSP exposes whether a parameter has a default but not the default expression, so parameter
 * text is read from the source file: one parameter per line, which ktlint already enforces.
 */
internal class BuildTwinsProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
) : SymbolProcessor {
    private var done = false
    private val fileLines = HashMap<String, List<String>>()

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (done) {
            return emptyList()
        }
        done = true
        val twinned = annotated(resolver = resolver, annotation = TWIN)
        val detached = annotated(resolver = resolver, annotation = DETACHED)
        if (twinned.isEmpty() && detached.isEmpty()) {
            return emptyList()
        }
        val sources = (twinned + detached).mapNotNull { it.containingFile }.distinct()
        val sourceImports =
            sources
                .flatMap {
                    File(
                        it.filePath,
                    ).readLines()
                }.filter { it.startsWith(prefix = IMPORT_PREFIX) }

        val detachedForms = detached.map { it to detachedSignature(fn = it) }
        // Scopes are named only as annotation strings in Build.kt, which does not import them.
        val scopeImports = detached.map { "import $PACKAGE.${argument(fn = it, name = FRESH_SCOPE_ARG)}" }
        write(
            sources = sources,
            pkg = BUILD_PACKAGE,
            fileName = DETACHED_FILE,
            header = "@file:kotlin.jvm.JvmName(\"BuildDetachedKt\")\n\n",
            imports = imports(lines = sourceImports + scopeImports, ownPackage = BUILD_PACKAGE),
            body =
                detachedForms.joinToString(separator = "\n") {
                    detachedForm(sig = it.second, param = argument(fn = it.first, name = COLLECTED_PARAMETER_ARG))
                },
        )

        val detachedTwins =
            detachedForms
                .filter {
                    argument(fn = it.first, name = GENERATE_TWIN_ARG) != TWIN_OPT_OUT
                }.map { it.second }
        val twinImports =
            sourceImports + "import com.parsleyj.vektor.Build" +
                detachedTwins.map { "import $BUILD_PACKAGE.${it.name}" }
        write(
            sources = sources,
            pkg = PACKAGE,
            fileName = TWIN_FILE,
            header = JVM_FACADE,
            imports = imports(lines = twinImports, ownPackage = PACKAGE),
            body =
                (
                    twinned.map(
                        transform = ::signature,
                    ) + detachedTwins
                ).joinToString(separator = "\n") { twin(sig = it) },
        )
        return emptyList()
    }

    private fun write(
        sources: List<KSFile>,
        pkg: String,
        fileName: String,
        header: String,
        imports: List<String>,
        body: String,
    ) {
        val text =
            buildString {
                append(
                    "// GENERATED by build-logic/build-twins-ksp from the annotated factories in Build.kt. Do not edit.\n",
                )
                append(header)
                append("package $pkg\n\n")
                imports.forEach { append(it).append('\n') }
                append('\n')
                append(body)
            }
        codeGenerator
            .createNewFile(
                dependencies = Dependencies(aggregating = false, *sources.toTypedArray()),
                packageName = pkg,
                fileName = fileName,
            ).bufferedWriter()
            .use { it.write(text) }
    }

    private fun signature(fn: KSFunctionDeclaration): Signature {
        val name = fn.simpleName.asString()
        val params =
            fn.parameters.map { p ->
                val pName = requireNotNull(value = p.name?.asString()) { "unnamed parameter in Build.$name" }
                val loc = location(loc = p.location, what = "Build.$name($pName)")
                pName to
                    paramText(
                        loc = loc,
                        name = pName,
                        lines = fileLines.getOrPut(key = loc.filePath) { File(loc.filePath).readLines() },
                    )
            }
        val ret =
            fn.returnType
                ?.resolve()
                ?.declaration
                ?.simpleName
                ?.asString() ?: error(message = "Build.$name needs a return type")
        return Signature(name = name, params = params, ret = ret)
    }

    /** The factory's signature with the collected list parameter swapped for a trailing `block`. */
    private fun detachedSignature(fn: KSFunctionDeclaration): Signature {
        val sig = signature(fn = fn)
        val param = argument(fn = fn, name = COLLECTED_PARAMETER_ARG)
        require(
            value = sig.params.any { it.first == param },
        ) { "Build.${sig.name} has no parameter `$param` to collect into" }
        val block = BLOCK_PARAMETER to "context(${argument(fn = fn, name = FRESH_SCOPE_ARG)}) () -> Unit"
        return Signature(name = sig.name, params = sig.params.filterNot { it.first == param } + block, ret = sig.ret)
    }

    private fun detachedForm(
        sig: Signature,
        param: String,
    ): String {
        val scope =
            sig.params
                .last()
                .second
                .removePrefix(prefix = CONTEXT_TYPE_PREFIX)
                .substringBefore(delimiter = ')')
        val args =
            sig.params.dropLast(n = 1).joinToString(separator = "") { "${it.first} = ${it.first}, " } +
                "$param = inner.${param}Snapshot()"
        logger.info(message = "detached Build.${sig.name}")
        return buildString {
            append("/**\n")
            append(" * Detached-block form of [Build.${sig.name}]: runs [block] in a fresh [$scope] and passes the\n")
            append(" * collected `$param`. The node is NOT appended to any surrounding scope: use it as an\n")
            append(" * `SvgDocument.append` / `SvgDocument.replace` payload.\n")
            append(" */\n")
            append("public fun Build.${sig.name}(\n")
            sig.params.forEach { append("    ${it.first}: ${it.second},\n") }
            append("): ${sig.ret} {\n")
            append("    val inner = $scope()\n")
            append("    with(inner) { block() }\n")
            append("    return ${sig.name}($args)\n")
            append("}\n")
        }
    }

    private fun twin(sig: Signature): String {
        val args = sig.params.joinToString(separator = ", ") { "${it.first} = ${it.first}" }
        logger.info(message = "twin Build.${sig.name}")
        return buildString {
            append(
                "/** Scope-appending twin of [Build.${sig.name}]: builds the node and appends it to this [ContainerScope]. */\n",
            )
            append("context(scope: ContainerScope)\n")
            append("public fun ${sig.name}(\n")
            sig.params.forEach {
                append("    ${it.first}: ${it.second}")
                    .append(
                        if (it.first == BLOCK_PARAMETER && '=' !in it.second) {
                            " = {}"
                        } else {
                            ""
                        },
                    ).append(",\n")
            }
            append("): ${sig.ret} = Build.${sig.name}($args).also(scope::appendChild)\n")
        }
    }
}

private fun annotated(
    resolver: Resolver,
    annotation: String,
): List<KSFunctionDeclaration> =
    resolver
        .getSymbolsWithAnnotation(annotationName = annotation)
        .filterIsInstance<KSFunctionDeclaration>()
        // Source order, so the generated files are byte-stable across runs.
        .sortedWith(
            comparator =
                compareBy({
                    it.containingFile?.filePath
                }, { location(loc = it.location, what = it.simpleName.asString()).lineNumber }),
        ).toList()

/** Value of `@DetachedBlock`'s argument [name] on [fn], as source text (empty when absent). */
private fun argument(
    fn: KSFunctionDeclaration,
    name: String,
): String =
    fn.annotations
        .first { it.shortName.asString() == DETACHED_ANNOTATION }
        .arguments
        .firstOrNull { it.name?.asString() == name }
        ?.value
        ?.toString()
        .orEmpty()

private fun imports(
    lines: List<String>,
    ownPackage: String,
): List<String> =
    lines
        .filterNot { it.removePrefix(prefix = IMPORT_PREFIX).substringBeforeLast(delimiter = '.') == ownPackage }
        .distinct()
        .sorted()

/**
 * The `Type = default` text of parameter [name], read from exactly the line KSP reports for it;
 * fails rather than guess when that line is not `name: ...,` on its own.
 */
private fun paramText(
    loc: FileLocation,
    name: String,
    lines: List<String>,
): String {
    val line = lines.getOrNull(index = loc.lineNumber - 1).orEmpty()
    return Regex(pattern = """^\s+$name: (.+),$""").find(input = line)?.groupValues?.get(index = 1)
        ?: error(
            message = "${loc.filePath}:${loc.lineNumber}: parameter `$name` must sit alone on its own line, got `$line`",
        )
}

private fun location(
    loc: Location,
    what: String,
): FileLocation =
    when (loc) {
        is FileLocation -> loc
        is NonExistLocation -> error(message = "$what has no source location")
    }
