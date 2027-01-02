package com.parsleyj.vektor.buildksp

import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import java.io.File

private const val SOURCE_OPTION = "vektor.buildTwins.source"
private const val PACKAGE = "com.parsleyj.vektor.build"
private const val BUILD_PACKAGE = "com.parsleyj.vektor"
private const val BUILD_TYPE = "com.parsleyj.vektor.document.Build"
private const val DETACHED_ANNOTATION = "DetachedBlock"
private const val TWIN_ANNOTATION = "DslTwin"
private const val COLLECTED_PARAMETER_ARG = "param"
private const val FRESH_SCOPE_ARG = "scope"
private const val GENERATE_TWIN_ARG = "twin"
private const val TWIN_OPT_OUT = "false"
private const val BLOCK_PARAMETER = "block"
private const val DETACHED_FILE = "BuildDetached"
private const val TWIN_FILE = "BuildDslTwins"

// Twins share the BuildDslKt JVM facade with the hand-written BuildDsl.kt, so moving them into
// a generated file does not move their JVM ABI.
private const val JVM_FACADE = "@file:kotlin.jvm.JvmMultifileClass\n@file:kotlin.jvm.JvmName(\"BuildDslKt\")\n\n"

/** Entry point KSP discovers through `META-INF/services`. */
public class BuildTwinsProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        BuildTwinsProcessor(
            codeGenerator = environment.codeGenerator,
            logger = environment.logger,
            options = environment.options,
        )
}

/** One generated function: its name, `name` to `Type = default` parameter texts, return type. */
private class Signature(
    val name: String,
    val params: List<Pair<String, String>>,
    val ret: String,
)

/** What `@DetachedBlock` says about a factory. */
private class DetachedSpec(
    val param: String,
    val scope: String,
    val twin: Boolean,
)

