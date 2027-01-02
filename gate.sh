#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

MODE="pr"
SKIP_GV01="${KNOTARY_SKIP_GV01:-0}"

for arg in "$@"; do
  case "${arg}" in
    --full) MODE="full" ;;
    --only-gv01) MODE="gv01" ;;
    --skip-gv01) SKIP_GV01="1" ;;
    *)
      echo "gate.sh: unknown argument '${arg}'. It takes --full, --only-gv01 and --skip-gv01." >&2
      exit 2
      ;;
  esac
done

# Where this branch left its base: KNOTARY_BASE_REF, else what GitHub says about the pull request, else the default branch.
NAMED_BASE="${KNOTARY_BASE_REF:-${GITHUB_BASE_REF:+origin/${GITHUB_BASE_REF}}}"
find_base() {
  git rev-parse --is-inside-work-tree >/dev/null 2>&1 || return 0
  local ref
  for ref in ${NAMED_BASE:-origin/HEAD origin/main}; do
    git merge-base "${ref}" HEAD 2>/dev/null && return
  done
  return 0
}

# Committed, staged, unstaged and new files; a renamed file under both names. Without a base only what is not committed.
changed_files() {
  git -c core.quotePath=off diff --name-only --no-renames "${BASE:-HEAD}"
  git -c core.quotePath=off ls-files --others --exclude-standard
}

# What build-logic wrote from the knotary { } block of build.gradle.kts, read by GV-01.
MODULES="build/generated/knotary/modules.tsv"

# Folders of the modules that the knotary { } block declares, by kind of tier.
declared_folders() {
  [ -f "${MODULES}" ] || return 0
  sed 's/#.*//' "${MODULES}" | grep -E "[[:space:]]tier=($1)([[:space:]]|\$)" | awk '{ gsub(":", "/", $1); print substr($1, 2) "/" }' || true
}

# "path tier" of each module that the declarations coming in leave out of the checks, wholly or in part.
unchecked_modules() {
  awk '{ sub(/#.*/, ""); for (i = 2; i <= NF; i++) if ($i ~ /^tier=(verification|testing)$/) print $1, $i }' | sort
}

