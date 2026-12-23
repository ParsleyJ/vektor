package com.parsleyj.vektor.replay

import java.io.File
import java.io.IOException
import kotlin.system.exitProcess

/** Process exit codes; `replay.sh` passes them through. */
internal const val EXIT_PASS: Int = 0
internal const val EXIT_FAIL: Int = 1
internal const val EXIT_BLOCKED: Int = 2
internal const val EXIT_USAGE: Int = 64

private const val OPTION_PREFIX: String = "--"

private const val USAGE_TEXT: String =
    """
    usage:
      replay capture --fixtures DIR --out DIR --revision SHA --role baseline|candidate --root PATH
                     --clean true|false --recorded-at TIMESTAMP --driver HASH
      replay seal --first DIR --second DIR --oracle DIR --policy FILE
      replay compare --oracle DIR --run DIR --policy FILE --expected-baseline SHA
    """

private val USAGE: String = USAGE_TEXT.trimIndent()

private const val COMMAND_CAPTURE: String = "capture"
private const val COMMAND_SEAL: String = "seal"
private const val COMMAND_COMPARE: String = "compare"

private const val OPT_FIXTURES: String = "fixtures"
private const val OPT_OUT: String = "out"
private const val OPT_REVISION: String = "revision"
private const val OPT_ROLE: String = "role"
private const val OPT_ROOT: String = "root"
private const val OPT_CLEAN: String = "clean"
private const val OPT_RECORDED_AT: String = "recorded-at"
private const val OPT_DRIVER: String = "driver"
private const val OPT_FIRST: String = "first"
private const val OPT_SECOND: String = "second"
private const val OPT_ORACLE: String = "oracle"
private const val OPT_RUN: String = "run"
private const val OPT_POLICY: String = "policy"
private const val OPT_EXPECTED_BASELINE: String = "expected-baseline"

private const val CAPTURE_NEEDS: String = "capture needs --"
private const val SEAL_NEEDS: String = "seal needs --"
private const val COMPARE_NEEDS: String = "compare needs --"
private const val OPTIONS_MUST_BE_PAIRS: String = "options must be --name value pairs"
private const val UNKNOWN_COMMAND_PREFIX: String = "unknown command '"
private const val CLOSING_QUOTE: String = "'"
private const val TRUE_VALUE: String = "true"
private const val UNKNOWN_VALUE: String = "unknown"

private const val JAVA_VERSION_PROPERTY: String = "java.version"
private const val GRADLE_PROPERTY: String = "replay.gradle"
private const val OS_NAME_PROPERTY: String = "os.name"
private const val OS_ARCH_PROPERTY: String = "os.arch"

private const val CAPTURED_PREFIX: String = "captured "
private const val CAPTURED_MIDDLE: String = ": "
private const val CAPTURED_SUFFIX: String = " rows"
private const val SEALED_PREFIX: String = "sealed "
private const val SEALED_MIDDLE: String = " cases into "
private const val PASS_PREFIX: String = "PASS    "
private const val BLOCKED_PREFIX: String = "BLOCKED "
private const val BLOCKED_MIDDLE: String = ": "
private const val FAIL_PREFIX: String = "FAIL    "
private const val VERDICT_PASS: String = "verdict: PASS"
private const val VERDICT_FAIL_PREFIX: String = "verdict: FAIL ("
private const val VERDICT_BLOCKED_PREFIX: String = "verdict: BLOCKED ("
private const val CLOSING_PAREN: String = ")"
private const val REPLAY_PREFIX: String = "replay: "
private const val LINE_FEED: String = "\n"
private const val CARRIAGE_RETURN: String = "\r"
private const val ESCAPED_LINE_FEED: String = "\\n"
private const val ESCAPED_CARRIAGE_RETURN: String = "\\r"

