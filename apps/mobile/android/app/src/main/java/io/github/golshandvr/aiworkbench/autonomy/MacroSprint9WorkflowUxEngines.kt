package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 9 — GROUP D: Workflow Automation, UX & Documentation
// MS9-16: Autonomous Task ETA & Completion Predictor
// MS9-17: Release Readiness Executive Markdown Badge Bar
// MS9-18: Smart Diff Line-Count & Review-Time Estimator
// MS9-19: Persian/English Digit Normalizer (۰-۹ / ٠-٩ -> 0-9)
// MS9-20: Workspace Snapshot Compact JSON Indexer
// ============================================================================

/**
 * MS9-16: Autonomous Task ETA & Completion Predictor.
 */
object TaskEtaPredictorEngine {
    data class EtaPrediction(val remainingTasks: Int, val estimatedMinutes: Double, val summary: String)

    fun predict(remainingTasks: Int, avgMinutesPerTask: Double, activeWorkers: Int): EtaPrediction {
        val rem = remainingTasks.coerceAtLeast(0)
        val workers = activeWorkers.coerceAtLeast(1)
        val mins = (rem.toDouble() * avgMinutesPerTask.coerceAtLeast(0.1)) / workers.toDouble()
        return EtaPrediction(rem, mins, "ETA: ~${String.format(Locale.US, "%.1f", mins)} min for $rem task(s) across $workers worker(s).")
    }
}

/**
 * MS9-17: Release Readiness Executive Markdown Badge Bar.
 */
object ReleaseBadgeBarEngine {
    fun renderBar(testsPassed: Int, lintErrors: Int, securityClean: Boolean, sbomComponents: Int): String =
        listOf(
            "**Tests:** `$testsPassed OK`",
            "**Lint:** `${if (lintErrors == 0) "0 errors" else "$lintErrors errors"}`",
            "**Security:** `${if (securityClean) "PASS" else "REVIEW"}`",
            "**SBOM:** `$sbomComponents pkg(s)`",
        ).joinToString(" | ")
}

/**
 * MS9-18: Smart Diff Line-Count & Review-Time Estimator.
 */
object CodeReviewTimeEstimator {
    data class ReviewEstimate(val changedLines: Int, val filesTouched: Int, val estimatedMinutes: Int, val sizeLabel: String)

    fun estimate(addedLines: Int, removedLines: Int, filesTouched: Int): ReviewEstimate {
        val total = (addedLines + removedLines).coerceAtLeast(0)
        val mins = ((total / 15) + filesTouched * 2).coerceAtLeast(3)
        val label = when {
            total >= 600 -> "XL"
            total >= 250 -> "L"
            total >= 80 -> "M"
            else -> "S"
        }
        return ReviewEstimate(total, filesTouched, mins, label)
    }
}

/**
 * MS9-19: Persian/English Digit Normalizer (۰-۹ & ٠-٩ -> ASCII 0-9).
 */
object BilingualDigitNormalizer {
    fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                '٬', '،' -> sb.append(',')
                '٫' -> sb.append('.')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

/**
 * MS9-20: Workspace Snapshot Compact JSON Indexer.
 */
object WorkspaceIndexBuilderEngine {
    data class IndexedFile(val path: String, val bytes: Long, val ext: String)

    fun buildIndex(workspaceDir: File, limit: Int = 500): List<IndexedFile> =
        workspaceDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".git") && !it.path.contains("/build/") }
            .sortedBy { it.path }
            .take(limit)
            .map { f ->
                IndexedFile(
                    path = f.relativeTo(workspaceDir).path.replace('\\', '/'),
                    bytes = f.length(),
                    ext = f.extension.lowercase(Locale.US),
                )
            }
            .toList()
}
