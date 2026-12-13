package com.parsleyj.vektor.konsist

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Checks the end-state package layout of ADR-0035 on the real repository: main code under
 * `<area>.internal` lives only in the `domain`, `inbound` and `outbound` role packages.
 *
 * Code not yet moved into a role package fails this check, so the default `:vektor-konsist:test`
 * excludes this class. Run it with `./gradlew :vektor-konsist:finalGateTest`.
 */
public class FinalGateTest {
    @Test
    public fun `main code under internal lives in role packages`() {
        val offenders = internalPackagesOutsideRoles(sources)
        assertTrue(
            offenders.isEmpty(),
            "${offenders.size} main-source packages under internal sit outside domain, inbound and outbound:\n" +
                offenders.joinToString("\n"),
        )
    }
}
