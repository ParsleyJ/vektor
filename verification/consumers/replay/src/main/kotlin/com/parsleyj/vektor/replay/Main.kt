package com.parsleyj.vektor.replay

import java.io.File
import kotlin.system.exitProcess

/** Process exit codes; `replay.sh` passes them through. */
internal const val EXIT_PASS: Int = 0
internal const val EXIT_FAIL: Int = 1
internal const val EXIT_BLOCKED: Int = 2
internal const val EXIT_USAGE: Int = 64

private const val OPTION_PREFIX: String = "--"

private val USAGE: String =
    """
    usage:
      replay capture --fixtures DIR --out DIR --revision SHA --role baseline|candidate --root PATH
                     --clean true|false --recorded-at TIMESTAMP --driver HASH
      replay seal --first DIR --second DIR --oracle DIR --policy FILE
      replay compare --oracle DIR --run DIR --policy FILE
    """.trimIndent()

public fun main(args: Array<String>) {
    val command = args.firstOrNull()
    val options = parseOptions(args.drop(1))
    val status =
        when {
            options == null -> usage("options must be --name value pairs")
            command == "capture" -> capture(options)
            command == "seal" -> seal(options)
            command == "compare" -> compare(options)
            else -> usage("unknown command '$command'")
        }
    exitProcess(status)
}

private fun capture(options: Map<String, String>): Int {
    val fixtures = File(options["fixtures"] ?: return usage("capture needs --fixtures"))
    val out = File(options["out"] ?: return usage("capture needs --out"))
    val template =
        Manifest(
            schema = SCHEMA_ID,
            case = "",
            revision = options["revision"] ?: return usage("capture needs --revision"),
            role = options["role"] ?: return usage("capture needs --role"),
            root = options["root"] ?: return usage("capture needs --root"),
            cleanTree = options["clean"] == "true",
            recordedAt = options["recorded-at"] ?: return usage("capture needs --recorded-at"),
            jdk = System.getProperty("java.version") ?: "unknown",
            kotlin = KotlinVersion.CURRENT.toString(),
            gradle = System.getProperty("replay.gradle") ?: "unknown",
            os = System.getProperty("os.name") ?: "unknown",
            arch = System.getProperty("os.arch") ?: "unknown",
            fixtureHash = "",
            driverHash = options["driver"] ?: return usage("capture needs --driver"),
        )
    if (out.exists()) {
        System.err.println("replay: refusing to write into existing $out")
        return EXIT_USAGE
    }
    var missing = 0
    REPLAY_CASES.forEach { replayCase ->
        val fixtureDir = File(fixtures, replayCase.name)
        if (fixtureDir.isDirectory) {
            val rows = runCase(replayCase, fixtureDir)
            val manifest = template.copy(case = replayCase.name, fixtureHash = treeHash(fixtureDir))
            writeCase(File(out, replayCase.name), manifest, rows)
            println("captured ${replayCase.name}: ${rows.size} rows")
        } else {
            System.err.println("replay: missing fixture $fixtureDir; case ${replayCase.name} not captured")
            missing += 1
        }
    }
    return if (missing == 0) {
        EXIT_PASS
    } else {
        EXIT_BLOCKED
    }
}

/** Record mode: two independent captures must agree before the first becomes the oracle. */
private fun seal(options: Map<String, String>): Int {
    val first = File(options["first"] ?: return usage("seal needs --first"))
    val second = File(options["second"] ?: return usage("seal needs --second"))
    val oracle = File(options["oracle"] ?: return usage("seal needs --oracle"))
    val policy = loadPolicy(options) ?: return EXIT_BLOCKED
    if (oracle.exists()) {
        System.err.println("replay: refusing to overwrite existing oracle $oracle")
        return EXIT_USAGE
    }
    val verdicts = compareRuns(first, second, policy)
    val status = report(verdicts)
    if (status != EXIT_PASS) {
        System.err.println("replay: baseline is not repeatable; nothing sealed")
        return status
    }
    oracle.parentFile.mkdirs()
    check(first.renameTo(oracle)) { "could not move $first to $oracle" }
    println("sealed ${verdicts.size} cases into $oracle")
    return EXIT_PASS
}

private fun compare(options: Map<String, String>): Int {
    val oracle = File(options["oracle"] ?: return usage("compare needs --oracle"))
    val run = File(options["run"] ?: return usage("compare needs --run"))
    val policy = loadPolicy(options) ?: return EXIT_BLOCKED
    return report(compareRuns(oracle, run, policy))
}

private fun loadPolicy(options: Map<String, String>): ComparatorPolicy? {
    val path = options["policy"]
    if (path == null) {
        System.err.println("replay: --policy is required")
        return null
    }
    return when (val read = readPolicy(File(path))) {
        is PolicyRead.Loaded -> {
            read.policy
        }

        is PolicyRead.Invalid -> {
            System.err.println("BLOCKED policy: ${read.reason}")
            null
        }
    }
}

private fun report(verdicts: List<CaseVerdict>): Int {
    verdicts.forEach { entry ->
        when (val verdict = entry.verdict) {
            is Verdict.Pass -> {
                println("PASS    ${entry.case}")
            }

            is Verdict.Blocked -> {
                println("BLOCKED ${entry.case}: ${verdict.reason}")
            }

            is Verdict.Fail -> {
                println("FAIL    ${entry.case}")
                verdict.reasons.forEach { reason -> println("        $reason") }
            }
        }
    }
    return when (val total = overall(verdicts)) {
        is Verdict.Pass -> {
            println("verdict: PASS")
            EXIT_PASS
        }

        is Verdict.Fail -> {
            println("verdict: FAIL (${total.reasons.joinToString(", ")})")
            EXIT_FAIL
        }

        is Verdict.Blocked -> {
            println("verdict: BLOCKED (${total.reason})")
            EXIT_BLOCKED
        }
    }
}

private fun parseOptions(args: List<String>): Map<String, String>? {
    if (args.size % 2 != 0) {
        return null
    }
    val pairs = args.chunked(2)
    if (pairs.any { pair -> !pair[0].startsWith(OPTION_PREFIX) }) {
        return null
    }
    return pairs.associate { pair -> pair[0].removePrefix(OPTION_PREFIX) to pair[1] }
}

private fun usage(problem: String): Int {
    System.err.println("replay: $problem")
    System.err.println(USAGE)
    return EXIT_USAGE
}
