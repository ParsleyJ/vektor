package com.parsleyj.vektor.render.suite

import com.akuleshov7.ktoml.TomlInputConfig
import com.akuleshov7.ktoml.parsers.TomlParser
import com.akuleshov7.ktoml.tree.nodes.TomlInlineTable
import com.akuleshov7.ktoml.tree.nodes.TomlKeyValuePrimitive
import com.akuleshov7.ktoml.tree.nodes.TomlNode
import com.akuleshov7.ktoml.tree.nodes.TomlStubEmptyNode
import com.akuleshov7.ktoml.tree.nodes.TomlTable
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlDouble
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLong
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBoolean
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBasicString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLiteralString
import java.nio.file.Files
import java.nio.file.Path

/**
 * Per-entry expectation policy in an `expected.toml` manifest.
 *
 * Three states model the lifecycle of a fixture:
 *
 * * [Skip] — the rasterizer has nothing to assert against this fixture yet
 *   (phase out-of-scope, or fixture deliberately ignored).
 * * [Fail] — the fixture is asserted to score *below* its threshold today.
 *   A regression sentinel: when the rasterizer improves enough that the
 *   entry starts passing, the suite test fails and the entry must be
 *   graduated to [Pass].
 * * [Pass] — the fixture is asserted to score *at or above* its threshold.
 *   The default threshold is the entry's [Pass.score]; [Pass.perTarget]
 *   overrides apply per surface (jvm/android/ios/desktop/web). Required
 *   when [Pass.textHeavy] is true (text rendering varies enough across
 *   surfaces to need per-target leeway).
 */
sealed interface EntryPolicy {
    data object Skip : EntryPolicy
    data class Fail(val threshold: Float = DEFAULT_FAIL_THRESHOLD) : EntryPolicy
    data class Pass(
        val score: Float,
        val textHeavy: Boolean = false,
        val perTarget: Map<String, Float> = emptyMap(),
    ) : EntryPolicy

    companion object {
        /**
         * Below this SSIM, a [Fail]-tagged entry is still failing as
         * expected. Above it, a regression test fires.
         */
        const val DEFAULT_FAIL_THRESHOLD = 90f
    }
}

/**
 * Parsed `expected.toml`. The [entries] map is keyed by fixture path
 * relative to the suite root (e.g. `shapes/rect/01-fill.svg`). Missing
 * keys default to [EntryPolicy.Skip] via [policyFor].
 */
data class Manifest(val entries: Map<String, EntryPolicy>) {
    fun policyFor(relativePath: String): EntryPolicy =
        entries[relativePath] ?: EntryPolicy.Skip

    /**
     * Threshold to assert against on [target]. For [EntryPolicy.Pass],
     * looks up `per_target[target]` then falls back to [EntryPolicy.Pass.score].
     * For [EntryPolicy.Fail], the entry's [EntryPolicy.Fail.threshold].
     */
    fun thresholdFor(policy: EntryPolicy, target: String): Float = when (policy) {
        is EntryPolicy.Pass -> policy.perTarget[target] ?: policy.score
        is EntryPolicy.Fail -> policy.threshold
        EntryPolicy.Skip -> error("Skip has no threshold")
    }

