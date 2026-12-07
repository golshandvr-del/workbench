package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.GitHubApi
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.util.UUID

/**
 * Live GitHub Actions Log Streaming (#0A), CI Auto-Heal Loop (#1),
 * Vision-Model Emulator Evaluation (#0B), and Visual Diff Timeline (#2) — v6.0.0.
 */
data class CiLogDiagnostic(
    val jobId: Long,
    val jobName: String,
    val errorLines: List<String>,
    val suspectFiles: List<String>,
    val rawExcerpt: String,
)

object GitHubActionsLogStreamer {
    private val ERROR_LINE_RE = Regex("""(?i)(^e:\s|error:|exception|failed|assertionerror|compilation error|unresolved reference|syntaxerror)""")
    private val FILE_PATH_RE = Regex("""([A-Za-z0-9_./-]+\.(?:kt|java|xml|py|js|ts|gradle|kts|yml|yaml|json))(?::(\d+))?""")

    /** Streams and analyzes raw GitHub Actions job logs via GitHub REST API. */
    fun fetchAndStreamJobLog(
        token: String,
        owner: String,
        repo: String,
        jobId: Long,
        jobName: String = "job-$jobId",
        transport: (method: String, url: String, headers: Map<String, String>, body: String?) -> Pair<Int, String> = GitHubApi::http,
        onLine: ((String) -> Unit)? = null,
    ): CiLogDiagnostic {
        val url = "https://api.github.com/repos/$owner/$repo/actions/jobs/$jobId/logs"
        val headers = linkedMapOf(
            "Authorization" to "Bearer $token",
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
            "User-Agent" to "AI-Workbench-Android",
        )
        val (status, rawText) = transport("GET", url, headers, null)
        if (status !in 200..299) {
            throw GitHubApi.ApiError(status, "Could not fetch job logs for job $jobId (HTTP $status)")
        }
        val lines = rawText.lines()
        lines.forEach { onLine?.invoke(it) }
        return analyzeLogText(jobId, jobName, rawText)
    }

    /** Pure deterministic log analyzer extracting real compiler/test errors and suspect source files. */
    fun analyzeLogText(jobId: Long, jobName: String, rawLog: String): CiLogDiagnostic {
        val lines = rawLog.lines()
        val errorLines = lines
            .map { it.trim() }
            .filter { it.isNotEmpty() && ERROR_LINE_RE.containsMatchIn(it) }
            .take(25)
        val files = LinkedHashSet<String>()
        for (ln in errorLines) {
            FILE_PATH_RE.findAll(ln).forEach { m ->
                val clean = m.groupValues[1].substringAfter("repo/").trimStart('/')
                if (clean.isNotEmpty() && !clean.startsWith("http")) files.add(clean)
            }
        }
        val excerpt = if (errorLines.isNotEmpty()) errorLines.joinToString("\n") else lines.takeLast(30).joinToString("\n")
        return CiLogDiagnostic(
            jobId = jobId,
            jobName = jobName,
            errorLines = errorLines,
            suspectFiles = files.toList().take(10),
            rawExcerpt = excerpt.take(4000),
        )
    }
}

/** Idea #1: Converts a real failing GitHub Actions log diagnostic into a targeted Debugger auto-heal task. */
object CiAutoHealEngine {
    fun buildAutoHealTask(
        state: ProjectAutonomousState,
        diagnostic: CiLogDiagnostic,
        debuggerAgentId: String = "tpl-debugger",
    ): AutonomousTask {
        val nextNum = state.tasks.size + 1
        val id = "T$nextNum"
        val paths = diagnostic.suspectFiles.ifEmpty { listOf("*") }
        return AutonomousTask(
            id = id,
            title = "CI Auto-Heal: Fix ${diagnostic.jobName} failure",
            description = buildString {
                appendLine("GitHub Actions job '${diagnostic.jobName}' (ID ${diagnostic.jobId}) failed.")
                if (diagnostic.suspectFiles.isNotEmpty()) {
                    appendLine("Suspect files: ${diagnostic.suspectFiles.joinToString(", ")}")
                }
                appendLine()
                appendLine("Extracted CI error log:")
                appendLine(diagnostic.rawExcerpt.take(2200))
                appendLine()
                append("Diagnose the exact root cause, apply a minimal verified fix, run check-syntax, and call complete_task.")
            },
            expectedOutput = "Minimal root-cause fix resolving the CI build/test failure.",
            ownerAgentId = debuggerAgentId,
            status = WorkerTaskStatus.QUEUED,
            priority = 98,
            acceptanceCriteria = listOf(
                "Root cause of CI failure fixed cleanly",
                "check-syntax passes with 0 errors",
            ),
            allowedPaths = paths,
            validationCommand = "check-syntax",
            maxRetries = state.autonomyPolicy.maxRetriesPerTask.coerceAtLeast(2),
            extraInstructions = "CI AUTO-HEAL MODE: Focus strictly on fixing the extracted GitHub Actions failure without breaking unrelated modules.",
        )
    }
}

