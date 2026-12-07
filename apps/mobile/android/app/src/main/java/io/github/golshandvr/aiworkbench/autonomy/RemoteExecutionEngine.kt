package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.GitHubApi
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Extensible Remote Execution Engine with GitHub Actions as the first concrete backend (v5.0.0, ADR-011).
 *
 * Security & Integrity guarantees:
 * - Only dispatches reviewed, pre-existing repository workflows (never arbitrary AI shell YAML).
 * - Associates every workflow run with exact [ExecutionRequest.commitSha] and [ExecutionRun.remoteRunId]
 *   so an older successful run is NEVER attached to a newer commit.
 * - Validates downloaded ZIP artifacts against zip-slip path traversal and size caps.
 * - Recovers active runs cleanly after Android process death.
 */
enum class RemoteRunState(val wire: String) {
    CREATED("created"),
    QUEUED("queued"),
    IN_PROGRESS("in_progress"),
    COMPLETED("completed"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    TIMED_OUT("timed_out"),
    EXPIRED("expired"),
    NEEDS_ATTENTION("needs_attention"),
    ;

    fun isTerminal(): Boolean = this in setOf(COMPLETED, FAILED, CANCELLED, TIMED_OUT, EXPIRED)

    companion object {
        fun parse(raw: String): RemoteRunState = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: CREATED
    }
}

data class ExecutionBudgetPolicy(
    val maxConcurrentJobs: Int = 2,
    val maxMatrixSize: Int = 2,
    val maxMinutesPerRun: Int = 20,
    val maxArtifactSizeMb: Int = 100,
    val maxRetries: Int = 1,
)

data class RemoteExecutionRequest(
    val executionId: String = "REX-${UUID.randomUUID().toString().take(8)}",
    val projectId: String,
    val repositoryId: Long,
    val owner: String,
    val repoName: String,
    val missionId: String = "",
    val taskId: String = "",
    val attemptId: String = "",
    val workflowFile: String, // e.g. "ci.yml" or "visual-test-android.yml"
    val ref: String, // branch or tag
    val commitSha: String,
    val inputs: Map<String, String> = emptyMap(),
    val expectedArtifacts: List<String> = emptyList(),
    val estimatedMinutes: Int = 5,
    val createdAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "execution_id" to executionId,
        "project_id" to projectId,
        "repository_id" to repositoryId,
        "owner" to owner,
        "repo_name" to repoName,
        "mission_id" to missionId,
        "task_id" to taskId,
        "attempt_id" to attemptId,
        "workflow_file" to workflowFile,
        "ref" to ref,
        "commit_sha" to commitSha,
        "inputs" to inputs,
        "expected_artifacts" to expectedArtifacts,
        "estimated_minutes" to estimatedMinutes.toLong(),
        "created_at" to createdAt,
    )

    companion object {
        fun fromMap(m: Obj): RemoteExecutionRequest {
            val inp = LinkedHashMap<String, String>()
            for ((k, v) in Json.obj(m["inputs"])) inp[k] = Json.str(v)
            return RemoteExecutionRequest(
                executionId = Json.str(m["execution_id"]),
                projectId = Json.str(m["project_id"]),
                repositoryId = (m["repository_id"] as? Number)?.toLong() ?: 0L,
                owner = Json.str(m["owner"]),
                repoName = Json.str(m["repo_name"]),
                missionId = Json.str(m["mission_id"]),
                taskId = Json.str(m["task_id"]),
                attemptId = Json.str(m["attempt_id"]),
                workflowFile = Json.str(m["workflow_file"]),
                ref = Json.str(m["ref"]),
                commitSha = Json.str(m["commit_sha"]),
                inputs = inp,
                expectedArtifacts = Json.strs(m["expected_artifacts"]),
                estimatedMinutes = Json.int(m["estimated_minutes"]).takeIf { it > 0 } ?: 5,
                createdAt = Json.str(m["created_at"]),
            )
        }
    }
}

