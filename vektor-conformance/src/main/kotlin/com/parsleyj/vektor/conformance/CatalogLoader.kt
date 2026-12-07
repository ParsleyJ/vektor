package com.parsleyj.vektor.conformance

import com.akuleshov7.ktoml.TomlInputConfig
import com.akuleshov7.ktoml.parsers.TomlParser
import com.akuleshov7.ktoml.tree.nodes.TomlInlineTable
import com.akuleshov7.ktoml.tree.nodes.TomlKeyValuePrimitive
import com.akuleshov7.ktoml.tree.nodes.TomlNode
import com.akuleshov7.ktoml.tree.nodes.TomlStubEmptyNode
import com.akuleshov7.ktoml.tree.nodes.TomlTable
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBasicString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLiteralString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLong
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlValue
import java.io.File

/**
 * One parsed chapter catalog: the `[meta]` header plus its requirements.
 *
 * The TOML shape deliberately mirrors the resvg suite's `expected.toml`
 * (a table of entries whose values are inline tables), so the same ktoml
 * tree walk parses both.
 */
public data class Chapter(
    val chapter: Int,
    val title: String,
    val specUrl: String,
    val edition: String,
    val requirements: List<Requirement>,
)

/**
 * Reads every chapter catalog under `docs/conformance/svg11/` (excluding files
 * whose name starts with `_`, e.g. `_index.toml`) and returns the flattened
 * requirement list. Fails loudly if two files declare the same requirement id.
 */
public fun loadCatalog(repoRoot: File): List<Requirement> {
    val dir = File(repoRoot, "docs/conformance/svg11")
    require(dir.isDirectory) { "conformance catalog dir not found: $dir" }
    val files =
        dir
            .listFiles { f -> f.isFile && f.extension == "toml" && !f.name.startsWith("_") }
            ?.sortedBy { it.name }
            .orEmpty()

    val byId = LinkedHashMap<RequirementId, Requirement>()
    for (file in files) {
        val chapter = parseChapter(file.readText())
        for (req in chapter.requirements) {
            val existing = byId.put(req.id, req)
            if (existing != null) {
                schemaError("duplicate requirement id ${req.id} (seen in more than one catalog file)")
            }
        }
    }
    return byId.values.toList()
}

/** Parses a single chapter TOML document. Exposed for direct testing. */
public fun parseChapter(text: String): Chapter {
    val file = TomlParser(TomlInputConfig()).parseString(text)

    val metaTable =
        file.children.firstOrNull { it is TomlTable && it.name == "meta" } as? TomlTable
            ?: schemaError("chapter catalog missing [meta] table")
    val metaFields = primitiveFields(metaTable)
    val chapter = metaFields.long("chapter") ?: schemaError("[meta] missing integer `chapter`")
    val title = metaFields.string("title") ?: schemaError("[meta] missing `title`")
    val specUrl = metaFields.string("spec_url") ?: schemaError("[meta] missing `spec_url`")
    val edition = metaFields.string("edition") ?: schemaError("[meta] missing `edition`")

    val reqTable =
        file.children.firstOrNull { it is TomlTable && it.name == "req" } as? TomlTable
            ?: schemaError("chapter catalog missing [req] table")

    val requirements =
        reqTable.children.mapNotNull { child ->
            if (child is TomlStubEmptyNode) {
                null
            } else {
                parseRequirement(child, chapter.toInt())
            }
        }

    return Chapter(chapter.toInt(), title, specUrl, edition, requirements)
}

private fun parseRequirement(
    node: TomlNode,
    chapter: Int,
): Requirement {
    if (node !is TomlInlineTable && node !is TomlTable) {
        schemaError("each requirement must be an inline table; got ${node::class.simpleName}")
    }
    val id = RequirementId(node.dequotedName)
    val fields = primitiveFields(node)

    val known =
        setOf("section", "anchor", "level", "text", "text_sha", "status", "notes", "adr")
    val unknown = fields.keys - known
    if (unknown.isNotEmpty()) {
        schemaError("$id has unknown field(s): ${unknown.joinToString()}")
    }

    return Requirement(
        id = id,
        chapter = chapter,
        section = fields.string("section") ?: schemaError("$id missing `section`"),
        anchor = fields.string("anchor"),
        level = Level.fromToken(fields.string("level") ?: schemaError("$id missing `level`")),
        text = fields.string("text") ?: schemaError("$id missing `text`"),
        textSha = fields.string("text_sha"),
        status = Status.fromToken(fields.string("status") ?: schemaError("$id missing `status`")),
        notes = fields.string("notes").orEmpty(),
        adr = fields.string("adr"),
    )
}

/** Collects the primitive `key = value` children of a table into a map by leaf key. */
private fun primitiveFields(node: TomlNode): Map<String, TomlValue> {
    val result = LinkedHashMap<String, TomlValue>()
    for (child in node.tableChildren()) {
        if (child is TomlKeyValuePrimitive) {
            result[child.key.last()] = child.value
        }
    }
    return result
}

private fun Map<String, TomlValue>.string(key: String): String? = this[key]?.asString()

private fun Map<String, TomlValue>.long(key: String): Long? = this[key]?.asLong()

/**
 * `name` is the leaf segment of a table's key; [TomlTable] wraps it in quotes
 * when the source key was quoted (as requirement ids are), [TomlInlineTable]
 * does not. Mirrors the equivalent helper in the resvg suite's `Manifest.kt`.
 */
private val TomlNode.dequotedName: String
    get() =
        when (this) {
            is TomlInlineTable -> name
            is TomlTable -> name.removeSurrounding("\"")
            else -> schemaError("not a table-shaped node: ${this::class.simpleName}")
        }

private fun TomlNode.tableChildren(): List<TomlNode> =
    when (this) {
        is TomlInlineTable -> children
        is TomlTable -> children
        else -> schemaError("not a table-shaped node: ${this::class.simpleName}")
    }

private fun TomlValue.asString(): String? =
    when (this) {
        is TomlBasicString, is TomlLiteralString -> content as? String
        else -> null
    }

private fun TomlValue.asLong(): Long? =
    when (this) {
        is TomlLong -> content as? Long
        else -> null
    }

/** Signals a catalog schema violation. */
internal fun schemaError(message: String): Nothing = throw IllegalArgumentException(message)
