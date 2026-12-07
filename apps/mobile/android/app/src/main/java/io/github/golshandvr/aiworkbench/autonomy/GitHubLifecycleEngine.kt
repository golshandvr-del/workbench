package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.GitHubApi
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.ModelError
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.Repo
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * GitHub-Native Project Lifecycle Engine (v5.0.0, ADR-011).
 *
 * Reuses [GitHubApi] transport & [TokenVault] Keystore storage to provide:
 * - OAuth Authorization Code + PKCE helper (zero embedded client secrets) & fine-grained PAT fallback
 * - Stable numeric repository ID bindings ([GitHubRepositoryBinding])
 * - Idempotent private-by-default repository creation & partial-failure recovery
 * - Durable offline sync queue ([OfflineSyncQueue])
 * - Real GitHub Issues, Pull Requests, Architect review gates, and Releases listing
 */
enum class GitHubAuthMode(val wire: String) {
    OAUTH_PKCE_APP("oauth_pkce_app"),
    FINE_GRAINED_PAT_FALLBACK("fine_grained_pat_fallback"),
    ;

    companion object {
        fun parse(raw: String): GitHubAuthMode = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: FINE_GRAINED_PAT_FALLBACK
    }
}

enum class RepoSyncState(val wire: String) {
    LOCAL_ONLY("local_only"),
    SYNCED("synced"),
    AHEAD_LOCAL("ahead_local"),
    BEHIND_REMOTE("behind_remote"),
    DIVERGED("diverged"),
    OFFLINE_QUEUED("offline_queued"),
    SYNC_FAILED("sync_failed"),
    ;

    companion object {
        fun parse(raw: String): RepoSyncState = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: LOCAL_ONLY
    }
}

data class GitHubAccountConnection(
    val login: String,
    val userId: Long = 0L,
    val avatarUrl: String = "",
    val authMode: GitHubAuthMode = GitHubAuthMode.FINE_GRAINED_PAT_FALLBACK,
    val grantedPermissions: List<String> = emptyList(),
    val connectedAt: String = State.nowUtc(),
    val lastVerifiedAt: String = State.nowUtc(),
    val healthy: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "login" to login,
        "user_id" to userId,
        "avatar_url" to avatarUrl,
        "auth_mode" to authMode.wire,
        "granted_permissions" to grantedPermissions,
        "connected_at" to connectedAt,
        "last_verified_at" to lastVerifiedAt,
        "healthy" to healthy,
    )

    companion object {
        fun fromMap(m: Obj): GitHubAccountConnection = GitHubAccountConnection(
            login = Json.str(m["login"]),
            userId = (m["user_id"] as? Number)?.toLong() ?: 0L,
            avatarUrl = Json.str(m["avatar_url"]),
            authMode = GitHubAuthMode.parse(Json.str(m["auth_mode"])),
            grantedPermissions = Json.strs(m["granted_permissions"]),
            connectedAt = Json.str(m["connected_at"]),
            lastVerifiedAt = Json.str(m["last_verified_at"]),
            healthy = (m["healthy"] as? Boolean) ?: true,
        )
    }
}

data class GitHubProjectPolicy(
    val autoCreatePrivateRepo: Boolean = false,
    val autoCommitCheckpoints: Boolean = true,
    val autoPushSafeCheckpoints: Boolean = false,
    val requireReviewBeforeMerge: Boolean = true,
    val requireArchitectApprovalForArchPr: Boolean = true,
    val requireHumanApprovalForPublicRepo: Boolean = true,
    val requireHumanApprovalForRelease: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "auto_create_private_repo" to autoCreatePrivateRepo,
        "auto_commit_checkpoints" to autoCommitCheckpoints,
        "auto_push_safe_checkpoints" to autoPushSafeCheckpoints,
        "require_review_before_merge" to requireReviewBeforeMerge,
        "require_architect_approval_for_arch_pr" to requireArchitectApprovalForArchPr,
        "require_human_approval_for_public_repo" to requireHumanApprovalForPublicRepo,
        "require_human_approval_for_release" to requireHumanApprovalForRelease,
    )

    companion object {
        fun fromMap(m: Obj): GitHubProjectPolicy = GitHubProjectPolicy(
            autoCreatePrivateRepo = (m["auto_create_private_repo"] as? Boolean) ?: false,
            autoCommitCheckpoints = (m["auto_commit_checkpoints"] as? Boolean) ?: true,
            autoPushSafeCheckpoints = (m["auto_push_safe_checkpoints"] as? Boolean) ?: false,
            requireReviewBeforeMerge = (m["require_review_before_merge"] as? Boolean) ?: true,
            requireArchitectApprovalForArchPr = (m["require_architect_approval_for_arch_pr"] as? Boolean) ?: true,
            requireHumanApprovalForPublicRepo = (m["require_human_approval_for_public_repo"] as? Boolean) ?: true,
            requireHumanApprovalForRelease = (m["require_human_approval_for_release"] as? Boolean) ?: true,
        )
    }
}

