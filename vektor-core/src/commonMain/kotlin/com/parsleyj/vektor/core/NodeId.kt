@file:OptIn(ExperimentalAtomicApi::class)

package com.parsleyj.vektor.core

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.jvm.JvmInline

@JvmInline
value class NodeId(val raw: Long) {
    companion object {
        private val counter = AtomicLong(0L)

        fun mint(): NodeId = NodeId(counter.addAndFetch(1L))
    }
}
