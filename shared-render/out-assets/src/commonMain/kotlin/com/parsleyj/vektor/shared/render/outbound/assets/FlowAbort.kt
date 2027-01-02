package com.parsleyj.vektor.shared.render.outbound.assets

import kotlinx.coroutines.CancellationException

/** Message of the abort thrown once a flow has given the one element its collector needs. */
internal const val FLOW_ABORT_MESSAGE: String = "Flow was aborted, no more elements needed"

/**
 * A fresh abort for one collection. It is a [CancellationException], so the
 * upstream unwinds through its cancellation handling, as with `first()`.
 * Where the platform records stack traces on construction, the abort skips
 * it, as kotlinx's own flow abort does outside debug mode.
 */
internal expect fun flowAbort(): CancellationException
