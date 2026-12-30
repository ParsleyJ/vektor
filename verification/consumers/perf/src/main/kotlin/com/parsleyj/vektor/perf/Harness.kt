package com.parsleyj.vektor.perf

import java.lang.management.ManagementFactory
import kotlin.math.ceil

private const val FNV_OFFSET: Long = -0x340d631b7bdddcdbL
private const val FNV_PRIME: Long = 0x100000001b3L
private const val P95: Double = 0.95

/** One timed operation. */
internal sealed interface Op {
    /** A synchronous op; a fun interface, not `() -> Long`, so the result is not boxed. */
    public fun interface Blocking : Op {
        public fun run(): Long
    }

    /** A suspending op, run inside the suspending sample loop with no bridge per op. */
    public fun interface Suspending : Op {
        public suspend fun run(): Long
    }
}

/** Monotonic nanoseconds; the JVM clock enters through [SystemMonotonicClock] only. */
internal fun interface MonotonicClock {
    public fun nanos(): Long
}

/**
 * A benchmark workload. [op] is timed [opsPerSample] times per sample; its result
 * feeds a sink that is printed, so the work cannot be dropped. [checksum] runs once,
 * untimed, and digests the full result so both sides can be checked for equal output.
 */
internal class Workload(
    internal val name: String,
    internal val opsPerSample: Int,
    internal val op: Op,
    internal val checksum: suspend () -> Long,
)

/** Sampling parameters, read from the frozen policy. */
internal class Protocol(
    internal val warmupSamples: Int,
    internal val samples: Int,
)

/** What one process measured for one workload. */
internal class Measurement(
    internal val workload: String,
    internal val opsPerSample: Int,
    internal val nanosPerOp: List<Double>,
    internal val bytesPerOp: Double?,
    internal val checksum: Long,
    internal val sink: Long,
)

/** Accumulates op results inside timing (one xor-multiply per op). */
internal class Sink {
    internal var value: Long = FNV_OFFSET
        private set

    internal fun add(result: Long) {
        value = mix(value, result)
    }
}

/**
 * Warm up, then take [Protocol.samples] wall-clock samples of [Workload.opsPerSample]
 * ops each. Allocation is the JVM-wide heap allocation over the measured samples
 * divided by the op count, so work moved to another thread still counts.
 */
internal suspend fun measure(
    workload: Workload,
    protocol: Protocol,
    clock: MonotonicClock,
): Measurement {
    val sink = Sink()
    repeat(protocol.warmupSamples) {
        runBatch(workload, sink)
    }
    System.gc()
    val samples = LongArray(protocol.samples)
    val allocatedBefore: Long? = allocatedBytes()
    for (index in samples.indices) {
        val start = clock.nanos()
        runBatch(workload, sink)
        samples[index] = clock.nanos() - start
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

private suspend fun runBatch(
    workload: Workload,
    sink: Sink,
) {
    when (val op = workload.op) {
        is Op.Blocking -> {
            repeat(workload.opsPerSample) {
                sink.add(op.run())
            }
        }

        is Op.Suspending -> {
            repeat(workload.opsPerSample) {
                sink.add(op.run())
            }
        }
    }
}

/**
 * Heap bytes allocated by all threads since JVM start (`getTotalThreadAllocatedBytes`), not the
 * calling thread's counter, so a dispatcher hop between the two reads in [measure] cannot pair
 * figures from different threads. `null` when the JVM does not track allocation.
 */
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