# The same from the text of a build.gradle.kts coming in: each module(...) call whose path is written out.
unchecked_calls() {
  sed 's://.*::' | tr '\n' ' ' | awk '{
    n = split($0, calls, /module[(]/)
    for (i = 2; i <= n; i++) {
      if (!match(calls[i], /^[^")]*"[^"]*"/)) continue
      path = substr(calls[i], RSTART, RLENGTH); sub(/^[^"]*"/, "", path); sub(/"$/, "", path)
      if (!match(calls[i], /tier[(][^)]*(TESTING|VERIFICATION)/)) continue
      tier = substr(calls[i], RSTART, RLENGTH); sub(/.*[^A-Z]/, "", tier)
      print path, "tier=" tolower(tier)
    }
  }' | sort
}

# The modules that this branch leaves out of the checks and the base did not. A call the base hides counts as new.
new_unchecked_modules() {
  [ -f "${MODULES}" ] || return 0
  comm -13 <(git show "${BASE}:build.gradle.kts" 2>/dev/null | unchecked_calls) <(unchecked_modules < "${MODULES}")
}

# Lists for the reviewer the modules that the checks leave out from now on.
report_new_unchecked_modules() {
  local modules
  modules="$(new_unchecked_modules)"
  if [ -n "${modules}" ]; then
    echo "GV-01: modules that the checks leave out from now on, for the reviewer:"
    sed 's/^/  /' <<< "${modules}"
  fi
}

# The Knotary version in the text of a gradle.properties that comes in, if it names one, once, with a dot (2.2, not 2).
version_in_properties() {
  awk '/^[[:space:]]*knotary[.]version[[:space:]]*[=:]/ {
    count++; version = $0; sub(/^[^=:]*[=:][[:space:]]*/, "", version); sub(/[[:space:]]+$/, "", version)
  } END { if (count == 1 && version ~ /^[0-9]+([.][0-9]+)+$/) print version }'
}

version_raised() {
  awk -v old="$1" -v new="$2" 'BEGIN {
    if (new == "") exit 1
    if (old == "") exit 0
    a = split(old, before, "."); b = split(new, after, ".")
    for (i = 1; i <= a || i <= b; i++) {
      x = before[i]; y = after[i]
      sub(/^0+/, "", x); sub(/^0+/, "", y)
      if (length(y) != length(x)) exit !(length(y) > length(x))
      if (("v" x) != ("v" y)) exit !(("v" y) > ("v" x))
    }
    exit 1
  }'
}

KONSIST_LEDGER=':(glob)**/KnownEntries.kt'
DETEKT_LEDGER="config/detekt/known.txt"

# The counted exceptions of the ledger $2, whose text comes in, as "$1 <tab> rule <tab> place <tab> count <tab> reason".
# KnownAndBlankTest sees to it that KnownEntries.kt writes each one out in this form.
exceptions() {
  if [[ "$2" == *.txt ]]; then
    sed -E 's/[[:space:]]+/ /g; s/^ //' | awk -v side="$1" -v OFS='\t' '
      /^:/ { place = $1; rule = $2; count = $3; sub(/^[^ ]+ [^ ]+ [^ ]+ ?/, ""); print side, rule, place, count, $0 }'
  else
    sed -n '/object KnownEntries/,$p' | tr -s '[:space:]' ' ' |
      { grep -oE '"[^"]*" to Known(\(|\.Entry\( ?count = [0-9]+, why = "[^"]*")' || true; } | awk -F'"' -v side="$1" -v OFS='\t' '
        NF == 3 { rule = $2; next }
        { count = $3; gsub(/[^0-9]/, "", count); print side, rule, $2, count, $4 }'
  fi
}

# Every line of the ledger $1, wherever its files lie: in the commit $2, or with --untracked in the working tree.
ledger() {
  git -c grep.lineNumber=false grep --no-color -h -e '' "$2" -- "$1" || true
}

# The names a person may approve with, kept in KnownEntries.kt (a rule-protected file): `val approvers = setOf(...)`.
# Adding a name is a rule change, so the list is read from the working tree, never typed here.
approvers() {
  ledger "${KONSIST_LEDGER}" --untracked | sed -n '/object KnownEntries/,$p' | tr -s '[:space:]' ' ' |
    { grep -oE 'approvers[^=]*= *setOf\([^)]*\)' || true; } | grep -oE '"[^"]+"' | tr -d '"' | sort -u
}

# The IDs of the rules whose check is a judgment trigger, read from the committed rule files (`GV-02`), never from a
# list typed here: `writeRules` renders their check heading with a marker that ends in `lane, trigger)`, whatever lane
# the rule sits in, and the rule's ID stands in the heading above it. The trigger test itself runs only in the repo
# lane (`@Tag(TRIGGER)`), not because of the rule's lane.
trigger_rules() {
  [ -d .claude/rules ] || return 0
  awk '
    /^##+ / { id = ($2 ~ /^[A-Z]+-[0-9][0-9]$/) ? $2 : "" }
    index($0, "**Check (") == 1 && index($0, " lane, trigger):**") > 0 && id != "" { print id }
  ' .claude/rules/*.md 2>/dev/null | sort -u || true
}

# All that the files of the ledger $1 ever said on the base.
past_ledgers() {
  git log -m --first-parent --raw --no-abbrev --no-renames --format= "${BASE}" -- "$1" | awk '{ print $3; print $4 }' |
    git cat-file --batch
}

# What this branch did in the ledger $1, one line per place whose count went up and per other place of the same rule:
# "moved" if the place went down or held, "added" if it went up (always, for a rule with a judgment trigger, which
# promises a verdict for each new case), or "unapproved" without a new name and date. An added entry of the Konsist
# ledger is "verdict" instead when it may ship with its code (`GV-01`): a new place, signed by a listed person, for a
# rule with a judgment trigger, on a path this pull request changes, and not announced with `planned: `.
changed_exceptions() {
  local verdicts=0
  if [ "$1" = "${KONSIST_LEDGER}" ]; then verdicts=1; fi
  {
    past_ledgers "$1" | exceptions past "$1"
    ledger "$1" "${BASE}" | exceptions old "$1"
    ledger "$1" --untracked | exceptions new "$1"
    changed_files | awk '{ print "changed\t" $0 }'
  } | TRIGGER_RULES="$(trigger_rules)" APPROVERS="$(approvers)" ALLOW_VERDICTS="${verdicts}" awk -F'\t' '
    BEGIN {
      allow = ENVIRON["ALLOW_VERDICTS"] == "1"
      nt = split(ENVIRON["TRIGGER_RULES"], t, "\n")
      for (i = 1; i <= nt; i++) if (t[i] != "") hasTrigger[t[i]] = 1
      na = split(ENVIRON["APPROVERS"], a, "\n")
      for (i = 1; i <= na; i++) if (a[i] != "") approver[a[i]] = 1
    }
    $1 == "changed" { isChanged[$2] = 1; next }
    $1 != "new" { used[$2, approval($5, $2)] = 1 }
    $1 != "past" {
      place = $3 " " $2; rules[place] = $2; reasons[$1, place] = $5
      count = $4 ~ /^[0-9]+$/ ? $4 : 1000000
      counts[$1, place] += count; totals[$1, $2] += count
      if ($5 ~ /^planned: /) { plans[$1, place] = 1; planned[$1, $2] += count }
    }
    function approval(reason, rule,   rest, name, base) {
      if (reason ~ /^approved by judge:/) {
        if (!(rule in hasTrigger)) return ""
        if (reason !~ /^approved by judge:knotary-arch-decision-judge 20[0-9][0-9]-[01][0-9]-[0-3][0-9] case:[0-9a-f]{12}: .+/) return ""
        return reason
      }
      if (reason ~ /^approved by /) {
        rest = reason
      } else if (reason ~ /, approved by /) {
        rest = reason; sub(/^.*, approved by /, "", rest)
      } else {
        return ""
      }
      if (rest !~ /^[^ ].* 20[0-9][0-9]-[01][0-9]-[0-3][0-9]$/) return ""
      name = rest; sub(/ 20[0-9][0-9]-[01][0-9]-[0-3][0-9]$/, "", name)
      base = name; sub(/ again$/, "", base)
      if (base ~ /^judge:/) return ""
      if (!(name in approver) && !(base in approver)) return ""
      return rest
    }
    function raised(place) {
      return counts["new", place] + 0 > counts["old", place] + 0 || plans["new", place] + 0 > plans["old", place] + 0
    }
    END {
      for (place in rules) if (raised(place)) touched[rules[place]] = 1
      for (place in rules) {
        rule = rules[place]; before = counts["old", place] + 0; after = counts["new", place] + 0
        if (reasons["new", place] ~ /^approved by judge:/ && reasons["new", place] != reasons["old", place]) {
          if (approval(reasons["new", place], rule) == "") {
            print "unapproved  " place ": invalid judge approval (" reasons["new", place] ")"
          } else {
            print "judge  " place ": " before " -> " after " (" reasons["new", place] ")"
          }
        }
        if (!(rule in touched) || before == after && !raised(place)) continue
        kind = "moved"
        if (raised(place) && ((rule in hasTrigger) || totals["new", rule] + 0 > totals["old", rule] + 0 || planned["new", rule] + 0 > planned["old", rule] + 0)) kind = "added"
        yes = approval(reasons["new", place], rule)
        if (kind == "added" && raised(place) && (yes == "" || (rule, yes) in used)) kind = "unapproved"
        if (kind == "added" && allow && before == 0 && yes != "" && (rule in hasTrigger) && !(("new", place) in plans)) {
          path = place; sub(/ [^ ]+$/, "", path)
          if (path ~ /^:/) {
            folder = path; gsub(/:/, "/", folder); sub(/^\//, "", folder); folder = folder "/"
            for (file in isChanged) if (index(file, folder) == 1) { kind = "verdict"; break }
          } else if (path in isChanged) {
            kind = "verdict"
          }
        }
        print kind "  " place ": " before " -> " after (after ? " (" reasons["new", place] ")" : "")
      }
    }' | sort
}

# Lists for the reviewer what the branch did to the counted exceptions, and refuses what nobody approved.
check_gv01_approvals() {
  local changes
  changes="$(changed_exceptions "${KONSIST_LEDGER}"; changed_exceptions "${DETEKT_LEDGER}")"
  if grep '^moved' <<< "${changes}" >/dev/null; then
    echo "GV-01: exceptions that moved, for the reviewer:"
    sed -n 's/^moved//p' <<< "${changes}"
  fi
  if grep '^added' <<< "${changes}" >/dev/null; then
    echo "GV-01: added exceptions, for the reviewer:"
    sed -n 's/^added//p' <<< "${changes}"
  fi
  if grep '^verdict' <<< "${changes}" >/dev/null; then
    echo "GV-01: signed verdicts that ship with the code they cover, for the reviewer:"
    sed -n 's/^verdict//p' <<< "${changes}"
  fi
  if grep '^judge' <<< "${changes}" >/dev/null; then
    echo "GV-01: new judge approvals, beside the signed verdicts:"
    sed -n 's/^judge//p' <<< "${changes}"
  fi
  if grep '^unapproved' <<< "${changes}" >/dev/null; then
    echo "GV-01 FAILED: a person approves every added exception. Ask, naming the rule, the place and the reason;" >&2
    echo "with a yes the reason ends in 'approved by <name> <yyyy-mm-dd>'. An approval that the base has or had for this rule doesn't count again. Not approved yet:" >&2
    sed -n 's/^unapproved//p' <<< "${changes}" >&2
    exit 1
  fi
}

check_gv01_rule_isolation() {
  if [ "${SKIP_GV01}" = "1" ]; then
    return 0
  fi
  if [ -z "${BASE}" ] && [ -n "${NAMED_BASE}" ]; then
    echo "GV-01 FAILED: no common commit with ${NAMED_BASE} in this clone. Fetch its history (actions/checkout: fetch-depth: 0)." >&2
    exit 1
  fi
  if [ -z "${BASE}" ]; then
    echo "GV-01 FAILED: no base branch found. Name one in KNOTARY_BASE_REF (without a remote, its first commit:" >&2
    echo "git rev-list --max-parents=0 HEAD), or leave GV-01 out with --skip-gv01." >&2
    exit 1
  fi
  if ! git grep -qw -e GV-01 "${BASE}" -- .claude/rules; then
    echo "GV-01 not needed: the base has no Knotary rules yet, this is the project's first Knotary pull request."
    report_new_unchecked_modules
    check_gv01_approvals
    return 0
  fi

  local old_version new_version
  old_version="$(git show "${BASE}:gradle.properties" 2>/dev/null | version_in_properties || true)"
  new_version="$(cat gradle.properties 2>/dev/null | version_in_properties || true)"
  if version_raised "${old_version}" "${new_version}"; then
    echo "This raises Knotary from ${old_version:-an older version} to ${new_version}, so rules and code may change together."
    report_new_unchecked_modules
    check_gv01_approvals
    return 0
  fi

  local rules="" production="" file folder unchecked
  local enforcers production_folders
  enforcers="$(declared_folders 'verification')"
  production_folders="$(declared_folders 'feature|shared|infra|core|app|lib|sample')"
  while IFS= read -r file; do
    case "${file}" in
      architecture-tests/*/KnownEntries.kt)
        if changed_exceptions "${KONSIST_LEDGER}" | grep -v '^moved' | grep -v '^verdict' | grep -v '^judge' >/dev/null; then rules="${rules}  ${file}"$'\n'; fi
        ;;
      "${DETEKT_LEDGER}")
        if changed_exceptions "${DETEKT_LEDGER}" | grep -v '^moved' >/dev/null; then rules="${rules}  ${file}"$'\n'; fi
        ;;
      .claude/rules/*|packs/*|CLAUDE.md|AGENTS.md|build-logic/*|architecture-tests/*|test-clock/*|cookbook/*|config/detekt/*|.editorconfig|gate.sh)
        rules="${rules}  ${file}"$'\n'
        ;;
      feature-*/*|shared-*/*|infra-*/*|core-*/*|app/*|app-*/*)
        production="${production}  ${file}"$'\n'
        ;;
      *)
        if [[ "${file}" == lib-*/* || "${file}" == samples/* ]] &&
          [ -f "${MODULES}" ] && grep -Eq '^:[[:space:]].*[[:space:]]?mode=library([[:space:]]|$)' "${MODULES}"; then
          production="${production}  ${file}"$'\n'
        fi
        for folder in ${enforcers}; do
          if [[ "${file}" == "${folder}"* ]]; then rules="${rules}  ${file}"$'\n'; fi
        done
        for folder in ${production_folders}; do
          if [[ "${file}" == "${folder}"* ]]; then production="${production}  ${file}"$'\n'; fi
        done
        ;;
    esac
  done <<< "$(changed_files)"
  unchecked="$(new_unchecked_modules)"
  if [ -n "${unchecked}" ]; then rules="${rules}$(sed 's/^/  module /' <<< "${unchecked}")"$'\n'; fi

  if [ -n "${rules}" ] && [ -n "${production}" ]; then
    echo "GV-01 FAILED: rules and enforcers change in their own pull request, without production code." >&2
    printf 'Rules and enforcers:\n%sProduction code:\n%s' "${rules}" "${production}" >&2
    exit 1
  fi
  check_gv01_approvals
}

# GV-01: AGENTS.md (its first line), gradle.properties and the Knotary skill name the same Knotary version.
check_version_agreement() {
  local version file named
  version="$(cat gradle.properties 2>/dev/null | version_in_properties || true)"
  if [ -z "${version}" ]; then
    echo "GV-01 FAILED: gradle.properties names no knotary.version with a dot, such as 2.2, or more than one." >&2
    exit 1
  fi
  for file in AGENTS.md skills/knotary/SKILL.md; do
    [ -f "${file}" ] || continue
    named="$(if [ "${file}" = AGENTS.md ]; then head -n 1 "${file}"; else cat "${file}"; fi |
      grep -oE '(Knotary v|knotary[.]version=)[0-9]+([.][0-9]+)+' | sed -E 's/^[^0-9]*//' | sort -u | paste -sd , - || true)"
    if [ "${named}" != "${version}" ]; then
      echo "GV-01 FAILED: ${file} names Knotary ${named:-no version}, gradle.properties names ${version}." >&2
      exit 1
    fi
  done
}

# GV-02: tracked Markdown is allowed only in root README.md, CLAUDE.md, AGENTS.md, generated files, and the skill files.
check_tracked_prose() {
  local file first generator failed=0
  while IFS= read -r -d '' file; do
    [[ -f "${file}" ]] || continue
    case "${file}" in
      README.md|CLAUDE.md|AGENTS.md) continue ;;
    esac
    if [[ "${file}" =~ ^(\.claude/)?skills/[^/]+/SKILL\.md$ ]]; then
      continue
    fi
    # GV-03: a generated file's header stands on its first line after any frontmatter (`---` ... `---`).
    first="$(awk 'NR == 1 && $0 == "---" { fm = 1; next } fm && $0 == "---" { fm = 0; next } fm { next } { print; exit }' "${file}" 2>/dev/null || true)"
    if [[ "${first}" =~ ^\<\!--\ GENERATED\ by\ ([^[:space:]]+)\ —\ DO\ NOT\ EDIT\ --\>$ ]]; then
      generator="${BASH_REMATCH[1]}"
      if [[ "${generator}" != /* && "${generator}" != *..* && -f "${generator}" ]]; then
        continue
      fi
    fi
    echo "GV-02 FAILED: tracked prose is allowed only in root README.md, CLAUDE.md, AGENTS.md, generated files, skills/*/SKILL.md and .claude/skills/*/SKILL.md; ${file} is none of them." >&2
    failed=1
  done < <(git ls-files -z --cached --others --exclude-standard -- ':(icase)*.md' ':(icase)*.markdown' ':(icase)*.mdx' ':(icase)*.adoc' ':(icase)*.rst')
  return "${failed}"
}

BASE="$(find_base)"
./gradlew -q writeModules --no-daemon
check_gv01_rule_isolation
if [ "${MODE}" = "gv01" ]; then
  exit 0
fi
check_version_agreement
check_tracked_prose

# FV-06 rule 5: every static check first, each failure reported; no test runs until they pass. Every call goes on
# past a failure, whatever gradle.properties says
./gradlew --continue staticChecks --no-daemon
if [ "${MODE}" = "full" ]; then
  ./gradlew --continue -p build-logic test --no-daemon
  ./gradlew --continue gateFull --no-daemon
else
  ./gradlew --continue gate --no-daemon
  # FV-01: run Apalache on PR gate whenever formal-verification or a test source changed: a model of an
  # internal class lives in the tests of its own module. Without a base nothing says what changed, so it runs
  if [ -f formal-verification/build.gradle.kts ] && { [ -z "${BASE}" ] ||
    changed_files | grep -E '^formal-verification/|/src/(test|[A-Za-z]+Test)/' >/dev/null; }; then
    ./gradlew :formal-verification:verifyApalache --no-daemon
  fi
fi

TREE_HASH="$(git write-tree 2>/dev/null || echo working-tree)"
mkdir -p build/pr-checks
printf 'mode=%s\ndate=%s\n' "${MODE}" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > "build/pr-checks/${TREE_HASH}.ok"

echo ""
echo "=== Knotary Gate (${MODE}) PASSED ==="
echo "Review-only checklist (not provable statically):"
echo "  - Crash Test (ST-02): does state placement match survival semantics?"
if [ -f config/knotary/review-checklist.txt ]; then
  awk '{ print }' config/knotary/review-checklist.txt
fi
