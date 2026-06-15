package com.parsleyj.vektor.testsupport

import org.koin.core.Koin
import org.koin.core.module.Module

/**
 * Run [block] with [override]'s definitions installed into [koin], then
 * restore [defaultModule] before returning.
 *
 * The single home for the cross-module Koin override-and-restore dance;
 * issue #54 migrates the four per-module copies onto this helper. It takes
 * the [koin] container and [defaultModule] as parameters so each VeKTor
 * module can supply its own (the module-private holders cannot be named
 * from shared code), which is why it lives in `commonMain` here.
 *
 * Restore happens in a `finally`, so defaults are reinstated even if [block]
 * throws. Callers must pass [defaultModule] explicitly: the restore reloads
 * it rather than assuming Koin retained it.
 *
 * @param koin the container to mutate for the duration of [block].
 * @param defaultModule the module reinstated after [block] (and on throw).
 * @param override the module whose definitions shadow defaults inside [block].
 * @param block the code run against the overridden container.
 * @return whatever [block] returns.
 */
fun <T> withModuleOverride(
    koin: Koin,
    defaultModule: Module,
    override: Module,
    block: () -> T,
): T {
    koin.loadModules(listOf(override))
    return try {
        block()
    } finally {
        koin.unloadModules(listOf(override))
        koin.loadModules(listOf(defaultModule))
    }
}
