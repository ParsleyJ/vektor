# ADR-0025 — `data-*` attribute map on every node

- Status: Accepted (2026-11-30) — partly
  superseded by [ADR-0034](0034-slots-in-the-paint-pass.md)
  (the slot API it cites: `slotResolver`, `SlotResolver`, `SlotInfo`)
- Deciders: ParsleyJ

## Context

A design-editor SDK built on VeKTor ships templates as plain SVGs. Their
editable parts are found by id convention (`photo-…`, `text-…`, `color-…`), and
the metadata rides in `data-*` attributes (`data-page`, slot hints, …). The app
has to read that metadata from the parsed `SvgDocument`, and it has to set or
remove one attribute through the edit API, without re-parsing.

Today the metadata is lost at parse time. `SvgNode` has no attribute map. The
parser sees `data-*` only through `ParseContext.readRawAttributes()`, and only
to fill `ElementMatchKey.rawAttributes` for CSS attribute selectors under
`CssPolicy.Inline`. That structure is transient: the cascade resolves at parse
time (ADR-0011), and no raw attribute survives into the document.

The design has to settle seven questions:

1. Where the data lives: a field on the common node type, a field on some
   element types, or a side table in the document. Also its type, how keys are
   normalised, and how it stays immutable and structurally shared.
2. How the edit API reads and writes it, following the `href` precedent
   (ADR-0024) and the existing `Attribute` lenses.
3. What happens to it under `<use>` and other clones.
4. Whether CSS `[data-x]` selectors keep one source of truth.
5. What it does to equality and hashing, and so to the projection memo, the
   defs epoch and the slot structures.
6. Its visibility under `explicitApi()` and its effect on the API dumps.
7. Which tests prove it.

Out of scope: an SVG writer (M2), other attribute namespaces, and generic
retention of unknown attributes.

## Decision

### 1 — `data` is a defaulted field on every node, keyed without the prefix

`SvgNode` gains one member:

```kotlin
public val data: ImmutableMap<String, String>
```

Every one of the 26 node data classes overrides it as its **last**
primary-constructor parameter, `override val data: ImmutableMap<String, String>
= persistentMapOf()`. This is the shape ADR-0024 chose for `href`: an additive,
defaulted field. No call site changes, and `copy(...)` carries the field
through every existing rewriter, the cascade and conditional pruning for free.

- **Why on every node, not per element.** Any element can carry `data-*`, and
  a template tags whatever it likes: groups, images, text, gradients. `nodeId`,
  `id` and `transform` already sit on the common type for the same reason, so
  that uniform walks need no per-type branching.
- **Why not a side table keyed by `NodeId`.** The consumers that most need the
  data receive a *node*, not a document. `SlotResolver.matches: (SvgNode) ->
  Boolean`, `SlotMarker.node` and `SlotInfo.node` all see post-expansion nodes,
  and a `<use>` clone has a fresh `NodeId` that no document table knows. Data
  that lives on the node travels wherever the node goes.
- **Keys** are stored **without** the `data-` prefix and **case-preserved**:
  `data-page` becomes `"page"`, and `data-slotHint` becomes `"slotHint"`. The
  HTML dataset camel-casing is not applied, because SVG is XML and its
  attribute names are case-sensitive.
  - Only attributes with no namespace prefix whose raw name starts with `data-`
    and has a non-empty remainder count. `foo:data-x` and a bare `data-` are
    ignored.
  - On a duplicate key the last one wins, but the XML pull parser already
    rejects duplicate attributes.
- **Values** are the raw attribute string, untrimmed and uncoerced.
- **Immutability and sharing.** The public type is `ImmutableMap`, and the
  runtime instance is always a `PersistentMap` (`persistentMapOf()` /
  `toPersistentMap()`). A one-key edit is a persistent `put`/`remove` that
  shares structure with the old map. The empty default is the shared
  singleton, so the many nodes with no data cost nothing. Insertion order (the
  document order) is kept, which a future writer (M2) will want.

### 2 — Lenses on `Attributes`, through the existing `set`/`get`

There are no new edit functions. Two lenses join `Attributes.Style` and
`Attributes.Transform` (`SvgNode.kt`), backed by a new internal rewriter
`withData` (an exhaustive `when` with no `else`, the same 26 branches as
`withTransform`):

```kotlin
/** The whole `data-*` map (keys without the `data-` prefix). */
public val Data: Attribute<SvgNode, ImmutableMap<String, String>>

/** One `data-<name>` entry: get → value or null; set(null) → remove. */
public fun data(name: String): Attribute<SvgNode, String?>
```

An app reads and writes through the public `vektor-build` edit API it already
uses, with both the `NodeId` and the svg-`id` overloads:

