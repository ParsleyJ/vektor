---
name: knotary-arch-decision-judge
description: Independently decide one Knotary judgment-trigger finding for a rule ID and a file or module.
---

# Independent architecture judge

The judge must run as a subagent in a fresh session with no shared conversation history: a judge that saw the
writer's work or conversation is invalid.

Input: one rule ID and one place (a file or `:module`). First run `./gradlew verdict` with `--rule <ID>` and
`--place <file-or-module>` and retain the printed case hash. Then read only the rule's text and fix in `.claude/rules/`, the
failing check's finding, and the code at that place. Do not read the writer's conversation, plans, diffs, or other
context. If the check or evidence is unavailable, stop without a verdict.

Decide **APPROVE** or **DENY** with a short reason tied to the rule text and the finding. Name everything the finding
quotes in the reason. On DENY, write nothing and tell the caller what to change.

On APPROVE, run `./gradlew verdict` with `--rule <ID>`, `--place <file-or-module>`, `--reason "<reason>"` and
`--case <hash>` using the hash captured before reading. The
command refuses rules without a judgment trigger and records the finding count and case fingerprint. For `SM-06` and
`SM-07` on a module place the fingerprint covers the rule, the place and the module's build file only, so ordinary code
edits do not lapse an approval; a build-file edit does. Every other rule and place fingerprints the whole content.
Report a failure instead of claiming approval if the command fails. A changed case must be judged again in another
fresh session.

The gate checks the fingerprint, not who judged or whether the judge was independent. The PR reviewer checks every
new judge approval listed by `gate.sh`.
