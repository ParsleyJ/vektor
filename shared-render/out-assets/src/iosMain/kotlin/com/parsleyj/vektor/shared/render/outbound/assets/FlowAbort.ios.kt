package com.parsleyj.vektor.shared.render.outbound.assets

import kotlinx.coroutines.CancellationException

internal actual fun flowAbort(): CancellationException = CancellationException(FLOW_ABORT_MESSAGE)
