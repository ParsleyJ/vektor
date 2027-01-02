package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoImportDeclaration

/** A native wrapper (`ST-03`): a type of `:domain` or `:in-facade` whose one visible property is `Any`. */
internal data class NativeWrapperType(
    val name: String,
    val pkg: String,
    val property: String,
    val qualified: String,
)

/** Core (`ST-03`): only `:in-*` and `:out-*` fill or open a native wrapper. It reads names, not types. */
internal object NativeWrapperUseChecks {
    private val wrapperZones: Set<Zone> = setOf(Zone.DOMAIN, Zone.IN_FACADE)
    private val checkedZones: Set<Zone> = setOf(Zone.ROOT_ASSEMBLY, Zone.DOMAIN, Zone.OTHER)
    private val header: Regex = Regex(pattern = """(?m)^[ \t]*(?:package|import)\b.*$""")

    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val wrappers: List<NativeWrapperType> = wrappersIn(files = files)
        return files.filter { file -> isChecked(file = file) }.flatMap { file ->
            val code: String =
                header.replace(input = Blank.strip(source = file.text)) { match -> " ".repeat(n = match.value.length) }
            val path: String = ScopeHelpers.relPath(file = file)
            wrappers
                .flatMap { wrapper -> file.usesIn(code = code, wrapper = wrapper) }
                .distinctBy { use -> use.first }
                .sortedBy { use -> use.first }
                .map { (offset, use) ->
                    val line: Int = Blank.lineOf(source = file.text, offset = offset)
                    Offence(path = path, what = "ST-03 $use outside :in-* and :out-* at line $line")
                }.distinct()
        }
    }

    private fun wrappersIn(files: List<KoFileDeclaration>): List<NativeWrapperType> =
        files
            .filter { file ->
                !ScopeHelpers.isTestFile(file = file) &&
                    ScopeHelpers.classifyFile(file = file)?.zone in wrapperZones
            }.flatMap { file ->
                val pkg: String = plain(name = file.packagee?.name.orEmpty())
                file
                    .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                    .mapNotNull { type ->
                        val content: String =
                            NativeWrapperChecks.contentOf(declaration = type).singleOrNull()
                                ?: return@mapNotNull null
                        NativeWrapperType(
                            name = type.name,
                            pkg = pkg,
                            property = content.substringBefore(delimiter = ": ").substringAfterLast(delimiter = "."),
                            qualified = type.fullyQualifiedName ?: "$pkg.${type.name}",
                        )
                    }
            }.distinct()
            .sortedBy { wrapper -> wrapper.qualified }

    private fun isChecked(file: KoFileDeclaration): Boolean {
        val module = ScopeHelpers.classifyFile(file = file) ?: return false
        return !ScopeHelpers.isTestFile(file = file) &&
            !ScopeHelpers.isFlatUiKit(file = file) &&
            module.tier != Tier.SAMPLE &&
            module.zone in checkedZones
    }

    /** Each use as its offset in [code] and what it does, such as `'NativeCanvas' is filled`. */
    private fun KoFileDeclaration.usesIn(
        code: String,
        wrapper: NativeWrapperType,
    ): List<Pair<Int, String>> {
        val local: String = localNameIn(wrapper = wrapper).orEmpty()
        val name: String = Regex.escape(literal = local)
        if (local.isEmpty() || !Regex(pattern = """\b$name\b""").containsMatchIn(input = code)) {
            return emptyList()
        }
        val calls: Regex =
            Regex(
                pattern = """(?<!\bclass )\b$name\s*(<[^()]*>)?\s*\(|::\s*$name\b|""" + """\bobject\s*:\s*$name\s*\{""",
            )
        val opened: Regex = Regex(pattern = """(?:\.|::)\s*${Regex.escape(literal = wrapper.property)}\b""")
        val filled: List<Int> =
            calls.offsetsIn(code = code) +
                classesAndInterfacesAndObjects(includeNested = true, includeLocal = true)
                    .flatMap { declaration -> declaration.parents() }
                    .filter { parent ->
                        plain(name = parent.name)
                            .substringBefore(delimiter = '<')
                            .substringAfterLast(delimiter = '.') == local &&
                            parent.delegateName.isNullOrBlank()
                    }.mapNotNull { parent -> offsetOf(location = parent.location) }
        return filled.map { it to "'${wrapper.name}' is filled" } +
            opened.offsetsIn(code = code).map { it to "'${wrapper.name}' is opened" }
    }

    private fun Regex.offsetsIn(code: String): List<Int> =
        findAll(input = code).mapTo(destination = mutableListOf()) { match -> match.range.first }

    private fun KoFileDeclaration.localNameIn(wrapper: NativeWrapperType): String? {
        val direct: KoImportDeclaration? = imports.firstOrNull { plain(name = it.name) == wrapper.qualified }
        if (direct != null) {
            return direct.alias?.name?.let { name -> plain(name = name) } ?: wrapper.name
        }
        val wildcard: Boolean = imports.any { imp -> imp.isWildcard && plain(name = imp.name) == wrapper.pkg }
        val shadowed: Boolean =
            imports.any { imp ->
                imp.alias == null && plain(name = imp.name).substringAfterLast(delimiter = '.') == wrapper.name &&
                    plain(name = imp.name) != wrapper.qualified
            }
        return when {
            (plain(name = packagee?.name.orEmpty()) == wrapper.pkg || wildcard) && !shadowed -> wrapper.name
            else -> null
        }
    }

    private fun KoFileDeclaration.offsetOf(location: String): Int? {
        val parts: List<String> = location.split(":")
        val line: Int? = parts.getOrNull(index = parts.size - 2)?.toIntOrNull()
        val column: Int? = parts.getOrNull(index = parts.size - 1)?.toIntOrNull()
        if (line == null || column == null) {
            return null
        }
        return text.lines().take(n = line - 1).sumOf { lineText -> lineText.length + 1 } + column - 1
    }

    private fun plain(name: String): String = name.replace(oldValue = "`", newValue = "")
}
