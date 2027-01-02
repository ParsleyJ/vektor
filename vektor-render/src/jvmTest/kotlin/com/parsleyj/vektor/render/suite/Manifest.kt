package com.parsleyj.vektor.render.suite

import com.akuleshov7.ktoml.TomlInputConfig
import com.akuleshov7.ktoml.parsers.TomlParser
import com.akuleshov7.ktoml.tree.nodes.TomlInlineTable
import com.akuleshov7.ktoml.tree.nodes.TomlKeyValuePrimitive
import com.akuleshov7.ktoml.tree.nodes.TomlNode
import com.akuleshov7.ktoml.tree.nodes.TomlStubEmptyNode
import com.akuleshov7.ktoml.tree.nodes.TomlTable
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBasicString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBoolean
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlDouble
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLiteralString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLong
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlValue
import java.nio.file.Files
import java.nio.file.Path

/**
 * Per-entry expectation policy in an `expected.toml` manifest.
 *
 * Three states model the lifecycle of a fixture:
 *
 * * [Skip] — the rasterizer has nothing to assert against this fixture yet
 *   (out-of-scope, or fixture deliberately ignored).
 * * [Fail] — the fixture is asserted to score *below* its threshold today.
 *   A regression sentinel: when the rasterizer improves enough that the
 *   entry starts passing, the suite test fails and the entry must be
 *   graduated to [Pass].
 * * [Pass] — the fixture is asserted to score *at or above* its threshold.
 *   The default threshold is the entry's [Pass.score]; [Pass.perTarget]
 *   overrides apply per surface (jvm/android/ios/desktop/web). Required
 *   when [Pass.textHeavy] is true (text rendering varies enough across
 *   surfaces to need per-target leeway).
 *
 * [Fail] and [Pass] share the [WithThreshold] supertype so the SSIM-floor
 * lookup ([thresholdFor]) is a total function on the policies that actually
 * have a threshold — [Skip] is excluded at the type level.
 */
sealed interface EntryPolicy {
    data object Skip : EntryPolicy

    /** Policies that produce a target-specific SSIM floor. */
    sealed interface WithThreshold : EntryPolicy

    data class Fail(
        val threshold: Float = DEFAULT_FAIL_THRESHOLD,
    ) : WithThreshold

    data class Pass(
        val score: Float,
        val textHeavy: Boolean = false,
        val perTarget: Map<String, Float> = emptyMap(),
    ) : WithThreshold

    companion object {
        /**
         * Below this SSIM, a [Fail]-tagged entry is still failing as
         * expected. Above it, a regression test fires.
         */
        const val DEFAULT_FAIL_THRESHOLD = 90f
    }
}

/**
 * SSIM floor to assert against on [target]. [EntryPolicy.Pass] consults its
 * `per_target` overrides then falls back to `score`; [EntryPolicy.Fail]
 * returns its single threshold.
 */
fun EntryPolicy.WithThreshold.thresholdFor(target: String): Float =
    when (this) {
        is EntryPolicy.Pass -> perTarget[target] ?: score
        is EntryPolicy.Fail -> threshold
    }

/**
 * Parsed `expected.toml`. The [entries] map is keyed by fixture path
 * relative to the suite root (e.g. `shapes/rect/01-fill.svg`). Missing
 * keys default to [EntryPolicy.Skip] via [policyFor].
 */
data class Manifest(
    val entries: Map<String, EntryPolicy>,
) {
    fun policyFor(relativePath: String): EntryPolicy = entries[relativePath] ?: EntryPolicy.Skip

    companion object {
        val EMPTY: Manifest = Manifest(entries = emptyMap())
    }
}

/**
 * Load and parse an `expected.toml` from disk. Returns [Manifest.EMPTY]
 * when the file has no `[entries]` table (or the table is empty).
 *
 * @throws IllegalArgumentException on schema violations (unknown value
 * shape, malformed inline table).
 */
fun loadManifest(path: Path): Manifest {
    require(value = Files.exists(path)) { "manifest file not found: $path" }
    val text: String = Files.readString(path)
    return parseManifest(text = text)
}

/** Parse a TOML string into a [Manifest]. Exposed for direct testing. */
fun parseManifest(text: String): Manifest {
    val parser = TomlParser(config = TomlInputConfig())
    val file = parser.parseString(toml = text)
    val entriesTable =
        file.children.firstOrNull { node ->
            node is TomlTable && node.name == "entries"
        } as? TomlTable ?: return Manifest.EMPTY

    val entries = mutableMapOf<String, EntryPolicy>()
    for (child in entriesTable.children) {
        if (child is TomlStubEmptyNode) {
            continue
        }
        val (key, policy) = parseEntry(node = child)
        entries[key] = policy
    }
    return Manifest(entries = entries)
}