    companion object {
        val EMPTY: Manifest = Manifest(emptyMap())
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
    require(Files.exists(path)) { "manifest file not found: $path" }
    val text = Files.readString(path)
    return parseManifest(text)
}

/** Parse a TOML string into a [Manifest]. Exposed for direct testing. */
fun parseManifest(text: String): Manifest {
    val parser = TomlParser(TomlInputConfig())
    val file = parser.parseString(text)
    val entriesTable = file.children.firstOrNull { node ->
        node is TomlTable && node.name == "entries"
    } as? TomlTable ?: return Manifest.EMPTY

    val entries = mutableMapOf<String, EntryPolicy>()
    for (child in entriesTable.children) {
        if (child is TomlStubEmptyNode) continue
        val (key, policy) = parseEntry(child)
        entries[key] = policy
    }
    return Manifest(entries)
}

private fun parseEntry(node: TomlNode): Pair<String, EntryPolicy> {
    return when (node) {
        is TomlInlineTable -> {
            val key = node.name
            val pairs = childPairs(node.children)
            key to parseRichEntry(pairs)
        }
        is TomlTable -> {
            // ktoml >=0.7 promotes inline tables to (synthetic) sub-tables.
            // The table's `name` reflects only the *last* segment of the
            // dotted key, with surrounding quotes if the key was quoted.
            val key = node.name.removeSurrounding("\"")
            val pairs = childPairs(node.children)
            key to parseRichEntry(pairs)
        }
        is TomlKeyValuePrimitive -> {
            val key = node.key.last()
            key to parseScalarEntry(node)
        }
        else -> error("unsupported entry node ${node::class.simpleName} ($node)")
    }
}

private fun parseScalarEntry(kv: TomlKeyValuePrimitive): EntryPolicy = when (val v = kv.value) {
    is TomlLong -> EntryPolicy.Pass(score = (v.content as Long).toFloat())
    is TomlDouble -> EntryPolicy.Pass(score = (v.content as Double).toFloat())
    is TomlBasicString, is TomlLiteralString -> parseTagString(v.content as String)
    else -> error("unsupported scalar value type ${v::class.simpleName} for key ${kv.key.last()}")
}

private fun parseTagString(s: String): EntryPolicy = when (s.lowercase()) {
    "skip" -> EntryPolicy.Skip
    "fail" -> EntryPolicy.Fail()
    else -> error("unrecognized policy string \"$s\"; expected \"skip\" or \"fail\" or a numeric score")
}

private fun parseRichEntry(pairs: Map<String, Any>): EntryPolicy {
    val score = (pairs["score"] as? Number)?.toFloat()
        ?: error("rich entry missing required `score` field; pairs=$pairs")
    val textHeavy = (pairs["text_heavy"] as? Boolean) ?: false
    @Suppress("UNCHECKED_CAST")
    val perTarget = (pairs["per_target"] as? Map<String, Float>) ?: emptyMap()
    if (textHeavy && perTarget.isEmpty()) {
        error("rich entry with text_heavy=true must declare per_target overrides")
    }
    return EntryPolicy.Pass(score = score, textHeavy = textHeavy, perTarget = perTarget)
}

private fun childPairs(children: List<TomlNode>): Map<String, Any> {
    val result = mutableMapOf<String, Any>()
    for (child in children) {
        when (child) {
            is TomlStubEmptyNode -> {} // no payload
            is TomlKeyValuePrimitive -> result[child.key.last()] = scalarFor(child)
            is TomlInlineTable -> result[child.name] = nestedFloatMap(child.children)
            is TomlTable -> result[child.name.removeSurrounding("\"")] = nestedFloatMap(child.children)
            else -> error("unsupported field-table child ${child::class.simpleName}")
        }
    }
    return result
}

private fun nestedFloatMap(children: List<TomlNode>): Map<String, Float> {
    val result = mutableMapOf<String, Float>()
    for (child in children) {
        if (child is TomlStubEmptyNode) continue
        if (child !is TomlKeyValuePrimitive) {
            error("nested per_target table must hold only numeric values; got ${child::class.simpleName}")
        }
        val key = child.key.last()
        val v = child.value
        result[key] = when (v) {
            is TomlLong -> (v.content as Long).toFloat()
            is TomlDouble -> (v.content as Double).toFloat()
            else -> error("per_target[$key] must be a number; got ${v::class.simpleName}")
        }
    }
    return result
}

private fun scalarFor(kv: TomlKeyValuePrimitive): Any = when (val v = kv.value) {
    is TomlLong -> (v.content as Long).toFloat()
    is TomlDouble -> (v.content as Double).toFloat()
    is TomlBoolean -> v.content as Boolean
    is TomlBasicString, is TomlLiteralString -> v.content as String
    else -> error("unsupported scalar type ${v::class.simpleName} for ${kv.key.last()}")
}