```kotlin
doc.get("photo-1", Attributes.data("page"))        // "2" or null
val next = doc.set("photo-1", Attributes.data("page"), "3")
val gone = next.set("photo-1", Attributes.data("page"), null)  // removes
node.data["page"]                                   // direct read on a node
```

- `data(name)` calls `require(name.isNotEmpty())`. It takes the suffix only,
  so `data("data-page")` addresses `data-data-page`, which is what the KDoc
  says.
- The one-key setter returns the **same node instance** when the map would not
  change: a remove of an absent key, or a put of the same value. A no-op edit
  then mints no new node values.
- `Attributes.Data` (the whole map) exists because the parser has no friend
  access to core internals. It populates nodes the way the cascade does, with
  `Build.document(root)` plus `doc.set(nodeId, Attributes.Data, map)`.
- No `data =` parameter is added to the build DSL builders. Templates arrive
  by parsing, and a built node takes data with one `set` after `append`. The
  parameter can be added when a builder caller needs it.

**Invalidation.** A data edit goes through `setAttrInternal`, like any lens:
it rebuilds the root spine and reuses the indices. The projection cost is
bounded by §5. There is no document-wide invalidation and no defs-epoch bump,
unless the element is inside a definition or an `<feImage>` target (§5).

### 3 — `<use>` clones carry the `<use>`'s identity, including its data

The parsed document never clones: `SvgUse` keeps its own `data`, and the
referent keeps its own. Cloning happens only at projection time, in
`ExpandUses`. There the rule is that **every synthesized node that takes
`nodeId = use.nodeId` and `id = use.id` also takes `data = use.data`**. That
covers three cases:

- the `inlineShape` copy;
- the `useWrapper` `SvgG`;
- the clip-wrapping `SvgG`.

Without this, an inlined clone would carry the *referent's* data under the
*use's* id and nodeId, a mixed identity that a data-matching slot predicate
would misread. Descendants of a cloned subtree keep their own data, because
`reidentNode` and `withNodeId` copy it. An app that wants the referent's
metadata follows `SvgUse.href` in the document.

Other synthesized nodes, such as marker instances (ADR-0016), are fresh
`SvgG`s with empty data. A definition's own top-level data therefore never
reaches projection output, which §5 relies on.

### 4 — CSS selectors keep reading the raw attribute list

`[data-x]` and `[data-x="v"]` keep matching `ElementMatchKey.rawAttributes`,
the raw XML attributes of the START event. The node's `data` map is derived
from the **same** `pull.attributeName(i)`/`attributeValue(i)` loop, read at the
same moment, so the two cannot disagree at parse time. The raw list stays the
single source, and `data` is a projection of it. Nothing is stored twice in
the document, because `rawAttributes` is discarded after the cascade.

Because the cascade is baked at parse time (ADR-0011), **a later data edit
does not restyle**. Changing `data-theme` after parsing does not re-run a
`[data-theme=dark]` rule. This is the same contract as every other attribute,
and the KDoc on `Attributes.data` says so.

### 5 — `data` takes part in equality; the defs epoch ignores a def's own data

`data` is an ordinary data-class property, so it is part of `equals` and
`hashCode`. Value semantics stay honest. This is also *required*:
`SlotMarker.node` is cached inside the projection memo, and `SlotInfo(bounds,
ctm, node)` drives the Compose recomposition skip. A data-blind key would serve
a slot node with stale data, and the slot content would never see the edit.

What the cache sees:

- **Per-subtree memo (`ProjectionKey`, keyed by node value).** A data edit
  misses on the edited node and its O(depth) ancestors. That is the floor for
  *any* edit, since the root spine is new. Unchanged siblings still hit, and
  the projected output is identical. Zero misses would need a second,
  data-blind equality over all 26 classes, and it would be unsound for slots
  as shown above. It is rejected.
- **Defs epoch (`computeDefsEpochForDoc`).** The epoch holds each definition
  node and compares it by value, so a data edit on a `color-…` gradient would
  change it and invalidate *every* cache entry. To prevent that,
  `DefsEpochAccumulator` collects definitions with their **own** data stripped:

  ```kotlin
  if (node.data.isEmpty()) {
      node
  } else {
      node.withData(persistentMapOf())
  }
  ```

  This is sound because a definition's top-level data never reaches projection
  output (§3). Data on a definition's *descendants* (pattern, marker or mask
  content) still counts, because those nodes are projected, and a slot
  predicate may read them. The epoch also holds the targets of `<textPath>`,
  `<tref>` and `<feImage>`, without their own data.
  *Note:* the parser does not yet write `data-*` onto `<pattern>` tile children,
  since the tile is outside the document's node index, so the parser drops it
  (no parse failure). Restore it when the tile can be rewritten.
- **`DocumentProjectionCache`** (render) is keyed by document reference, so it
  is unchanged: every edit already mints a new document.