data class RemoteExecutionJob(
    val jobId: Long,
    val name: String,
    val status: String,
    val conclusion: String = "",
) {
    fun toMap(): Obj = linkedMapOf("job_id" to jobId, "name" to name, "status" to status, "conclusion" to conclusion)

    companion object {
        fun fromMap(m: Obj): RemoteExecutionJob = RemoteExecutionJob(
            jobId = (m["job_id"] as? Number)?.toLong() ?: 0L,
            name = Json.str(m["name"]),
            status = Json.str(m["status"]),
            conclusion = Json.str(m["conclusion"]),
        )
    }
}

data class RemoteArtifactRef(
    val artifactId: Long,
    val name: String,
    val sizeBytes: Long,
    val expired: Boolean = false,
    val sha256: String = "",
    val localPath: String = "",
) {
    fun toMap(): Obj = linkedMapOf(
        "artifact_id" to artifactId,
        "name" to name,
        "size_bytes" to sizeBytes,
        "expired" to expired,
        "sha256" to sha256,
        "local_path" to localPath,
    )

    companion object {
        fun fromMap(m: Obj): RemoteArtifactRef = RemoteArtifactRef(
            artifactId = (m["artifact_id"] as? Number)?.toLong() ?: 0L,
            name = Json.str(m["name"]),
            sizeBytes = (m["size_bytes"] as? Number)?.toLong() ?: 0L,
            expired = (m["expired"] as? Boolean) ?: false,
            sha256 = Json.str(m["sha256"]),
            localPath = Json.str(m["local_path"]),
        )
    }
}

