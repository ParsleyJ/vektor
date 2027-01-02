package com.parsleyj.vektor.shared.render.outbound.assets

import kotlinx.coroutines.CancellationException

internal actual fun flowAbort(): CancellationException = StacklessFlowAbort()

/** Control flow, not an error: recording the stack would cost a backtrace per read. */
private class StacklessFlowAbort : CancellationException(FLOW_ABORT_MESSAGE) {
    override fun fillInStackTrace(): Throwable = this
}
