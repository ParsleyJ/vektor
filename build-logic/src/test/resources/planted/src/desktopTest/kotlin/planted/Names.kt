package planted

// commonTest has a private one of this name, which must not see this one
internal fun sample(text: String = "b", twice: Boolean = false): String = text + twice
