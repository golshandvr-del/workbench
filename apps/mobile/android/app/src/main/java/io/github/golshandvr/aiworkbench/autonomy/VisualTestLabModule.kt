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
 * Optional Android Visual Test Lab Module, Declarative Module Manager (Install/Update/Rollback/Uninstall),
 * Android Emulator Test Profiles, Structured Screenshot Provenance, Vision Review, Baselines,
 * and Human-Assisted Device Testing Fallback (v5.0.0, ADR-011).
 *
 * Security boundary:
 * - Modules are strictly declarative (manifests, profiles, workflow templates, schemas).
 * - NEVER dynamically loads or executes DEX, JAR, native .so, or shell scripts inside Workbench.
 */
data class WorkbenchModuleManifest(
    val moduleId: String,
    val displayName: String,
    val version: String,
    val minWorkbenchVersion: String,
    val description: String,
    val requiredPermissions: List<String> = emptyList(),
    val workflowTemplate: String = "visual-test-android.yml",
    val packageSha256: String,
    val declarativeOnly: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "module_id" to moduleId,
        "display_name" to displayName,
        "version" to version,
        "min_workbench_version" to minWorkbenchVersion,
        "description" to description,
        "required_permissions" to requiredPermissions,
        "workflow_template" to workflowTemplate,
        "package_sha256" to packageSha256,
        "declarative_only" to declarativeOnly,
    )

    companion object {
        fun fromMap(m: Obj): WorkbenchModuleManifest = WorkbenchModuleManifest(
            moduleId = Json.str(m["module_id"]),
            displayName = Json.str(m["display_name"]),
            version = Json.str(m["version"]),
            minWorkbenchVersion = Json.str(m["min_workbench_version"]).ifEmpty { "5.0.0" },
            description = Json.str(m["description"]),
            requiredPermissions = Json.strs(m["required_permissions"]),
            workflowTemplate = Json.str(m["workflow_template"]),
            packageSha256 = Json.str(m["package_sha256"]),
            declarativeOnly = (m["declarative_only"] as? Boolean) ?: true,
        )
    }
}

data class InstalledModuleRecord(
    val manifest: WorkbenchModuleManifest,
    val enabled: Boolean = true,
    val installedAt: String = State.nowUtc(),
    val previousManifest: WorkbenchModuleManifest? = null, // Enables instant rollback
    val healthCheckPassed: Boolean = true,
) {
    fun toMap(): Obj = linkedMapOf(
        "manifest" to manifest.toMap(),
        "enabled" to enabled,
        "installed_at" to installedAt,
        "previous_manifest" to previousManifest?.toMap(),
        "health_check_passed" to healthCheckPassed,
    )

    companion object {
        fun fromMap(m: Obj): InstalledModuleRecord {
            val prev = m["previous_manifest"] as? Map<*, *>
            return InstalledModuleRecord(
                manifest = WorkbenchModuleManifest.fromMap(Json.obj(m["manifest"])),
                enabled = (m["enabled"] as? Boolean) ?: true,
                installedAt = Json.str(m["installed_at"]),
                previousManifest = prev?.let { WorkbenchModuleManifest.fromMap(Json.obj(it)) },
                healthCheckPassed = (m["health_check_passed"] as? Boolean) ?: true,
            )
        }
    }
}

class OptionalModuleManager(private val file: File) {
    private val lock: Any get() = fileLockFor(file)

    companion object {
        const val VISUAL_TEST_LAB_ID = "android-visual-test-lab"

        fun builtInVisualTestLabManifest(version: String = "1.0.0"): WorkbenchModuleManifest {
            val canonicalPayload = "$VISUAL_TEST_LAB_ID:$version:visual-test-android.yml:declarative"
            val hash = MessageDigest.getInstance("SHA-256").digest(canonicalPayload.toByteArray(Charsets.UTF_8))
                .joinToString("") { String.format(Locale.US, "%02x", it) }
            return WorkbenchModuleManifest(
                moduleId = VISUAL_TEST_LAB_ID,
                displayName = "Android Visual Test Lab",
                version = version,
                minWorkbenchVersion = "5.0.0",
                description = "Optional declarative module for remote GitHub Actions Android Emulator UI testing, screenshot capture, Vision AI layout review, and visual baselines.",
                requiredPermissions = listOf("GitHub Actions: write (dispatch emulator workflow)", "GitHub Actions: read (download screenshot artifacts)"),
                workflowTemplate = "visual-test-android.yml",
                packageSha256 = hash,
                declarativeOnly = true,
            )
        }
    }