private fun parseEntry(node: TomlNode): Pair<String, EntryPolicy> =
    when (node) {
        // ktoml >=0.7 promotes inline tables to (synthetic) TomlTable subtables;
        // 0.6 and below kept them as TomlInlineTable. Both shapes carry the same
        // semantics for our schema, so we handle them uniformly.
        is TomlInlineTable, is TomlTable -> node.dequotedName to parseRichEntry(table = node)

        is TomlKeyValuePrimitive -> node.key.last() to parseScalarEntry(kv = node)

        else -> schemaError(message = "unsupported entry node ${node::class.simpleName} ($node)")
    }

private fun parseScalarEntry(kv: TomlKeyValuePrimitive): EntryPolicy {
    val v = kv.value
    v.asFloat()?.let { return EntryPolicy.Pass(score = it) }
    v.asString()?.let { return parseTagString(s = it) }
    schemaError(message = "unsupported scalar value type ${v::class.simpleName} for key ${kv.key.last()}")
}

private fun parseTagString(s: String): EntryPolicy =
    when (s.lowercase()) {
        "skip" -> EntryPolicy.Skip

        "fail" -> EntryPolicy.Fail()

        else ->
            schemaError(
                message = "unrecognized policy string \"$s\"; expected \"skip\" or \"fail\" or a numeric score",
            )
    }

private fun parseRichEntry(table: TomlNode): EntryPolicy.Pass {
    var score: Float? = null
    var textHeavy = false
    var perTarget: Map<String, Float> = emptyMap()

    for (child in table.tableChildren()) {
        when (child) {
            is TomlStubEmptyNode -> {}

            is TomlKeyValuePrimitive -> {
                when (val key = child.key.last()) {
                    "score" -> {
                        score = child.value.asFloat()
                            ?: schemaError(message = "`score` must be numeric; got ${child.value::class.simpleName}")
                    }

                    "text_heavy" -> {
                        textHeavy = child.value.asBoolean()
                            ?: schemaError(
                                message = "`text_heavy` must be boolean; got ${child.value::class.simpleName}",
                            )
                    }

                    else -> {
                        schemaError(message = "unknown rich-entry field: \"$key\"")
                    }
                }
            }

            is TomlInlineTable, is TomlTable -> {
                val name = child.dequotedName
                if (name != "per_target") {
                    schemaError(message = "unknown rich-entry sub-table: \"$name\"")
                }
                perTarget = parsePerTarget(node = child)
            }

            else -> {
                schemaError(message = "unsupported rich-entry child ${child::class.simpleName}")
            }
        }
    }

    val resolvedScore = score ?: schemaError(message = "rich entry missing required `score` field")
    if (textHeavy && perTarget.isEmpty()) {
        schemaError(message = "rich entry with text_heavy=true must declare per_target overrides")
    }
    return EntryPolicy.Pass(score = resolvedScore, textHeavy = textHeavy, perTarget = perTarget)
}

private fun parsePerTarget(node: TomlNode): Map<String, Float> {
    val result = mutableMapOf<String, Float>()
    for (child in node.tableChildren()) {
        if (child is TomlStubEmptyNode) {
            continue
        }
        if (child !is TomlKeyValuePrimitive) {
            schemaError(message = "per_target table must hold only numeric values; got ${child::class.simpleName}")
        }
        val key = child.key.last()
        result[key] = child.value.asFloat()
            ?: schemaError(message = "per_target[$key] must be a number; got ${child.value::class.simpleName}")
    }
    return result
}

/**
 * `name` reflects only the *last* segment of the dotted key. [TomlTable]
 * surrounds it with quotes when the source key was quoted ("foo.svg" in
 * the file becomes `name = "\"foo.svg\""`); [TomlInlineTable] does not.
 */
private val TomlNode.dequotedName: String
    get() =
        when (this) {
            is TomlInlineTable -> name
            is TomlTable -> name.removeSurrounding(delimiter = "\"")
            else -> schemaError(message = "not a table-shaped node: ${this::class.simpleName}")
        }

private fun TomlNode.tableChildren(): List<TomlNode> =
    when (this) {
        is TomlInlineTable -> children
        is TomlTable -> children
        else -> schemaError(message = "not a table-shaped node: ${this::class.simpleName}")
    }

private fun TomlValue.asFloat(): Float? =
    when (this) {
        is TomlLong -> (content as Long).toFloat()
        is TomlDouble -> (content as Double).toFloat()
        else -> null
    }

private fun TomlValue.asBoolean(): Boolean? =
    when (this) {
        is TomlBoolean -> content as Boolean
        else -> null
    }

private fun TomlValue.asString(): String? =
    when (this) {
        is TomlBasicString, is TomlLiteralString -> content as String
        else -> null
    }

private fun schemaError(message: String): Nothing = throw IllegalArgumentException(message)
