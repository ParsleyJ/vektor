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
import java.io.IOException
import java.security.MessageDigest

/** Schema identifier carried by every manifest; see `verification/schema/replay-v1.json`. */
internal const val SCHEMA_ID: String = "vektor.replay/v1"

internal const val MANIFEST_FILE: String = "manifest.json"
internal const val OUTCOMES_FILE: String = "outcomes.jsonl"
internal const val ROLE_BASELINE: String = "baseline"

/** Row kind of a probe wait that hit its deadline: the behaviour under test was not observed. */
internal const val KIND_TIMEOUT: String = "timeout"

/** A full commit id, as `verification/schema/replay-v1.json` requires for `revision`. */
private const val COMMIT_ID_PATTERN: String = "[0-9a-f]{40}"
internal val COMMIT_ID: Regex = Regex(COMMIT_ID_PATTERN)

private const val HEX_RADIX: Int = 16
private const val BYTE_MASK: Int = 0xff
private const val HASH_ALGORITHM: String = "SHA-256"

private const val KEY_SCHEMA: String = "schema"
private const val KEY_CASE: String = "case"
private const val KEY_REVISION: String = "revision"
private const val KEY_ROLE: String = "role"
private const val KEY_ROOT: String = "root"
private const val KEY_CLEAN_TREE: String = "cleanTree"
private const val KEY_RECORDED_AT: String = "recordedAt"
private const val KEY_RUNNER: String = "runner"
private const val KEY_JDK: String = "jdk"
private const val KEY_KOTLIN: String = "kotlin"
private const val KEY_GRADLE: String = "gradle"
private const val KEY_HOST: String = "host"
private const val KEY_OS: String = "os"
private const val KEY_ARCH: String = "arch"
private const val KEY_INPUTS: String = "inputs"
private const val KEY_FIXTURE: String = "fixture"
private const val KEY_DRIVER: String = "driver"
private const val KEY_ORDINAL: String = "ordinal"
private const val KEY_STEP: String = "step"
private const val KEY_KIND: String = "kind"
private const val KEY_PAYLOAD: String = "payload"
private const val KEY_FLOATS: String = "floats"

private const val NO_MANIFEST: String = "no $MANIFEST_FILE in "
private const val NO_OUTCOMES: String = "no $OUTCOMES_FILE in "
private const val UNREADABLE_JSON: String = "unreadable JSON: "
private const val SCHEMA_MISMATCH: String = "schema mismatch: "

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
    public data class Loaded(
        val manifest: Manifest,
        val rows: List<OutcomeRow>,
    ) : CaseRead

    public data class Missing(
        val what: String,
    ) : CaseRead

    public data class Malformed(
        val reason: String,
    ) : CaseRead
}

