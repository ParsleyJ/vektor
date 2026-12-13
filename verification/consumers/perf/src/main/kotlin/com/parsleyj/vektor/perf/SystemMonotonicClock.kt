package com.parsleyj.vektor.perf

/** The JVM monotonic clock, injected into [measure]; the benchmark's only ambient time source. */
internal object SystemMonotonicClock : MonotonicClock {
    override fun nanos(): Long = System.nanoTime()
}
