// In the root package, so that the knotary { } block of a build script writes tier(SupermoduleTier.TESTING)
// without an import.
typealias SupermoduleTier = knotary.buildlogic.SupermoduleTier