public suspend fun main(args: Array<String>) {
    val command = args.firstOrNull()
    val options = parseOptions(args.drop(1))
    val status =
        try {
            when {
                options == null -> usage(OPTIONS_MUST_BE_PAIRS)
                command == COMMAND_CAPTURE -> capture(options)
                command == COMMAND_SEAL -> seal(options)
                command == COMMAND_COMPARE -> compare(options)
                else -> usage(UNKNOWN_COMMAND_PREFIX + command + CLOSING_QUOTE)
            }
        } catch (blocked: BlockedException) {
            reportBlocked(command, blocked.message)
        } catch (unreadable: IOException) {
            reportBlocked(command, unreadable.toString())
        }
    exitProcess(status)
}

/** An infrastructure failure or refusal (policy, file system, fixtures) that ends the command as BLOCKED, never FAIL. */
private class BlockedException(
    message: String,
) : Exception(message)

private suspend fun capture(options: Map<String, String>): Int {
    val fixtures = File(options[OPT_FIXTURES] ?: return usage(CAPTURE_NEEDS + OPT_FIXTURES))
    val out = File(options[OPT_OUT] ?: return usage(CAPTURE_NEEDS + OPT_OUT))
    val template =
        Manifest(
            schema = SCHEMA_ID,
            case = "",
            revision = options[OPT_REVISION] ?: return usage(CAPTURE_NEEDS + OPT_REVISION),
            role = options[OPT_ROLE] ?: return usage(CAPTURE_NEEDS + OPT_ROLE),
            root = options[OPT_ROOT] ?: return usage(CAPTURE_NEEDS + OPT_ROOT),
            cleanTree = options[OPT_CLEAN] == TRUE_VALUE,
            recordedAt = options[OPT_RECORDED_AT] ?: return usage(CAPTURE_NEEDS + OPT_RECORDED_AT),
            jdk = System.getProperty(JAVA_VERSION_PROPERTY) ?: UNKNOWN_VALUE,
            kotlin = KotlinVersion.CURRENT.toString(),
            gradle = System.getProperty(GRADLE_PROPERTY) ?: UNKNOWN_VALUE,
            os = System.getProperty(OS_NAME_PROPERTY) ?: UNKNOWN_VALUE,
            arch = System.getProperty(OS_ARCH_PROPERTY) ?: UNKNOWN_VALUE,
            fixtureHash = "",
            driverHash = options[OPT_DRIVER] ?: return usage(CAPTURE_NEEDS + OPT_DRIVER),
        )
    if (out.exists()) {
        throw BlockedException("refusing to write into existing $out")
    }
    val missing = mutableListOf<String>()
    REPLAY_CASES.forEach { replayCase ->
        val fixtureDir = replayCase.inputDir(fixtures, File(template.root))
        // An empty directory, such as an uninitialised submodule, is as missing as an absent one.
        if (fixtureDir.isDirectory && fixtureDir.walkTopDown().any { file -> file.isFile }) {
            val rows = runCase(replayCase, fixtureDir)
            val manifest = template.copy(case = replayCase.name, fixtureHash = treeHash(fixtureDir))
            writeCase(File(out, replayCase.name), manifest, rows)
            println(CAPTURED_PREFIX + replayCase.name + CAPTURED_MIDDLE + rows.size + CAPTURED_SUFFIX)
        } else {
            missing += "${replayCase.name} ($fixtureDir)"
        }
    }
    if (missing.isNotEmpty()) {
        throw BlockedException("missing or empty inputs; not captured: ${missing.joinToString()}")
    }
    return EXIT_PASS
}