data class GitHubRepositoryBinding(
    val schemaVersion: Int = 1,
    val projectId: String,
    val repositoryId: Long = 0L, // Stable numeric GitHub repo ID
    val owner: String = "",
    val repoName: String = "",
    val htmlUrl: String = "",
    val isPrivate: Boolean = true,
    val defaultBranch: String = "main",
    val activeBranch: String = "aiwb/main",
    val lastSyncedLocalSha: String = "",
    val lastSyncedRemoteSha: String = "",
    val syncState: RepoSyncState = RepoSyncState.LOCAL_ONLY,
    val lastError: String = "",
    val policy: GitHubProjectPolicy = GitHubProjectPolicy(),
    val issueBindings: Map<String, Int> = emptyMap(), // taskId -> GitHub issue number
    val prBindings: Map<String, Int> = emptyMap(), // branch -> GitHub PR number
    val queuedOperations: List<OfflineSyncOperation> = emptyList(),
    val updatedAt: String = State.nowUtc(),
) {
    val isBound: Boolean get() = repositoryId > 0L && owner.isNotBlank() && repoName.isNotBlank()
    val fullName: String get() = if (owner.isNotBlank() && repoName.isNotBlank()) "$owner/$repoName" else ""

    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "schema_version" to schemaVersion.toLong(),
            "project_id" to projectId,
            "repository_id" to repositoryId,
            "owner" to owner,
            "repo_name" to repoName,
            "html_url" to htmlUrl,
            "is_private" to isPrivate,
            "default_branch" to defaultBranch,
            "active_branch" to activeBranch,
            "last_synced_local_sha" to lastSyncedLocalSha,
            "last_synced_remote_sha" to lastSyncedRemoteSha,
            "sync_state" to syncState.wire,
            "last_error" to lastError,
            "policy" to policy.toMap(),
            "issue_bindings" to issueBindings.mapValues { it.value.toLong() },
            "pr_bindings" to prBindings.mapValues { it.value.toLong() },
            "queued_operations" to queuedOperations.map { it.toMap() },
            "updated_at" to updatedAt,
        ),
    )

    companion object {
        fun fromJson(raw: String, fallbackProjectId: String): GitHubRepositoryBinding {
            val m = Json.parseObj(raw)
            val issues = LinkedHashMap<String, Int>()
            for ((k, v) in Json.obj(m["issue_bindings"])) issues[k] = Json.int(v)
            val prs = LinkedHashMap<String, Int>()
            for ((k, v) in Json.obj(m["pr_bindings"])) prs[k] = Json.int(v)
            return GitHubRepositoryBinding(
                schemaVersion = Json.int(m["schema_version"]).takeIf { it > 0 } ?: 1,
                projectId = Json.str(m["project_id"]).ifEmpty { fallbackProjectId },
                repositoryId = (m["repository_id"] as? Number)?.toLong() ?: 0L,
                owner = Json.str(m["owner"]),
                repoName = Json.str(m["repo_name"]),
                htmlUrl = Json.str(m["html_url"]),
                isPrivate = (m["is_private"] as? Boolean) ?: true,
                defaultBranch = Json.str(m["default_branch"]).ifEmpty { "main" },
                activeBranch = Json.str(m["active_branch"]).ifEmpty { "aiwb/main" },
                lastSyncedLocalSha = Json.str(m["last_synced_local_sha"]),
                lastSyncedRemoteSha = Json.str(m["last_synced_remote_sha"]),
                syncState = RepoSyncState.parse(Json.str(m["sync_state"])),
                lastError = Json.str(m["last_error"]),
                policy = GitHubProjectPolicy.fromMap(Json.obj(m["policy"])),
                issueBindings = issues,
                prBindings = prs,
                queuedOperations = Json.list(m["queued_operations"]).map { OfflineSyncOperation.fromMap(Json.obj(it)) },
                updatedAt = Json.str(m["updated_at"]),
            )
        }
    }
}