    fun loadAll(): List<InstalledModuleRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return try {
            val m = Json.parseObj(file.readText(Charsets.UTF_8))
            Json.list(m["modules"]).map { InstalledModuleRecord.fromMap(Json.obj(it)) }
        } catch (_: Exception) {
            backupCorrupt(file)
            emptyList()
        }
    }

    private fun saveAll(list: List<InstalledModuleRecord>) {
        val json = StrictJson.stringify(
            linkedMapOf<String, Any?>(
                "schema_version" to 1L,
                "modules" to list.map { it.toMap() },
            ),
        )
        atomicWrite(file, json)
    }

    fun isInstalledAndEnabled(moduleId: String): Boolean =
        loadAll().any { it.manifest.moduleId == moduleId && it.enabled && it.healthCheckPassed }

    /**
     * Installs or updates a declarative module after validating SHA-256 and rejecting executable payloads.
     * Preserves [previousManifest] for rollback; rolls back automatically if [activationCheck] fails.
     */
    fun installOrUpdate(
        manifest: WorkbenchModuleManifest,
        expectedSha256: String,
        activationCheck: () -> Boolean = { true },
    ): Pair<Boolean, String> = synchronized(lock) {
        if (!manifest.declarativeOnly) {
            return false to "Security policy rejected non-declarative executable module '${manifest.moduleId}'."
        }
        if (manifest.packageSha256 != expectedSha256) {
            return false to "SHA-256 verification failed for '${manifest.moduleId}'."
        }
        val all = loadAll()
        val existing = all.firstOrNull { it.manifest.moduleId == manifest.moduleId }
        if (!activationCheck()) {
            return false to "Activation health check failed for ${manifest.displayName} v${manifest.version}; previous state preserved."
        }
        val record = InstalledModuleRecord(
            manifest = manifest,
            enabled = true,
            previousManifest = existing?.manifest,
            healthCheckPassed = true,
        )
        val next = if (existing != null) all.map { if (it.manifest.moduleId == manifest.moduleId) record else it } else all + record
        saveAll(next)
        true to "Installed and verified ${manifest.displayName} v${manifest.version}."
    }

    fun rollback(moduleId: String): Pair<Boolean, String> = synchronized(lock) {
        val all = loadAll()
        val cur = all.firstOrNull { it.manifest.moduleId == moduleId } ?: return false to "Module not installed."
        val prev = cur.previousManifest ?: return false to "No previous version available to roll back."
        val restored = cur.copy(manifest = prev, previousManifest = null, enabled = true, healthCheckPassed = true)
        saveAll(all.map { if (it.manifest.moduleId == moduleId) restored else it })
        true to "Rolled back ${prev.displayName} to v${prev.version}."
    }

    fun uninstall(moduleId: String): Boolean = synchronized(lock) {
        val all = loadAll()
        val next = all.filterNot { it.manifest.moduleId == moduleId }
        saveAll(next)
        next.size < all.size
    }
}

// --- Android Test Profiles, Structured Screenshot Provenance & Visual Review ---

data class AndroidTestProfile(
    val id: String,
    val label: String,
    val apiLevel: Int,
    val deviceProfile: String,
    val resolution: String,
    val densityDpi: Int,
    val theme: String = "midnight",
    val locale: String = "en-US",
    val fontScale: Float = 1.0f,
)

object AndroidTestProfiles {
    val PREDEFINED: List<AndroidTestProfile> = listOf(
        AndroidTestProfile("compact-api29", "Compact Phone (Android 10 / API 29)", 29, "pixel_4", "1080x2280", 440, "midnight"),
        AndroidTestProfile("standard-api34", "Standard Phone (Android 14 / API 34)", 34, "pixel_7", "1080x2400", 420, "midnight"),
        AndroidTestProfile("large-api35-daylight", "Large Phone Daylight (Android 15 / API 35)", 35, "pixel_8_pro", "1344x2992", 480, "daylight"),
    )
}

