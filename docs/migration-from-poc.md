# Migrating from the POC

The earlier proof-of-concept lived under the `com.parsleyj.vektor.poc` package and
was never published — so there are no released artifacts to upgrade *from*. This
guide is for anyone who built against the in-repo POC API; it maps the old shapes
onto the current API.

The headline change is philosophical: the POC exposed a **mutable** `SvgDocument`
that emitted a `Flow<DomChange>`; the current API is **pure** — every document is
immutable and mutation returns a new value you hold in your own state. Everything
else follows from that.

## Package & entry points

| POC | now |
|---|---|
| `com.parsleyj.vektor.poc.*` | `com.parsleyj.vektor.*` / `.core` / `.compose` |
| `Vektor.parse(xml)` (object method) | `suspend fun parse(xml)` of `VektorParser` (call `VektorParser.parse(xml)`) |
| mutable `SvgDocument` + `document.changes: Flow` | immutable `SvgDocument`; `doc.set(...)` returns a new one |
| `slotResolver: (SvgNode) -> (@Composable () -> Unit)?` | `slotResolver: SlotResolver`, built with `slotResolver { node -> (@Composable (SlotInfo) -> Unit)? }` |

## Parse

```kotlin
// POC
val result = Vektor.parse(xml, strict = false)
val document = result.doc

// now — parse is a suspend method of VektorParser (companion default)
val document = VektorParser.parse(xml, strict = false).doc   // also: .issues
```

## Mutate

```kotlin
// POC — imperative mutation on a live document; the composable observed
// document.changes and recomposed.
document.setAttribute(nodeId, "r", "42")

// now — pure: produce a NEW document by SVG id and store it in state.
var doc by remember { mutableStateOf(initialDoc) }
doc = doc.set("knob", SvgCircle.R, 42f)
```

Attributes are now typed lenses (`SvgCircle.R`, `SvgRect.X`, …) instead of string
names, so mutations are checked at compile time. `doc.set` is `O(depth-of-node)`
and structurally shares everything it didn't touch — pass the new `doc` to
`Vektor(doc)` and only the changed subtree re-renders.

## Render in Compose

```kotlin
// POC
Vektor(document, modifier, fontFamilyResolver = myResolver)

// now — fit/alignment + asset + issue hooks replace the font-resolver knob
Vektor(
    document = doc,
    modifier = modifier,
    contentScale = ContentScale.Fit,
    alignment = Alignment.Center,
    assetResolver = DataUriAssetResolver(),
    onIssue = { /* log runtime issues */ },
)
```

## Slot dispatch

The slot composable now receives a `SlotInfo` (bounds, absolute CTM, source node),
and resolution is by the node itself rather than a bare lambda.

```kotlin
// POC — composable took no arguments
Vektor(document, slotResolver = { node ->
    if (node.id == "cta") {
        { MyButton() }
    } else {
        null
    }
})

// now — composable receives SlotInfo; ignore it if you don't need geometry
Vektor(doc, slotResolver = slotResolver { node ->
    if (node.id == "cta") {
        { info -> MyButton() }
    } else {
        null
    }
})
```

## Rasterize

```kotlin
// POC
val bitmap = rasterize(document, IntSize(256, 256))

// now — methods of VektorRasterizer, plus a bytes-returning convenience and BYO asset resolver
val bitmap = VektorRasterizer.rasterize(doc, IntSize(256, 256))
val pngBytes = VektorRasterizer.rasterizeToPng(doc, IntSize(256, 256))
```
