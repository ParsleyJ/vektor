package com.parsleyj.vektor.perf

import java.io.File
import kotlin.system.exitProcess

private const val EXIT_USAGE: Int = 64
private const val COMMAND_RUN: String = "run"
private const val COMMAND_COMPARE: String = "compare"
private const val USAGE: String = "usage: run <policy.json> | compare <policy.json> <run-dir>"

/**
 * `run <policy.json>`: measure every workload in this process and print one JSON line each.
 * `compare <policy.json> <run-dir>`: compare the baseline and candidate lines in a run directory.
 */
public suspend fun main(args: Array<String>) {
    val command = args.getOrNull(0)
    val policyFile = args.getOrNull(1)?.let(::File)
    if (policyFile == null) {
        usage()
    }
    val policy = readPolicy(policyFile)
    when (command) {
        COMMAND_RUN -> {
            for (workload in allWorkloads()) {
                println(measurementJson(measure(workload, policy.protocol, SystemMonotonicClock)))
                System.out.flush()
            }
        }

        COMMAND_COMPARE -> {
            val runDir = args.getOrNull(2)?.let(::File) ?: usage()
            val expected = allWorkloads().map { workload -> workload.name }.toSet()
            exitProcess(compareRun(policy, runDir, expected))
        }

        else -> {
            usage()
        }
    }
}

private fun usage(): Nothing {
    System.err.println(USAGE)
    exitProcess(EXIT_USAGE)
}
