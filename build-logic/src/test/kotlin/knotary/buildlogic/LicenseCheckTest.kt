package knotary.buildlogic

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LicenseCheckTest {
    @Test
    fun `FV-05 known POM licence names and URLs map to their SPDX IDs`() {
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "Apache-2.0")),
            actual = LicenseCheck.licenceOf(name = "The Apache Software License, Version 2.0", url = null),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "Apache-2.0")),
            actual = LicenseCheck.licenceOf(name = "Apache License 2.0", url = null),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "Apache-2.0")),
            actual = LicenseCheck.licenceOf(name = null, url = "https://www.apache.org/licenses/LICENSE-2.0.txt"),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "MIT")),
            actual = LicenseCheck.licenceOf(name = "The MIT License", url = null),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "BSD-2-Clause")),
            actual = LicenseCheck.licenceOf(name = "BSD-2-Clause", url = null),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "BSD-3-Clause")),
            actual = LicenseCheck.licenceOf(name = null, url = "https://opensource.org/licenses/BSD-3-Clause"),
        )
        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "EPL-2.0")),
            actual = LicenseCheck.licenceOf(name = "Eclipse Public License v2.0", url = null),
        )
    }

    @Test
    fun `FV-05 an unknown license name or URL is a failure, never a guess`() {
        assertEquals(
            expected =
                LicenseLookup.Missing(
                    reason =
                        "unknown license name 'Custom License'; read its license and add its name to NAMED in " +
                            "build-logic/src/main/kotlin/knotary/buildlogic/LicenseCheck.kt in a GV-01 rule PR",
                ),
            actual =
                LicenseCheck.licenceOf(
                    name = "Custom License",
                    url = "https://www.apache.org/licenses/LICENSE-2.0.txt",
                ),
        )
        assertEquals(
            expected =
                LicenseLookup.Missing(
                    reason =
                        "unknown license URL 'https://example.invalid/licence'; read its license and add its URL " +
                            "to BY_URL in build-logic/src/main/kotlin/knotary/buildlogic/LicenseCheck.kt in a GV-01 rule PR",
                ),
            actual = LicenseCheck.licenceOf(name = null, url = "https://example.invalid/licence"),
        )
        assertEquals(
            expected = LicenseLookup.Missing(reason = "no license name or URL in its POM"),
            actual = LicenseCheck.licenceOf(name = " ", url = ""),
        )
    }

    @Test
    fun `FV-05 NOTICE is the same on macOS and Linux`() {
        val mac =
            LicenseCheck.noticeText(
                dependencies =
                    listOf(
                        DependencyLicense(
                            coordinate = "org.jetbrains.compose.desktop:desktop-jvm-macos-arm64:1.13.0",
                            spdxIds = listOf(element = "Apache-2.0"),
                        ),
                        DependencyLicense(
                            coordinate = "org.jetbrains.skiko:skiko-awt-runtime-macos-arm64:0.150.2",
                            spdxIds = listOf(element = "Apache-2.0"),
                        ),
                    ),
            )
        val linux =
            LicenseCheck.noticeText(
                dependencies =
                    listOf(
                        DependencyLicense(
                            coordinate = "org.jetbrains.compose.desktop:desktop-jvm-linux-x64:1.13.0",
                            spdxIds = listOf(element = "Apache-2.0"),
                        ),
                        DependencyLicense(
                            coordinate = "org.jetbrains.skiko:skiko-awt-runtime-linux-x64:0.150.2",
                            spdxIds = listOf(element = "Apache-2.0"),
                        ),
                    ),
            )

        assertEquals(expected = mac, actual = linux)
        assertTrue(actual = "desktop-jvm-<platform>:1.13.0" in mac, message = mac)
        assertTrue(actual = "skiko-awt-runtime-<platform>:0.150.2" in mac, message = mac)
    }

    @Test
    fun `FV-05 a POM without its own licences inherits them from its parent`(
        @TempDir dir: File,
    ) {
        val parent =
            writePom(
                dir = dir,
                name = "parent.pom",
                body =
                    """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>org.acme</groupId>
                      <artifactId>parent</artifactId>
                      <version>1.0</version>
                      <packaging>pom</packaging>
                      <licenses><license><name>MIT</name></license></licenses>
                    </project>
                    """.trimIndent(),
            )
        val child =
            writePom(
                dir = dir,
                name = "child.pom",
                body =
                    """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <parent>
                        <groupId>org.acme</groupId>
                        <artifactId>parent</artifactId>
                        <version>1.0</version>
                      </parent>
                      <artifactId>child</artifactId>
                    </project>
                    """.trimIndent(),
            )

        assertEquals(
            expected = LicenseLookup.Found(spdxIds = listOf(element = "MIT")),
            actual =
                LicenseCheck.lookup(
                    coordinate = "org.acme:child:1.0",
                    poms =
                        mapOf(
                            "org.acme:parent:1.0" to parent,
                            "org.acme:child:1.0" to child,
                        ),
                ),
        )
    }

    @Test
    fun `FV-05 a POM without licence metadata fails with its coordinates`(
        @TempDir dir: File,
    ) {
        val coordinate = "org.acme:none:1.0"
        val pom =
            writePom(
                dir = dir,
                name = "none.pom",
                body =
                    """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>org.acme</groupId>
                      <artifactId>none</artifactId>
                      <version>1.0</version>
                    </project>
                    """.trimIndent(),
            )

        val lookup =
            LicenseCheck.lookup(
                coordinate = coordinate,
                poms = mapOf(pair = coordinate to pom),
            )
        val report =
            when (lookup) {
                is LicenseLookup.Found -> error(message = "expected a missing license")

                is LicenseLookup.Missing ->
                    LicenseCheck.readReports(texts = listOf(element = "$coordinate\t!${lookup.reason}"))
            }

        assertEquals(expected = emptyList(), actual = report.dependencies)
        assertEquals(
            expected = listOf(element = "FV-05: org.acme:none:1.0: no license metadata in its POM or its parents"),
            actual = report.problems,
        )
    }

    @Test
    fun `FV-05 a licence off the allowlist is reported with its coordinates`() {
        val report =
            LicenseCheck.readReports(
                texts =
                    listOf(
                        "org.acme:ok:1.0\tMIT",
                        "org.acme:bad:1.0\tGPL-3.0-only",
                    ),
            )

        assertEquals(
            expected = listOf(element = "org.acme:ok:1.0"),
            actual = report.dependencies.map { it.coordinate },
        )
        assertEquals(
            expected =
                listOf(
                    element =
                        "FV-05: org.acme:bad:1.0: license GPL-3.0-only is not allowed; " +
                            "allowed: Apache-2.0, BSD-2-Clause, BSD-3-Clause, EPL-2.0, MIT",
                ),
            actual = report.problems,
        )
    }

    @Test
    fun `FV-05 a dependency offered under an allowed and an off-list license is allowed under the allowed one`() {
        val report =
            LicenseCheck.readReports(
                texts = listOf(element = "org.acme:dual:1.0\tApache-2.0 OR LGPL-2.1-or-later"),
            )

        assertEquals(
            expected =
                listOf(
                    element =
                        DependencyLicense(
                            coordinate = "org.acme:dual:1.0",
                            spdxIds = listOf(element = "Apache-2.0"),
                        ),
                ),
            actual = report.dependencies,
        )
        assertEquals(expected = emptyList(), actual = report.problems)
    }

    @Test
    fun `FV-05 NOTICE lists every dependency sorted with the generated header`() {
        val text =
            LicenseCheck.noticeText(
                dependencies =
                    listOf(
                        DependencyLicense(coordinate = "org.z:z:1.0", spdxIds = listOf(element = "MIT")),
                        DependencyLicense(coordinate = "org.a:a:1.0", spdxIds = listOf(element = "Apache-2.0")),
                    ),
            )

        assertEquals(
            expected =
                LicenseCheck.NOTICE_HEADER +
                    "\n" +
                    "# Third-party dependencies\n" +
                    "org.a:a:1.0 Apache-2.0\n" +
                    "org.z:z:1.0 MIT\n",
            actual = text,
        )
        assertTrue(
            actual =
                LicenseCheck.NOTICE_HEADER.startsWith(
                    prefix = "<!-- GENERATED by build-logic/src/main/kotlin/knotary/buildlogic/LicenseCheck.kt",
                ),
            message = LicenseCheck.NOTICE_HEADER,
        )
    }

    @Test
    fun `FV-05 NOTICE appends a project's credits after the dependency list under a heading`() {
        val text =
            LicenseCheck.noticeText(
                dependencies =
                    listOf(element = DependencyLicense(coordinate = "org.a:a:1.0", spdxIds = listOf(element = "MIT"))),
                credits = "Mermaid: MIT\nCopyright (c) Mermaid\n",
            )

        assertEquals(
            expected =
                LicenseCheck.NOTICE_HEADER +
                    "\n" +
                    "# Third-party dependencies\n" +
                    "org.a:a:1.0 MIT\n" +
                    LicenseCheck.NOTICE_CREDITS_HEADING +
                    "\n" +
                    "Mermaid: MIT\n" +
                    "Copyright (c) Mermaid\n",
            actual = text,
        )
    }

    @Test
    fun `FV-05 NOTICE without project credits is the dependency list alone`() {
        val dependencies =
            listOf(element = DependencyLicense(coordinate = "org.a:a:1.0", spdxIds = listOf(element = "MIT")))

        assertEquals(
            expected = LicenseCheck.noticeText(dependencies = dependencies),
            actual = LicenseCheck.noticeText(dependencies = dependencies, credits = ""),
        )
        assertEquals(
            expected = LicenseCheck.noticeText(dependencies = dependencies),
            actual = LicenseCheck.noticeText(dependencies = dependencies, credits = "  \n"),
        )
    }

    @Test
    fun `FV-05 a dependency without a POM fails with its coordinates`() {
        assertEquals(
            expected = LicenseLookup.Missing(reason = "no POM was resolved for it"),
            actual = LicenseCheck.lookup(coordinate = "org.acme:gone:1.0", poms = emptyMap()),
        )
    }

    @Test
    fun `FV-05 a POM query failure's reason is passed on`(
        @TempDir dir: File,
    ) {
        val coordinate = "org.acme:child:1.0"
        val parent = "org.acme:missing-parent:1.0"
        val child =
            writePom(
                dir = dir,
                name = "child.pom",
                body =
                    """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <parent>
                        <groupId>org.acme</groupId>
                        <artifactId>missing-parent</artifactId>
                        <version>1.0</version>
                      </parent>
                      <artifactId>child</artifactId>
                    </project>
                    """.trimIndent(),
            )

        assertEquals(
            expected = LicenseLookup.Missing(reason = "parent $parent: Could not resolve $parent."),
            actual =
                LicenseCheck.lookup(
                    coordinate = coordinate,
                    poms = mapOf(pair = coordinate to child),
                    pomFailures = mapOf(pair = parent to "Could not resolve $parent."),
                ),
        )
    }

    private fun writePom(
        dir: File,
        name: String,
        body: String,
    ): File =
        dir.resolve(relative = name).apply {
            parentFile.mkdirs()
            writeText(text = body)
        }
}
