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

/** Chapter catalog directory, relative to the repository root. */
private const val SVG11_CATALOG_DIR: String = "docs/conformance/svg11"

/** Extension of a chapter catalog file. */
private const val CATALOG_EXTENSION: String = "toml"

/** Filename prefix that keeps a file out of the catalog, such as `_index.toml`. */
private const val EXCLUDED_FILE_PREFIX: String = "_"

private const val META_TABLE: String = "meta"
private const val REQ_TABLE: String = "req"
private const val QUOTE_MARK: String = "\""

private const val KEY_CHAPTER: String = "chapter"
private const val KEY_TITLE: String = "title"
private const val KEY_SPEC_URL: String = "spec_url"
private const val KEY_EDITION: String = "edition"
private const val KEY_SECTION: String = "section"
private const val KEY_ANCHOR: String = "anchor"
private const val KEY_LEVEL: String = "level"
private const val KEY_TEXT: String = "text"
private const val KEY_TEXT_SHA: String = "text_sha"
private const val KEY_STATUS: String = "status"
private const val KEY_NOTES: String = "notes"
private const val KEY_ADR: String = "adr"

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
    val dir = File(repoRoot, SVG11_CATALOG_DIR)
    require(dir.isDirectory) { "conformance catalog dir not found: $dir" }
    val files =
        dir
            .listFiles { f -> f.isFile && f.extension == CATALOG_EXTENSION && !f.name.startsWith(EXCLUDED_FILE_PREFIX) }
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
        file.children.firstOrNull { it is TomlTable && it.name == META_TABLE } as? TomlTable
            ?: schemaError("chapter catalog missing [meta] table")
    val metaFields = primitiveFields(metaTable)
    val chapter = metaFields.long(KEY_CHAPTER) ?: schemaError("[meta] missing integer `chapter`")
    val title = metaFields.string(KEY_TITLE) ?: schemaError("[meta] missing `title`")
    val specUrl = metaFields.string(KEY_SPEC_URL) ?: schemaError("[meta] missing `spec_url`")
    val edition = metaFields.string(KEY_EDITION) ?: schemaError("[meta] missing `edition`")

    val reqTable =
        file.children.firstOrNull { it is TomlTable && it.name == REQ_TABLE } as? TomlTable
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
        setOf(KEY_SECTION, KEY_ANCHOR, KEY_LEVEL, KEY_TEXT, KEY_TEXT_SHA, KEY_STATUS, KEY_NOTES, KEY_ADR)
    val unknown = fields.keys - known
    if (unknown.isNotEmpty()) {
        schemaError("$id has unknown field(s): ${unknown.joinToString()}")
    }

    return Requirement(
        id = id,
        chapter = chapter,
        section = fields.string(KEY_SECTION) ?: schemaError("$id missing `section`"),
        anchor = fields.string(KEY_ANCHOR),
        level = Level.fromToken(fields.string(KEY_LEVEL) ?: schemaError("$id missing `level`")),
        text = fields.string(KEY_TEXT) ?: schemaError("$id missing `text`"),
        textSha = fields.string(KEY_TEXT_SHA),
        status = Status.fromToken(fields.string(KEY_STATUS) ?: schemaError("$id missing `status`")),
        notes = fields.string(KEY_NOTES).orEmpty(),
        adr = fields.string(KEY_ADR),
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
            is TomlTable -> name.removeSurrounding(QUOTE_MARK)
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
