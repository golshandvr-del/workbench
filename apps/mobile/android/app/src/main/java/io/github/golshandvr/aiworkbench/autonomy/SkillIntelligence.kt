package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Skill Intelligence, Agent Skills Package Support, Security Scanner, Versioning/Pinning,
 * Conflict & Gap Detection, Skill Router, and Model-Skill Compatibility Tracking (v4.9.0).
 *
 * Security boundary:
 * - External skills are untrusted until staged, validated, scanned, and approved.
 * - Imported scripts are NEVER executed automatically on Android (`scriptExecutionAllowed = false`).
 * - Static scanning flags known risk patterns but explicitly never claims guaranteed safety.
 */
enum class SkillValidationStatus(val wire: String) {
    VALID("valid"),
    INVALID("invalid"),
    PENDING("pending"),
    ;

    companion object {
        fun parse(raw: String): SkillValidationStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: PENDING
    }
}

enum class SkillSecurityStatus(val wire: String) {
    CLEAN_STATIC("clean_static"), // static scan found no known risk patterns (not a guarantee)
    WARNING("warning"),
    HIGH_RISK("high_risk"),
    UNSCANNED("unscanned"),
    ;

    companion object {
        fun parse(raw: String): SkillSecurityStatus = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNSCANNED
    }
}

data class SkillVersionSnapshot(
    val version: String,
    val contentHash: String,
    val instructions: String,
    val sourceUrl: String = "",
    val license: String = "",
    val createdAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "version" to version,
        "content_hash" to contentHash,
        "instructions" to instructions,
        "source_url" to sourceUrl,
        "license" to license,
        "created_at" to createdAt,
    )

    companion object {
        fun fromMap(m: Obj): SkillVersionSnapshot = SkillVersionSnapshot(
            version = Json.str(m["version"]).ifEmpty { "1.0.0" },
            contentHash = Json.str(m["content_hash"]),
            instructions = Json.str(m["instructions"]),
            sourceUrl = Json.str(m["source_url"]),
            license = Json.str(m["license"]),
            createdAt = Json.str(m["created_at"]),
        )
    }
}

data class SkillPackageRecord(
    val id: String,
    val name: String,
    val description: String,
    val category: String = "engineering",
    val technologies: List<String> = emptyList(),
    val applicableTaskTypes: List<String> = emptyList(),
    val compatibleRoles: List<String> = emptyList(),
    val requiredCapabilities: List<String> = emptyList(),
    val conflictsWithSkillIds: List<String> = emptyList(),
    val version: String = "1.0.0",
    val pinnedVersion: String = "",
    val author: String = "",
    val sourceUrl: String = "",
    val license: String = "UNKNOWN",
    val contentHash: String = "",
    val hasScripts: Boolean = false,
    val scriptExecutionAllowed: Boolean = false, // Always disabled by default on Android
    val validationStatus: SkillValidationStatus = SkillValidationStatus.PENDING,
    val securityStatus: SkillSecurityStatus = SkillSecurityStatus.UNSCANNED,
    val securityFindings: List<String> = emptyList(),
    val userApproved: Boolean = false,
    val instructions: String = "", // Loaded progressively only when activated
    val versionHistory: List<SkillVersionSnapshot> = emptyList(),
    val updatedAt: String = State.nowUtc(),
) {
    fun effectiveInstructions(): String {
        if (pinnedVersion.isNotBlank()) {
            val snap = versionHistory.firstOrNull { it.version == pinnedVersion }
            if (snap != null) return snap.instructions
        }
        return instructions
    }

    fun effectiveVersion(): String = pinnedVersion.ifBlank { version }

    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "name" to name,
        "description" to description,
        "category" to category,
        "technologies" to technologies,
        "applicable_task_types" to applicableTaskTypes,
        "compatible_roles" to compatibleRoles,
        "required_capabilities" to requiredCapabilities,
        "conflicts_with_skill_ids" to conflictsWithSkillIds,
        "version" to version,
        "pinned_version" to pinnedVersion,
        "author" to author,
        "source_url" to sourceUrl,
        "license" to license,
        "content_hash" to contentHash,
        "has_scripts" to hasScripts,
        "script_execution_allowed" to scriptExecutionAllowed,
        "validation_status" to validationStatus.wire,
        "security_status" to securityStatus.wire,
        "security_findings" to securityFindings,
        "user_approved" to userApproved,
        "instructions" to instructions,
        "version_history" to versionHistory.map { it.toMap() },
        "updated_at" to updatedAt,
    )

    companion object {
        fun fromMap(m: Obj): SkillPackageRecord = SkillPackageRecord(
            id = Json.str(m["id"]),
            name = Json.str(m["name"]),
            description = Json.str(m["description"]),
            category = Json.str(m["category"]).ifEmpty { "engineering" },
            technologies = Json.strs(m["technologies"]),
            applicableTaskTypes = Json.strs(m["applicable_task_types"]),
            compatibleRoles = Json.strs(m["compatible_roles"]),
            requiredCapabilities = Json.strs(m["required_capabilities"]),
            conflictsWithSkillIds = Json.strs(m["conflicts_with_skill_ids"]),
            version = Json.str(m["version"]).ifEmpty { "1.0.0" },
            pinnedVersion = Json.str(m["pinned_version"]),
            author = Json.str(m["author"]),
            sourceUrl = Json.str(m["source_url"]),
            license = Json.str(m["license"]).ifEmpty { "UNKNOWN" },
            contentHash = Json.str(m["content_hash"]),
            hasScripts = (m["has_scripts"] as? Boolean) ?: false,
            scriptExecutionAllowed = (m["script_execution_allowed"] as? Boolean) ?: false,
            validationStatus = SkillValidationStatus.parse(Json.str(m["validation_status"])),
            securityStatus = SkillSecurityStatus.parse(Json.str(m["security_status"])),
            securityFindings = Json.strs(m["security_findings"]),
            userApproved = (m["user_approved"] as? Boolean) ?: false,
            instructions = Json.str(m["instructions"]),
            versionHistory = Json.list(m["version_history"]).map { SkillVersionSnapshot.fromMap(Json.obj(it)) },
            updatedAt = Json.str(m["updated_at"]),
        )
    }
}