data class OfflineSyncOperation(
    val id: String = "SYNC-${UUID.randomUUID().toString().take(8)}",
    val kind: String, // CREATE_REPO | PUSH_BRANCH | CREATE_ISSUE | CREATE_PR
    val branch: String = "",
    val commitSha: String = "",
    val summary: String = "",
    val createdAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "kind" to kind,
        "branch" to branch,
        "commit_sha" to commitSha,
        "summary" to summary,
        "created_at" to createdAt,
    )

    companion object {
        fun fromMap(m: Obj): OfflineSyncOperation = OfflineSyncOperation(
            id = Json.str(m["id"]),
            kind = Json.str(m["kind"]),
            branch = Json.str(m["branch"]),
            commitSha = Json.str(m["commit_sha"]),
            summary = Json.str(m["summary"]),
            createdAt = Json.str(m["created_at"]),
        )
    }
}

data class GitHubIssueSummary(
    val number: Int,
    val title: String,
    val state: String,
    val htmlUrl: String,
    val labels: List<String> = emptyList(),
)

data class GitHubPullRequestSummary(
    val number: Int,
    val title: String,
    val state: String,
    val draft: Boolean,
    val headBranch: String,
    val headSha: String,
    val baseBranch: String,
    val htmlUrl: String,
    val mergeableState: String = "",
)

data class GitHubReleaseSummary(
    val tagName: String,
    val name: String,
    val prerelease: Boolean,
    val htmlUrl: String,
    val publishedAt: String,
    val assetNames: List<String> = emptyList(),
)

/** OAuth 2.0 Authorization Code with PKCE helper (zero embedded client secrets). */
object GitHubPkceHelper {
    data class PkcePair(val verifier: String, val challenge: String, val state: String)

    private const val BASE64_URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** Pure-Kotlin RFC 4648 URL-safe Base64 without padding (API 24+ and JVM compatible). */
    internal fun encodeBase64UrlNoPad(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            out.append(BASE64_URL_ALPHABET[b0 ushr 2])
            out.append(BASE64_URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) out.append(BASE64_URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (hasB2) out.append(BASE64_URL_ALPHABET[b2 and 0x3F])
            i += 3
        }
        return out.toString()
    }

    fun generate(): PkcePair {
        val rng = SecureRandom()
        val raw = ByteArray(32).also { rng.nextBytes(it) }
        val verifier = encodeBase64UrlNoPad(raw)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = encodeBase64UrlNoPad(digest)
        val state = encodeBase64UrlNoPad(ByteArray(16).also { rng.nextBytes(it) })
        return PkcePair(verifier, challenge, state)
    }

    fun buildAuthorizeUrl(clientId: String, redirectUri: String, pkce: PkcePair): String =
        "https://github.com/login/oauth/authorize?client_id=$clientId&redirect_uri=$redirectUri&code_challenge=${pkce.challenge}&code_challenge_method=S256&state=${pkce.state}"
}

class GitHubBindingStore(private val file: File, private val projectId: String) {
    private val lock: Any get() = fileLockFor(file)

    fun load(): GitHubRepositoryBinding = synchronized(lock) {
        if (!file.isFile) return GitHubRepositoryBinding(projectId = projectId)
        return try {
            GitHubRepositoryBinding.fromJson(file.readText(Charsets.UTF_8), projectId)
        } catch (_: Exception) {
            backupCorrupt(file)
            GitHubRepositoryBinding(projectId = projectId)
        }
    }

    fun update(transform: (GitHubRepositoryBinding) -> GitHubRepositoryBinding): GitHubRepositoryBinding = synchronized(lock) {
        val next = transform(load()).copy(updatedAt = State.nowUtc())
        atomicWrite(file, next.toJson())
        next
    }
}

