#!/usr/bin/env bash
# JVM performance comparison: the same benchmark source compiled against each
# root, run as independent JVM processes in ABBA order, compared per workload.
#
# usage: perf.sh <abs-baseline-root> <abs-candidate-root> [runs]
#   runs defaults to the frozen value in verification/policy/perf.json. Fewer runs
#   than that is a non-gating DIAGNOSTIC run (exit 2 whatever the rows say).
# Exit codes: 0 PASS, 1 FAIL, 2 UNSTABLE, BLOCKED or DIAGNOSTIC, 64 usage.
# Passing the same root twice is the noise pilot (baseline vs baseline).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
CONSUMERS="$HERE/consumers"
POLICY="$HERE/policy/perf.json"
MAIN="com.parsleyj.vektor.perf.MainKt"

usage() {
    echo "usage: $0 <abs-baseline-root> <abs-candidate-root> [runs]" >&2
    exit 64
}

[ $# -ge 2 ] || usage
BASELINE="$1"
CANDIDATE="$2"
REQUIRED_RUNS="$(jq -r .runs "$POLICY")"
RUNS="${3:-$REQUIRED_RUNS}"
for root in "$BASELINE" "$CANDIDATE"; do
    case "$root" in
        /*) ;;
        *) echo "perf: not an absolute path: $root" >&2; exit 64 ;;
    esac
    [ -f "$root/settings.gradle.kts" ] || { echo "perf: not a VeKTor worktree: $root" >&2; exit 64; }
    if [ -z "${ANDROID_HOME:-}" ] && [ ! -f "$root/local.properties" ]; then
        echo "perf: set ANDROID_HOME or add local.properties to $root" >&2
        exit 64
    fi
done
case "$RUNS" in
    '' | *[!0-9]*) echo "perf: runs must be a positive integer" >&2; exit 64 ;;
esac
if [ "$RUNS" -ge "$REQUIRED_RUNS" ]; then
    [ $((RUNS % 4)) -eq 0 ] || { echo "perf: runs must be a multiple of 4 (ABBA halves)" >&2; exit 64; }
else
    [ $((RUNS % 2)) -eq 0 ] && [ "$RUNS" -gt 0 ] || { echo "perf: diagnostic runs must be a positive even number" >&2; exit 64; }
fi

revision() { # root -> short sha, plus +dirty when the tree has changes
    local sha
    sha="$(git -C "$1" rev-parse --short=12 HEAD)"
    if [ -n "$(git -C "$1" status --porcelain)" ]; then sha="$sha+dirty"; fi
    echo "$sha"
}
BASE_REV="$(revision "$BASELINE")"
CAND_REV="$(revision "$CANDIDATE")"
RUN="$HERE/runs/perf/$BASE_REV-vs-$CAND_REV"
[ "$BASELINE" != "$CANDIDATE" ] || RUN="$RUN-self"
rm -rf "$RUN"
mkdir -p "$RUN"
echo "perf: run dir $RUN"

build() { # root side: compile the perf classes against root, keep classes and classpath apart per side
    "$REPO/gradlew" -p "$CONSUMERS" -q --no-watch-fs --console=plain "-PvektorRoot=$1" :perf:classes :perf:writeRuntimeClasspath \
        > "$RUN/build-$2.log"
    cp -R "$CONSUMERS/perf/build/classes/kotlin/main" "$RUN/classes-$2"
    echo "$RUN/classes-$2:$(cat "$CONSUMERS/perf/build/runtime-classpath.txt")" > "$RUN/classpath-$2.txt"
}
build "$BASELINE" baseline
if [ "$BASELINE" = "$CANDIDATE" ]; then
    cp -R "$RUN/classes-baseline" "$RUN/classes-candidate"
    sed "s#$RUN/classes-baseline#$RUN/classes-candidate#" "$RUN/classpath-baseline.txt" > "$RUN/classpath-candidate.txt"
else
    build "$CANDIDATE" candidate
fi

JVM_ARGS=()
while IFS= read -r arg; do JVM_ARGS+=("$arg"); done < <(jq -r '.jvmArgs[]' "$POLICY")

{
    echo "baseline=$BASELINE $BASE_REV"
    echo "candidate=$CANDIDATE $CAND_REV"
    echo "runs=$RUNS"
    echo "policy=$(shasum -a 256 "$POLICY" | cut -d' ' -f1)"
    echo "java=$(java -version 2>&1 | head -1)"
    echo "host=$(uname -sm)"
    echo "jvmArgs=${JVM_ARGS[*]}"
} > "$RUN/manifest.txt"

measure() { # side index
    local out
    out="$RUN/$1-$(printf %02d "$2").jsonl"
    java "${JVM_ARGS[@]}" -cp "$(cat "$RUN/classpath-$1.txt")" "$MAIN" run "$POLICY" > "$out"
    echo "$1" >> "$RUN/order.txt"
}

START=$SECONDS
for ((i = 0; i < RUNS; i++)); do
    if [ $((i % 2)) -eq 0 ]; then
        measure baseline "$i"
        measure candidate "$i"
    else
        measure candidate "$i"
        measure baseline "$i"
    fi
    echo "perf: pair $((i + 1))/$RUNS done ($((SECONDS - START))s)"
done
echo "elapsedSeconds=$((SECONDS - START))" >> "$RUN/manifest.txt"

set +e
java -cp "$(cat "$RUN/classpath-baseline.txt")" "$MAIN" compare "$POLICY" "$RUN" | tee "$RUN/summary.txt"
STATUS=${PIPESTATUS[0]}
set -e
if [ "$RUNS" -lt "$REQUIRED_RUNS" ]; then
    # The comparator printed the DIAGNOSTIC verdict; whatever it returned, a short run never gates.
    echo "perf: DIAGNOSTIC ($RUNS pairs < required $REQUIRED_RUNS)"
    exit 2
fi
case "$STATUS" in
    0) echo "perf: PASS" ;;
    1) echo "perf: FAIL" ;;
    2) echo "perf: UNSTABLE or BLOCKED" ;;
    *) echo "perf: compare exited $STATUS" ;;
esac
exit "$STATUS"