/** Collects the rows of one case in emission order; ordinals are assigned here. */
internal class Trace(
    private val case: String,
) {
    private val collected: MutableList<OutcomeRow> = mutableListOf()

    // Probe loads may still write after their case gave up on them, from another thread.
    internal val rows: List<OutcomeRow>
        @Synchronized get() = collected.toList()

    @Synchronized
    internal fun add(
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
        !manifestFile.isFile -> CaseRead.Missing(NO_MANIFEST + dir)
        !outcomesFile.isFile -> CaseRead.Missing(NO_OUTCOMES + dir)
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
    val digest: MessageDigest = MessageDigest.getInstance(HASH_ALGORITHM)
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
        CaseRead.Malformed(UNREADABLE_JSON + error.message)
    } catch (error: IllegalArgumentException) {
        CaseRead.Malformed(SCHEMA_MISMATCH + error.message)
    } catch (error: IOException) {
        CaseRead.Malformed(error.toString())
    }

private fun manifestJson(manifest: Manifest): JsonObject =
    JsonObject(
        linkedMapOf(
            KEY_SCHEMA to JsonPrimitive(manifest.schema),
            KEY_CASE to JsonPrimitive(manifest.case),
            KEY_REVISION to JsonPrimitive(manifest.revision),
            KEY_ROLE to JsonPrimitive(manifest.role),
            KEY_ROOT to JsonPrimitive(manifest.root),
            KEY_CLEAN_TREE to JsonPrimitive(manifest.cleanTree),
            KEY_RECORDED_AT to JsonPrimitive(manifest.recordedAt),
            KEY_RUNNER to
                JsonObject(
                    linkedMapOf(
                        KEY_JDK to JsonPrimitive(manifest.jdk),
                        KEY_KOTLIN to JsonPrimitive(manifest.kotlin),
                        KEY_GRADLE to JsonPrimitive(manifest.gradle),
                    ),
                ),
            KEY_HOST to JsonObject(linkedMapOf(KEY_OS to JsonPrimitive(manifest.os), KEY_ARCH to JsonPrimitive(manifest.arch))),
            KEY_INPUTS to
                JsonObject(
                    linkedMapOf(
                        KEY_FIXTURE to JsonPrimitive(manifest.fixtureHash),
                        KEY_DRIVER to JsonPrimitive(manifest.driverHash),
                    ),
                ),
        ),
    )

private fun parseManifest(json: JsonObject): Manifest {
    val runner = json.requireObject(KEY_RUNNER)
    val host = json.requireObject(KEY_HOST)
    val inputs = json.requireObject(KEY_INPUTS)
    return Manifest(
        schema = json.requireString(KEY_SCHEMA),
        case = json.requireString(KEY_CASE),
        revision = json.requireString(KEY_REVISION),
        role = json.requireString(KEY_ROLE),
        root = json.requireString(KEY_ROOT),
        cleanTree = json.requireBoolean(KEY_CLEAN_TREE),
        recordedAt = json.requireString(KEY_RECORDED_AT),
        jdk = runner.requireString(KEY_JDK),
        kotlin = runner.requireString(KEY_KOTLIN),
        gradle = runner.requireString(KEY_GRADLE),
        os = host.requireString(KEY_OS),
        arch = host.requireString(KEY_ARCH),
        fixtureHash = inputs.requireString(KEY_FIXTURE),
        driverHash = inputs.requireString(KEY_DRIVER),
    )
}

private fun rowJson(row: OutcomeRow): JsonObject {
    val fields =
        linkedMapOf<String, JsonElement>(
            KEY_ORDINAL to JsonPrimitive(row.ordinal),
            KEY_CASE to JsonPrimitive(row.case),
            KEY_STEP to JsonPrimitive(row.step),
            KEY_KIND to JsonPrimitive(row.kind),
            KEY_PAYLOAD to JsonPrimitive(row.payload),
        )
    if (row.floats.isNotEmpty()) {
        fields[KEY_FLOATS] = JsonObject(row.floats.mapValuesTo(linkedMapOf()) { entry -> JsonPrimitive(entry.value) })
    }
    return JsonObject(fields)
}

private fun parseRow(json: JsonObject): OutcomeRow {
    val floats =
        json[KEY_FLOATS]?.jsonObject?.mapValuesTo(linkedMapOf()) { entry ->
            val value = entry.value.jsonPrimitive
            require(!value.isString) { "float field ${entry.key} is not a number" }
            requireNotNull(value.doubleOrNull) { "float field ${entry.key} is not a number" }
        } ?: emptyMap()
    return OutcomeRow(
        ordinal = json.requireInt(KEY_ORDINAL),
        case = json.requireString(KEY_CASE),
        step = json.requireString(KEY_STEP),
        kind = json.requireString(KEY_KIND),
        payload = json.requireString(KEY_PAYLOAD),
        floats = floats,
    )
}

private fun JsonObject.requirePrimitive(key: String): JsonPrimitive = requireNotNull(this[key]) { "missing field $key" }.jsonPrimitive

private fun JsonObject.requireString(key: String): String {
    val value = requirePrimitive(key)
    require(value.isString) { "field $key is not a string" }
    return value.content
}

/** A JSON integer literal; a quoted number is not one. */
private fun JsonObject.requireInt(key: String): Int {
    val value = requirePrimitive(key)
    require(!value.isString) { "field $key is not an integer" }
    return requireNotNull(value.intOrNull) { "field $key is not an integer" }
}

/** A JSON `true`/`false` literal; the quoted string `"true"` is not evidence. */
private fun JsonObject.requireBoolean(key: String): Boolean {
    val value = requirePrimitive(key)
    require(!value.isString) { "field $key is not a boolean" }
    return requireNotNull(value.booleanOrNull) { "field $key is not a boolean" }
}

private fun JsonObject.requireObject(key: String): JsonObject = requireNotNull(this[key]) { "missing field $key" }.jsonObject
