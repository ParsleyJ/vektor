## Kotlin style

### Never use `!!`

Never use Kotlin's `!!` (unsafe nullable dereference) operator. In production code, prefer `?:` with a fallback, `?.let { ... }` blocks, or `requireNotNull(x) { "..." }` / `checkNotNull(x) { "..." }` with an explanatory message. In tests, use `.let(::assertNotNull)` from `kotlin.test` to assert non-null and unwrap in one step.

### No local functions

Never declare a function inside the body of another function (a *local fun*). Hoist it to a file-level `private fun` — or a `private` member when it needs instance state — and pass whatever it closed over as explicit parameters. Closures over mutable locals hide data flow and keep helpers untestable and unreusable; for per-iteration accumulation use a small private class (an accumulator) instead of a closure over mutable `var`s. Members of a local `object` / anonymous class (e.g. an `override fun` inside `object : Foo()`) are not local functions and are fine.