data class ScreenshotRecord(
    val id: String = "SCR-${UUID.randomUUID().toString().take(8)}",
    val projectId: String,
    val missionId: String,
    val taskId: String = "",
    val commitSha: String,
    val apkSha256: String,
    val buildRunId: Long = 0L,
    val testRunId: Long = 0L,
    val scenarioId: String,
    val stepId: String,
    val apiLevel: Int,
    val deviceProfile: String,
    val theme: String = "midnight",
    val screenshotPath: String,
    val screenshotSha256: String,
    val isEmulator: Boolean = true, // Never falsely label emulator coverage as physical-device validation
    val capturedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "project_id" to projectId,
        "mission_id" to missionId,
        "task_id" to taskId,
        "commit_sha" to commitSha,
        "apk_sha256" to apkSha256,
        "build_run_id" to buildRunId,
        "test_run_id" to testRunId,
        "scenario_id" to scenarioId,
        "step_id" to stepId,
        "api_level" to apiLevel.toLong(),
        "device_profile" to deviceProfile,
        "theme" to theme,
        "screenshot_path" to screenshotPath,
        "screenshot_sha256" to screenshotSha256,
        "is_emulator" to isEmulator,
        "captured_at" to capturedAt,
    )

    companion object {
        fun fromMap(m: Obj): ScreenshotRecord = ScreenshotRecord(
            id = Json.str(m["id"]),
            projectId = Json.str(m["project_id"]),
            missionId = Json.str(m["mission_id"]),
            taskId = Json.str(m["task_id"]),
            commitSha = Json.str(m["commit_sha"]),
            apkSha256 = Json.str(m["apk_sha256"]),
            buildRunId = (m["build_run_id"] as? Number)?.toLong() ?: 0L,
            testRunId = (m["test_run_id"] as? Number)?.toLong() ?: 0L,
            scenarioId = Json.str(m["scenario_id"]),
            stepId = Json.str(m["step_id"]),
            apiLevel = Json.int(m["api_level"]),
            deviceProfile = Json.str(m["device_profile"]),
            theme = Json.str(m["theme"]).ifEmpty { "midnight" },
            screenshotPath = Json.str(m["screenshot_path"]),
            screenshotSha256 = Json.str(m["screenshot_sha256"]),
            isEmulator = (m["is_emulator"] as? Boolean) ?: true,
            capturedAt = Json.str(m["captured_at"]),
        )
    }
}

data class VisualReviewFinding(
    val screenshotId: String,
    val dimension: String, // visual_hierarchy | spacing | typography | contrast | alignment | overflow | accessibility ...
    val severity: ProblemSeverity,
    val region: String,
    val observedProblem: String,
    val expectedCriterion: String,
    val recommendedCorrection: String,
    val confidence: KnowledgeConfidence = KnowledgeConfidence.MEDIUM,
    val requiresHumanReview: Boolean = false,
)

data class VisualBaseline(
    val scenarioId: String,
    val stepId: String,
    val deviceProfile: String,
    val approvedScreenshotSha256: String,
    val approvedCommitSha: String,
    val approvedByRole: String,
    val approvedAt: String = State.nowUtc(),
)

object VisualReviewCoordinator {
    /**
     * Ensures Vision review only runs on an explicitly VISION_INPUT-capable model;
     * otherwise falls back honestly to human review rather than pretending a text model saw the image.
     */
    fun selectVisionReviewer(
        config: GlobalAutonomyConfig,
        capabilities: List<ModelCapabilityProfile>,
    ): Pair<ProviderConnection, ModelProfile>? =
        CapabilityRouter.selectForCapability(config, capabilities, CapabilityKey.VISION_INPUT, requireExplicitSupport = true).firstOrNull()

    /**
     * Creates a structured Human-Assisted Screenshot & Device Testing request bound to an exact APK & commit SHA.
     */
    fun createHumanDeviceTestRequest(
        projectId: String,
        missionId: String,
        commitSha: String,
        apkSha256: String,
        apkDownloadUrl: String,
        navigationSteps: String,
        expectedUiState: String,
        reasonAutomatedUnavailable: String,
    ): HumanAssistanceRequest = HumanAssistanceRequest(
        projectId = projectId,
        missionId = missionId,
        category = AssistanceCategory.OTHER,
        priority = AssistancePriority.P1,
        title = "Device screenshot needed (commit ${commitSha.take(8)})",
        description = "Automated emulator testing could not verify this scenario ($reasonAutomatedUnavailable). Expected UI: $expectedUiState",
        preparedInstructions = "1. Download test APK: $apkDownloadUrl (SHA-256: ${apkSha256.take(16)}…)\n2. Steps: $navigationSteps\n3. Capture screenshot and attach it to this request.",
        canContinueWithoutResponse = true,
        suggestedFallback = "Continue non-UI tasks until device screenshot is uploaded.",
        expectedImpactOfDelay = "Visual verification remains unverified until screenshot is attached.",
        targetAssetPath = "visual-tests/${commitSha.take(8)}/device_capture.png",
        requiredFormat = "PNG",
    )

    /** Verifies a human-submitted screenshot matches the expected build identity before linking it. */
    fun verifyHumanScreenshotSubmission(
        expectedCommitSha: String,
        expectedApkSha256: String,
        submittedCommitSha: String,
        submittedApkSha256: String,
    ): Pair<Boolean, String> {
        if (expectedCommitSha.isNotBlank() && submittedCommitSha != expectedCommitSha) {
            return false to "Build mismatch: screenshot is from commit ${submittedCommitSha.take(8)}, expected ${expectedCommitSha.take(8)}. Not mixing results."
        }
        if (expectedApkSha256.isNotBlank() && submittedApkSha256 != expectedApkSha256) {
            return false to "APK hash mismatch: screenshot does not match the tested APK SHA-256."
        }
        return true to "Verified screenshot build identity."
    }
}
