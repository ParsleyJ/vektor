package knotary.buildlogic

/** Who may depend on whom: SM-01 to SM-05, KM-03, and LP-01 for UI kits. */
internal object LinkRules {
    private val belowTheApp: Set<SupermoduleTier> = SupermoduleTier.entries.toSet() - SupermoduleTier.APP
    private val belowFeatures: Set<SupermoduleTier> =
        setOf(SupermoduleTier.SHARED, SupermoduleTier.INFRA, SupermoduleTier.CORE)

    fun violations(
        link: ModuleLink,
        windowlessUiKits: Set<String> = emptySet(),
    ): List<String> =
        when {
            link.from.tier == SupermoduleTier.VERIFICATION -> emptyList()

            link.from.tier == SupermoduleTier.SAMPLE && link.from.supermodule == link.to.supermodule -> emptyList()

            link.from.supermodule != link.to.supermodule ->
                between(link = link, windowlessUiKits = windowlessUiKits)

            link.isTest -> emptyList()

            else -> inside(from = link.from, to = link.to, isApi = link.isApi)
        }

    private fun inside(
        from: ModuleDescriptor,
        to: ModuleDescriptor,
        isApi: Boolean,
    ): List<String> =
        when (from.zone) {
            SubmoduleZone.ROOT_ASSEMBLY -> {
                violationIf(isBroken = isApi && to.zone != SubmoduleZone.INBOUND) {
                    "SM-03: Supermodule root '${from.path}' may expose api(...) ONLY on :in-* submodules, " +
                        "found api('${to.path}')."
                }
            }

            SubmoduleZone.DOMAIN -> {
                listOf(
                    element = "SM-05: Domain module '${from.path}' must not depend on internal sibling '${to.path}'.",
                )
            }

            SubmoduleZone.INBOUND, SubmoduleZone.OUTBOUND -> {
                violationIf(isBroken = to.zone != SubmoduleZone.DOMAIN) {
                    "SM-05: Adapter '${from.path}' may depend internally ONLY on :domain, found '${to.path}'."
                } +
                    violationIf(isBroken = isApi) {
                        "KM-03: Adapter '${from.path}' must hide :domain via implementation(...), not api('${to.path}')."
                    }
            }

            SubmoduleZone.TESTING -> {
                violationIf(isBroken = to.zone != SubmoduleZone.ROOT_ASSEMBLY && to.zone != SubmoduleZone.INBOUND) {
                    "SM-02: Test-fake module '${from.path}' may depend only on its supermodule facade, found '${to.path}'."
                }
            }

            SubmoduleZone.OTHER -> {
                emptyList()
            }
        }

    private fun libraryBoundary(link: ModuleLink): List<String>? =
        when {
            link.from.tier == SupermoduleTier.LIB && link.to.tier == SupermoduleTier.VERIFICATION -> {
                listOf(element = "SM-01: Library '${link.from.path}' cannot depend on '${link.to.path}'.")
            }

            link.from.tier == SupermoduleTier.SAMPLE &&
                link.to.tier != SupermoduleTier.LIB &&
                !(link.isTest && link.to.tier == SupermoduleTier.TESTING) -> {
                listOf(element = "SM-01: Sample '${link.from.path}' cannot depend on '${link.to.path}'.")
            }

            link.to.tier == SupermoduleTier.SAMPLE -> {
                listOf(element = "SM-01: '${link.from.path}' cannot depend on sample '${link.to.path}'.")
            }

            else -> null
        }

    private fun between(
        link: ModuleLink,
        windowlessUiKits: Set<String>,
    ): List<String> =
        libraryBoundary(link = link) ?: when {
            link.to.tier == SupermoduleTier.VERIFICATION -> {
                violationIf(isBroken = !link.isTest) {
                    "SM-01: '${link.from.path}' depends on the verification module '${link.to.path}' " +
                        "outside its *Test configurations."
                }
            }

            link.to.tier == SupermoduleTier.TESTING -> {
                violationIf(isBroken = !link.isTest && link.from.tier != SupermoduleTier.TESTING) {
                    "SM-02: '${link.from.path}' depends on the test helpers '${link.to.path}' " +
                        "outside its *Test configurations."
                }
            }

            link.to.zone != SubmoduleZone.ROOT_ASSEMBLY -> {
                violationIf(isBroken = !link.isTest || link.to.zone != SubmoduleZone.TESTING) {
                    "SM-02: Privacy breach '${link.from.path}' -> '${link.to.path}'. " +
                        "External modules may depend ONLY on supermodule root '${link.to.supermodule}' (or '${link.to.supermodule}:testing' in test configs)."
                }
            }

            link.from.tier == SupermoduleTier.TESTING -> {
                emptyList()
            }

            else -> {
                passedOn(link = link) +
                    direction(link = link).ifEmpty {
                        if (link.isTest) {
                            emptyList()
                        } else {
                            callerZone(from = link.from, to = link.to, windowlessUiKits = windowlessUiKits)
                        }
                    }
            }
        }

