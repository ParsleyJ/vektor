package com.parsleyj.vektor.samples.slots

internal actual fun usedHeapBytes(): Long? =
    Runtime.getRuntime().let { runtime ->
        runtime.totalMemory() -
            runtime.freeMemory()
    }