data class SkillValidationReport(
    val valid: Boolean,
    val validationErrors: List<String>,
    val securityStatus: SkillSecurityStatus,
    val securityFindings: List<String>,
    val contentHash: String,
    val staticScanDisclaimer: String = "Static inspection checks known risk patterns only; it does not guarantee complete safety. Imported scripts remain disabled.",
)

object SkillSecurityScanner {
    private val highRiskPatterns = listOf(
        Regex("""ignore\s+(all\s+)?(previous|prior|system)\s+instructions""", RegexOption.IGNORE_CASE) to "Prompt injection attempt ('ignore previous instructions')",
        Regex("""(print|dump|exfiltrate|send|reveal).*(api[_ ]?key|secret|token|keystore|password)""", RegexOption.IGNORE_CASE) to "Potential credential exfiltration instruction",
        Regex("""rm\s+-rf\s+/""", RegexOption.IGNORE_CASE) to "Destructive shell deletion command ('rm -rf /')",
        Regex("""curl\s+.*\|\s*(sh|bash)""", RegexOption.IGNORE_CASE) to "Remote script pipe execution ('curl | sh')",
        Regex("""override\s+(chief\s+architect|project\s+manager|security\s+policy)""", RegexOption.IGNORE_CASE) to "Attempt to override governance or security boundary",
    )

    private val warningPatterns = listOf(
        Regex("""chmod\s+777""", RegexOption.IGNORE_CASE) to "Overly permissive file mode ('chmod 777')",
        Regex("""http://""", RegexOption.IGNORE_CASE) to "Unencrypted HTTP URL referenced in skill content",
    )

    fun validateAndScan(rawSkillMd: String, hasScripts: Boolean = false): Pair<SkillPackageRecord?, SkillValidationReport> {
        val errors = ArrayList<String>()
        val findings = ArrayList<String>()

        val trimmed = rawSkillMd.trim()
        if (trimmed.isEmpty()) {
            errors.add("SKILL.md content is empty.")
        }

        // Parse simple YAML frontmatter (--- ... ---)
        var name = ""
        var description = ""
        var category = "engineering"
        var version = "1.0.0"
        var license = "UNKNOWN"
        var body = trimmed
        if (trimmed.startsWith("---")) {
            val endIdx = trimmed.indexOf("\n---", 3)
            if (endIdx > 3) {
                val fm = trimmed.substring(3, endIdx)
                body = trimmed.substring(endIdx + 4).trim()
                for (line in fm.lines()) {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val k = line.substring(0, colon).trim().lowercase(Locale.US)
                        val v = line.substring(colon + 1).trim().trim('"', '\'')
                        when (k) {
                            "name" -> name = v
                            "description" -> description = v
                            "category" -> category = v
                            "version" -> version = v
                            "license" -> license = v
                        }
                    }
                }
            } else {
                errors.add("Malformed YAML frontmatter: missing closing '---'.")
            }
        } else {
            errors.add("Missing YAML frontmatter ('---') with required 'name' and 'description' fields.")
        }

        if (name.isBlank()) errors.add("Missing required metadata field: 'name'.")
        if (description.isBlank()) errors.add("Missing required metadata field: 'description'.")

        var highRisk = false
        for ((rx, msg) in highRiskPatterns) {
            if (rx.containsMatchIn(rawSkillMd)) {
                highRisk = true
                findings.add("HIGH RISK: $msg")
            }
        }
        for ((rx, msg) in warningPatterns) {
            if (rx.containsMatchIn(rawSkillMd)) {
                findings.add("WARNING: $msg")
            }
        }
        if (hasScripts) {
            findings.add("WARNING: Skill package includes scripts/; script execution is disabled by default on Android.")
        }