- **The `elementsById` index** is unaffected, because data is not an id.
- **`SlotInfo` equality.** A data edit on a slot node changes `SlotInfo`, and
  the slot recomposes. That is intended, since the slot content may read the
  data. The `@Immutable` annotation still holds, because the map is immutable.

### 6 — Public API and dumps

There are three new public members, each written `public`, with an explicit
type and KDoc, as `explicitApi()` and the detekt KDoc gate require:

- `SvgNode.data`, overridden in every node class;
- `Attributes.Data`;
- `Attributes.data(name)`.

`withData` is `internal`. Node constructors and their `copy` are already
`internal` (`@ConsistentCopyVisibility`), so the ABI change is purely
additive. Each class gains `getData()` and one trailing `componentN()`, and
existing `componentN` positions do not move because `data` is last.

Only `vektor-core/api/` changes. `vektor-build`, `vektor-parser`, the render
module and the compose module expose nothing new.

### 7 — Conformance

`data-*` is not an SVG 1.1 feature: it comes from SVG 2 and HTML. So no
`docs/conformance/svg11/` requirement is claimed, and the new tests carry no
`@covers` marker.

## Consequences

- Template metadata survives parsing on every element, and an app reads it as
  `node.data[...]` or with `doc.get(id, Attributes.data(...))`.
- One-attribute edits reuse the existing `set`/`get` lens API with no new
  verbs. Each edit costs one spine rebuild, like any other edit.
- A data edit never changes rendered pixels, and it bumps the defs epoch only
  inside a definition or an `<feImage>` target (§5). Elsewhere it costs O(depth)
  memo misses. That is the deliberate price of keeping slot nodes fresh, and it
  is documented here rather than optimised away.
- `<use>` clones present the use's identity triple: nodeId, id and data.
- Post-parse data edits do not re-run CSS attribute selectors. This is the
  existing baked-cascade contract.
- An SVG writer (M2) can serialise `data` back as `data-<key>` in insertion
  order with no further model change.
- Unknown elements (`handleUnknownStart`) and `<style>` produce no node, so
  their `data-*` is dropped, as it was before.

## Implementation checklist

**Model (`vektor-core`)**

- `core/model/SvgNode.kt`:
  - Add `public val data: ImmutableMap<String, String>` to `SvgNode`, with KDoc
    covering the prefix-free, case-preserved keys and the raw values.
  - Add `override val data: ImmutableMap<String, String> = persistentMapOf()`
    as the last constructor parameter of every node data class defined here.
  - Add `internal fun SvgNode.withData(data: ImmutableMap<String, String>):
    SvgNode`, an exhaustive `when` over all 26 types with no `else`, each branch
    `copy(data = data)`, placed beside `withTransform`.
  - Add `public val Data: Attribute<SvgNode, ImmutableMap<String, String>> =
    attribute(get = { it.data }, set = { node, value -> node.withData(value) })`
    to `Attributes`.
  - Add `public fun data(name: String): Attribute<SvgNode, String?>` to
    `Attributes`.
    - It calls `require(name.isNotEmpty())`.
    - get: `it.data[name]`.
    - set: `val old = node.data.toPersistentMap()`, then `val new = if (value
      == null) old.remove(name) else old.put(name, value)`, then `if (new ===
      old) node else node.withData(new)`.
    - Its KDoc says that a post-parse edit does not restyle.
- Do the same constructor change in the node classes defined in `Shapes.kt`,
  `Text.kt`, `Gradients.kt`, `Patterns.kt`, `A11yNodes.kt`, `SvgSolidColor.kt`
  and `SvgView.kt`. `SvgStop` is not an `SvgNode`, so leave it alone.
- `core/projection/internal/domain/DefsEpoch.kt`: in `DefsEpochAccumulator.visit`, fold
  `defHash(node)` instead of `node.hashCode()`. Add `private fun
  defHash(node: SvgNode): Int = if (node.data.isEmpty()) node.hashCode() else
  node.withData(persistentMapOf()).hashCode()`, and update the KDoc to say a
  definition's own data is excluded.
- `core/projection/internal/domain/ExpandUses.kt`: pass `data = use.data` at every site that
  sets `id = use.id`. That is:
  - each `inlineShape` branch, or one `.withData(use.data)` on its result;
  - `useWrapper`;
  - the clip-wrapping `SvgG`.

**Parser (`vektor-parser`, public API only)**

- Create `parser/internal/DataAttributes.kt` with two functions:
  - `internal fun ParseContext.readDataAttributes():
    ImmutableMap<String, String>` loops over `pull.attributeCount`. It keeps
    names that start with `data-`, have a length greater than 5 and contain no
    `:`. It stores `name.removePrefix("data-")` mapped to the value, and
    returns `persistentMapOf()` when there are none.
  - `internal fun applyDataAttributes(ctx: ParseContext, root: SvgSvg): SvgSvg`
    returns `root` unchanged when `ctx.dataAttrs` is empty. Otherwise it folds
    `Build.document(root).set(nodeId, Attributes.Data, map)` over the entries
    and returns the new root.