class GitHubLifecycleClient(
    private val token: String,
    private val transport: (method: String, url: String, headers: Map<String, String>, body: String?) -> Pair<Int, String> = GitHubApi::http,
    private val apiBase: String = "https://api.github.com",
) {
    private fun api(owner: String = "", repo: String = "") = GitHubApi(token, owner, repo, transport, apiBase)

    fun fetchAuthenticatedAccount(authMode: GitHubAuthMode = GitHubAuthMode.FINE_GRAINED_PAT_FALLBACK): GitHubAccountConnection {
        val u = Json.obj(api().call("GET", "/user", absolute = true))
        return GitHubAccountConnection(
            login = Json.str(u["login"]),
            userId = (u["id"] as? Number)?.toLong() ?: 0L,
            avatarUrl = Json.str(u["avatar_url"]),
            authMode = authMode,
            healthy = true,
        )
    }

    /**
     * Idempotent repository creation: checks whether `{owner}/{repoName}` already exists first
     * so retrying after a partial network/push failure never creates duplicate repositories.
     */
    fun createOrBindRepositoryIdempotent(
        projectId: String,
        repoName: String,
        isPrivate: Boolean = true,
        description: String = "Managed by AI Workbench",
        org: String? = null,
    ): GitHubRepositoryBinding {
        val account = fetchAuthenticatedAccount()
        val owner = org?.takeIf { it.isNotBlank() } ?: account.login
        val cleanName = repoName.trim().replace(Regex("[^A-Za-z0-9_.-]+"), "-").trim('-').take(90)
        require(cleanName.isNotEmpty()) { "Repository name required" }

        // 1. Check if repo already exists (idempotency on retry!)
        val existingObj: Obj? = try {
            Json.obj(api(owner, cleanName).call("GET", ""))
        } catch (e: GitHubApi.ApiError) {
            if (e.status == 404) null else throw e
        }

        val repoObj = existingObj ?: run {
            val payload = linkedMapOf<String, Any?>(
                "name" to cleanName,
                "private" to isPrivate,
                "description" to description,
                "auto_init" to true,
            )
            val path = if (!org.isNullOrBlank()) "/orgs/$org/repos" else "/user/repos"
            Json.obj(api().call("POST", path, payload, absolute = true))
        }

        return GitHubRepositoryBinding(
            projectId = projectId,
            repositoryId = (repoObj["id"] as? Number)?.toLong() ?: 0L,
            owner = Json.str(Json.obj(repoObj["owner"])["login"]).ifEmpty { owner },
            repoName = Json.str(repoObj["name"]).ifEmpty { cleanName },
            htmlUrl = Json.str(repoObj["html_url"]),
            isPrivate = (repoObj["private"] as? Boolean) ?: isPrivate,
            defaultBranch = Json.str(repoObj["default_branch"]).ifEmpty { "main" },
            activeBranch = "aiwb/main",
            syncState = RepoSyncState.SYNCED,
        )
    }

    /** Fast-forward atomic push to a non-protected branch via GitHub Git Data API. */
    fun pushBranchFiles(
        binding: GitHubRepositoryBinding,
        branch: String,
        files: Map<String, String>,
        commitMessage: String,
    ): String {
        if (branch in Repo.PROTECTED) throw ModelError("Refusing to push directly to protected branch '$branch'; use a Pull Request.")
        val gh = api(binding.owner, binding.repoName)
        gh.connect(branch)
        return gh.commitFiles(branch, files, commitMessage)
    }

    fun listIssues(binding: GitHubRepositoryBinding): List<GitHubIssueSummary> {
        val raw = Json.list(api(binding.owner, binding.repoName).call("GET", "/issues?state=open&per_page=30"))
        return raw.mapNotNull { item ->
            val obj = Json.obj(item)
            if (obj.containsKey("pull_request")) return@mapNotNull null
            GitHubIssueSummary(
                number = Json.int(obj["number"]),
                title = Json.str(obj["title"]),
                state = Json.str(obj["state"]),
                htmlUrl = Json.str(obj["html_url"]),
                labels = Json.list(obj["labels"]).map { Json.str(Json.obj(it)["name"]) }.filter { it.isNotEmpty() },
            )
        }
    }

    fun createIssue(binding: GitHubRepositoryBinding, title: String, body: String, labels: List<String> = emptyList()): GitHubIssueSummary {
        val payload = linkedMapOf<String, Any?>("title" to title, "body" to body, "labels" to labels)
        val obj = Json.obj(api(binding.owner, binding.repoName).call("POST", "/issues", payload))
        return GitHubIssueSummary(Json.int(obj["number"]), Json.str(obj["title"]), Json.str(obj["state"]), Json.str(obj["html_url"]), labels)
    }

    fun listPullRequests(binding: GitHubRepositoryBinding): List<GitHubPullRequestSummary> {
        val raw = Json.list(api(binding.owner, binding.repoName).call("GET", "/pulls?state=open&per_page=30"))
        return raw.map { item ->
            val obj = Json.obj(item)
            val head = Json.obj(obj["head"])
            val base = Json.obj(obj["base"])
            GitHubPullRequestSummary(
                number = Json.int(obj["number"]),
                title = Json.str(obj["title"]),
                state = Json.str(obj["state"]),
                draft = (obj["draft"] as? Boolean) ?: false,
                headBranch = Json.str(head["ref"]),
                headSha = Json.str(head["sha"]),
                baseBranch = Json.str(base["ref"]),
                htmlUrl = Json.str(obj["html_url"]),
                mergeableState = Json.str(obj["mergeable_state"]),
            )
        }
    }

    fun createPullRequest(
        binding: GitHubRepositoryBinding,
        title: String,
        body: String,
        headBranch: String,
        baseBranch: String = binding.defaultBranch,
        draft: Boolean = false,
    ): GitHubPullRequestSummary {
        val payload = linkedMapOf<String, Any?>(
            "title" to title,
            "body" to body,
            "head" to headBranch,
            "base" to baseBranch,
            "draft" to draft,
        )
        val obj = Json.obj(api(binding.owner, binding.repoName).call("POST", "/pulls", payload))
        val head = Json.obj(obj["head"])
        val base = Json.obj(obj["base"])
        return GitHubPullRequestSummary(
            number = Json.int(obj["number"]),
            title = Json.str(obj["title"]),
            state = Json.str(obj["state"]),
            draft = (obj["draft"] as? Boolean) ?: draft,
            headBranch = Json.str(head["ref"]).ifEmpty { headBranch },
            headSha = Json.str(head["sha"]),
            baseBranch = Json.str(base["ref"]).ifEmpty { baseBranch },
            htmlUrl = Json.str(obj["html_url"]),
        )
    }

    /** Merges a PR only if governance checks pass (Architect review not REJECTED & expected head SHA matches). */
    fun mergePullRequestGoverned(
        binding: GitHubRepositoryBinding,
        prNumber: Int,
        expectedHeadSha: String,
        architectReview: ArchitectureReview?,
        mergeMethod: String = "squash",
    ): Pair<Boolean, String> {
        if (binding.policy.requireArchitectApprovalForArchPr && architectReview != null && architectReview.verdict == ReviewVerdict.REJECTED) {
            return false to "Merge blocked: Chief Architect rejected this PR (${architectReview.blockingConcerns.joinToString("; ")})."
        }
        val payload = linkedMapOf<String, Any?>(
            "sha" to expectedHeadSha,
            "merge_method" to mergeMethod,
        )
        val resp = Json.obj(api(binding.owner, binding.repoName).call("PUT", "/pulls/$prNumber/merge", payload))
        val merged = (resp["merged"] as? Boolean) ?: false
        return merged to Json.str(resp["message"]).ifEmpty { if (merged) "Merged PR #$prNumber" else "Merge declined" }
    }

    fun listReleases(binding: GitHubRepositoryBinding): List<GitHubReleaseSummary> {
        val raw = Json.list(api(binding.owner, binding.repoName).call("GET", "/releases?per_page=15"))
        return raw.map { item ->
            val obj = Json.obj(item)
            GitHubReleaseSummary(
                tagName = Json.str(obj["tag_name"]),
                name = Json.str(obj["name"]).ifEmpty { Json.str(obj["tag_name"]) },
                prerelease = (obj["prerelease"] as? Boolean) ?: false,
                htmlUrl = Json.str(obj["html_url"]),
                publishedAt = Json.str(obj["published_at"]),
                assetNames = Json.list(obj["assets"]).map { Json.str(Json.obj(it)["name"]) },
            )
        }
    }
}
