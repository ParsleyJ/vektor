# Checkpoint P4.3: keeping the domain isolated from parsing (study)

Recorded 2026-12-23 on `32c72981`. Design only, no code changes. It answers the
maintainer's question: should the domain declare parser ports that `vektor-parser` implements?
S2 and S3 of `p4-3-design.md` wait on this decision. Costs below are reasoned
from the code. Nothing was measured: two Gradle builds were already running, and
no microbenchmark numbers are recorded yet.

## Facts checked in the code

- Modules: `vektor-build` → `vektor-core` (`vektor-build/build.gradle.kts:38`),
  `vektor-parser` → core and build (`vektor-parser/build.gradle.kts:23–24`),
  `vektor-render` → core and parser, both `api` (`vektor-render/build.gradle.kts:48, 57`).
  Core main depends on neither parser nor build (`vektor-core/build.gradle.kts:39–40`
  are test-only).
- Only build is a friend of core (`-Xfriend-paths`, `vektor-build/build.gradle.kts:100–117`).
  The parser sees only core's public API, so a core `internal` port cannot be implemented in parser.
- Nothing in core main parses SVG. Its two text readers are leaf value parsers behind
  public API: `Color.parse` (`core/paint/Color.kt:65`, helpers `paint/internal/CssColorParser.kt:39–206`)
  and `DataUriAssetResolver` (`core/Images.kt:134`, `parseMeta` :103). The second already
  implements a public port, `AssetResolver` (:81).
- The only domain that needs text parsed is render's. `ResolveNestedSvg` takes the
  port `NestedSvgParser` (`render/internal/domain/ResolveNestedSvg.kt:44`, called :53),
  declared in `render/internal/domain/NestedSvgContracts.kt:7`. It is implemented by
  `render/internal/outbound/NestedSvgBindings.kt:25` over the public `VektorParser`
  and wired in `RenderKoin.kt:127–128` and `VektorRasterizer.kt:96`. Konsist allows its
  `catch (Exception)` by that FQN (`BoundaryChecks.kt:56–60`).
- Render cannot drop parser: `rasterizeSvg` exposes `UnknownPolicy` publicly
  (`VektorRasterizer.kt:327–339`, `vektor-render/api/jvm/*.api:43–46`).
- `ParseResult`, `UnknownPolicy` and `CssPolicy` are public types of `vektor-parser`
  (`vektor-parser/api/*.klib.api`). `VektorParser` already makes one interface call per
  document through `SvgParserFactory` (`VektorParser.kt:63`, `ParserKoin.kt:17`).
- Koin containers resolve nothing across modules (ADR-0002, `ParserKoin.kt:25–26`),
  so a port declared in core and implemented in parser has to be filled by an outer
  module or by the caller.
- The model-only passes use vektor-build's edit API: `Build` and `remove`/`set`
  (`ConditionalProcessing.kt:3, 33`, `DataAttributes.kt:3, 6`, `SvgParser.kt:3, 42`).