    /** What published modules pass on to each other is LB-02's business. */
    private fun passedOn(link: ModuleLink): List<String> {
        val mayPassOn =
            when {
                link.from.tier == SupermoduleTier.SAMPLE -> link.to.tier == SupermoduleTier.LIB

                link.from.tier == SupermoduleTier.LIB ->
                    (link.to.tier == SupermoduleTier.FEATURE || link.to.tier == SupermoduleTier.CORE) &&
                        (!link.from.isPublished || link.to.isPublished)

                link.from.isPublished -> link.to.isPublished

                link.from.tier == SupermoduleTier.CORE -> true

                else -> link.from.zone == SubmoduleZone.INBOUND && link.to.tier == SupermoduleTier.CORE
            }
        return violationIf(isBroken = link.isApi && !link.isTest && !mayPassOn) {
            "KM-03: Prefer implementation(...) across supermodules: '${link.from.path}' declared api('${link.to.path}')."
        }
    }

    private fun direction(link: ModuleLink): List<String> =
        if (link.from.isLauncher && (link.isShipped || link.to.tier == SupermoduleTier.APP)) {
            violationIf(isBroken = link.to.path != ":app") {
                "SM-01: Launcher '${link.from.path}' may depend ONLY on ':app', found '${link.to.path}'."
            }
        } else {
            betweenTiers(from = link.from, to = link.to)
        }

    private fun betweenTiers(
        from: ModuleDescriptor,
        to: ModuleDescriptor,
    ): List<String> {
        val allowed =
            when (from.tier) {
                SupermoduleTier.APP -> belowTheApp

                SupermoduleTier.LIB -> setOf(SupermoduleTier.FEATURE, SupermoduleTier.CORE)

                SupermoduleTier.SAMPLE -> setOf(element = SupermoduleTier.LIB)

                SupermoduleTier.FEATURE, SupermoduleTier.SHARED -> belowFeatures

                SupermoduleTier.INFRA -> belowFeatures - SupermoduleTier.SHARED

                SupermoduleTier.CORE -> setOf(element = SupermoduleTier.CORE)

                SupermoduleTier.TESTING,
                SupermoduleTier.VERIFICATION,
                SupermoduleTier.UNKNOWN,
                -> SupermoduleTier.entries
            }
        return violationIf(isBroken = to.tier !in allowed) {
            "SM-01: Forbidden tier dependency '${from.path}' (${from.tier}) -> '${to.path}' (${to.tier})."
        }
    }

    private fun callerZone(
        from: ModuleDescriptor,
        to: ModuleDescriptor,
        windowlessUiKits: Set<String>,
    ): List<String> =
        when (to.tier) {
            SupermoduleTier.SHARED -> {
                val isInside = from.zone != SubmoduleZone.OUTBOUND && from.zone != SubmoduleZone.ROOT_ASSEMBLY
                violationIf(isBroken = isInside && from.tier != SupermoduleTier.APP) {
                    "SM-04: External shared-* '${to.path}' may be depended on ONLY by :out-* adapters " +
                        "(or root assembly), found '${from.path}' (${from.zone})."
                }
            }

            SupermoduleTier.INFRA -> {
                violationIf(isBroken = from.zone == SubmoduleZone.DOMAIN) {
                    "SM-04: Domain module '${from.path}' cannot depend on infra-* '${to.path}' (adapters and assembly only)."
                } +
                    violationIf(
                        isBroken =
                            to.isUiKit && from.zone == SubmoduleZone.OUTBOUND && to.path !in windowlessUiKits,
                    ) {
                        "LP-01: Outbound adapter '${from.path}' cannot depend on UI kit '${to.path}'."
                    }
            }

            SupermoduleTier.FEATURE -> {
                violationIf(isBroken = from.tier != SupermoduleTier.APP && from.tier != SupermoduleTier.LIB) {
                    "SM-01: Only :app may depend on feature-* '${to.path}', found '${from.path}'."
                }
            }

            SupermoduleTier.CORE,
            SupermoduleTier.APP,
            SupermoduleTier.LIB,
            SupermoduleTier.SAMPLE,
            SupermoduleTier.TESTING,
            SupermoduleTier.VERIFICATION,
            SupermoduleTier.UNKNOWN,
            -> {
                emptyList()
            }
        }

    private fun violationIf(
        isBroken: Boolean,
        message: () -> String,
    ): List<String> =
        if (isBroken) {
            listOf(element = message())
        } else {
            emptyList()
        }
}
