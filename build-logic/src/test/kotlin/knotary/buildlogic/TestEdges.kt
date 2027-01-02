package knotary.buildlogic

internal fun api(
    from: String,
    to: String,
): DependencyEdge =
    DependencyEdge(fromPath = from, toPath = to, configuration = "commonMainApi", isApi = true, isTest = false)

internal fun implementation(
    from: String,
    to: String,
): DependencyEdge =
    DependencyEdge(
        fromPath = from,
        toPath = to,
        configuration = "commonMainImplementation",
        isApi = false,
        isTest = false,
    )
