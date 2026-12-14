package com.parsleyj.vektor.core.internal.domain

import kotlinx.coroutines.CancellationException

internal actual fun flowAbort(): CancellationException = CancellationException(FLOW_ABORT_MESSAGE)
