# Asset loading — `<image href="...">`

The built-in resolver handles `data:` URIs only. For `https://`, `file://`, or
platform resources, supply your own `AssetResolver` and `chain` it:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain

Vektor(doc, assetResolver = DataUriAssetResolver().chain(MyHttpResolver()))
```

A resolver returns `null` for an href it does not handle, so that the next one in the
chain can try, and may throw when a load fails. Either way VeKTor leaves the picture
out, draws the rest and reports a warning through `onIssue`; after an exception the
warning says why. A timeout inside the resolver is such a failure too, and so is an
exception from an `ImageDecoder` or while drawing an SVG picture. Only cancelling the
caller ends the load.

## Files from unknown sources

A small file can ask for a very large drawing: a `<use>` of a group of `<use>`
multiplies with every level, and markers, patterns, masks, clip paths, `<tref>`
and `feImage` do the same. All functions that draw take `maxCreatedElements`,
the number of elements that these references may create together:

```kotlin
Vektor(doc, maxCreatedElements = 100_000)
```

The default, 20,000, is enough for a chart of 10,000 points with a marker on
each, or for 6,600 letters that are each a `<use>` of a glyph; 4,000 when the
glyphs are symbols that clip, which is their default. A dense page exported from
a PDF may need a higher value. When a document asks for more, the rest of it is
still drawn, and `onIssue` gets one `Severity.Error` that names the setting. SVG
pictures in `<image>` elements share the number with the document around them, and
they come first, so a document can lose its own copies to its pictures. A picture
that is shown again counts by its size: an icon of 2 KB fits about 600 times. Copies
inside `<defs>` count too, even if nothing draws them.

What a file writes itself is not limited, so limit the size of the files that
you accept, too, and of what your `AssetResolver` returns.

## Recipes

Complete, runnable `AssetResolver` recipes per platform:

- [Android (Coil)](recipes/asset-loading-android-coil.md)
- [Desktop (URLConnection)](recipes/asset-loading-desktop-urlconnection.md)
- [iOS (NSURLSession)](recipes/asset-loading-ios-nsurlsession.md)
- [Web (fetch)](recipes/asset-loading-web-fetch.md)
- [Headless JVM (URLConnection)](recipes/asset-loading-headless-jvm-urlconnection.md)
