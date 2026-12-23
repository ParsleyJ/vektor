#!/usr/bin/env bash
# Non-gating projection edit and Compose layout microbenchmark: compiles the perf consumer against <abs-root>
# the way perf.sh does and runs EditBenchKt. Prints `case  median_ns  p10_ns  p90_ns` rows.
# The projection rows come first, then the `compose-*` rows: the public `Vektor { Slot(...) }`
# driven headlessly by ImageComposeScene on eight element slots in a clipped group, over one input
# target. One op is a state write plus one frame. Every op measures and places the slots and the
# target and renders; per row it also does this:
#   compose-memo-hit       nothing else: equal inputs, so no splice and every hit shape is reused
#   compose-geometry-move  rebuilds the hit shape of the one slot whose explicit geometry changed
#   compose-resplice       recomposes one slot that alternates between Above and Below its element,
#                          splices again and redraws the template
#
# Comparing two roots: one run of each shows nothing, because the medians move between processes.
# Alternate at least five runs per root, then compare the median of each row's five medians:
#   for run in 1 2 3 4 5; do
#       for side in before after; do verification/edit-bench.sh "/abs/$side" > "$side-$run.txt"; done
#   done
#   grep -h compose-memo-hit before-?.txt | sort -k2n | sed -n 3p
# A difference smaller than the spread between runs of one root is not a finding.
#
# usage: edit-bench.sh <abs-root> [rounds]
# Exit 0 when it ran; non-zero only when it could not build or run (64 usage).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
CONSUMERS="$HERE/consumers"
MAIN="com.parsleyj.vektor.perf.EditBenchKt"

[ $# -ge 1 ] || { echo "usage: $0 <abs-root> [rounds]" >&2; exit 64; }
ROOT="$1"
ROUNDS="${2:-}"
case "$ROOT" in
    /*) ;;
    *) echo "edit-bench: not an absolute path: $ROOT" >&2; exit 64 ;;
esac
[ -f "$ROOT/settings.gradle.kts" ] || { echo "edit-bench: not a VeKTor worktree: $ROOT" >&2; exit 64; }
if [ -z "${ANDROID_HOME:-}" ] && [ ! -f "$ROOT/local.properties" ]; then
    echo "edit-bench: set ANDROID_HOME or add local.properties to $ROOT" >&2
    exit 64
fi

RUN="$(mktemp -d "${TMPDIR:-/tmp}/edit-bench.XXXXXX")"
trap 'rm -rf "$RUN"' EXIT
"$REPO/gradlew" -p "$CONSUMERS" -q --no-watch-fs --console=plain "-PvektorRoot=$ROOT" :perf:classes :perf:writeRuntimeClasspath > "$RUN/build.log" 2>&1 \
    || { cat "$RUN/build.log" >&2; echo "edit-bench: build failed" >&2; exit 1; }
cp -R "$CONSUMERS/perf/build/classes/kotlin/main" "$RUN/classes"
CLASSPATH_ARG="$RUN/classes:$(cat "$CONSUMERS/perf/build/runtime-classpath.txt")"

JVM_ARGS=()
while IFS= read -r arg; do JVM_ARGS+=("$arg"); done < <(jq -r '.jvmArgs[]' "$HERE/policy/perf.json")

java "${JVM_ARGS[@]}" -cp "$CLASSPATH_ARG" "$MAIN" ${ROUNDS:+"$ROUNDS"}
