#!/usr/bin/env kotlin

@file:Repository("https://repo1.maven.org/maven2")
@file:DependsOn("org.jsoup:jsoup:1.18.1")

// Repeatable SVG 1.1 → requirement-catalog ingester.
//
// Usage:   kotlin docs/conformance/tools/ingest-svg11.main.kts <chapterNumber>
//
// Fetches the chapter HTML named in ../_index.toml, extracts every normative
// sentence (uppercase RFC-2119 keyword, or an "… is an error" constraint),
// assigns stable SVG11.<section>.<ordinal> ids, and:
//   * writes a fresh seeded backlog catalog when none exists yet, or
//   * when a catalog already exists, prints the NEW / CHANGED statements to
//     stdout WITHOUT touching the file, so curated status/notes are never
//     clobbered (idempotent-by-default; the maintainer merges deliberately).
//
// Never part of `./gradlew check`: it needs the network and is non-deterministic.
// Honors HTTPS_PROXY / the agent proxy CA when set; never disables TLS.

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.security.MessageDigest

val chapterArg = args.firstOrNull() ?: error("usage: ingest-svg11.main.kts <chapterNumber>")
val chapterNumber = chapterArg.toIntOrNull() ?: error("chapter must be an integer; got \"$chapterArg\"")

val confDir = File(__FILE__).parentFile.parentFile // docs/conformance
val index = File(confDir, "_index.toml").readText()

val baseUrl = Regex("""base_url\s*=\s*"([^"]+)"""").find(index)?.groupValues?.get(1)
    ?: "https://www.w3.org/TR/SVG11/"

// Pull the [[chapter]] block matching the requested number.
val block = Regex("""\[\[chapter]]([\s\S]*?)(?=\[\[chapter]]|\z)""")
    .findAll(index)
    .map { it.groupValues[1] }
    .firstOrNull { Regex("""number\s*=\s*$chapterNumber\b""").containsMatchIn(it) }
    ?: error("chapter $chapterNumber not found in _index.toml")

val page = Regex("""page\s*=\s*"([^"]+)"""").find(block)?.groupValues?.get(1)
    ?: error("chapter $chapterNumber has no `page` in _index.toml")
val catalogRel = Regex("""catalog\s*=\s*"([^"]+)"""").find(block)?.groupValues?.get(1)
    ?: error("chapter $chapterNumber has no `catalog` in _index.toml")

val RFC2119 = Regex(
    """\b(MUST NOT|MUST|SHALL NOT|SHALL|SHOULD NOT|SHOULD|REQUIRED|RECOMMENDED|MAY|OPTIONAL)\b""",
)
val ERROR_PHRASE = Regex("""\bis an error\b|\bin error\b""")
val SENTENCE = Regex("""[^.!?]*[.!?]""")
val SECTION_HEADING = Regex("""^\s*(\d+(?:\.\d+)*)\s""")

fun sha8(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(8)

fun levelOf(sentence: String): String {
    val m = RFC2119.find(sentence)
    if (m != null) return m.value.replace(' ', '_')
    return "ERROR"
}

fun httpProxy(): Proxy {
    val raw = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy") ?: return Proxy.NO_PROXY
    val uri = URI(raw)
    return Proxy(Proxy.Type.HTTP, InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 8080))
}

fun fetch(url: String): String =
    Jsoup.connect(url).proxy(httpProxy()).userAgent("vektor-conformance-ingester").timeout(30_000).get().html()

data class Extracted(val section: String, val anchor: String?, val level: String, val text: String)

fun currentAnchor(heading: Element?): String? =
    heading?.let { h -> h.id().ifBlank { h.selectFirst("a[id], a[name]")?.let { it.id().ifBlank { it.attr("name") } } } }
        ?.takeIf { it.isNotBlank() }

val doc = Jsoup.parse(fetch(baseUrl + page))
val extracted = ArrayList<Extracted>()
var section = "$chapterNumber"
var anchor: String? = null

for (el in doc.select("h2, h3, h4, h5, p, li, td")) {
    val tag = el.tagName()
    if (tag.startsWith("h")) {
        val m = SECTION_HEADING.find(el.text())
        if (m != null && m.groupValues[1].startsWith("$chapterNumber")) {
            section = m.groupValues[1]
            anchor = currentAnchor(el)
        }
        continue
    }
    for (sentenceMatch in SENTENCE.findAll(el.text())) {
        val sentence = sentenceMatch.value.trim()
        if (sentence.length < 8) continue
        if (RFC2119.containsMatchIn(sentence) || ERROR_PHRASE.containsMatchIn(sentence)) {
            extracted.add(Extracted(section, anchor, levelOf(sentence), sentence))
        }
    }
}

// De-dup identical (section,text) pairs; assign per-section ordinals.
val seen = HashSet<String>()
val ordinals = HashMap<String, Int>()
val rows = ArrayList<String>()
for (e in extracted) {
    val key = e.section + "|" + e.text
    if (!seen.add(key)) continue
    val ord = (ordinals.getOrDefault(e.section, 0) + 1).also { ordinals[e.section] = it }
    val id = "SVG11.${e.section}.${"%02d".format(ord)}"
    val anchorField = e.anchor?.let { """ anchor = "$it",""" } ?: ""
    val text = e.text.replace("\"", "'")
    rows.add(
        """"$id" = { section = "${e.section}",$anchorField level = "${e.level}", """ +
            """text = "$text", text_sha = "${sha8(e.text)}", status = "not-implemented", notes = "" }""",
    )
}

val catalogFile = File(confDir, catalogRel)
if (catalogFile.exists()) {
    println("# $catalogRel already exists — printing ${rows.size} extracted statements for manual merge.")
    println("# (existing curated status/notes are NOT modified.)")
    rows.forEach(::println)
} else {
    catalogFile.parentFile.mkdirs()
    val title = Regex("""<title>([^<]*)</title>""").find(doc.html())?.groupValues?.get(1) ?: page
    catalogFile.writeText(
        buildString {
            appendLine("# Auto-seeded from $baseUrl$page. Triage each `status` and add `notes`.")
            appendLine()
            appendLine("[meta]")
            appendLine("chapter = $chapterNumber")
            appendLine("""title = "${title.substringBefore(" – ").trim()}"""")
            appendLine("""spec_url = "$baseUrl$page"""")
            appendLine("""edition = "SVG 1.1 (Second Edition)"""")
            appendLine()
            appendLine("[req]")
            rows.forEach { appendLine(it) }
        },
    )
    println("Wrote ${rows.size} backlog requirements to $catalogRel")
}
