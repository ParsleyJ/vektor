package com.parsleyj.vektor.testsupport

import org.koin.core.Koin
import org.koin.core.module.Module

/**
 * Run [block] with [override]'s definitions installed into [koin], then
 * restore [defaultModule] before returning.
 *
 * The single home for the cross-module Koin override-and-restore dance. It
 * takes the [koin] container and [defaultModule] as parameters so each VeKTor
 * module can supply its own — the module-private holders and base modules
 * cannot be named from shared code — which is why it lives in `commonMain`
 * here.
 *
 * The restore in the `finally` is mandatory, not a nicety: unloading the
 * override drops the shared definition keys *entirely*, so omitting the
 * reload of [defaultModule] would leave the container **empty for every
 * subsequent test in the class**. Doing it in `finally` also reinstates the
 * defaults even if [block] throws.
 *
 * It is `inline` so a `suspend` [block] (e.g. the parser binding test, which
 * calls `parse(...)` inside `runTest`) compiles at its suspend call site
 * through this one signature, with no separate `suspend` overload.
 *
 * @param koin the container to mutate for the duration of [block].
 * @param defaultModule the module reinstated after [block] (and on throw).
 * @param override the module whose definitions shadow defaults inside [block].
 * @param block the code run against the overridden container.
 * @return whatever [block] returns.
 */
public inline fun <T> withModuleOverride(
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