/** One annotated `Build.*` factory, parsed from `Build.kt`. */
private class Factory(
    val sig: Signature,
    val twin: Boolean,
    val detached: DetachedSpec?,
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
 * The factories now live in `:core-document`; the source path is passed with the
 * [SOURCE_OPTION] KSP option so the processor reads the same one-parameter-per-line declarations.
 */
internal class BuildTwinsProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
    private val options: Map<String, String>,
) : SymbolProcessor {
    private var done = false

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (done) {
            return emptyList()
        }
        done = true
        val sourcePaths =
            options[SOURCE_OPTION]
                ?: error(message = "KSP option $SOURCE_OPTION must name the Build.kt source files")
        val lines = sourcePaths.split(",").flatMap { File(it).readLines() }
        val factories = parseFactories(lines = lines)
        if (factories.isEmpty()) {
            return emptyList()
        }
        val sourceImports = lines.filter { it.startsWith(prefix = "import ") }
        val detachedFactories = factories.filter { it.detached != null }
        val detachedForms =
            detachedFactories.map { factory ->
                factory to detachedSignature(sig = factory.sig, spec = factory.detached ?: error(message = "no detached"))
            }
        // Scopes are named only as annotation strings in Build.kt, which does not import them.
        val scopeImports = detachedFactories.map { "import $PACKAGE.${it.detached?.scope.orEmpty()}" }
        write(
            pkg = BUILD_PACKAGE,
            fileName = DETACHED_FILE,
            header = "@file:kotlin.jvm.JvmName(\"BuildDetachedKt\")\n\n",
            imports =
                imports(
                    lines = sourceImports + scopeImports + listOf("import $BUILD_TYPE"),
                    ownPackage = BUILD_PACKAGE,
                ),
            body =
                detachedForms.joinToString(separator = "\n") { pair ->
                    detachedForm(
                        sig = pair.second,
                        param = pair.first.detached?.param.orEmpty(),
                    )
                },
        )
        val detachedTwins =
            detachedForms
                .filter { it.first.detached?.twin != false }
                .map { it.second }
        val twinSignatures = factories.filter { it.twin }.map { it.sig } + detachedTwins
        val twinImports =
            sourceImports + listOf("import $BUILD_TYPE") +
                detachedTwins.map { "import $BUILD_PACKAGE.${it.name}" }
        write(
            pkg = PACKAGE,
            fileName = TWIN_FILE,
            header = JVM_FACADE,
            imports = imports(lines = twinImports, ownPackage = PACKAGE),
            body = twinSignatures.joinToString(separator = "\n") { twin(sig = it) },
        )
        return emptyList()
    }

    private fun write(
        pkg: String,
        fileName: String,
        header: String,
        imports: List<String>,
        body: String,
    ) {
        val text =
            buildString {
                append("// GENERATED by build-logic/build-twins-ksp from the annotated factories in Build.kt. Do not edit.\n")
                append(header)
                append("package $pkg\n\n")
                imports.forEach { append(it).append('\n') }
                append('\n')
                append(body)
            }
        codeGenerator
            .createNewFile(
                dependencies = Dependencies(aggregating = false),
                packageName = pkg,
                fileName = fileName,
            ).bufferedWriter()
            .use { it.write(text) }
    }

    private fun detachedSignature(
        sig: Signature,
        spec: DetachedSpec,
    ): Signature {
        require(
            value = sig.params.any { it.first == spec.param },
        ) { "Build.${sig.name} has no parameter `${spec.param}` to collect into" }
        val block = BLOCK_PARAMETER to "context(${spec.scope}) () -> Unit"
        return Signature(name = sig.name, params = sig.params.filterNot { it.first == spec.param } + block, ret = sig.ret)
    }

    private fun detachedForm(
        sig: Signature,
        param: String,
    ): String {
        val scope =
            sig.params
                .last()
                .second
                .removePrefix(prefix = "context(")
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

private fun parseFactories(lines: List<String>): List<Factory> {
    val factories = mutableListOf<Factory>()
    var pendingTwin = false
    var pendingDetached: DetachedSpec? = null
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trim()
        if (line.startsWith(prefix = "@$TWIN_ANNOTATION") || line.contains(other = "@$TWIN_ANNOTATION")) {
            pendingTwin = true
        }
        if (line.startsWith(prefix = "@$DETACHED_ANNOTATION")) {
            pendingDetached = parseDetached(text = line)
        }
        val funMatch = Regex(pattern = """^(?:@\w+(?:\([^)]*\))?\s+)*public fun (?:[\w.<>?, ]+\.)?(\w+)\($""").find(input = line)
        if (funMatch != null) {
            val name = funMatch.groupValues[1]
            val params = mutableListOf<Pair<String, String>>()
            var ret: String? = null
            var j = i + 1
            while (j < lines.size) {
                val paramLine = lines[j].trim()
                val end = Regex(pattern = """^\):\s*([\w<>?,. ]+?)\s*(?:=|\{|$)""").find(input = paramLine)
                if (end != null) {
                    ret = end.groupValues[1].trim()
                    break
                }
                val withoutComma = paramLine.removeSuffix(suffix = ",")
                val colon = withoutComma.indexOf(char = ':')
                if (colon > 0) {
                    val pName = withoutComma.substring(startIndex = 0, endIndex = colon).trim()
                    val pType = withoutComma.substring(startIndex = colon + 1).trim()
                    params += pName to pType
                }
                j++
            }
            require(value = ret != null) { "Build.$name needs a return type" }
            factories +=
                Factory(
                    sig = Signature(name = name, params = params, ret = ret),
                    twin = pendingTwin,
                    detached = pendingDetached,
                )
            pendingTwin = false
            pendingDetached = null
            i = j
        }
        i++
    }
    return factories
}

private fun parseDetached(text: String): DetachedSpec {
    val args = Regex(pattern = """(\w+)\s*=\s*(?:"([^"]*)"|(\w+))""").findAll(input = text)
    val values =
        args.associate { match ->
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            match.groupValues[1] to value
        }
    return DetachedSpec(
        param = values[COLLECTED_PARAMETER_ARG] ?: error(message = "@DetachedBlock needs a param"),
        scope = values[FRESH_SCOPE_ARG] ?: error(message = "@DetachedBlock needs a scope"),
        twin = values[GENERATE_TWIN_ARG] != TWIN_OPT_OUT,
    )
}

private fun imports(
    lines: List<String>,
    ownPackage: String,
): List<String> =
    lines
        .filterNot { it.removePrefix(prefix = "import ").substringBeforeLast(delimiter = '.') == ownPackage }
        .distinct()
        .sorted()
