# Structure and metaprogramming

- **G-12 / K-12:** Order class members: properties/init, constructors, public/internal methods, private methods, companion. Preserve the relative order of properties and `init` blocks to preserve initialization. Enforcement: K-12. See `CLAUDE.md` for local functions.
- **G-13 / K-13:** Keep companion objects to immutable constants and factories/parsers. Enforcement: K-13.
- **G-14 / K-14:** Avoid runtime reflection in domain code, including samples and tests. See `docs/talkative-code.md` for the JVM parity inspection boundary. Enforcement: K-14; dynamic reflection also requires review.

```kotlin
// K-12 Bad: private fun compute() before public fun read()
public fun read(): Int = compute() // Good: API first, helpers next
private fun compute(): Int = state

// K-13 Bad: companion object holding a format(item) helper
public fun format(item: Item): String = item.toString() // Good: top-level

// K-14 Bad: import kotlin.reflect.full.memberProperties
public fun exportHeaders(): List<String> = HEADER_NAMES // Good: explicit schema
```
