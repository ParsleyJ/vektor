# Readability, control flow and naming

- **G-07 / K-07:** Name domain, protocol and threshold literals. Keep diagnostic messages inline; see `docs/talkative-code.md` for test-source, diagnostic, data-table and sample-content exemptions. Enforcement: K-07.
- **G-08 / K-08:** Access domain properties by name instead of positional destructuring. Enforcement: K-08.
- **G-09 / K-09:** Use positive Boolean names; avoid `takeIf` and `takeUnless`. Enforcement: K-09.
- **G-10 / K-10:** Use multiline braces for every if, else, for and while body. Enforcement: K-10.
- **G-11 / K-11:** Avoid custom operators and infix functions. Keep standard equality, hashing and ordering; allow same-type `plus`, `minus`, `times`, `div` and `unaryMinus` members on data or value classes, and `operator fun invoke` on a stateless class whose only function member it is. Enforcement: K-11.
- **K-18 (VeKTor extension):** No issue/ticket references (`#123`, `issue #N`,
  `arch-review`, `MSK-n`, `TXT-n`/`STR-n`/`PAI-n`/`FLT-n`) in comments.
  No requirement tags in comments or main-source strings: `AC` or `R`, an
  optional hyphen, digits and an optional lowercase letter, at word boundaries
  (e.g. `AC10`, `AC-3`, `R29b`). State the fact; history lives in the
  changelog, ADRs and git. Enforcement: K-18.

```kotlin
// K-07 Bad: attempts < 3
attempts < MAX_ATTEMPTS // Good

// K-08 Bad: val (x, y) = point
val x: Float = point.x // Good

// K-09 Bad: val result = input.takeUnless { !it.isValid }
val result: Input? = if (input.isValid) { // Good
    input
} else {
    null
}

// K-10 Bad: if (ready) return
if (ready) {
    return // Good
}

// K-11 Bad: public infix fun Path.withPoint(point: Point): Path = append(point)
public fun Path.addPoint(point: Point): Path = append(point) // Good
```
