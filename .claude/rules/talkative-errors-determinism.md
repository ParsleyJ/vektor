# Errors, concurrency and determinism

- **G-15 / K-15:** Represent domain errors with sealed results or parser `Issue`; catch narrow exceptions and never leave catches empty. Enforcement: K-15; typed domain errors require review. See the sealed `when` rule in `CLAUDE.md`.
- **G-16 / K-16:** Use structured concurrency, inject dispatchers, and propagate cancellation. Enforcement: K-16; cancellation propagation requires review.
- **G-17 / K-17:** Inject time, randomness and ID generation. Ban ambient clocks, random defaults, zero-argument `shuffle()`/`shuffled()`/`random()`, unseeded `Random()`, `SecureRandom` and `ThreadLocalRandom`. Enforcement: K-17.

```kotlin
// K-15 Bad: catch (_: Exception) { }
val result: ParseResult = try { // Good
    ParseResult.Success(read())
} catch (error: IOException) {
    ParseResult.Unreadable(error)
}

// K-16 Bad: withContext(Dispatchers.IO) { read() }
withContext(ioDispatcher) { read() } // Good: inject dispatcher and propagate cancellation

// K-17 Bad: public fun createId(): UUID = UUID.randomUUID()
public fun createId(generator: IdGenerator): UUID = generator.nextId() // Good
```
