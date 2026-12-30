#!/usr/bin/env bash
# ABI link check: compile the consumer probes against BASELINE, then run those
# same class files twice, once on BASELINE's runtime classpath and once on
# CANDIDATE's, and diff stdout. Non-zero exit on any difference or failure.
#
# usage: link-check.sh /abs/baseline/worktree /abs/candidate/worktree
set -euo pipefail

baseline="${1:?usage: link-check.sh BASELINE_ROOT CANDIDATE_ROOT}"
candidate="${2:?usage: link-check.sh BASELINE_ROOT CANDIDATE_ROOT}"
for root in "$baseline" "$candidate"; do
    case "$root" in
        /*) ;;
        *) echo "not an absolute path: $root" >&2; exit 2 ;;
    esac
    [ -f "$root/settings.gradle.kts" ] || { echo "not a VeKTor worktree: $root" >&2; exit 2; }
done
[ "$baseline" != "$candidate" ] || { echo "baseline and candidate are the same path" >&2; exit 2; }
if [ -z "${ANDROID_HOME:-}" ]; then
    for root in "$baseline" "$candidate"; do
        [ -f "$root/local.properties" ] || {
            echo "set ANDROID_HOME or add local.properties to $root (the library build configures Android targets)" >&2
            exit 2
        }
    done
fi

here="$(cd "$(dirname "$0")" && pwd)"
gradlew="$here/../../gradlew"
work="$(mktemp -d)"
echo "link-check: work dir $work"

probes=("jvm-kotlin:com.parsleyj.vektor.consumer.MainKt:build/classes/kotlin/main"
        "jvm-java:com.parsleyj.vektor.consumer.JavaProbe:build/classes/java/main")

# 1. Compile against the baseline and record its runtime classpath.
"$gradlew" -p "$here" -q --console=plain -PvektorRoot="$baseline" \
    :jvm-kotlin:classes :jvm-java:classes \
    :jvm-kotlin:writeRuntimeClasspath :jvm-java:writeRuntimeClasspath
for probe in "${probes[@]}"; do
    IFS=: read -r name _ classes <<< "$probe"
    cp -R "$here/$name/$classes" "$work/$name-classes"
    cp "$here/$name/build/runtime-classpath.txt" "$work/$name-baseline.cp"
done

# 2. Resolve the candidate runtime classpath; this builds the candidate jvmJars.
#    The probe classes are not recompiled: only the classpath is resolved.
"$gradlew" -p "$here" -q --console=plain -PvektorRoot="$candidate" \
    :jvm-kotlin:writeRuntimeClasspath :jvm-java:writeRuntimeClasspath
for probe in "${probes[@]}"; do
    IFS=: read -r name _ _ <<< "$probe"
    cp "$here/$name/build/runtime-classpath.txt" "$work/$name-candidate.cp"
done

# 3. Run baseline-compiled classes on both classpaths and compare.
status=0
for probe in "${probes[@]}"; do
    IFS=: read -r name main _ <<< "$probe"
    for side in baseline candidate; do
        if ! java -cp "$work/$name-classes:$(cat "$work/$name-$side.cp")" "$main" \
            > "$work/$name-$side.out" 2> "$work/$name-$side.err"; then
            echo "FAIL $name on $side runtime (linkage or runtime error):" >&2
            cat "$work/$name-$side.err" >&2
            status=1
        fi
    done
    if diff -u "$work/$name-baseline.out" "$work/$name-candidate.out"; then
        echo "OK   $name: candidate output matches baseline ($(shasum -a 256 < "$work/$name-baseline.out" | cut -c1-16))"
    else
        echo "FAIL $name: candidate output differs from baseline" >&2
        status=1
    fi
done
exit "$status"
