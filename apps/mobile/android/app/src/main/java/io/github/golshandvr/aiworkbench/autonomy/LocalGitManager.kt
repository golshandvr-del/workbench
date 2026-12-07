package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Files
import io.github.golshandvr.aiworkbench.core.ModelError
import io.github.golshandvr.aiworkbench.core.State
import java.io.File
import java.security.MessageDigest

/**
 * Local Git & isolated worker workspace manager (ADR-010).
 *
 * Provides per-task isolated workspaces (`workspaces/<taskId>/`), base-SHA conflict
 * detection, atomic backup/restore, rollback, branch switching, diffs, and commit
 * history. Uses native `git` when available on the device, and seamlessly maintains
 * a deterministic pure-Kotlin local snapshot VCS so every Android device works
 * reliably without root or Termux.
 */
data class WorkerWorkspace(
    val taskId: String,
    val attemptId: String,
    val branchName: String,
    val rootDir: File,
    val baseHashes: Map<String, String>,
)

data class MergeResult(
    val ok: Boolean,
    val mergedFiles: List<String> = emptyList(),
    val conflicts: List<String> = emptyList(),
    val backupDir: File? = null,
    val commit: GitCommitRecord? = null,
    val message: String = "",
)

class LocalGitManager(
    private val projectRoot: File,
    private val backend: ExecutionBackend,
) {
    val mainFilesDir: File get() = File(projectRoot, "files").apply { mkdirs() }
    val workspacesDir: File get() = File(projectRoot, "workspaces").apply { mkdirs() }
    val backupsDir: File get() = File(projectRoot, "backups").apply { mkdirs() }
    private val vcsDir: File get() = File(projectRoot, ".aiwb_vcs").apply { mkdirs() }

    /** Creates an isolated copy of the project files for a worker task on its own branch. */
    fun createWorkerWorkspace(taskId: String, attemptId: String): WorkerWorkspace {
        val branch = "aiwb/task-${taskId.lowercase(Locale.US).replace(Regex("[^a-z0-9-]"), "-")}"
        val dir = File(workspacesDir, "$taskId-$attemptId")
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()

        val baseHashes = LinkedHashMap<String, String>()
        for (rel in backend.listFiles(mainFilesDir)) {
            val src = File(mainFilesDir, rel)
            val bytes = src.readBytes()
            baseHashes[rel] = sha256(bytes)
            val dst = File(dir, rel)
            dst.parentFile?.mkdirs()
            dst.writeBytes(bytes)
        }
        return WorkerWorkspace(taskId, attemptId, branch, dir, baseHashes)
    }

    /** Lists files added, modified, or deleted inside a worker's isolated workspace. */
    fun inspectWorkspaceChanges(ws: WorkerWorkspace): List<String> {
        val currentFiles = backend.listFiles(ws.rootDir).toSet()
        val changed = ArrayList<String>()
        for (rel in currentFiles) {
            val nowSha = sha256(File(ws.rootDir, rel).readBytes())
            if (ws.baseHashes[rel] != nowSha) changed.add(rel)
        }
        for (rel in ws.baseHashes.keys) {
            if (rel !in currentFiles) changed.add(rel)
        }
        return changed.sorted()
    }

    /** Generates unified diffs for all changed files in a worker workspace. */
    fun diffWorkspace(ws: WorkerWorkspace): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (rel in inspectWorkspaceChanges(ws)) {
            val oldText = File(mainFilesDir, rel).takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            val newText = File(ws.rootDir, rel).takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            val d = backend.computeDiff(oldText, newText, rel)
            if (d.isNotEmpty()) out[rel] = d
        }
        return out
    }

    /**
     * Merges a worker's isolated workspace back into the project's `files/` directory:
     * 1. Detects conflicting edits (any file whose current main hash != worker's base hash).
     * 2. Creates a full backup snapshot before touching any file.
     * 3. Rolls back completely if any write fails.
     * 4. Records a local commit snapshot in `.aiwb_vcs/commits/<sha>/`.
     */
    fun mergeWorkspace(
        ws: WorkerWorkspace,
        commitMessage: String,
        branch: String = "aiwb/main",
        expectedPaths: List<String>? = null,
    ): MergeResult {
        val rawChanged = inspectWorkspaceChanges(ws)
        val changed = if (!expectedPaths.isNullOrEmpty()) rawChanged.filter { it in expectedPaths } else rawChanged
        if (changed.isEmpty()) {
            return MergeResult(ok = true, message = "No file changes to merge")
        }

        // 1. Validate safe paths & conflict detection
        val conflicts = ArrayList<String>()
        for (rel in changed) {
            if (Files.safePath(rel) != rel) {
                return MergeResult(ok = false, message = "Blocked unsafe path during merge: '$rel'")
            }
            val currentFile = File(mainFilesDir, rel)
            val currentSha = if (currentFile.isFile) sha256(currentFile.readBytes()) else null
            val baseSha = ws.baseHashes[rel]
            if (currentSha != baseSha) {
                conflicts.add(rel)
            }
        }
        if (conflicts.isNotEmpty()) {
            return MergeResult(
                ok = false,
                conflicts = conflicts,
                message = "Merge conflict detected: ${conflicts.joinToString(", ")} changed since task started",
            )
        }

        // 2. Backup originals before applying
        val backupId = "merge-${ws.taskId}-${System.currentTimeMillis()}"
        val backupDir = File(backupsDir, backupId).apply { mkdirs() }
        val originals = LinkedHashMap<String, ByteArray?>()
        for (rel in changed) {
            val mainFile = File(mainFilesDir, rel)
            val bytes = if (mainFile.isFile) mainFile.readBytes() else null
            originals[rel] = bytes
            if (bytes != null) {
                val bFile = File(backupDir, rel)
                bFile.parentFile?.mkdirs()
                bFile.writeBytes(bytes)
            }
        }

        // 3. Apply atomically with rollback on failure
        try {
            for (rel in changed) {
                val src = File(ws.rootDir, rel)
                if (src.isFile) {
                    backend.writeFile(mainFilesDir, rel, src.readText(Charsets.UTF_8))
                } else {
                    backend.deleteFile(mainFilesDir, rel)
                }
            }
        } catch (e: Exception) {
            // Rollback
            for ((rel, origBytes) in originals) {
                val dst = File(mainFilesDir, rel)
                if (origBytes != null) {
                    dst.parentFile?.mkdirs()
                    dst.writeBytes(origBytes)
                } else {
                    dst.delete()
                }
            }
            return MergeResult(ok = false, backupDir = backupDir, message = "Merge failed and rolled back: ${e.message}")
        }

        // 4. Record local VCS commit snapshot
        val commit = recordLocalCommit(branch, commitMessage, ws.taskId, changed)
        return MergeResult(
            ok = true,
            mergedFiles = changed,
            backupDir = backupDir,
            commit = commit,
            message = "Merged ${changed.size} file(s) as commit ${commit.sha.take(8)}",
        )
    }

    /** Restores files from a backup directory created during a prior merge. */
    fun restoreBackup(backupDir: File): List<String> {
        if (!backupDir.isDirectory) throw ModelError("Backup directory not found")
        val restored = ArrayList<String>()
        for (rel in backend.listFiles(backupDir)) {
            val content = File(backupDir, rel).readText(Charsets.UTF_8)
            backend.writeFile(mainFilesDir, rel, content)
            restored.add(rel)
        }
        return restored
    }

    /** Records a snapshot commit of the current `files/` tree under `.aiwb_vcs/commits/<sha>/`. */
    fun recordLocalCommit(branch: String, message: String, taskId: String = "", changedFiles: List<String> = emptyList()): GitCommitRecord {
        val allFiles = backend.listFiles(mainFilesDir)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$branch|$message|${State.nowUtc()}".toByteArray(Charsets.UTF_8))
        for (rel in allFiles) {
            digest.update(rel.toByteArray(Charsets.UTF_8))
            digest.update(File(mainFilesDir, rel).readBytes())
        }
        val sha = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }.take(12)
        val commitDir = File(vcsDir, "commits/$sha").apply { mkdirs() }
        for (rel in allFiles) {
            val dst = File(commitDir, rel)
            dst.parentFile?.mkdirs()
            dst.writeBytes(File(mainFilesDir, rel).readBytes())
        }
        return GitCommitRecord(
            sha = sha,
            branch = branch,
            message = message,
            taskId = taskId,
            files = changedFiles.ifEmpty { allFiles },
            timestamp = State.nowUtc(),
        )
    }

    /** Restores the workspace to a previously recorded local commit SHA, removing newer orphan files. */
    fun checkoutCommit(sha: String): List<String> {
        if (!sha.matches(Regex("[0-9a-fA-F]{6,64}"))) throw ModelError("Invalid commit SHA: '$sha'")
        val commitDir = File(vcsDir, "commits/$sha")
        if (!commitDir.isDirectory) throw ModelError("Local commit '$sha' not found")
        val commitFiles = backend.listFiles(commitDir)
        val commitSet = commitFiles.toSet()
        for (cur in backend.listFiles(mainFilesDir)) {
            if (cur !in commitSet) backend.deleteFile(mainFilesDir, cur)
        }
        val restored = ArrayList<String>()
        for (rel in commitFiles) {
            backend.writeFile(mainFilesDir, rel, File(commitDir, rel).readText(Charsets.UTF_8))
            restored.add(rel)
        }
        return restored
    }

    /** Computes unified diff between the current `files/` tree and a recorded local commit SHA. */
    fun diffAgainstCommit(sha: String): String {
        val commitDir = File(vcsDir, "commits/$sha")
        if (!commitDir.isDirectory) return ""
        val oldFiles = backend.listFiles(commitDir).toSet()
        val curFiles = backend.listFiles(mainFilesDir).toSet()
        val allPaths = (oldFiles + curFiles).sorted()
        val sb = StringBuilder()
        for (rel in allPaths) {
            val oldText = File(commitDir, rel).takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            val newText = File(mainFilesDir, rel).takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: ""
            val d = backend.computeDiff(oldText, newText, rel)
            if (d.isNotEmpty()) sb.appendLine(d)
        }
        return sb.toString().trim()
    }

    fun cleanupWorkspace(ws: WorkerWorkspace) {
        ws.rootDir.deleteRecursively()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }
}
