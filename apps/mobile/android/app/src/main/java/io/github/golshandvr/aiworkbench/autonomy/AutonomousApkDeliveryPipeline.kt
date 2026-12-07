package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Autonomous APK Delivery Pipeline (CICD-11 .. CICD-15)
 *
 * End-to-end 1-tap APK build preparation, adaptive polling cadence, remote CI failure
 * log-to-PM auto-heal bridge, APK artifact integrity verification, and PM chat intent
 * bridge so users can ask PM to build an APK and trigger it in 1 tap.
 */

// ---------------------------------------------------------------------------
// CICD-11: One-Tap Autonomous APK Delivery Orchestrator
// ---------------------------------------------------------------------------
data class PreparedApkWorkflowBundle(
    val workflowPath: String,
    val workflowFileName: String,
    val workflowYaml: String,
    val wasSynthesized: Boolean,
    val wasPatched: Boolean,
    val notes: List<String>,
)

object AutonomousApkDeliveryOrchestrator {
    /**
     * Inspects current workspace files, selects or synthesizes an Android APK workflow,
     * auto-upgrades deprecated v2/v3 GitHub Actions to v4, injects `workflow_dispatch:` if
     * missing, and returns the ready-to-push workflow bundle.
     */
    fun prepareWorkflowForDispatch(
        workspaceFiles: Map<String, String>,
        remoteWorkflows: List<String> = emptyList(),
    ): PreparedApkWorkflowBundle {
        val notes = ArrayList<String>()
        val selection = WorkflowDiscoveryResolver.selectBestWorkflow(
            remoteWorkflows = remoteWorkflows,
            localWorkspaceFiles = workspaceFiles.keys.toList(),
            preferApkBuild = true,
        )
        val chosenName = selection.selectedWorkflow ?: "build.yml"
        val chosenPath = ".github/workflows/$chosenName"
        val existingYaml = workspaceFiles[chosenPath]
            ?: workspaceFiles.entries.firstOrNull { it.key.endsWith("/$chosenName") }?.value

        var yaml: String
        var synthesized = false
        var patched = false

        if (existingYaml.isNullOrBlank()) {
            val (synthPath, synthYaml) = AndroidApkWorkflowSynthesizer.synthesizeAndroidBuildWorkflow(workspaceFiles.keys.toList())
            yaml = synthYaml
            synthesized = true
            notes.add("Auto-synthesized modern Android APK workflow at '$synthPath'.")
            return PreparedApkWorkflowBundle(
                workflowPath = synthPath,
                workflowFileName = synthPath.substringAfterLast('/'),
                workflowYaml = yaml,
                wasSynthesized = true,
                wasPatched = false,
                notes = notes,
            )
        } else {
            yaml = existingYaml
        }

        // Upgrade deprecated actions (v1/v2/v3 -> v4)
        val upgraded = DeprecatedGitHubActionUpgrader.upgrade(yaml)
        if (upgraded.upgradedCount > 0) {
            yaml = upgraded.updatedYaml
            patched = true
            notes.add("Upgraded ${upgraded.upgradedCount} deprecated GitHub Action(s) to @v4.")
        }

        // Ensure workflow_dispatch trigger exists
        val dispatchPatch = WorkflowDispatchAutoInjector.ensureWorkflowDispatch(yaml)
        if (dispatchPatch.modified) {
            yaml = dispatchPatch.patchedYaml
            patched = true
            notes.add(dispatchPatch.summary)
        }

        // Replace tabs with 2 spaces if present
        if (yaml.contains("\t")) {
            yaml = yaml.replace("\t", "  ")
            patched = true
            notes.add("Replaced invalid tab indentation with spaces in workflow YAML.")
        }

        return PreparedApkWorkflowBundle(
            workflowPath = chosenPath,
            workflowFileName = chosenName,
            workflowYaml = yaml,
            wasSynthesized = synthesized,
            wasPatched = patched,
            notes = notes,
        )
    }
}

// ---------------------------------------------------------------------------
// CICD-12: Adaptive CI Polling Backoff Scheduler
// ---------------------------------------------------------------------------
object AdaptiveCiPollingScheduler {
    fun nextPollIntervalMs(state: RemoteRunState, elapsedSeconds: Int): Long = when (state) {
        RemoteRunState.COMPLETED, RemoteRunState.FAILED, RemoteRunState.CANCELLED,
        RemoteRunState.TIMED_OUT, RemoteRunState.EXPIRED -> 0L
        RemoteRunState.CREATED, RemoteRunState.QUEUED -> if (elapsedSeconds < 30) 5_000L else 10_000L
        RemoteRunState.IN_PROGRESS -> if (elapsedSeconds < 120) 12_000L else 20_000L
        RemoteRunState.NEEDS_ATTENTION -> 0L
    }
}

// ---------------------------------------------------------------------------
// CICD-13: Remote CI Failure Log-to-PM Auto-Heal Bridge
// ---------------------------------------------------------------------------
data class CiLogHealBrief(
    val failureKind: String,
    val extractedError: String,
    val suggestedPmTaskTitle: String,
    val suggestedPmTaskDescription: String,
)

