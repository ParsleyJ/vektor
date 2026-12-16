package com.parsleyj.vektor.konsist

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Checks the end-state package layout of ADR-0035 on the real repository for the library modules
 * (those with an API dump): main code under `<area>.internal` lives only in the `domain`, `inbound`,
 * `outbound` and `di` role packages. The gate also rejects main-source top-level `internal` declarations
 * in packages without an `internal` segment: they belong under a role package. Finally, every
 * top-level directory with an API dump and a build script must be a scanned module.
 *
 * Code not yet moved into a role package fails this check, so the default `:vektor-konsist:test`
 * excludes this class. Run it with `./gradlew :vektor-konsist:finalGateTest`.
 */
public class FinalGateTest {
    @Test
    public fun `main code under internal lives in role packages`() {
        val offenders = internalPackagesOutsideRoles(sources, libraryModules)
        assertTrue(
            offenders.isEmpty(),
            "${offenders.size} main-source packages under internal sit outside domain, inbound, outbound and di:\n" +
                offenders.joinToString("\n"),
        )
    }

    @Test
    public fun `internal declarations live in role packages`() {
        val offenders = internalDeclarationsOutsideRoles(sources, libraryModules)
        assertTrue(
            offenders.isEmpty(),
            "${offenders.size} main-source internal declarations sit outside domain, inbound, outbound and di:\n" +
                offenders.joinToString("\n"),
        )
    }

    @Test
    public fun `every library module is scanned`() {
        val offenders = unscannedLibraryModules(repository, scannedModules)
        assertTrue(
            offenders.isEmpty(),
            "${offenders.size} libraries with an API dump are missing from the scanned modules:\n" +
                offenders.joinToString("\n"),
        )
    }
}
