#!/usr/bin/env bash
# Behavioural replay on the JVM.
#   replay.sh record  <abs-root>                 record the oracle for <abs-root>'s HEAD
#   replay.sh compare <abs-root> [oracle-dir] [expected-baseline-sha]
#                                                replay <abs-root> and compare with an oracle, which
#                                                must have been recorded from a clean tree at the
#                                                expected baseline (default DEFAULT_BASELINE below)
# Exit codes: 0 PASS, 1 FAIL, 2 BLOCKED. Every run ends with exactly one `verdict:` line; exit 1
# only after a comparator-confirmed FAIL. Any other ending, usage errors and refusals included,
# is `verdict: BLOCKED (<step>)` from the EXIT trap.
set -euo pipefail

# Prints one line with CR and LF escaped, so a path in it cannot forge a second line.
say() { # text
    local text="${1//$'\r'/\\r}"
    printf '%s\n' "${text//$'\n'/\\n}"
}

STEP="setup"
CONCLUDED=false # true only right after a verdict line was printed
on_exit() {
    local status=$?
    if [ "$CONCLUDED" = true ]; then
        exit "$status"
    fi
    say "verdict: BLOCKED ($STEP)"
    exit 2
}
trap on_exit EXIT

block() { # step
    say "replay: $1" >&2
    STEP="$1"
    exit 2
}

usage() {
    say "usage: $0 record <abs-root> | compare <abs-root> [oracle-dir] [expected-baseline-sha]" >&2
    block "usage"
}

STEP="script location"
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
CONSUMERS="$HERE/consumers"
FIXTURES="$HERE/fixtures"
POLICY="$HERE/policy/comparators.json"
DEFAULT_BASELINE="7ed9e3933ef4faa9496ae4f0598db8e368e89652"

[ $# -ge 2 ] || usage
MODE="$1"
ROOT="$2"
case "$ROOT" in
    /*) ;;
    *) block "root must be an absolute path" ;;
esac
[ -f "$ROOT/settings.gradle.kts" ] || block "$ROOT is not a VeKTor checkout"
if [ -z "${ANDROID_HOME:-}" ] && [ ! -f "$ROOT/local.properties" ]; then
    block "set ANDROID_HOME or provide $ROOT/local.properties"
fi

# Forwards a JVM output and exits with its status only when it holds exactly one verdict line,
# last, complete and matching the status. Otherwise prints the output without verdict lines and
# ends as `<step>: ambiguous verdict`.
conclude() { # status output step
    local last pattern
    last="$(printf '%s\n' "$2" | tail -n 1)"
    case "$1" in
        0) pattern='^verdict: PASS$' ;;
        1) pattern='^verdict: FAIL \(.+\)$' ;;
        2) pattern='^verdict: BLOCKED \(.+\)$' ;;
        *) pattern='^$.' ;;
    esac
    if [ "$(printf '%s\n' "$2" | grep -c '^verdict: ')" -eq 1 ] && printf '%s\n' "$last" | grep -Eq "$pattern"; then
        printf '%s\n' "$2"
        CONCLUDED=true
        exit "$1"
    fi
    printf '%s\n' "$2" | grep -v '^verdict: ' || true
    STEP="$3: ambiguous verdict"
    exit 2
}

# Hard wall-clock limit on one capture JVM. The probes inside bound their own waits, but a load
# that ignores cancellation would hold the JVM open; past this deadline it is killed as BLOCKED.
CAPTURE_DEADLINE_SECONDS=300

STEP="git rev-parse failed in $ROOT"
SHA="$(git -C "$ROOT" rev-parse HEAD)"
STEP="git status failed in $ROOT"
# Checked on its own: an empty output from a failed status must not read as a clean tree.
PORCELAIN="$(git -C "$ROOT" status --porcelain)"
if [ -z "$PORCELAIN" ]; then CLEAN=true; else CLEAN=false; fi
STEP="driver hash failed"
DRIVER="sha256:$(cd "$CONSUMERS/replay/src/main" && find . -type f | LC_ALL=C sort | xargs shasum -a 256 | shasum -a 256 | cut -d' ' -f1)"
NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"

build() {
    STEP="replay build failed"
    "$REPO/gradlew" -q --no-watch-fs -p "$CONSUMERS" "-PvektorRoot=$ROOT" :replay:installDist
}
BIN="$CONSUMERS/replay/build/install/replay/bin/replay"

capture() { # out-dir role
    local pid deadline
    "$BIN" capture --fixtures "$FIXTURES" --out "$1" --revision "$SHA" --role "$2" --root "$ROOT" \
        --clean "$CLEAN" --recorded-at "$NOW" --driver "$DRIVER" &
    pid=$!
    deadline=$((SECONDS + CAPTURE_DEADLINE_SECONDS))
    while kill -0 "$pid" 2>/dev/null; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            kill -KILL "$pid" 2>/dev/null || true
            wait "$pid" 2>/dev/null || true
            STEP="capture timed out"
            exit 2
        fi
        sleep 1
    done
    wait "$pid"
}

case "$MODE" in
    record)
        ORACLE="$HERE/oracle/$SHA/jvm"
        [ "$CLEAN" = true ] || block "refusing to record from a dirty tree ($ROOT)"
        [ ! -e "$ORACLE" ] || block "oracle $ORACLE exists; refusing to overwrite"
        build
        STAGE="$HERE/oracle/$SHA/.staging-$(date -u +%Y%m%dT%H%M%SZ)"
        # Each capture is a fresh JVM: process-global caches and id counters start over.
        STEP="baseline capture failed"
        capture "$STAGE/first" baseline
        capture "$STAGE/second" baseline
        STEP="seal"
        set +e
        OUTPUT="$("$BIN" seal --first "$STAGE/first" --second "$STAGE/second" --oracle "$ORACLE" --policy "$POLICY")"
        STATUS=$?
        set -e
        if [ "$STATUS" -eq 0 ]; then
            rm -rf "$STAGE"
        fi
        conclude "$STATUS" "$OUTPUT" seal
        ;;
    compare)
        ORACLE="${3:-$HERE/oracle/$DEFAULT_BASELINE/jvm}"
        EXPECTED_BASELINE="${4:-$DEFAULT_BASELINE}"
        STEP="run directory setup failed"
        mkdir -p "$HERE/runs/$SHA"
        RUN="$(mktemp -d "$HERE/runs/$SHA/$(date -u +%Y%m%dT%H%M%SZ)-XXXXXX")/capture"
        build
        # A failed capture still goes to the comparator so its gaps are listed, but cannot PASS.
        CAPTURED=true
        STEP="candidate capture failed"
        capture "$RUN" candidate || { CAPTURED=false; say "replay: capture incomplete; comparing what exists" >&2; }
        say "run: $RUN"
        STEP="compare"
        set +e
        OUTPUT="$("$BIN" compare --oracle "$ORACLE" --run "$RUN" --policy "$POLICY" --expected-baseline "$EXPECTED_BASELINE")"
        STATUS=$?
        set -e
        # A comparison FAIL or BLOCKED stands; a PASS over a failed capture becomes BLOCKED.
        if [ "$CAPTURED" = false ] && [ "$STATUS" -eq 0 ]; then
            printf '%s\n' "$OUTPUT" | grep -v '^verdict: ' || true
            STEP="candidate capture failed"
            exit 2
        fi
        conclude "$STATUS" "$OUTPUT" compare
        ;;
    *) usage ;;
esac
