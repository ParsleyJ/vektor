package com.parsleyj.vektor.parser

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShaderEffectRoundTripTest {
    @Test
    fun `graphic elements keep their effect names`() =
        runTest {
            val result =
                roundTrip(
                    xml =
                        """
                        <svg xmlns="http://www.w3.org/2000/svg"
                             xmlns:fx="https://github.com/ParsleyJ/vektor">
                          <circle r="2" fx:effect="circle"/>
                          <ellipse rx="2" ry="1" fx:effect="ellipse"/>
                          <line x2="2" y2="2" fx:effect="line"/>
                          <polygon points="0,0 1,0 0,1" fx:effect="polygon"/>
                          <polyline points="0,0 1,1" fx:effect="polyline"/>
                          <path d="M0 0L1 1" fx:effect="path"/>
                        </svg>
                        """.trimIndent(),
                )
            for (name in listOf("circle", "ellipse", "line", "polygon", "polyline", "path")) {
                assertTrue(actual = """vk:effect="$name"""" in result.written, message = result.written)
            }
        }

    @Test
    fun `namespace bindings are scoped and unbound prefixes are ignored`() =
        runTest {
            val result =
                roundTrip(
                    xml =
                        """
                        <svg xmlns="http://www.w3.org/2000/svg"
                             xmlns:fx="https://github.com/ParsleyJ/vektor">
                          <g xmlns:fx="https://example.com/other">
                            <rect width="1" height="1" fx:effect="wrong"/>
                          </g>
                          <rect width="2" height="2" missing:effect="unbound"/>
                          <rect width="3" height="3" fx:effect="right"/>
                        </svg>
                        """.trimIndent(),
                )
            assertTrue(actual = """vk:effect="right"""" in result.written, message = result.written)
            assertFalse(actual = """vk:effect="wrong"""" in result.written, message = result.written)
            assertFalse(actual = """vk:effect="unbound"""" in result.written, message = result.written)
        }

    @Test
    fun `group shader effect survives writing`() =
        runTest {
            val result =
                roundTrip(
                    xml =
                        """
                        <svg xmlns="http://www.w3.org/2000/svg"
                             xmlns:fx="https://github.com/ParsleyJ/vektor">
                          <g fx:effect="tint"><rect width="20" height="10"/></g>
                        </svg>
                        """.trimIndent(),
                )
            assertTrue(actual = """vk:effect="tint"""" in result.written, message = result.written)
        }

    @Test
    fun `bound effect survives writing and reparsing`() =
        runTest {
            val result =
                roundTrip(
                    xml =
                        """
                        <svg xmlns="http://www.w3.org/2000/svg"
                             xmlns:fx="https://github.com/ParsleyJ/vektor">
                          <rect width="20" height="10" fx:effect="tint"/>
                        </svg>
                        """.trimIndent(),
                )
            assertTrue(
                actual = """xmlns:vk="https://github.com/ParsleyJ/vektor"""" in result.written,
                message = result.written,
            )
            assertTrue(actual = """vk:effect="tint"""" in result.written, message = result.written)
        }
}