/** Record mode: two independent captures must agree before the first becomes the oracle. */
private fun seal(options: Map<String, String>): Int {
    val first = File(options[OPT_FIRST] ?: return usage(SEAL_NEEDS + OPT_FIRST))
    val second = File(options[OPT_SECOND] ?: return usage(SEAL_NEEDS + OPT_SECOND))
    val oracle = File(options[OPT_ORACLE] ?: return usage(SEAL_NEEDS + OPT_ORACLE))
    val policy = loadPolicy(File(options[OPT_POLICY] ?: return usage(SEAL_NEEDS + OPT_POLICY)))
    if (oracle.exists()) {
        throw BlockedException("refusing to overwrite existing oracle $oracle")
    }
    val verdicts = compareRuns(first, second, policy)
    if (overall(verdicts) !is Verdict.Pass) {
        // The two baseline captures disagree: the report names the cases, and nothing is sealed.
        return report(verdicts)
    }
    // Published before the verdict, so PASS is printed only for an oracle that is in place.
    oracle.parentFile.mkdirs()
    if (!first.renameTo(oracle)) {
        throw BlockedException("could not move $first to $oracle")
    }
    println(oneLine(SEALED_PREFIX + verdicts.size + SEALED_MIDDLE + oracle))
    return report(verdicts)
}

private fun compare(options: Map<String, String>): Int {
    val oracle = File(options[OPT_ORACLE] ?: return usage(COMPARE_NEEDS + OPT_ORACLE))
    val run = File(options[OPT_RUN] ?: return usage(COMPARE_NEEDS + OPT_RUN))
    val expectedBaseline = options[OPT_EXPECTED_BASELINE] ?: return usage(COMPARE_NEEDS + OPT_EXPECTED_BASELINE)
    val policy = loadPolicy(File(options[OPT_POLICY] ?: return usage(COMPARE_NEEDS + OPT_POLICY)))
    return report(compareRuns(oracle, run, policy, Provenance(expectedBaseline)))
}

private fun loadPolicy(file: File): ComparatorPolicy =
    when (val read = readPolicy(file)) {
        is PolicyRead.Loaded -> {
            read.policy
        }

        is PolicyRead.Invalid -> {
            throw BlockedException("policy ${read.reason}")
        }
    }

/**
 * Seal and compare end with the one `verdict:` line their caller reads. A capture is not a
 * verdict, so its failure goes to stderr and `replay.sh` concludes.
 */
private fun reportBlocked(
    command: String?,
    reason: String?,
): Int {
    if (command == COMMAND_CAPTURE) {
        System.err.println(oneLine(REPLAY_PREFIX + reason))
    } else {
        println(oneLine(VERDICT_BLOCKED_PREFIX + reason + CLOSING_PAREN))
    }
    return EXIT_BLOCKED
}

private fun report(verdicts: List<CaseVerdict>): Int {
    verdicts.forEach { entry ->
        when (val verdict = entry.verdict) {
            is Verdict.Pass -> {
                println(oneLine(PASS_PREFIX + entry.case))
            }

            is Verdict.Blocked -> {
                println(oneLine(BLOCKED_PREFIX + entry.case + BLOCKED_MIDDLE + verdict.reason))
            }

            is Verdict.Fail -> {
                println(oneLine(FAIL_PREFIX + entry.case))
                verdict.reasons.forEach { reason -> println(oneLine("        $reason")) }
            }
        }
    }
    return when (val total = overall(verdicts)) {
        is Verdict.Pass -> {
            println(VERDICT_PASS)
            EXIT_PASS
        }

        is Verdict.Fail -> {
            println(oneLine(VERDICT_FAIL_PREFIX + total.reasons.joinToString(", ") + CLOSING_PAREN))
            EXIT_FAIL
        }

        is Verdict.Blocked -> {
            println(oneLine(VERDICT_BLOCKED_PREFIX + total.reason + CLOSING_PAREN))
            EXIT_BLOCKED
        }
    }
}

/** Escapes CR and LF so diagnostic data (paths, reasons) cannot forge a stdout line such as a verdict. */
internal fun oneLine(text: String): String = text.replace(CARRIAGE_RETURN, ESCAPED_CARRIAGE_RETURN).replace(LINE_FEED, ESCAPED_LINE_FEED)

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
    System.err.println(oneLine(REPLAY_PREFIX + problem))
    System.err.println(USAGE)
    return EXIT_USAGE
}
