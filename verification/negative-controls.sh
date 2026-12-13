#!/usr/bin/env bash
# Negative controls for the JVM behavioural replay: run the comparator against
# throwaway copies of the recorded oracle and require it to catch each regression.
#   negative-controls.sh <abs-root> [oracle-dir] [expected-baseline-sha]
# Exit codes: 0 every control behaved, 1 a control misbehaved, 64 usage or refusal.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPLAY="$HERE/replay.sh"
DEFAULT_BASELINE="5217aff3e9d73c4e50f4b3d00abccef82530e36a"
CASE="slots/replacement-box"
OUTCOMES="$CASE/outcomes.jsonl"
SPREAD_ROW_PREFIX='"step":"spread","kind":"element-box","payload":"slot:'
GROUP_ROW_PREFIX='"step":"groups","kind":"element-box","payload":"slot:'
GROUP_SLOT="frames"
FAIL_LINE="FAIL    $CASE"

usage() {
    echo "usage: $0 <abs-root> [oracle-dir] [expected-baseline-sha]" >&2
    exit 64
}

[ $# -ge 1 ] && [ $# -le 3 ] || usage
ROOT="$1"
case "$ROOT" in
    /*) ;;
    *)
        echo "negative-controls: root must be an absolute path" >&2
        exit 64
        ;;
esac
ORACLE="${2:-$HERE/oracle/$DEFAULT_BASELINE/jvm}"
EXPECTED_BASELINE="${3:-$DEFAULT_BASELINE}"
[ -f "$REPLAY" ] || { echo "negative-controls: no $REPLAY" >&2; exit 64; }
[ -d "$ORACLE" ] || { echo "negative-controls: no oracle at $ORACLE" >&2; exit 64; }
[ -f "$ORACLE/$OUTCOMES" ] || { echo "negative-controls: oracle has no $OUTCOMES" >&2; exit 64; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

digest() {
    (cd "$1" && find . -type f | LC_ALL=C sort | xargs shasum -a 256 | shasum -a 256 | cut -d' ' -f1)
}

BEFORE="$(digest "$ORACLE")"

STATUS=0
OUTPUT=""
MISBEHAVED=0

compare_with() {
    if OUTPUT="$("$REPLAY" compare "$ROOT" "$1" "$EXPECTED_BASELINE" 2>&1)"; then
        STATUS=0
    else
        STATUS=$?
    fi
}

verdict() {
    case "$1" in
        0) echo PASS ;;
        1) echo FAIL ;;
        2) echo BLOCKED ;;
        *) echo "exit $1" ;;
    esac
}

report() { # name expected-status
    local name="$1" expected="$2"
    if [ "$STATUS" -eq "$expected" ] && { [ "$expected" -eq 0 ] || printf '%s\n' "$OUTPUT" | grep -qF -- "$FAIL_LINE"; }; then
        echo "OK $name: $(verdict "$expected") as expected"
    else
        echo "BAD $name: got $(verdict "$STATUS")"
        MISBEHAVED=$((MISBEHAVED + 1))
    fi
}

# 0. Unmutated copy: the comparator must PASS.
cp -R "$ORACLE" "$TMP/plain"
compare_with "$TMP/plain"
report unmutated 0

# 1. Corrupted group extent: widen the element box of the stroked `frames` group slot by 1.0.
NEEDLE="$GROUP_ROW_PREFIX$GROUP_SLOT "

cp -R "$ORACLE" "$TMP/widened"
awk -v needle="$NEEDLE" '
    index($0, needle) {
        if (match($0, /"box\.width":[0-9.]+/)) {
            width = substr($0, RSTART + 12, RLENGTH - 12) + 1.0
            $0 = substr($0, 1, RSTART - 1) "\"box.width\":" width substr($0, RSTART + RLENGTH)
            widened++
        }
    }
    { print }
    END { exit (widened == 1 ? 0 : 1) }
' "$TMP/widened/$OUTCOMES" > "$TMP/widened/$OUTCOMES.new"
mv "$TMP/widened/$OUTCOMES.new" "$TMP/widened/$OUTCOMES"
compare_with "$TMP/widened"
report corrupted-extent 1

# 2. Omitted spread text box: drop the element-box row of slot:textbox1.
cp -R "$ORACLE" "$TMP/dropped"
awk -v needle="${SPREAD_ROW_PREFIX}textbox1 " '
    index($0, needle) { dropped++; next }
    { print }
    END { exit (dropped == 1 ? 0 : 1) }
' "$TMP/dropped/$OUTCOMES" > "$TMP/dropped/$OUTCOMES.new"
mv "$TMP/dropped/$OUTCOMES.new" "$TMP/dropped/$OUTCOMES"
compare_with "$TMP/dropped"
report omitted-textbox 1

AFTER="$(digest "$ORACLE")"
if [ "$BEFORE" != "$AFTER" ]; then
    echo "BAD oracle: modified during the run"
    MISBEHAVED=$((MISBEHAVED + 1))
fi

[ "$MISBEHAVED" -eq 0 ]
