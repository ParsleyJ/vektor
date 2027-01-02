// In the root package, so that the knotary { } block of a build script writes mode(KnotaryMode.LIBRARY)
// without an import.
typealias KnotaryMode = knotary.buildlogic.KnotaryMode
