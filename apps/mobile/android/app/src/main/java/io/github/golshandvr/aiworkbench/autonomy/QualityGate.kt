package io.github.golshandvr.aiworkbench.autonomy

import io.github.golshandvr.aiworkbench.core.Diagnose
import java.io.File

/**
 * Deterministic evidence-based Quality Gate (ADR-010).
 *
 * A worker is never accepted merely because it claims completion. The gate inspects
 * real workspace files, diffs, scope compliance, and actual validation command results.
 */
enum class FailureCategory(val wire: String) {
    NONE("none"),
    MISSING_DELIVERABLE("missing_deliverable"),
    SCOPE_VIOLATION("scope_violation"),
    VALIDATION_FAILED("validation_failed"),
    SYNTAX_ERROR("syntax_error"),
    NO_CHANGES("no_changes"),
    PROVIDER_ERROR("provider_error"),
    PERMISSION_DENIED("permission_denied"),
    CANCELLED("cancelled"),
    CONFLICT("conflict"),
}

data class QualityGateReport(
    val passed: Boolean,
    val category: FailureCategory = FailureCategory.NONE,
    val summary: String,
    val checks: List<String> = emptyList(),
    val issues: List<String> = emptyList(),
)

object QualityGate {
    fun evaluate(
        task: AutonomousTask,
        workspaceDir: File,
        changedFiles: List<String>,
        validationResult: CommandResult?,
    ): QualityGateReport {
        val checks = ArrayList<String>()
        val issues = ArrayList<String>()
        var category = FailureCategory.NONE

        // 1. Required deliverables exist
        for (req in task.requiredFiles) {
            val f = File(workspaceDir, req)
            if (f.isFile && f.length() > 0) {
                checks.add("OK: required file '$req' exists (${f.length()} bytes)")
            } else {
                issues.add("Missing or empty required file: '$req'")
                if (category == FailureCategory.NONE) category = FailureCategory.MISSING_DELIVERABLE
            }
        }

        // 2. Scope compliance for all changed files
        for (rel in changedFiles) {
            if (!Diagnose.inScope(rel, (task.allowedPaths + task.requiredFiles).distinct())) {
                issues.add("Out-of-scope file modified: '$rel' (allowed: ${task.allowedPaths.joinToString(", ")})")
                if (category == FailureCategory.NONE) category = FailureCategory.SCOPE_VIOLATION
            }
        }
        if (changedFiles.isNotEmpty() && issues.none { it.startsWith("Out-of-scope") }) {
            checks.add("OK: ${changedFiles.size} changed file(s) within allowed scope")
        }

        // 3. Real changes produced when deliverables were expected
        if (task.requiredFiles.isNotEmpty() && changedFiles.isEmpty()) {
            val allExist = task.requiredFiles.all { File(workspaceDir, it).isFile }
            if (!allExist) {
                issues.add("No workspace file changes produced for required deliverables")
                if (category == FailureCategory.NONE) category = FailureCategory.NO_CHANGES
            }
        }

        // 4. Validation command evidence
        if (validationResult != null) {
            if (validationResult.ok) {
                checks.add("OK: validation '${validationResult.command}' passed (${validationResult.durationMs}ms)")
            } else if (!validationResult.supported) {
                // Honest reporting when a requested binary isn't installed on Android
                checks.add("INFO: '${validationResult.command}' unsupported on device (${validationResult.stderr.take(120)})")
            } else {
                issues.add("Validation '${validationResult.command}' failed (exit ${validationResult.exitCode}): ${validationResult.stderr.ifBlank { validationResult.stdout }.take(300)}")
                if (category == FailureCategory.NONE) {
                    category = if (validationResult.command.startsWith("check-syntax") || validationResult.command.startsWith("validate-")) {
                        FailureCategory.SYNTAX_ERROR
                    } else {
                        FailureCategory.VALIDATION_FAILED
                    }
                }
            }
        }

        val passed = issues.isEmpty()
        val summary = if (passed) {
            "Quality gate passed (${checks.size} check(s))"
        } else {
            "Quality gate failed [${category.wire}]: ${issues.joinToString("; ")}"
        }
        return QualityGateReport(passed, category, summary, checks, issues)
    }
}
