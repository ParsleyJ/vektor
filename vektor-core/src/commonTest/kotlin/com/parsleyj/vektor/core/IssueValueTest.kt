package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.domain.issueValue
import kotlin.test.Test
import kotlin.test.assertEquals

class IssueValueTest {
    @Test
    fun `short values and exactly sixty characters are unchanged`() {
        assertEquals(" -1.0% ", " -1.0% ".issueValue())
        val limit = "x".repeat(60)
        assertEquals(limit, limit.issueValue())
        assertEquals("$limit… (61 characters)", "${limit}y".issueValue())
    }

    @Test
    fun `the cut keeps surrogate pairs intact`() {
        val prefix = "x".repeat(59)
        assertEquals("$prefix… (61 characters)", "$prefix\uD83D\uDE00".issueValue())
    }

    @Test
    fun `data URIs hide parameters and payload even in short or embedded values`() {
        for (uri in listOf("data:image/png,secret", "  DATA:image/png;charset=UTF-8;base64,secret")) {
            assertEquals("data:image/png (${uri.length} characters)", uri.issueValue())
        }
        for (uri in listOf("data:,secret", "data:;base64,secret")) {
            assertEquals("data:(no media type) (${uri.length} characters)", uri.issueValue())
        }
        val style = "fill:url(DaTa:image/png,secret);stroke:red"
        assertEquals("fill:url(data:image/png (${style.length} characters)", style.issueValue())
    }

    @Test
    fun `a long media type is itself bounded`() {
        val uri = "data:image/" + "x".repeat(200_000) + ",secret"
        assertEquals("${uri.take(60)}… (${uri.length} characters)", uri.issueValue())
    }

    @Test
    fun `a media type that crosses the cut is not reported as missing`() {
        val value = "x".repeat(50) + " data:image/png,secret"
        assertEquals("${value.take(60)}… (${value.length} characters)", value.issueValue())
    }

    @Test
    fun `a data URI with an escaped scheme is only cut`() {
        val value = """url(dat\61:image/png;base64,""" + "secret".repeat(100)
        assertEquals("${value.take(60)}… (${value.length} characters)", value.issueValue())
    }

    @Test
    fun `a payload in the place of the media type is not taken for one`() {
        for (uri in listOf("data:iVBORw0KGgoAAAANSUhEUg/secret", "data:/9j/4AAQSkZJRgABAQ", "data:base64,secret")) {
            assertEquals("data:(no media type) (${uri.length} characters)", uri.issueValue())
        }
        for (uri in listOf("data:image/png%3Bbase64%2Csecret", "data:image/png\nsecret", "data:image/png secret")) {
            assertEquals("data:image/png (${uri.length} characters)", uri.issueValue())
        }
    }

    @Test
    fun `a longer word that ends in data is no scheme`() {
        for (value in listOf("metadata:title", "data-label", "url(#data)", """C:\pictures\data.png""")) {
            assertEquals(value, value.issueValue())
        }
    }
}
