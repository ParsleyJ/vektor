#!/usr/bin/env bash
# Behavioural replay on the JVM.
#   replay.sh record  <abs-root>                 record the oracle for <abs-root>'s HEAD
#   replay.sh compare <abs-root> [oracle-dir]    replay <abs-root> and compare with an oracle
# Exit codes: 0 PASS, 1 FAIL, 2 BLOCKED, 64 usage or refusal.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
CONSUMERS="$HERE/consumers"
FIXTURES="$HERE/fixtures"
POLICY="$HERE/policy/comparators.json"
DEFAULT_BASELINE="5217aff3e9d73c4e50f4b3d00abccef82530e36a"

usage() {
    echo "usage: $0 record|compare <abs-root> [oracle-dir]" >&2
    exit 64
}

[ $# -ge 2 ] || usage
MODE="$1"
ROOT="$2"
case "$ROOT" in
    /*) ;;
    *) echo "replay: root must be an absolute path" >&2; exit 64 ;;
esac
[ -f "$ROOT/settings.gradle.kts" ] || { echo "replay: $ROOT is not a VeKTor checkout" >&2; exit 64; }
if [ -z "${ANDROID_HOME:-}" ] && [ ! -f "$ROOT/local.properties" ]; then
    echo "replay: set ANDROID_HOME or provide $ROOT/local.properties" >&2
    exit 64
fi

SHA="$(git -C "$ROOT" rev-parse HEAD)"
if [ -z "$(git -C "$ROOT" status --porcelain)" ]; then CLEAN=true; else CLEAN=false; fi
DRIVER="sha256:$(cd "$CONSUMERS/replay/src/main" && find . -type f | LC_ALL=C sort | xargs shasum -a 256 | shasum -a 256 | cut -d' ' -f1)"
NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

build() {
    "$REPO/gradlew" -q -p "$CONSUMERS" "-PvektorRoot=$ROOT" :replay:installDist
}
BIN="$CONSUMERS/replay/build/install/replay/bin/replay"

capture() { # out-dir role
    "$BIN" capture --fixtures "$FIXTURES" --out "$1" --revision "$SHA" --role "$2" --root "$ROOT" \
        --clean "$CLEAN" --recorded-at "$NOW" --driver "$DRIVER"
}

case "$MODE" in
    record)
        ORACLE="$HERE/oracle/$SHA/jvm"
        [ "$CLEAN" = true ] || { echo "replay: refusing to record from a dirty tree ($ROOT)" >&2; exit 64; }
        [ ! -e "$ORACLE" ] || { echo "replay: oracle $ORACLE exists; refusing to overwrite" >&2; exit 64; }
        build
        STAGE="$HERE/oracle/$SHA/.staging-$(date -u +%Y%m%dT%H%M%SZ)"
        # Each capture is a fresh JVM: process-global caches and id counters start over.
        capture "$STAGE/first" baseline
        capture "$STAGE/second" baseline
        "$BIN" seal --first "$STAGE/first" --second "$STAGE/second" --oracle "$ORACLE" --policy "$POLICY"
        rm -rf "$STAGE"
        ;;
    compare)
        ORACLE="${3:-$HERE/oracle/$DEFAULT_BASELINE/jvm}"
        RUN="$HERE/runs/$SHA/$(date -u +%Y%m%dT%H%M%SZ)"
        build
        # A failed capture still goes to the comparator, which reports the gap as BLOCKED.
        capture "$RUN" candidate || echo "replay: capture incomplete; comparing what exists" >&2
        echo "run: $RUN"
        set +e
        "$BIN" compare --oracle "$ORACLE" --run "$RUN" --policy "$POLICY"
        STATUS=$?
        set -e
        exit "$STATUS"
        ;;
    *) usage ;;
esac
