#!/usr/bin/env bash
# Shows how this project's rules, enforcers and gate.sh differ from those of the Knotary version that
# gradle.properties names (knotary.version), both ways: "-" lines are Knotary's, "+" lines the project's.
# Project rules (.claude/rules/project-*.md, build-logic/convention/, architecture-tests/.../architecture/project/)
# and config/knotary/ (notice-credits.txt, generated-files.txt, review-checklist.txt) are the project's own and left
# out. Exits 0 when nothing differs, 1 when something does, 2 when it can't compare.
#
#   KNOTARY_REPO=../knotary tools/knotary-diff.sh   # Knotary's tag v<version>, from a clone of Knotary
#
# A project whose packages aren't knotary.* (knotary.package) gets the tag's packages and their folders renamed
# first, unless it kept build-logic/src/main/kotlin/knotary/ as the Knotary skill says; test-clock keeps its own.
set -euo pipefail

fail() {
  echo "knotary-diff.sh: $1" >&2
  exit 2
}
[ -n "${KNOTARY_REPO:-}" ] || fail "set KNOTARY_REPO to a clone of Knotary"
repo="$(cd "${KNOTARY_REPO}" && pwd)" || fail "KNOTARY_REPO names no folder: ${KNOTARY_REPO}"
cd "$(git rev-parse --show-toplevel)"
[ -f gradle.properties ] || fail "no gradle.properties here, which names knotary.version"
property() {
  sed -n "s/^[[:space:]]*knotary[.]$1[[:space:]]*[=:][[:space:]]*//p" gradle.properties | sed 's/[[:space:]]*$//' | tail -n 1
}
version="$(property version)"
package="$(property package)"
[ -n "${version}" ] || fail "gradle.properties names no knotary.version"
git -C "${repo}" rev-parse -q --verify "refs/tags/v${version}^{commit}" >/dev/null || fail "${repo} has no tag v${version}"
paths=(.claude/rules build-logic architecture-tests config/detekt gate.sh test-clock cookbook docs/cookbook.md)

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT
mkdir "${work}/knotary" "${work}/project"
held=()
while IFS= read -r path; do
  held+=("${path}")
done < <(git -C "${repo}" ls-tree --name-only "refs/tags/v${version}" -- "${paths[@]}")
if [ "${#held[@]}" -gt 0 ]; then
  git -C "${repo}" archive "refs/tags/v${version}" -- "${held[@]}" | tar -x -C "${work}/knotary"
fi
git -c core.quotePath=off ls-files --cached --others --exclude-standard -- "${paths[@]}" | while IFS= read -r file; do
  if [ -f "${file}" ]; then
    mkdir -p "${work}/project/$(dirname "${file}")"
    cp "${file}" "${work}/project/${file}"
  fi
done

if [ -n "${package}" ] && [ "${package}" != knotary ] && [ ! -d build-logic/src/main/kotlin/knotary ]; then
  folder="${package//.//}"
  find "${work}/knotary" -type f -not -path '*/test-clock/*' -print0 | xargs -0 perl -pi -e \
    "s/\\bknotary\\.(?!version\\b|package\\b)/${package}./g; s{(?<=kotlin/)knotary(?=/)}{${folder}}g"
  find "${work}/knotary" -mindepth 1 -depth -type d -name knotary -not -path '*/test-clock/*' | while IFS= read -r dir; do
    target="$(dirname "${dir}")/${folder}"
    mkdir -p "$(dirname "${target}")"
    mv "${dir}" "${target}"
  done
fi

for side in knotary project; do
  rm -rf "${work}/${side}/build-logic/convention"
  rm -f "${work}/${side}"/.claude/rules/project-*.md
  find "${work}/${side}" -depth -type d -path '*/architecture/project' -exec rm -rf {} +
  find "${work}/${side}" -depth -type d -empty -delete
done
cd "${work}"
diff -ru knotary project