/** Ideas #0B & #2: Vision-Model Emulator Screenshot Evaluation & Visual Diff Timeline. */
data class VisualSnapshotRecord(
    val id: String = "VIS-${UUID.randomUUID().toString().take(8)}",
    val commitSha: String,
    val screenName: String,
    val theme: String, // midnight | daylight
    val widthPx: Int,
    val heightPx: Int,
    val sha256: String,
    val verdict: String = "PENDING", // PASS | REGRESSION | NEEDS_REVIEW | PENDING
    val visionNotes: String = "",
    val timestamp: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "commit_sha" to commitSha,
        "screen_name" to screenName,
        "theme" to theme,
        "width_px" to widthPx.toLong(),
        "height_px" to heightPx.toLong(),
        "sha256" to sha256,
        "verdict" to verdict,
        "vision_notes" to visionNotes,
        "timestamp" to timestamp,
    )

    companion object {
        fun fromMap(m: Obj): VisualSnapshotRecord = VisualSnapshotRecord(
            id = Json.str(m["id"]),
            commitSha = Json.str(m["commit_sha"]),
            screenName = Json.str(m["screen_name"]),
            theme = Json.str(m["theme"]).ifEmpty { "midnight" },
            widthPx = Json.int(m["width_px"]),
            heightPx = Json.int(m["height_px"]),
            sha256 = Json.str(m["sha256"]),
            verdict = Json.str(m["verdict"]).ifEmpty { "PENDING" },
            visionNotes = Json.str(m["vision_notes"]),
            timestamp = Json.str(m["timestamp"]),
        )
    }
}

data class VisualDiffComparison(
    val screenName: String,
    val baselineCommit: String,
    val currentCommit: String,
    val pixelHashChanged: Boolean,
    val resolutionChanged: Boolean,
    val summary: String,
)

class VisualDiffTimelineStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<VisualSnapshotRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["snapshots"]).map { VisualSnapshotRecord.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun record(snap: VisualSnapshotRecord): VisualSnapshotRecord = synchronized(lock) {
        val next = (loadAll() + snap).takeLast(120)
        atomicWrite(
            file,
            StrictJson.stringify(linkedMapOf<String, Any?>("schema_version" to 1L, "snapshots" to next.map { it.toMap() })),
        )
        snap
    }

    fun compareLatest(screenName: String): VisualDiffComparison? {
        val matching = loadAll().filter { it.screenName.equals(screenName, ignoreCase = true) }
        if (matching.size < 2) return null
        val prev = matching[matching.size - 2]
        val cur = matching.last()
        val hashDiff = prev.sha256 != cur.sha256
        val resDiff = prev.widthPx != cur.widthPx || prev.heightPx != cur.heightPx
        val summary = when {
            !hashDiff -> "Identical visual output for '$screenName' between ${prev.commitSha.take(8)} and ${cur.commitSha.take(8)}."
            resDiff -> "Resolution & pixels changed (${prev.widthPx}x${prev.heightPx} -> ${cur.widthPx}x${cur.heightPx}); Vision review recommended."
            else -> "Visual pixels changed on '$screenName' (${prev.commitSha.take(8)} -> ${cur.commitSha.take(8)}); run Vision evaluation."
        }
        return VisualDiffComparison(screenName, prev.commitSha, cur.commitSha, hashDiff, resDiff, summary)
    }
}

object VisionEmulatorEvaluator {
    /** Builds a real multimodal LlmRequest to inspect emulator screenshots for UI regressions. */
    fun buildVisionAuditRequest(
        projectId: String,
        screenName: String,
        screenshots: List<LlmImageAttachment>,
        baselineNotes: String = "",
    ): LlmRequest {
        val prompt = buildString {
            appendLine("Inspect the attached Android Emulator screenshot(s) for screen '$screenName'.")
            appendLine("Check strictly for: clipped/overlapping text, unreadable contrast (Midnight/Daylight), cut-off buttons, broken margins, or empty/error states.")
            if (baselineNotes.isNotBlank()) appendLine("Previous baseline note: $baselineNotes")
            appendLine("Reply with a verdict line: VERDICT: PASS | REGRESSION | NEEDS_REVIEW followed by concise bullet findings.")
        }
        return LlmRequest(
            projectId = projectId,
            agentId = "vision-evaluator",
            messages = listOf(
                LlmMessage("system", "You are a strict Android UI/UX visual QA engineer evaluating real emulator screenshots."),
                LlmMessage("user", prompt, images = screenshots),
            ),
        )
    }

    fun parseVerdict(modelReply: String): String {
        val upper = modelReply.uppercase(Locale.US)
        return when {
            "VERDICT: REGRESSION" in upper || "REGRESSION" in upper.take(120) -> "REGRESSION"
            "VERDICT: PASS" in upper -> "PASS"
            else -> "NEEDS_REVIEW"
        }
    }
}