object RemoteCiLogToPmBridge {
    fun buildHealBrief(ciLog: String, workflowFile: String): CiLogHealBrief {
        val lower = ciLog.lowercase(Locale.US)
        val firstErrorLine = ciLog.lines()
            .firstOrNull { l ->
                val ll = l.lowercase(Locale.US)
                ll.contains("error:") || ll.contains("e: ") || ll.contains("failure:") || ll.contains("exception")
            }?.trim()?.take(220) ?: ciLog.trim().take(220)

        return when {
            lower.contains("unresolved reference") || lower.contains("e: file:") || lower.contains("compilation error") ->
                CiLogHealBrief(
                    failureKind = "KOTLIN_COMPILE_ERROR",
                    extractedError = firstErrorLine,
                    suggestedPmTaskTitle = "Fix Kotlin compilation error reported by GitHub Actions",
                    suggestedPmTaskDescription = "GitHub Actions ($workflowFile) failed to compile: $firstErrorLine. Fix the offending Kotlin file, run check-syntax, and push again.",
                )
            lower.contains("unsupported class file major version") || lower.contains("requires java 17") ->
                CiLogHealBrief(
                    failureKind = "JDK_VERSION_MISMATCH",
                    extractedError = firstErrorLine,
                    suggestedPmTaskTitle = "Upgrade CI workflow JDK to Java 17",
                    suggestedPmTaskDescription = "GitHub Actions ($workflowFile) failed due to JDK version mismatch ($firstErrorLine). Set actions/setup-java@v4 with java-version: '17'.",
                )
            lower.contains("upload-artifact@v3") || lower.contains("deprecated version of `actions/upload-artifact`") ->
                CiLogHealBrief(
                    failureKind = "DEPRECATED_UPLOAD_ARTIFACT",
                    extractedError = firstErrorLine,
                    suggestedPmTaskTitle = "Upgrade actions/upload-artifact to v4 in $workflowFile",
                    suggestedPmTaskDescription = "GitHub shut down actions/upload-artifact@v3. Upgrade $workflowFile to actions/upload-artifact@v4.",
                )
            lower.contains("permission denied") && lower.contains("gradlew") ->
                CiLogHealBrief(
                    failureKind = "GRADLEW_NOT_EXECUTABLE",
                    extractedError = firstErrorLine,
                    suggestedPmTaskTitle = "Add chmod +x ./gradlew to $workflowFile",
                    suggestedPmTaskDescription = "Ensure $workflowFile runs 'chmod +x ./gradlew' before './gradlew assembleDebug'.",
                )
            else ->
                CiLogHealBrief(
                    failureKind = "REMOTE_BUILD_FAILURE",
                    extractedError = firstErrorLine,
                    suggestedPmTaskTitle = "Resolve GitHub Actions build failure in $workflowFile",
                    suggestedPmTaskDescription = "Remote CI ($workflowFile) failed with: $firstErrorLine. Diagnose and repair the project files so the APK builds cleanly.",
                )
        }
    }
}

// ---------------------------------------------------------------------------
// CICD-14: APK Artifact Verifier & Install-Readiness Inspector
// ---------------------------------------------------------------------------
data class ApkArtifactInspection(
    val readyToInstall: Boolean,
    val matchedArtifact: RemoteArtifactRef?,
    val reason: String,
)

object ApkArtifactReadinessInspector {
    fun inspect(run: RemoteExecutionRun): ApkArtifactInspection {
        if (!run.isVerifiedSuccess) {
            return ApkArtifactInspection(false, null, "Workflow run has not reached verified success yet (state=${run.state.wire}, conclusion=${run.conclusion}).")
        }
        val apkArtifact = run.artifacts.firstOrNull { a ->
            val n = a.name.lowercase(Locale.US)
            !a.expired && a.sizeBytes > 0L && (n.contains("apk") || n.contains("debug") || n.contains("release") || n.contains("android"))
        } ?: run.artifacts.firstOrNull { !it.expired && it.sizeBytes > 0L }

        if (apkArtifact == null) {
            return ApkArtifactInspection(false, null, "Build succeeded, but no non-expired APK artifact was uploaded by the workflow.")
        }
        return ApkArtifactInspection(
            readyToInstall = true,
            matchedArtifact = apkArtifact,
            reason = "Verified APK artifact '${apkArtifact.name}' (${apkArtifact.sizeBytes / 1024} KB) is ready to download from GitHub Actions.",
        )
    }
}

// ---------------------------------------------------------------------------
// CICD-15: PM Chat Action-Intent Bridge (`build_apk_remote`)
// ---------------------------------------------------------------------------
data class ChatActionIntent(
    val actionId: String, // build_apk_remote | push_and_run_ci | none
    val buttonLabel: String,
    val explanation: String,
)

object PmChatActionIntentDetector {
    private val APK_INTENT_HINTS = listOf(
        "apk", "بیلد", "خروجی اندروید", "خودت نمیتونی", "خودت بساز", "run workflow",
        "build apk", "dispatch workflow", "ساخت apk", "تحویل بده", "اجرا کن",
    )

    fun detect(userMessage: String, pmReply: String): ChatActionIntent {
        val combined = "$userMessage $pmReply".lowercase(Locale.US)
        val wantsApkOrCi = APK_INTENT_HINTS.any { combined.contains(it) } &&
            (combined.contains("apk") || combined.contains("workflow") || combined.contains("github actions") || combined.contains("گیت‌هاب") || combined.contains("گیتهاب"))
        return if (wantsApkOrCi) {
            ChatActionIntent(
                actionId = "build_apk_remote",
                buttonLabel = "Build APK on GitHub Actions (Auto-Push + Run CI)",
                explanation = "One-tap action: auto-repairs workflow YAML, syncs branch, registers workflow_dispatch, and starts the GitHub Actions APK build.",
            )
        } else {
            ChatActionIntent("none", "", "")
        }
    }
}
