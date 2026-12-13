package com.parsleyj.vektor.perf

import java.lang.management.ManagementFactory
import kotlin.math.ceil

private const val FNV_OFFSET: Long = -0x340d631b7bdddcdbL
private const val FNV_PRIME: Long = 0x100000001b3L
private const val P95: Double = 0.95

/** One timed operation. A fun interface, not `() -> Long`, so the result is not boxed. */
internal fun interface Op {
    fun run(): Long
}

/**
 * A benchmark workload. [op] is timed [opsPerSample] times per sample; its result
 * feeds a sink that is printed, so the work cannot be dropped. [checksum] runs once,
 * untimed, and digests the full result so both sides can be checked for equal output.
 */
internal class Workload(
    val name: String,
    val opsPerSample: Int,
    val op: Op,
    val checksum: () -> Long,
)

/** Sampling parameters, read from the frozen policy. */
internal class Protocol(
    val warmupSamples: Int,
    val samples: Int,
)

/** What one process measured for one workload. */
internal class Measurement(
    val workload: String,
    val opsPerSample: Int,
    val nanosPerOp: List<Double>,
    val bytesPerOp: Double?,
    val checksum: Long,
    val sink: Long,
)

/** Accumulates op results inside timing (one xor-multiply per op). */
internal class Sink {
    var value: Long = FNV_OFFSET
        private set

    fun add(result: Long) {
        value = mix(value, result)
    }
}

/**
 * Warm up, then take [Protocol.samples] wall-clock samples of [Workload.opsPerSample]
 * ops each. Allocation is the JVM-wide heap allocation over the measured samples
 * divided by the op count, so work moved to another thread still counts.
 */
internal fun measure(
    workload: Workload,
    protocol: Protocol,
): Measurement {
    val sink = Sink()
    repeat(protocol.warmupSamples) {
        runBatch(workload, sink)
    }
    System.gc()
    val samples = LongArray(protocol.samples)
    val allocatedBefore: Long? = allocatedBytes()
    for (index in samples.indices) {
        val start = System.nanoTime()
        runBatch(workload, sink)
        samples[index] = System.nanoTime() - start
    }
    val allocatedAfter: Long? = allocatedBytes()
    val ops: Long = protocol.samples.toLong() * workload.opsPerSample
    val bytesPerOp: Double? =
        if (allocatedBefore == null || allocatedAfter == null) {
            null
        } else {
            (allocatedAfter - allocatedBefore).toDouble() / ops
        }
    return Measurement(
        workload = workload.name,
        opsPerSample = workload.opsPerSample,
        nanosPerOp = samples.map { nanos -> nanos.toDouble() / workload.opsPerSample },
        bytesPerOp = bytesPerOp,
        checksum = workload.checksum(),
        sink = sink.value,
    )
}

internal fun mix(
    accumulator: Long,
    value: Long,
): Long = (accumulator xor value) * FNV_PRIME

internal fun digest(values: List<Long>): Long = values.fold(FNV_OFFSET, ::mix)

internal fun median(values: List<Double>): Double {
    require(values.isNotEmpty()) { "median of no values" }
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) {
        sorted[middle]
    } else {
        (sorted[middle - 1] + sorted[middle]) / 2
    }
}

/** Nearest-rank 95th percentile. */
internal fun p95(values: List<Double>): Double {
    require(values.isNotEmpty()) { "p95 of no values" }
    val sorted = values.sorted()
    val rank = ceil(P95 * sorted.size).toInt().coerceIn(1, sorted.size)
    return sorted[rank - 1]
}

private fun runBatch(
    workload: Workload,
    sink: Sink,
) {
    repeat(workload.opsPerSample) {
        sink.add(workload.op.run())
    }
}

private fun allocatedBytes(): Long? {
    val bean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean ?: return null
    if (!bean.isThreadAllocatedMemorySupported || !bean.isThreadAllocatedMemoryEnabled) {
        return null
    }
    val total = bean.totalThreadAllocatedBytes
    return if (total < 0) {
        null
    } else {
        total
    }
}
