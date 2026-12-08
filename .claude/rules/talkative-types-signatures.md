# Types, signatures and contracts

- **G-01 / K-01:** Write explicit visibility and types on non-private signatures, including `internal`. Follow `explicitApi()` exemptions; `Unit` may be omitted on block-body functions. Skip overrides and locals. Konsist K-01 supplements the compiler; see `CLAUDE.md`.
- **G-02 / K-02:** Follow the null-safety rule in `CLAUDE.md`; type and validate Java interop values explicitly. Konsist K-02; other boundary cases require review.
- **G-03 / K-03:** Name Boolean arguments. Konsist K-03 checks literal arguments; review other flags.
- **G-04 / K-04:** Return specific read-only collections; document streaming exceptions. Konsist K-04; specificity beyond banned types requires review.
- **G-05 / K-05:** Use named types instead of Pair or Triple in public/internal signatures. Konsist K-05.
- **G-06 / K-06:** Model multiple causes of absence with a sealed result; reserve null for optional data or simple misses. Review only.

```kotlin
// K-01 Bad: fun count() = items.size
public fun count(): Int = items.size // Good

// K-02 Bad: val host = uri.host
val host: String? = uri.host // Good

// K-03 Bad: send(invoice, true)
send(invoice, isDraft = true) // Good

// K-04 Bad: public fun nodes(): Iterable<Node> = children
public fun nodes(): List<Node> = children // Good

// K-05 Bad: public fun bounds(): Pair<Point, Point> = low to high
public fun bounds(): Bounds = Bounds(min = low, max = high) // Good

// K-06 Bad: fun lookup(id: String): Item?  // null means missing or expired
public fun lookup(id: String): Lookup = resolve(id) // Good: Found, Missing, Expired
```
