package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration

/** LP-08 adapter checks; the combined scan requires at least one inbound source file. */
internal object DomainLogicChecks {
    /** Finds recognized uses of domain limits in inbound and outbound adapters. */
    public fun checkLimits(files: List<KoFileDeclaration>): List<Offence> = DomainLogicLimits.check(files = files)

    /** Finds inbound construction of domain entities. */
    public fun checkEntities(files: List<KoFileDeclaration>): List<Offence> = DomainLogicEntities.check(files = files)

    /** Finds inbound construction of command subtypes. */
    public fun checkCommands(files: List<KoFileDeclaration>): List<Offence> = DomainLogicCommands.check(files = files)

    /** Runs all three scans, rejecting an empty inbound scope to keep the harness honest. */
    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        require(
            value = files.any { DomainLogicText.isInbound(file = it) },
        ) { "FV-04: Expected non-empty inbound file scope" }
        return checkLimits(files = files) + checkEntities(files = files) + checkCommands(files = files)
    }
}
