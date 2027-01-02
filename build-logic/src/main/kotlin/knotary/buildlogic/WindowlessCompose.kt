package knotary.buildlogic

/**
 * What of Compose draws without a window (`LP-01`, `UI-01`): `:out-*` may use these packages from these libraries,
 * and an `infra-*` UI kit whose own and transitive Compose dependencies are all of them stays usable by `:out-*`.
 */
internal object WindowlessCompose {
    private val groups: List<String> = listOf("org.jetbrains.compose", "androidx.compose")
    private val libraryNames: List<String> =
        listOf("ui-graphics", "ui-geometry", "ui-text", "ui-unit", "ui-skiko")
    private val libraries: Set<String> =
        groups.flatMap { group -> libraryNames.map { "$group.ui:$it" } }.toSet()

    fun isCompose(group: String): Boolean = groups.any { group.startsWith(prefix = it) }

    fun isWindowless(
        group: String,
        name: String,
    ): Boolean = "$group:$name" in libraries
}
