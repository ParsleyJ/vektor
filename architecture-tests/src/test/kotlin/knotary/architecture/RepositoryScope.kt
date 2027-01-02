package knotary.architecture

import org.junit.jupiter.api.Assumptions
import java.io.File

/** A project's optional review-only checklist, which `gate.sh` appends to its own (`FV-04`). */
internal const val REVIEW_CHECKLIST_PATH: String = "config/knotary/review-checklist.txt"

/** Knotary's repository keeps `packs/`; an adopter keeps only `.claude/rules/` and has no `packs/` folder. */
internal fun isKnotaryRepository(root: File): Boolean = File(root, "packs").isDirectory

/** A check about Knotary's own files runs only here; a missing file still fails, never skips. */
internal fun assumeKnotaryRepository(root: File) {
    Assumptions.assumeTrue(isKnotaryRepository(root = root), "runs only in Knotary's repository (packs/ exists)")
}

/**
 * `gate.sh`'s review-only checklist, with the lines of a project's optional
 * `config/knotary/review-checklist.txt` that `gate.sh` appends (`FV-04`). Without the file, it is `gate.sh`'s
 * checklist alone.
 */
internal fun reviewChecklist(root: File = locateRepoRoot()): String {
    val gate =
        File(root, "gate.sh")
            .readText()
            .substringAfter(delimiter = "Review-only checklist", missingDelimiterValue = "")
    val project = File(root, REVIEW_CHECKLIST_PATH)
    if (!project.isFile) {
        return gate
    }
    val lines = project.readText()
    if (lines.isEmpty()) {
        return gate
    }
    val separator =
        if (gate.isEmpty() || gate.endsWith(char = '\n')) {
            ""
        } else {
            "\n"
        }
    return "$gate$separator$lines"
}