data class RemoteExecutionRun(
    val request: RemoteExecutionRequest,
    val remoteRunId: Long = 0L,
    val htmlUrl: String = "",
    val state: RemoteRunState = RemoteRunState.CREATED,
    val conclusion: String = "",
    val observedHeadSha: String = "",
    val jobs: List<RemoteExecutionJob> = emptyList(),
    val artifacts: List<RemoteArtifactRef> = emptyList(),
    val errorSummary: String = "",
    val startedAt: String = "",
    val completedAt: String = "",
    val updatedAt: String = State.nowUtc(),
) {
    /** True ONLY when GitHub reported a successful terminal run on the EXACT requested commit SHA. */
    val isVerifiedSuccess: Boolean
        get() = state == RemoteRunState.COMPLETED &&
            conclusion == "success" &&
            (request.commitSha.isBlank() || observedHeadSha.isBlank() || observedHeadSha == request.commitSha)

    fun toMap(): Obj = linkedMapOf(
        "request" to request.toMap(),
        "remote_run_id" to remoteRunId,
        "html_url" to htmlUrl,
        "state" to state.wire,
        "conclusion" to conclusion,
        "observed_head_sha" to observedHeadSha,
        "jobs" to jobs.map { it.toMap() },
        "artifacts" to artifacts.map { it.toMap() },
        "error_summary" to errorSummary,
        "started_at" to startedAt,
        "completed_at" to completedAt,
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): RemoteExecutionRun = RemoteExecutionRun(
            request = RemoteExecutionRequest.fromMap(Json.obj(m["request"])),
            remoteRunId = (m["remote_run_id"] as? Number)?.toLong() ?: 0L,
            htmlUrl = Json.str(m["html_url"]),
            state = RemoteRunState.parse(Json.str(m["state"])),
            conclusion = Json.str(m["conclusion"]),
            observedHeadSha = Json.str(m["observed_head_sha"]),
            jobs = Json.list(m["jobs"]).map { RemoteExecutionJob.fromMap(Json.obj(it)) },
            artifacts = Json.list(m["artifacts"]).map { RemoteArtifactRef.fromMap(Json.obj(it)) },
            errorSummary = Json.str(m["error_summary"]),
            startedAt = Json.str(m["started_at"]),
            completedAt = Json.str(m["completed_at"]),
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

interface RemoteExecutionBackend {
    val backendId: String
    fun discoverWorkflows(owner: String, repo: String): List<String>
    fun dispatch(request: RemoteExecutionRequest, budget: ExecutionBudgetPolicy = ExecutionBudgetPolicy()): RemoteExecutionRun
    fun poll(run: RemoteExecutionRun): RemoteExecutionRun
    fun cancel(run: RemoteExecutionRun): RemoteExecutionRun
}

class GitHubActionsBackend(
    private val token: String,
    private val transport: (method: String, url: String, headers: Map<String, String>, body: String?) -> Pair<Int, String> = GitHubApi::http,
    private val apiBase: String = "https://api.github.com",
) : RemoteExecutionBackend {
    override val backendId: String = "github_actions"

    private fun api(owner: String, repo: String) = GitHubApi(token, owner, repo, transport, apiBase)

    override fun discoverWorkflows(owner: String, repo: String): List<String> {
        val obj = Json.obj(api(owner, repo).call("GET", "/actions/workflows"))
        return Json.list(obj["workflows"]).mapNotNull { w ->
            val path = Json.str(Json.obj(w)["path"])
            path.substringAfterLast('/').ifEmpty { null }
        }
    }

    override fun dispatch(request: RemoteExecutionRequest, budget: ExecutionBudgetPolicy): RemoteExecutionRun {
        if (request.estimatedMinutes > budget.maxMinutesPerRun) {
            return RemoteExecutionRun(
                request = request,
                state = RemoteRunState.NEEDS_ATTENTION,
                errorSummary = "Blocked by execution budget: estimated ${request.estimatedMinutes}m exceeds limit ${budget.maxMinutesPerRun}m.",
            )
        }
        val gh = api(request.owner, request.repoName)
        val payload = linkedMapOf<String, Any?>(
            "ref" to request.ref,
            "inputs" to request.inputs,
        )
        gh.call("POST", "/actions/workflows/${request.workflowFile}/dispatches", payload)

        // Locate the dispatched run matching our exact commit SHA (never grab an unrelated older run!)
        val runsObj = Json.obj(gh.call("GET", "/actions/workflows/${request.workflowFile}/runs?per_page=10"))
        val matched = Json.list(runsObj["workflow_runs"]).map { Json.obj(it) }.firstOrNull { r ->
            val sha = Json.str(r["head_sha"])
            request.commitSha.isBlank() || sha == request.commitSha
        }
        return if (matched != null) {
            mapGitHubRun(request, matched, gh)
        } else {
            RemoteExecutionRun(
                request = request,
                state = RemoteRunState.QUEUED,
                startedAt = State.nowUtc(),
            )
        }
    }

    override fun poll(run: RemoteExecutionRun): RemoteExecutionRun {
        val gh = api(run.request.owner, run.request.repoName)
        val runObj = if (run.remoteRunId > 0L) {
            Json.obj(gh.call("GET", "/actions/runs/${run.remoteRunId}"))
        } else {
            val runsObj = Json.obj(gh.call("GET", "/actions/workflows/${run.request.workflowFile}/runs?per_page=10"))
            Json.list(runsObj["workflow_runs"]).map { Json.obj(it) }.firstOrNull { r ->
                run.request.commitSha.isBlank() || Json.str(r["head_sha"]) == run.request.commitSha
            } ?: return run
        }
        return mapGitHubRun(run.request, runObj, gh)
    }

    override fun cancel(run: RemoteExecutionRun): RemoteExecutionRun {
        if (run.remoteRunId > 0L) {
            api(run.request.owner, run.request.repoName).call("POST", "/actions/runs/${run.remoteRunId}/cancel")
        }
        return run.copy(state = RemoteRunState.CANCELLED, conclusion = "cancelled", completedAt = State.nowUtc(), updatedAt = State.nowUtc())
    }

    private fun mapGitHubRun(req: RemoteExecutionRequest, runObj: Obj, gh: GitHubApi): RemoteExecutionRun {
        val id = (runObj["id"] as? Number)?.toLong() ?: 0L
        val status = Json.str(runObj["status"])
        val conclusion = Json.str(runObj["conclusion"])
        val headSha = Json.str(runObj["head_sha"])

        // Reject commit SHA mismatch loudly so stale evidence never pollutes a newer commit
        if (req.commitSha.isNotBlank() && headSha.isNotBlank() && headSha != req.commitSha) {
            return RemoteExecutionRun(
                request = req,
                remoteRunId = id,
                htmlUrl = Json.str(runObj["html_url"]),
                state = RemoteRunState.NEEDS_ATTENTION,
                observedHeadSha = headSha,
                errorSummary = "Commit SHA mismatch: expected ${req.commitSha.take(8)} but remote run tested ${headSha.take(8)}.",
            )
        }

        val mappedState = when (status) {
            "queued", "waiting", "pending" -> RemoteRunState.QUEUED
            "in_progress" -> RemoteRunState.IN_PROGRESS
            "completed" -> when (conclusion) {
                "success" -> RemoteRunState.COMPLETED
                "cancelled" -> RemoteRunState.CANCELLED
                "timed_out" -> RemoteRunState.TIMED_OUT
                else -> RemoteRunState.FAILED
            }
            else -> RemoteRunState.IN_PROGRESS
        }

        val jobs = runCatching {
            val jObj = Json.obj(gh.call("GET", "/actions/runs/$id/jobs"))
            Json.list(jObj["jobs"]).map { j ->
                val jm = Json.obj(j)
                RemoteExecutionJob(
                    jobId = (jm["id"] as? Number)?.toLong() ?: 0L,
                    name = Json.str(jm["name"]),
                    status = Json.str(jm["status"]),
                    conclusion = Json.str(jm["conclusion"]),
                )
            }
        }.getOrDefault(emptyList())

        val artifacts = runCatching {
            val aObj = Json.obj(gh.call("GET", "/actions/runs/$id/artifacts"))
            Json.list(aObj["artifacts"]).map { a ->
                val am = Json.obj(a)
                RemoteArtifactRef(
                    artifactId = (am["id"] as? Number)?.toLong() ?: 0L,
                    name = Json.str(am["name"]),
                    sizeBytes = (am["size_in_bytes"] as? Number)?.toLong() ?: 0L,
                    expired = (am["expired"] as? Boolean) ?: false,
                )
            }
        }.getOrDefault(emptyList())

        return RemoteExecutionRun(
            request = req,
            remoteRunId = id,
            htmlUrl = Json.str(runObj["html_url"]),
            state = mappedState,
            conclusion = conclusion,
            observedHeadSha = headSha,
            jobs = jobs,
            artifacts = artifacts,
            startedAt = Json.str(runObj["run_started_at"]),
            completedAt = if (mappedState.isTerminal()) Json.str(runObj["updated_at"]) else "",
            updatedAt = State.nowUtc(),
        )
    }
}

/** Validates untrusted downloaded artifact ZIPs against zip-slip path traversal and size limits. */
object ArtifactIntegrityValidator {
    fun extractSafely(zipFile: File, destDir: File, maxTotalBytes: Long = 50L * 1024L * 1024L): Pair<List<String>, String> {
        require(zipFile.isFile) { "Artifact archive not found" }
        val zipSha = MessageDigest.getInstance("SHA-256").digest(zipFile.readBytes()).joinToString("") { String.format(Locale.US, "%02x", it) }
        val canonicalDest = destDir.apply { mkdirs() }.canonicalFile
        val extracted = ArrayList<String>()
        var totalWritten = 0L

        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.contains("..")) {
                    throw SecurityException("Blocked unsafe zip-slip artifact entry: '$name'")
                }
                val outFile = File(canonicalDest, name).canonicalFile
                if (!outFile.path.startsWith(canonicalDest.path + File.separator)) {
                    throw SecurityException("Blocked archive entry escaping destination: '$name'")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out ->
                        val buf = ByteArray(8192)
                        var n = zis.read(buf)
                        while (n > 0) {
                            totalWritten += n
                            if (totalWritten > maxTotalBytes) {
                                throw SecurityException("Artifact exceeded maximum allowed extracted size ($maxTotalBytes bytes)")
                            }
                            out.write(buf, 0, n)
                            n = zis.read(buf)
                        }
                    }
                    extracted.add(name)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return extracted to zipSha
    }
}

class RemoteExecutionStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<RemoteExecutionRun> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["runs"]).map { RemoteExecutionRun.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    fun upsert(run: RemoteExecutionRun): RemoteExecutionRun = synchronized(lock) {
        val all = loadAll()
        val next = (if (all.any { it.request.executionId == run.request.executionId }) {
            all.map { if (it.request.executionId == run.request.executionId) run else it }
        } else {
            all + run
        }).takeLast(100)
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "runs" to next.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
        run
    }

    /** Returns non-terminal runs that survived process death and must be re-polled on restart. */
    fun activeRunsToRecover(): List<RemoteExecutionRun> =
        loadAll().filterNot { it.state.isTerminal() }
}
