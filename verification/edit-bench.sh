#!/usr/bin/env bash
# Non-gating projection edit microbenchmark: compiles the perf consumer against <abs-root>
# the way perf.sh does and runs EditBenchKt. Prints `case  median_ns  p10_ns  p90_ns` rows.
# The projection rows come first, then the `compose-*` rows: the public `Vektor { Slot(...) }`
# driven headlessly by ImageComposeScene on eight Element slots, one op being a state write plus
# one frame (recompose, layout and draw): compose-memo-hit (relayout with equal inputs),
# compose-geometry-move (one slot's explicit geometry), compose-resplice (one slot toggles Element/Above placement).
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
