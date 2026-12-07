# Readability, control flow and naming

- **G-07 / K-07:** Name domain, protocol and threshold literals; see `docs/talkative-code.md` for exemptions. Enforcement: K-07.
- **G-08 / K-08:** Access domain properties by name instead of positional destructuring. Enforcement: K-08.
- **G-09 / K-09:** Use positive Boolean names; avoid `takeIf` and `takeUnless`. Enforcement: K-09.
- **G-10 / K-10:** Use multiline braces for every if, else, for and while body. Enforcement: K-10.
- **G-11 / K-11:** Avoid custom operator and infix functions except documented value operations. Enforcement: K-11.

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