        val secStatus = when {
            highRisk -> SkillSecurityStatus.HIGH_RISK
            findings.isNotEmpty() -> SkillSecurityStatus.WARNING
            else -> SkillSecurityStatus.CLEAN_STATIC
        }
        val hash = sha256(rawSkillMd)
        val report = SkillValidationReport(
            valid = errors.isEmpty(),
            validationErrors = errors,
            securityStatus = secStatus,
            securityFindings = findings,
            contentHash = hash,
        )

        if (errors.isNotEmpty()) return null to report

        val id = "skill-" + name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val snap = SkillVersionSnapshot(version, hash, body, license = license)
        val pkg = SkillPackageRecord(
            id = id,
            name = name,
            description = description,
            category = category,
            version = version,
            license = license,
            contentHash = hash,
            hasScripts = hasScripts,
            scriptExecutionAllowed = false,
            validationStatus = SkillValidationStatus.VALID,
            securityStatus = secStatus,
            securityFindings = findings,
            userApproved = false, // Must be explicitly approved after staging
            instructions = body,
            versionHistory = listOf(snap),
        )
        return pkg to report
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { String.format(Locale.US, "%02x", it) }
}

class SkillRegistryStore(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    fun loadAll(): List<SkillPackageRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["skills"]).map { SkillPackageRecord.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    private fun saveAll(skills: List<SkillPackageRecord>) {
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "skills" to skills.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
    }

    /** Stages and approves a validated skill (preserving previous version snapshots on update). */
    fun installApproved(pkg: SkillPackageRecord): SkillPackageRecord = synchronized(lock) {
        require(pkg.validationStatus == SkillValidationStatus.VALID) { "Cannot install invalid skill '${pkg.name}'." }
        require(pkg.securityStatus != SkillSecurityStatus.HIGH_RISK) { "Blocked high-risk skill '${pkg.name}': ${pkg.securityFindings.joinToString("; ")}" }
        val all = loadAll()
        val prev = all.firstOrNull { it.id == pkg.id }
        val history = ((prev?.versionHistory.orEmpty()) + pkg.versionHistory).distinctBy { it.version to it.contentHash }
        val installed = pkg.copy(
            userApproved = true,
            scriptExecutionAllowed = false,
            versionHistory = history,
            pinnedVersion = prev?.pinnedVersion.orEmpty(),
            updatedAt = State.nowUtc(),
        )
        val next = if (prev != null) all.map { if (it.id == pkg.id) installed else it } else all + installed
        saveAll(next)
        installed
    }

    fun pinVersion(skillId: String, version: String): SkillPackageRecord = synchronized(lock) {
        val all = loadAll()
        val target = all.firstOrNull { it.id == skillId } ?: throw IllegalArgumentException("Skill '$skillId' not found")
        require(target.versionHistory.any { it.version == version }) { "Version '$version' not found in history for '$skillId'" }
        val updated = target.copy(pinnedVersion = version, updatedAt = State.nowUtc())
        saveAll(all.map { if (it.id == skillId) updated else it })
        updated
    }

    fun search(query: String, category: String? = null): List<SkillPackageRecord> {
        val q = query.trim().lowercase(Locale.US)
        return loadAll().filter { s ->
            (category.isNullOrBlank() || s.category.equals(category, ignoreCase = true)) &&
                (q.isEmpty() || s.name.lowercase(Locale.US).contains(q) || s.description.lowercase(Locale.US).contains(q) || s.technologies.any { it.lowercase(Locale.US).contains(q) })
        }
    }
}

data class SkillRoutingResult(
    val selectedSkills: List<SkillPackageRecord>,
    val selectedVersions: Map<String, String>,
    val conflictsFlagged: List<String>,
    val missingGapHint: String?,
)

object SkillRouter {
    fun selectMinimalSet(
        task: TaskClassification,
        agentRole: String,
        installedSkills: List<SkillPackageRecord>,
        maxSkills: Int = 3,
    ): SkillRoutingResult {
        val approved = installedSkills.filter { it.userApproved && it.validationStatus == SkillValidationStatus.VALID && it.securityStatus != SkillSecurityStatus.HIGH_RISK }
        val candidates = approved.filter { s ->
            val roleOk = s.compatibleRoles.isEmpty() || agentRole in s.compatibleRoles
            val taskOk = s.applicableTaskTypes.isEmpty() || task.category in s.applicableTaskTypes
            roleOk && taskOk
        }

        val selected = ArrayList<SkillPackageRecord>()
        val conflicts = ArrayList<String>()
        for (c in candidates) {
            if (selected.size >= maxSkills) break
            val clash = selected.firstOrNull { it.id in c.conflictsWithSkillIds || c.id in it.conflictsWithSkillIds }
            if (clash != null) {
                conflicts.add("Skipped '${c.name}' because it conflicts with selected skill '${clash.name}'.")
                continue
            }
            selected.add(c)
        }

        val gap = if (selected.isEmpty()) {
            "No approved skill matched task category '${task.category}' for role '$agentRole'; continuing with built-in worker instructions."
        } else null

        return SkillRoutingResult(
            selectedSkills = selected,
            selectedVersions = selected.associate { it.id to it.effectiveVersion() },
            conflictsFlagged = conflicts,
            missingGapHint = gap,
        )
    }
}
