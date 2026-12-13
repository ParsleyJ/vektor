package com.parsleyj.vektor.replay

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/** Schema identifier carried by every manifest; see `verification/schema/replay-v1.json`. */
internal const val SCHEMA_ID: String = "vektor.replay/v1"

internal const val MANIFEST_FILE: String = "manifest.json"
internal const val OUTCOMES_FILE: String = "outcomes.jsonl"
internal const val ROLE_BASELINE: String = "baseline"

private const val HEX_RADIX: Int = 16
private const val BYTE_MASK: Int = 0xff
private const val HASH_ALGORITHM: String = "SHA-256"

/** One observation: discrete fields compare exactly, [floats] by per-field tolerance. */
internal data class OutcomeRow(
    val ordinal: Int,
    val case: String,
    val step: String,
    val kind: String,
    val payload: String,
    val floats: Map<String, Double>,
)

/** Who produced a case directory, from what, and where. Never compared for equality as a whole. */
internal data class Manifest(
    val schema: String,
    val case: String,
    val revision: String,
    val role: String,
    val root: String,
    val cleanTree: Boolean,
    val recordedAt: String,
    val jdk: String,
    val kotlin: String,
    val gradle: String,
    val os: String,
    val arch: String,
    val fixtureHash: String,
    val driverHash: String,
)

/** A case directory read back from disk. */
internal sealed interface CaseRead {
    data class Loaded(
        val manifest: Manifest,
        val rows: List<OutcomeRow>,
    ) : CaseRead

    data class Missing(
        val what: String,
    ) : CaseRead

    data class Malformed(
        val reason: String,
    ) : CaseRead
}

/** Collects the rows of one case in emission order; ordinals are assigned here. */
internal class Trace(
    private val case: String,
) {
    private val collected: MutableList<OutcomeRow> = mutableListOf()

    val rows: List<OutcomeRow> get() = collected.toList()

    fun add(
        step: String,
        kind: String,
        payload: String,
        floats: Map<String, Double> = emptyMap(),
    ) {
        collected += OutcomeRow(collected.size, case, step, kind, payload, floats)
    }
}

internal fun writeCase(
    dir: File,
    manifest: Manifest,
    rows: List<OutcomeRow>,
) {
    dir.mkdirs()
    File(dir, MANIFEST_FILE).writeText(manifestJson(manifest).toString() + "\n")
    File(dir, OUTCOMES_FILE).writeText(rows.joinToString("") { row -> rowJson(row).toString() + "\n" })
}

internal fun readCase(dir: File): CaseRead {
    val manifestFile = File(dir, MANIFEST_FILE)
    val outcomesFile = File(dir, OUTCOMES_FILE)
    return when {
        !manifestFile.isFile -> CaseRead.Missing("no $MANIFEST_FILE in $dir")
        !outcomesFile.isFile -> CaseRead.Missing("no $OUTCOMES_FILE in $dir")
        else -> parseCase(manifestFile, outcomesFile)
    }
}

/** Every directory under [root] holding a manifest, keyed by its case name (the relative path). */
internal fun discoverCases(root: File): Map<String, File> =
    root
        .walkTopDown()
        .filter { file -> file.isFile && file.name == MANIFEST_FILE }
        .associate { file -> file.parentFile.relativeTo(root).invariantSeparatorsPath to file.parentFile }
        .toSortedMap()

/** Hash of every file under [dir], by relative path then bytes, so a rename also changes it. */
internal fun treeHash(dir: File): String {
    val digest = MessageDigest.getInstance(HASH_ALGORITHM)
    dir
        .walkTopDown()
        .filter { file -> file.isFile }
        .sortedBy { file -> file.relativeTo(dir).invariantSeparatorsPath }
        .forEach { file ->
            digest.update(file.relativeTo(dir).invariantSeparatorsPath.encodeToByteArray())
            digest.update(0)
            digest.update(file.readBytes())
        }
    return hex(digest.digest())
}

internal fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance(HASH_ALGORITHM).digest(bytes))

private fun hex(bytes: ByteArray): String =
    bytes.joinToString("") { byte -> (byte.toInt() and BYTE_MASK).toString(HEX_RADIX).padStart(2, '0') }

