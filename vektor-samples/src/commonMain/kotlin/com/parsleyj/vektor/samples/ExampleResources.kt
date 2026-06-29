package com.parsleyj.vektor.samples

import com.parsleyj.vektor.samples.resources.Res

/**
 * Reads the bytes of an `.svg` resource at [path] (a Compose-resources path
 * like `"files/examples/welcome.svg"`) and decodes them as UTF-8 text.
 *
 * Suspends: Compose resources' [Res.readBytes] is itself `suspend` (the I/O
 * is async on every target), so callers must invoke this from a coroutine /
 * `produceState`, never inline in composition.
 */
suspend fun loadExampleSvg(path: String): String = Res.readBytes(path).decodeToString()