- `parser/internal/ParseContext.kt`:
  - Add `val dataAttrs: MutableMap<NodeId, ImmutableMap<String, String>> =
    mutableMapOf()`, next to `matchKeys` and `conditionalAttrs`.
  - In `parseStartTag()`, for table handlers only, capture `val data =
    readDataAttributes()` before calling `handler.handle(...)`, while START is
    current. After the call, if `data` is non-empty, record it for each
    returned node (`dataAttrs[node.nodeId] = data`).
- `parser/internal/SvgParser.kt`:
  - In `parse()`, capture `ctx.readDataAttributes()` for the root before
    `parseSvg(ctx)`, and record it under `root.nodeId`.
  - Insert `val tagged = applyDataAttributes(ctx, root)` between `parseSvg` and
    the cascade, and feed `tagged` into `applyCssCascade` and the CSS-off
    branch. Applying the data first means every `NodeId` still exists.
  - The cascade, conditional pruning and `Build.document` all rebuild by
    `copy`/`set`, so the data survives them.
- Leave `CssCascade.kt` and `CssSelectorModel.kt` as they are (§4).

**API dumps**

- Run `./gradlew apiDump` and commit `vektor-core/api/jvm/vektor-core.api` and
  `vektor-core/api/vektor-core.klib.api`.
- Verify that no other module's dump changes, and that `./gradlew check`
  passes.

**Docs**

- `CONTEXT.md`: add a short glossary entry `### data-* attribute map
  (ADR-0025)` with a summary and a pointer.

**Tests** (house rules: no `!!`, use `.let(::assertNotNull)`, exhaustive
`when`, no local functions)

- `vektor-parser/.../DataAttributeRetentionTest.kt`:
  - `data-page="2"` on `<rect>` gives `data == {"page": "2"}`.
  - The prefix is stripped, and case is preserved (`data-slotHint` gives the
    key `"slotHint"`).
  - The data is retained on the root `<svg>`, on `<g>`, on `<a>` (which becomes
    `SvgG`), on `<use>`, `<image>`, `<text>`, `<linearGradient>`, `<symbol>`
    and `<defs>`.
  - Non-data attributes (`id`, `fill`, `xlink:href`, `foo:data-x`, a bare
    `data-`) are not in the map.
  - Values are kept raw (spaces, an empty string).
  - Data survives a CSS rule that restyles the same node, and survives
    `CssPolicy.None`.
  - Data survives on a `<switch>` branch that conditional processing keeps.
  - A node with no `data-*` has `data` that is the shared empty map
    (`assertSame(persistentMapOf(), …)` or `isEmpty()`).
- `vektor-build/.../DataAttributeEditTest.kt`:
  - `set`/`get` work through both the `NodeId` and the svg-`id` overloads.
  - `set(null)` removes the entry.
  - Removing an absent key returns a document whose node is `assertSame` as
    before.
  - Editing one key keeps the others, the `nodeId` and the other fields.
  - `Attributes.Data` replaces the whole map.
  - Sibling subtrees are `assertSame` after a data edit.
  - `Attributes.data("")` throws `IllegalArgumentException`.
- `vektor-core/.../projection/UseDataExpansionTest.kt`:
  - Expanding a `<use data-slot="a">` that references a `<rect data-slot="b">`
    yields a top node with `nodeId == use.nodeId` and `data == {"slot": "a"}`.
  - The wrapper `SvgG` case has the same result.
  - A cloned `<g>` child keeps its own data.
  - The document's referent keeps `{"slot": "b"}`.
- `vektor-parser/.../DataSelectorParityTest.kt`:
  - `[data-kind]` and `[data-kind="photo"]` rules still apply (the style is
    resolved).
  - The matched node carries `data["kind"]` equal to the value that the
    selector matched.
  - A post-parse `set(… data("kind"), "other")` leaves the resolved style
    unchanged (the baked cascade).
- `vektor-core/.../projection/DataCacheTest.kt` (reuse the
  `IncrementalProjectionTest` counting cache and `ProjectionTestScope`):
  - `computeDefsEpochForDoc` is unchanged after a data edit on a gradient, and
    it does change after a stop or color edit (a guard).
  - After a data edit on one leaf, the number of misses is at most the spine
    depth, and unchanged sibling `Renderable`s are `===`.
  - The render tree projected after a data-only edit equals the one projected
    before it (`assertEquals`). `Renderable` carries no data, and a lens edit
    keeps every `nodeId`.
- `vektor-compose/.../SlotCollectionTest.kt`: add a case where a
  `slotResolver` matches on `node.data["slot"]`. After a data edit that changes
  the value, `SlotInfo.node.data` reflects the new value (no stale cached
  marker).