private fun parseCase(
    manifestFile: File,
    outcomesFile: File,
): CaseRead =
    try {
        val manifest = parseManifest(Json.parseToJsonElement(manifestFile.readText()).jsonObject)
        val rows =
            outcomesFile
                .readLines()
                .filter { line -> line.isNotBlank() }
                .map { line -> parseRow(Json.parseToJsonElement(line).jsonObject) }
        CaseRead.Loaded(manifest, rows)
    } catch (error: SerializationException) {
        CaseRead.Malformed("unreadable JSON: ${error.message}")
    } catch (error: IllegalArgumentException) {
        CaseRead.Malformed("schema mismatch: ${error.message}")
    }

private fun manifestJson(manifest: Manifest): JsonObject =
    JsonObject(
        linkedMapOf(
            "schema" to JsonPrimitive(manifest.schema),
            "case" to JsonPrimitive(manifest.case),
            "revision" to JsonPrimitive(manifest.revision),
            "role" to JsonPrimitive(manifest.role),
            "root" to JsonPrimitive(manifest.root),
            "cleanTree" to JsonPrimitive(manifest.cleanTree),
            "recordedAt" to JsonPrimitive(manifest.recordedAt),
            "runner" to
                JsonObject(
                    linkedMapOf(
                        "jdk" to JsonPrimitive(manifest.jdk),
                        "kotlin" to JsonPrimitive(manifest.kotlin),
                        "gradle" to JsonPrimitive(manifest.gradle),
                    ),
                ),
            "host" to JsonObject(linkedMapOf("os" to JsonPrimitive(manifest.os), "arch" to JsonPrimitive(manifest.arch))),
            "inputs" to
                JsonObject(
                    linkedMapOf(
                        "fixture" to JsonPrimitive(manifest.fixtureHash),
                        "driver" to JsonPrimitive(manifest.driverHash),
                    ),
                ),
        ),
    )

private fun parseManifest(json: JsonObject): Manifest {
    val runner = json.requireObject("runner")
    val host = json.requireObject("host")
    val inputs = json.requireObject("inputs")
    return Manifest(
        schema = json.requireString("schema"),
        case = json.requireString("case"),
        revision = json.requireString("revision"),
        role = json.requireString("role"),
        root = json.requireString("root"),
        cleanTree = requireNotNull(json.requirePrimitive("cleanTree").booleanOrNull) { "cleanTree is not a boolean" },
        recordedAt = json.requireString("recordedAt"),
        jdk = runner.requireString("jdk"),
        kotlin = runner.requireString("kotlin"),
        gradle = runner.requireString("gradle"),
        os = host.requireString("os"),
        arch = host.requireString("arch"),
        fixtureHash = inputs.requireString("fixture"),
        driverHash = inputs.requireString("driver"),
    )
}

private fun rowJson(row: OutcomeRow): JsonObject {
    val fields =
        linkedMapOf<String, JsonElement>(
            "ordinal" to JsonPrimitive(row.ordinal),
            "case" to JsonPrimitive(row.case),
            "step" to JsonPrimitive(row.step),
            "kind" to JsonPrimitive(row.kind),
            "payload" to JsonPrimitive(row.payload),
        )
    if (row.floats.isNotEmpty()) {
        fields["floats"] = JsonObject(row.floats.mapValuesTo(linkedMapOf()) { entry -> JsonPrimitive(entry.value) })
    }
    return JsonObject(fields)
}

private fun parseRow(json: JsonObject): OutcomeRow {
    val floats =
        json["floats"]?.jsonObject?.mapValuesTo(linkedMapOf()) { entry ->
            requireNotNull(entry.value.jsonPrimitive.doubleOrNull) { "float field ${entry.key} is not a number" }
        } ?: emptyMap()
    return OutcomeRow(
        ordinal = requireNotNull(json.requirePrimitive("ordinal").intOrNull) { "ordinal is not an integer" },
        case = json.requireString("case"),
        step = json.requireString("step"),
        kind = json.requireString("kind"),
        payload = json.requireString("payload"),
        floats = floats,
    )
}

private fun JsonObject.requirePrimitive(key: String): JsonPrimitive = requireNotNull(this[key]) { "missing field $key" }.jsonPrimitive

private fun JsonObject.requireString(key: String): String {
    val value = requirePrimitive(key)
    require(value.isString) { "field $key is not a string" }
    return value.content
}

private fun JsonObject.requireObject(key: String): JsonObject = requireNotNull(this[key]) { "missing field $key" }.jsonObject
