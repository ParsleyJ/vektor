#!/bin/bash
# Usage: ios-ui-check.sh '<xcodebuild destination>' <output directory>
set -uo pipefail

if [[ $# != 2 ]]; then
    echo "Usage: $0 '<destination>' <output directory>" >&2
    exit 2
fi

if [[ ${ALLOW_PROVISIONING_UPDATES:-} == 1 ]]; then
    if [[ -z ${TEAM_ID:-} ]]; then
        echo "ALLOW_PROVISIONING_UPDATES=1 requires TEAM_ID" >&2
        exit 2
    fi
fi

repo="$(cd "$(dirname "$0")/.." && pwd -P)"
out="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$2")"
case "$out/" in
    "$repo/"*) echo "Output directory must be outside the repository" >&2; exit 2 ;;
esac
mkdir -p "$out" || exit 1
bundle="$out/ios-ui-check.xcresult"
if [[ -e "$bundle" ]]; then
    echo "Result bundle already exists: $bundle" >&2
    exit 2
fi

args=(test -project "$repo/iosApp/iosApp.xcodeproj" -scheme iosAppUITests
    -destination "$1" "TEAM_ID=${TEAM_ID:-}" -resultBundlePath "$bundle")
if [[ ${ALLOW_PROVISIONING_UPDATES:-} == 1 ]]; then
    args+=(-allowProvisioningUpdates)
fi
xcodebuild "${args[@]}"
test_status=$?
if [[ ! -d "$bundle" ]]; then
    echo "No result bundle produced" >&2
    if [[ $test_status == 0 ]]; then exit 1; fi
    exit "$test_status"
fi

export_status=0
mkdir -p "$out/attachments"
xcrun xcresulttool export attachments --path "$bundle" --output-path "$out/attachments" || export_status=1
xcrun xcresulttool get test-results tests --path "$bundle" > "$out/tests.json" || export_status=1
xcrun xcresulttool get test-results metrics --path "$bundle" > "$out/metrics.json" || export_status=1
if [[ $export_status == 0 ]]; then
    python3 - "$out" <<'PY' || export_status=1
import json
import os
import re
import shutil
import sys

out = sys.argv[1]
attachments = os.path.join(out, "attachments")
with open(os.path.join(attachments, "manifest.json")) as f:
    manifest = json.load(f)
for test in manifest:
    for item in test["attachments"]:
        source = os.path.join(attachments, item["exportedFileName"])
        name = item["suggestedHumanReadableName"]
        if source.lower().endswith(".png") and re.fullmatch(r"\d\d-[\w-]+(?:\.png)?", name):
            extension = ".png"
        elif (source.lower().endswith((".txt", ".text")) or "-hierarchy" in name) and \
                re.fullmatch(r"\d\d-[\w-]+(?:\.txt)?", name):
            extension = ".txt"
        else:
            continue
        name = re.sub(r"\.(?:png|txt)$", "", name, flags=re.IGNORECASE)
        destination = os.path.join(out, name + extension)
        n = 2
        while os.path.exists(destination):
            destination = os.path.join(out, f"{name}-{n}{extension}")
            n += 1
        shutil.copyfile(source, destination)

with open(os.path.join(out, "tests.json")) as f:
    tests = json.load(f)
with open(os.path.join(out, "metrics.json")) as f:
    metrics = json.load(f)
with open(os.path.join(out, "summary.txt"), "w") as f:
    def report(nodes):
        for node in nodes:
            if node.get("nodeType") == "Test Case":
                print(f'{node["name"]}: {node.get("result", "unknown")}', file=f)
            report(node.get("children", []))
    report(tests.get("testNodes", []))
    print("\nPerformance metrics (raw xcresult data):", file=f)
    print(json.dumps(metrics, indent=2), file=f)
PY
fi
if [[ $test_status != 0 ]]; then exit "$test_status"; fi
exit "$export_status"