- ADR-0035 §2 (`docs/adr/0035…:39–42`) already gives each area its own domain over core model
  types. The ownership map gives a port to the module that uses it ("each cache
  behind a port owned by its consumer", `verification/ownership-map.md:409`).

## Options

| | Option | Who calls the port | Public API | Hot-path cost | Changes to P4.3 | D5 |
|---|---|---|---|---|---|---|
| A | Current plan: D1 + D4, no port in core | No port; render keeps its own | Unchanged | None | None | Consistent with D5 B |
| B | Parser port in core's domain, implemented by vektor-parser | Nothing in core; only render could | Adds a public core type, or a friend path; the full parse signature would also move parser types | +1 interface call per document | New slice; render rewired; one Konsist row | Pushes towards D5 C |
| C | Move the model-only passes into core's domain | Not a port: parser inbound calls core | Adds public core API, or a friend path parser→core | None | S3 rewritten against core's edit kernels | No effect |
| D | Separate model module (`vektor-model`) | No port needed | Moves public types between modules; every `.api` dump changes | None | Out of P4.3 scope | Writer could move; same issue |
| E | Port over the XML tokenizer (the old O3/P2 target) | The parser's handlers | Unchanged | +1 interface call per pull event | Contradicts D1 | No effect |

### A. Current plan

Arrows: `core ← build ← parser ← render`. Inside parser: `VektorParser` (facade) →
`inbound` → `domain`, and `di` → `inbound`. Render: `render.domain.NestedSvgParser` ←
`render.outbound.VektorNestedSvgParser` → public `VektorParser`.

This already matches the maintainer's goal where it applies:
- Core, the model, knows nothing about parsing.
- The domain that needs parsing declares a port, and an outbound adapter fills it
  through the parser's public API.
- Parser depends on the model.

The one thing missing is a port in core, and core has no caller for one. No ADR
change beyond S2's ADR-0035 edits (`p4-3-design.md:121–140`). One more sentence is
worth adding to §2: "A port is declared by the domain that calls it." Cost: none.
S1, S2, S3, the D4 packages and the Konsist rows are unchanged.

### B. Parser port in core (the ideal as first stated)

- **Who calls it.** Nothing in core main. The only possible caller is render's
  `ResolveNestedSvg`, which would take the core port in place of `NestedSvgParser`.
- **Visibility.** Parser cannot see core internals, so the port needs one of:
  - a new public core type, which breaks "public API unchanged" because the
    `apiDump` diff grows;
  - a parser→core friend path copied from build's, which opens all of core's
    internals to the 11k-line parser.
- **Signature.** It can return only core types (`SvgDocument`, `List<SvgIssue>`).
  Taking `CssPolicy`/`UnknownPolicy` or returning `ParseResult` would move those
  public types into core. Both modules' `.api` dumps would change. JVM linkage likely
  survives (the FQNs stay the same); klib linkage is unverified.
- **Wiring.** Core's container cannot bind the parser implementation (ADR-0002), so
  render would construct it. That is what `RenderKoin.kt:127` already does for its own port.
- **Arrows.** `core.domain.Port ← parser.(outbound?)Impl`, `render.domain → core.domain.Port`.
  Parser's implementation fits no ADR-0035 role. Outbound implements the ports of its
  own area's domain (§1), and this port belongs to another module. ADR-0035 §1/§2
  would need a cross-module rule, and ADR-0002 a note on how a core port gets filled.
- **What render keeps.** Render's `NestedParse.Unparseable` mapping is render policy
  and stays in render (`NestedSvgBindings.kt:28–33`), so render keeps an adapter
  anyway.
- **Cost.** About one interface call per parsed document. It adds about nothing next to
  the per-character `XmlPull` loop and the existing `SvgParserFactory` call.
- **P4.3.** S2 and S3 are unchanged (parsing still lives in parser `inbound`/`domain`).
  Add a slice for the port, the implementation, render rewiring,
  `BoundaryChecks.kt:56–60`, `VektorNestedSvgParserTest` and `NestedSvgModuleGraphTest`.
- **D5.** By symmetry it asks for a writer port in core, which is D5 C. That port has
  the same problem: nothing calls it.
- **Verdict.** It inverts a dependency that already points the right way. The cost is
  a public or friend surface and a port with no domain caller in its own module.

### C. Model-only passes into core's domain

Conditional pruning, cascade application and data-attribute application are SVG
semantics over the model, so placing them in core can be argued. They cannot move
as written: they edit through vektor-build, and build depends on core, so the move
would create a cycle. They would have to be rewritten against core's edit kernels
(`ownership-map.md:405`, O1's 11 friend symbols). Parser would then call them across
the module boundary, which needs new public core API or a friend path. No other
module calls them (only parser files reference `applyConditionalProcessing`,
`evaluateConditional` and `applyDataAttributes`). This rewrites S3 into a
cross-module body change and gains nothing in isolation, since D1 already gives them
the domain role inside parser.

### D. Separate model module

Splitting the model types out of core into `vektor-model` would be the "pure
domain" endpoint. It moves public classes between modules: every `.api` dump changes,
build's friend paths are redone, and so is the ARCHITECTURE DAG. It also solves nothing
that exists today, because core main already depends on neither parser nor build.
It is excluded for P4.3 on API grounds.

### E. Port over the XML tokenizer

The ownership map's earlier target was a domain with an outbound XML-cursor adapter
(`ownership-map.md:227, 407`). D1 rejects it, because handlers that read pull events
are parsing, not domain. It would add an interface call on every pull event across
the 140 `ctx.pull.` sites (`p4-3-design.md:147–148`). On the JVM this call is
monomorphic and the JIT would likely inline it. On Native and JS there is no such
guarantee (reasoned, not measured). It is listed only for completeness. S2 drops
these two rows anyway.

## Colour and data-URI parsing in core

No option changes them while the public API stays the same:
- `Color.parse` and `DataUriAssetResolver` are public core API.
- The parser's own coercion reuses `Color.parse` (`PaintCoercion.kt:22`,
  `CssFilterFunctions.kt:340, 388`).
- Under D1's rule, `CssColorParser.kt` belongs in `core.paint.internal.inbound`,
  serving the public `Color.parse`. That package is in a later phase's gate list,
  not P4.3's (`p4-3-design.md:211–213`).
- `DataUriAssetResolver` is a public adapter with a private helper. It needs no role.

## Recommendation

A. Every place that needs parsing already has the port-and-adapter shape the
maintainer describes: render's domain declares the port, and its outbound adapter fills it
through `VektorParser`. Core, the model, has no caller for a port. B would add a
public type or a friend path and a cross-module ADR rule, and still leave render
with its own adapter. C and D break the cycle rule or the public API. E undoes D1.
A also settles D5 on the same grounds: nothing calls the writer from a domain, so
it gets no port and goes to `core.writer.internal.inbound` (D5 B). S1, S2 and S3 can
go ahead unchanged, with the one ADR-0035 sentence above added to S2.
