package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 5 — GROUP C: Cloud, Containers & Infrastructure Security
// MS5-11: Dockerfile Best-Practices & Root-User Auditor
// MS5-12: GitHub Actions Workflow Pinning & Least-Privilege Auditor
// MS5-13: Rate-Limit & Retry-After Header Parser
// MS5-14: Network Timeout & Retry Policy Validator
// MS5-15: Secret Redaction & Log Sanitizer Pipeline
// ============================================================================

/**
 * MS5-11: Dockerfile Best-Practices & Root-User Auditor.
 */
object DockerfileSecurityAuditor {
    data class DockerFinding(val file: String, val severity: String, val rule: String, val detail: String)

    fun audit(workspaceDir: File): List<DockerFinding> {
        val findings = mutableListOf<DockerFinding>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && (it.name == "Dockerfile" || it.name.startsWith("Dockerfile.")) && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val text = runCatching { f.readText() }.getOrDefault("")
                if (Regex("""(?m)^FROM\s+\S+:latest\b""").containsMatchIn(text)) {
                    findings.add(DockerFinding(rel, "MEDIUM", "LATEST_BASE_TAG", "Pin base image tag instead of ':latest'."))
                }
                if (!Regex("""(?m)^USER\s+(?!root\b)\S+""").containsMatchIn(text)) {
                    findings.add(DockerFinding(rel, "HIGH", "ROOT_CONTAINER_USER", "No non-root USER instruction found."))
                }
                if (Regex("""curl\s+[^|\n]+\|\s*(?:sh|bash)""").containsMatchIn(text)) {
                    findings.add(DockerFinding(rel, "HIGH", "CURL_PIPE_SHELL", "Avoid piping remote curl scripts directly into sh/bash."))
                }
            }
        return findings
    }
}

/**
 * MS5-12: GitHub Actions Workflow Pinning & Least-Privilege Auditor.
 */
object GithubActionsSecurityAuditor {
    data class WorkflowIssue(val file: String, val severity: String, val rule: String, val detail: String)

    data class WorkflowAuditReport(val workflowsScanned: Int, val issues: List<WorkflowIssue>) {
        fun toMarkdown(): String = buildString {
            appendLine("## GitHub Actions Security Audit")
            appendLine("- **Workflows Scanned:** $workflowsScanned | **Findings:** ${issues.size}")
            issues.take(10).forEach { appendLine("- **[${it.severity}]** `${it.file}` (${it.rule}): ${it.detail}") }
        }
    }

    fun audit(workspaceDir: File): WorkflowAuditReport {
        val wfDir = File(workspaceDir, ".github/workflows")
        val wfs = if (wfDir.isDirectory) {
            wfDir.listFiles().orEmpty().filter { it.isFile && (it.extension == "yml" || it.extension == "yaml") }
        } else emptyList()
        val issues = mutableListOf<WorkflowIssue>()
        for (wf in wfs) {
            val rel = wf.relativeTo(workspaceDir).path.replace('\\', '/')
            val text = runCatching { wf.readText() }.getOrDefault("")
            if (!text.contains("permissions:")) {
                issues.add(WorkflowIssue(rel, "MEDIUM", "MISSING_PERMISSIONS_BLOCK", "Declare explicit least-privilege 'permissions:' block."))
            }
            if (text.contains("pull_request_target")) {
                issues.add(WorkflowIssue(rel, "HIGH", "PULL_REQUEST_TARGET", "Review pull_request_target trigger carefully against untrusted fork checkout."))
            }
            if (Regex("""uses:\s+\S+@(?:main|master)\b""").containsMatchIn(text)) {
                issues.add(WorkflowIssue(rel, "MEDIUM", "UNPINNED_ACTION_REF", "Pin GitHub Actions to a version tag or full commit SHA instead of @main/@master."))
            }
        }
        return WorkflowAuditReport(wfs.size, issues)
    }
}

/**
 * MS5-13: Rate-Limit & Retry-After Header Parser.
 */
object RateLimitHeaderParserEngine {
    data class RateLimitInfo(val retryAfterSeconds: Long?, val remainingRequests: Int?)

    fun parse(headers: Map<String, String>): RateLimitInfo {
        val norm = headers.entries.associate { it.key.trim().lowercase(Locale.US) to it.value.trim() }
        val retrySec = norm["retry-after"]?.toLongOrNull()
        val remaining = (norm["x-ratelimit-remaining"] ?: norm["x-ratelimit-remaining-requests"])?.toIntOrNull()
        return RateLimitInfo(retrySec, remaining)
    }
}

/**
 * MS5-14: Network Timeout & Retry Policy Validator.
 */
object NetworkResiliencePolicyValidator {
    data class PolicyValidation(val valid: Boolean, val issues: List<String>)

    fun validate(connectTimeoutMs: Long, readTimeoutMs: Long, maxRetries: Int, backoffCapMs: Long): PolicyValidation {
        val issues = mutableListOf<String>()
        if (connectTimeoutMs !in 1_000L..60_000L) issues.add("connectTimeoutMs ($connectTimeoutMs) should be between 1s and 60s.")
        if (readTimeoutMs !in 2_000L..300_000L) issues.add("readTimeoutMs ($readTimeoutMs) should be between 2s and 300s.")
        if (maxRetries !in 0..5) issues.add("maxRetries ($maxRetries) should be bounded between 0 and 5.")
        if (maxRetries > 0 && backoffCapMs < 1_000L) issues.add("backoffCapMs ($backoffCapMs) should be at least 1000ms when retries are enabled.")
        return PolicyValidation(issues.isEmpty(), issues)
    }
}

/**
 * MS5-15: Secret Redaction & Log Sanitizer Pipeline.
 */
object SecretRedactionPipeline {
    private val PATTERNS = listOf(
        Regex("""Bearer\s+[A-Za-z0-9._~+/-]{12,}""", RegexOption.IGNORE_CASE) to "Bearer [REDACTED]",
        Regex("""\bsk-[A-Za-z0-9_-]{16,}\b""") to "[REDACTED_API_KEY]",
        Regex("""\bgh[pousr]_[A-Za-z0-9]{16,}\b""") to "[REDACTED_GH_TOKEN]",
        Regex("""\bAIza[0-9A-Za-z_-]{20,}\b""") to "[REDACTED_GOOGLE_KEY]",
        Regex("""\bAKIA[0-9A-Z]{16}\b""") to "[REDACTED_AWS_KEY]",
    )

    fun sanitize(rawLog: String): String {
        var out = rawLog
        for ((re, replacement) in PATTERNS) {
            out = out.replace(re, replacement)
        }
        return out
    }
}
