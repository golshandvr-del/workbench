package io.github.golshandvr.aiworkbench

import java.util.Locale

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import java.util.UUID
import java.io.ByteArrayOutputStream
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.autonomy.LlmImageAttachment
import io.github.golshandvr.aiworkbench.autonomy.ChatMessage
import android.util.Base64
import android.provider.OpenableColumns
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.text.InputType
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.golshandvr.aiworkbench.autonomy.ApprovalStatus
import io.github.golshandvr.aiworkbench.autonomy.AutonomousTask
import io.github.golshandvr.aiworkbench.autonomy.AutonomyMissionBridge
import io.github.golshandvr.aiworkbench.autonomy.CiWorkflowGenerator
import android.speech.RecognizerIntent
import io.github.golshandvr.aiworkbench.autonomy.ChaosTestGenerator
import io.github.golshandvr.aiworkbench.autonomy.CiAutoHealEngine
import io.github.golshandvr.aiworkbench.autonomy.CrashToPrEngine
import io.github.golshandvr.aiworkbench.autonomy.DeepSecurityThreatAuditor
import io.github.golshandvr.aiworkbench.autonomy.DualModelReviewCoordinator
import io.github.golshandvr.aiworkbench.autonomy.GitHubActionsLogStreamer
import io.github.golshandvr.aiworkbench.autonomy.LegacyModernizationEngine
import io.github.golshandvr.aiworkbench.autonomy.MissionReplayEngine
import io.github.golshandvr.aiworkbench.autonomy.OnDeviceSymbolGraph
import io.github.golshandvr.aiworkbench.autonomy.OvernightSprintPlanner
import io.github.golshandvr.aiworkbench.autonomy.ReleaseReadinessAuditor
import io.github.golshandvr.aiworkbench.autonomy.ArchitectureDiagramEngine
import io.github.golshandvr.aiworkbench.autonomy.I18nRtlAuditorEngine
import io.github.golshandvr.aiworkbench.autonomy.LicenseAndSupplyChainAuditor
import io.github.golshandvr.aiworkbench.autonomy.MissionReplayController
import io.github.golshandvr.aiworkbench.autonomy.PerformanceBudgetEngine
import io.github.golshandvr.aiworkbench.autonomy.PrivacyComplianceScanner
import io.github.golshandvr.aiworkbench.autonomy.ProjectVelocityDigestEngine
import io.github.golshandvr.aiworkbench.autonomy.TechDebtRadarEngine
import io.github.golshandvr.aiworkbench.autonomy.CostForecastEngine
import io.github.golshandvr.aiworkbench.autonomy.DocCoverageMeterEngine
import io.github.golshandvr.aiworkbench.autonomy.EntropySecretScannerEngine
import io.github.golshandvr.aiworkbench.autonomy.EnvConfigValidatorEngine
import io.github.golshandvr.aiworkbench.autonomy.IncidentPostMortemEngine
import io.github.golshandvr.aiworkbench.autonomy.OnboardingGuideGeneratorEngine
import io.github.golshandvr.aiworkbench.autonomy.PrDescriptionComposerEngine
import io.github.golshandvr.aiworkbench.autonomy.SqlMigrationAuditorEngine
import io.github.golshandvr.aiworkbench.autonomy.AccessibilityAuditEngine
import io.github.golshandvr.aiworkbench.autonomy.ArtifactPrunerEngine
import io.github.golshandvr.aiworkbench.autonomy.LayerBoundaryEnforcerEngine
import io.github.golshandvr.aiworkbench.autonomy.PromptInjectionGuardEngine
import io.github.golshandvr.aiworkbench.autonomy.ReleaseSignOffGatekeeper
import io.github.golshandvr.aiworkbench.autonomy.SbomCycloneDxGeneratorEngine
import io.github.golshandvr.aiworkbench.autonomy.CodeCloneDetectorEngine
import io.github.golshandvr.aiworkbench.autonomy.ExecutiveReleaseBriefEngine
import io.github.golshandvr.aiworkbench.autonomy.SloErrorBudgetEngine
import io.github.golshandvr.aiworkbench.autonomy.WeakCryptoAuditorEngine
import io.github.golshandvr.aiworkbench.autonomy.DailyStandupComposerEngine
import io.github.golshandvr.aiworkbench.autonomy.FeatureCostAttributionEngine
import io.github.golshandvr.aiworkbench.autonomy.GithubActionsSecurityAuditor
import io.github.golshandvr.aiworkbench.autonomy.OnboardingReadinessScorer
import io.github.golshandvr.aiworkbench.autonomy.TestCoverageGapPrioritizer
import io.github.golshandvr.aiworkbench.autonomy.CodebaseLocProfilerEngine
import io.github.golshandvr.aiworkbench.autonomy.CriticalPathCalculatorEngine
import io.github.golshandvr.aiworkbench.autonomy.MarkdownLinkValidatorEngine
import io.github.golshandvr.aiworkbench.autonomy.RollbackRunbookGenerator
import io.github.golshandvr.aiworkbench.autonomy.BidiTrojanSourceScanner
import io.github.golshandvr.aiworkbench.autonomy.SprintRetroSynthesizerEngine
import io.github.golshandvr.aiworkbench.autonomy.RoiTimeSavedEstimatorEngine
import io.github.golshandvr.aiworkbench.autonomy.SqlInjectionPatternScanner
import io.github.golshandvr.aiworkbench.autonomy.WebViewSecurityAuditorEngine
import io.github.golshandvr.aiworkbench.autonomy.GradleMemoryConfigAuditor
import io.github.golshandvr.aiworkbench.autonomy.TaskEtaPredictorEngine
import io.github.golshandvr.aiworkbench.autonomy.ImmutabilityAuditorEngine
import io.github.golshandvr.aiworkbench.autonomy.OfflineSelfTestRunnerEngine
import io.github.golshandvr.aiworkbench.autonomy.GitignoreSecurityAuditor
import io.github.golshandvr.aiworkbench.autonomy.TestAssertionDensityMeter
import io.github.golshandvr.aiworkbench.autonomy.CognitiveComplexityEngine
import io.github.golshandvr.aiworkbench.autonomy.DagWavePlannerEngine
import io.github.golshandvr.aiworkbench.autonomy.BilingualStatusCardEngine
import io.github.golshandvr.aiworkbench.autonomy.Utf8BomDetectorEngine
import io.github.golshandvr.aiworkbench.autonomy.ReleaseStoreKitGenerator
import io.github.golshandvr.aiworkbench.autonomy.ScreenshotToFixEngine
import io.github.golshandvr.aiworkbench.autonomy.VoiceCommandRouter
import io.github.golshandvr.aiworkbench.autonomy.VoiceIntentKind
import io.github.golshandvr.aiworkbench.autonomy.ProjectHealthAudit
import io.github.golshandvr.aiworkbench.autonomy.QuotaParser
import io.github.golshandvr.aiworkbench.autonomy.ProblemClassifier
import io.github.golshandvr.aiworkbench.autonomy.ProjectReadinessCheck
import io.github.golshandvr.aiworkbench.autonomy.RecoveryAction
import io.github.golshandvr.aiworkbench.autonomy.RecoveryActionId
import io.github.golshandvr.aiworkbench.autonomy.SmartNextActionEngine
import io.github.golshandvr.aiworkbench.autonomy.ArchitectureHealthAnalyzer
import io.github.golshandvr.aiworkbench.autonomy.ProjectCodeIndexer
import io.github.golshandvr.aiworkbench.autonomy.CollaborationAnalyticsEngine
import io.github.golshandvr.aiworkbench.autonomy.CommunicationGraphBuilder
import io.github.golshandvr.aiworkbench.autonomy.DiagnosticLogFilter
import io.github.golshandvr.aiworkbench.autonomy.ProjectDiagnosticLogBuilder
import io.github.golshandvr.aiworkbench.autonomy.MissionReplayBuilder
import io.github.golshandvr.aiworkbench.autonomy.AndroidTestProfiles
import io.github.golshandvr.aiworkbench.autonomy.GitHubActionsBackend
import io.github.golshandvr.aiworkbench.autonomy.GitHubLifecycleClient
import io.github.golshandvr.aiworkbench.autonomy.OptionalModuleManager
import io.github.golshandvr.aiworkbench.autonomy.RemoteExecutionRequest
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import io.github.golshandvr.aiworkbench.core.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Phone-first Autonomous Project Workspace (ADR-010, upgraded v4.4.0).
 *
 * - Animated 60fps loading shimmer bar, 3-dot wave, and live stage elapsed timer for every API & build stage
 * - Persistent 5-step Smart Next-Step Guidance Banner across all tabs
 * - Smart Quick-Reply Chips in PM Chat
 * - Global Workspace Code Search, Color-Coded Diff Viewer, Project Health Audit, 1-Tap Copy Code & ZIP Export
 */
class ProjectWorkspaceActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var projectId: String
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var tabsBar: LinearLayout
    private lateinit var globalLoader: LiveStageLoader
    private var chatLoader: LiveStageLoader? = null
    private var activeTab = "chat"
    private var lastRenderedRev = -1
    private var lastRenderedLive = ""
    private var lastRenderedRunning = false
    private var currentBrowseDir = ""
    private val pendingChatImages = ArrayList<LlmImageAttachment>()
    private var pendingChatFileName: String = ""
    private var pendingChatFileText: String = ""
    private var chatDraftText: String = "" 

    private val tabs = listOf("chat" to "PM Chat", "team" to "AI Team", "files" to "Files", "events" to "Events")

    private val livePoller = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            val runningNow = AutonomyRuntimeHolder.isRunning(projectId)
            val liveNow = AutonomyRuntimeHolder.liveStatus(projectId)
            val revNow = AutonomyRuntimeHolder.projectStore(this@ProjectWorkspaceActivity, projectId).load().stateRevision
            val changed = runningNow != lastRenderedRunning || liveNow != lastRenderedLive || revNow != lastRenderedRev
            if (runningNow) {
                if (changed && (activeTab == "team" || activeTab == "events")) render()
                main.postDelayed(this, 1500L)
            } else if (changed) {
                render()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        projectId = intent?.getStringExtra(EXTRA_PROJECT_ID).orEmpty().ifEmpty { "default-project" }
        activeTab = savedInstanceState?.getString(STATE_TAB) ?: "chat"
        currentBrowseDir = savedInstanceState?.getString(STATE_BROWSE_DIR).orEmpty()
        chatDraftText = savedInstanceState?.getString(STATE_CHAT_DRAFT).orEmpty()
        title = projectId

        if (!AutonomyRuntimeHolder.isRunning(projectId)) {
            AutonomyRuntimeHolder.projectStore(this, projectId).recoverInterruptedTasks()
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui5.c(this@ProjectWorkspaceActivity, "window"))
        }

        tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val h = Ui5.dp(this@ProjectWorkspaceActivity, 12)
            val v = Ui5.dp(this@ProjectWorkspaceActivity, 8)
            setPadding(h, v, h, v)
        }
        outer.addView(tabsBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Global animated stage loader pinned right under the tab bar for plan/approval/export actions
        globalLoader = LiveStageLoader(this).apply {
            val h = Ui5.dp(this@ProjectWorkspaceActivity, 12)
            (layoutParams as LinearLayout.LayoutParams).setMargins(h, 0, h, Ui5.dp(this@ProjectWorkspaceActivity, 6))
        }
        outer.addView(globalLoader)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProjectWorkspaceActivity, 16)
            setPadding(p, Ui5.dp(this@ProjectWorkspaceActivity, 6), p, p)
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        outer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(outer)
        rebuildTabs()
        render()
        if (intent?.getBooleanExtra(EXTRA_OPEN_GITHUB, false) == true) {
            intent?.removeExtra(EXTRA_OPEN_GITHUB)
            main.post { if (!isFinishing && !isDestroyed) openGitHubAndActionsDialog() }
        }
    }

    private fun switchToTab(key: String) {
        if (activeTab != key) {
            activeTab = key
            rebuildTabs()
        }
        render()
        scroll.scrollTo(0, 0)
    }

    private fun rebuildTabs() {
        tabsBar.removeAllViews()
        tabs.forEachIndexed { idx, (key, label) ->
            val btn: Button = Ui5.button(this, label, primary = key == activeTab) {
                switchToTab(key)
            }.apply {
                minHeight = Ui5.dp(this@ProjectWorkspaceActivity, 40)
                setPadding(Ui5.dp(this@ProjectWorkspaceActivity, 6), 0, Ui5.dp(this@ProjectWorkspaceActivity, 6), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < tabs.lastIndex) rightMargin = Ui5.dp(this@ProjectWorkspaceActivity, 6)
                }
            }
            tabsBar.addView(btn)
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        if (AutonomyRuntimeHolder.isRunning(projectId)) {
            main.removeCallbacks(livePoller)
            main.postDelayed(livePoller, 1500L)
        }
    }

    override fun onPause() {
        main.removeCallbacks(livePoller)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, activeTab)
        outState.putString(STATE_BROWSE_DIR, currentBrowseDir)
        outState.putString(STATE_CHAT_DRAFT, chatDraftText)
    }

    override fun onDestroy() {
        main.removeCallbacks(livePoller)
        executor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EXPORT_ZIP && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runBg("Packaging project files into ZIP…", "Project ZIP exported") {
                val store = AutonomyRuntimeHolder.projectStore(this, projectId)
                val files = AutonomyRuntimeHolder.localBackend().listFiles(store.filesDir)
                contentResolver.openOutputStream(uri)?.use { out ->
                    ZipOutputStream(out).use { zos ->
                        for (rel in files) {
                            val f = File(store.filesDir, rel)
                            if (f.isFile) {
                                zos.putNextEntry(ZipEntry(rel))
                                zos.write(f.readBytes())
                                zos.closeEntry()
                            }
                        }
                    }
                } ?: error("Cannot open output stream for ZIP")
            }
        } else if (requestCode == REQ_ATTACH_CHAT_FILE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            handleChatAttachmentPicked(uri)
        } else if (requestCode == REQ_VOICE_CMD && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) handleVoiceCommand(spoken)
        }
    }

    private fun handleChatAttachmentPicked(uri: Uri) {
        executor.execute {
            val outcome = runCatching {
                val mime = contentResolver.getType(uri).orEmpty()
                var displayName = "attachment"
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) displayName = c.getString(0).orEmpty().ifEmpty { displayName }
                }
                val isImage = mime.startsWith("image/") || displayName.lowercase(Locale.US).let {
                    it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp")
                }
                val rawBytes = contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_ATTACHMENT_BYTES + 1) }
                    ?: error("Could not read selected file")
                if (rawBytes.size > MAX_ATTACHMENT_BYTES) {
                    error("File is too large (max ${MAX_ATTACHMENT_BYTES / (1024 * 1024)} MB)")
                }
                if (isImage) {
                    val maxDim = 1280
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Unsupported image format")
                    var sample = 1
                    while ((bounds.outWidth / sample) > maxDim * 2 || (bounds.outHeight / sample) > maxDim * 2) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                        ?: error("Unsupported image format")
                    val scaled = if (bmp.width > maxDim || bmp.height > maxDim) {
                        val ratio = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height)
                        Bitmap.createScaledBitmap(bmp, (bmp.width * ratio).toInt().coerceAtLeast(1), (bmp.height * ratio).toInt().coerceAtLeast(1), true)
                    } else bmp
                    val baos = ByteArrayOutputStream()
                    try {
                        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    } finally {
                        if (scaled !== bmp) scaled.recycle()
                        bmp.recycle()
                    }
                    val jpgBytes = baos.toByteArray()
                    val b64 = Base64.encodeToString(jpgBytes, Base64.NO_WRAP)
                    Triple(true, displayName, LlmImageAttachment("image/jpeg", b64, displayName) to "${jpgBytes.size / 1024} KB")
                } else {
                    val text = rawBytes.take(24_000).toByteArray().toString(Charsets.UTF_8)
                    Triple(false, displayName, text to "${rawBytes.size} bytes")
                }
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                outcome.fold(
                    onSuccess = { (isImg, name, payload) ->
                        if (isImg) {
                            val (imgAtt, sizeLabel) = payload as Pair<*, *>
                            pendingChatImages.add(imgAtt as LlmImageAttachment)
                            Toast.makeText(this, "Attached image: $name ($sizeLabel)", Toast.LENGTH_SHORT).show()
                        } else {
                            val (txt, sizeLabel) = payload as Pair<*, *>
                            pendingChatFileName = name
                            pendingChatFileText = txt as String
                            Toast.makeText(this, "Attached file: $name ($sizeLabel)", Toast.LENGTH_SHORT).show()
                        }
                        render()
                    },
                    onFailure = { e ->
                        Toast.makeText(this, "Attachment failed: ${e.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }
    }

    private fun pickChatAttachment() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "text/*", "application/json", "application/xml"))
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_ATTACH_CHAT_FILE)
    }

    private fun openExternalUrl(url: String) {
        if (!url.startsWith("https://")) {
            Toast.makeText(this, "Invalid URL", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, "No browser app found", Toast.LENGTH_SHORT).show() }
    }

    private fun exportProjectZip() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "${projectId}-files.zip")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_EXPORT_ZIP)
    }

    private fun startAutonomousRun() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val vault = AutonomyRuntimeHolder.secretVault(this)
        val readiness = ProjectReadinessCheck.evaluate(st, cfg, store.filesDir, { pid -> vault.has(pid) })
        if (!readiness.ready) {
            Ui5.problemDialog(this, readiness.blockers.first()) { act -> executeRecoveryAction(act) }
            return
        }
        AutonomyRuntimeHolder.clearLastProblem(projectId)
        AutonomyForegroundService.start(this, projectId)
        switchToTab("team")
        main.removeCallbacks(livePoller)
        main.postDelayed(livePoller, 1200L)
        Toast.makeText(this, "Autonomous workers started — watching live progress", Toast.LENGTH_SHORT).show()
    }

    private fun runHealthAuditAsync() {
        globalLoader.start("Running Project Health Audit…")
        executor.execute {
            val outcome = runCatching {
                val store = AutonomyRuntimeHolder.projectStore(this, projectId)
                val st = store.load()
                val cfg = AutonomyRuntimeHolder.configStore(this).load()
                ProjectHealthAudit.analyze(st, store.filesDir, AutonomyRuntimeHolder.localBackend(), cfg)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                globalLoader.stop()
                outcome.fold(
                    onSuccess = { report -> Ui5.healthAuditDialog(this, report) { act -> executeRecoveryAction(act) } },
                    onFailure = { e ->
                        val prob = ProblemClassifier.fromThrowable(e, "Run Project Health Audit", projectId)
                        Ui5.problemDialog(this, prob) { act -> executeRecoveryAction(act) }
                    },
                )
            }
        }
    }

    private fun executeRecoveryAction(action: RecoveryAction) {
        when (action.id) {
            RecoveryActionId.OPEN_PROVIDER_SETTINGS, RecoveryActionId.TEST_PROVIDER ->
                startActivity(Intent(this, ProvidersSettingsActivity::class.java))
            RecoveryActionId.OPEN_AGENTS_LIBRARY ->
                startActivity(Intent(this, LibraryActivity::class.java))
            RecoveryActionId.CLEAR_COOLDOWN -> {
                AutonomyRuntimeHolder.configStore(this).update { cfg ->
                    cfg.copy(providers = cfg.providers.map { p ->
                        p.copy(quota = p.quota.copy(cooldownUntilEpochMs = 0L, resetAtEpochMs = 0L, lastMessage = "Cooldown cleared"))
                    })
                }
                AutonomyRuntimeHolder.clearLastProblem(projectId)
                Toast.makeText(this, "Provider cooldown cleared", Toast.LENGTH_SHORT).show()
                render()
            }
            RecoveryActionId.RETRY_FAILED_TASKS -> {
                AutonomyRuntimeHolder.clearLastProblem(projectId)
                AutonomyRuntimeHolder.engineFor(this, projectId).retryFailedTasks()
                startAutonomousRun()
            }
            RecoveryActionId.RESUME_INTERRUPTED_TASKS -> {
                AutonomyRuntimeHolder.clearLastProblem(projectId)
                if (!AutonomyRuntimeHolder.isRunning(projectId)) {
                    AutonomyRuntimeHolder.projectStore(this, projectId).recoverInterruptedTasks()
                }
                AutonomyRuntimeHolder.engineFor(this, projectId).retryFailedTasks()
                startAutonomousRun()
            }
            RecoveryActionId.REASSIGN_WORKER, RecoveryActionId.OPEN_TEAM_TAB, RecoveryActionId.REVIEW_APPROVALS ->
                switchToTab("team")
            RecoveryActionId.OPEN_FILES_TAB ->
                switchToTab("files")
            RecoveryActionId.OPEN_PM_CHAT ->
                switchToTab("chat")
            RecoveryActionId.OPEN_EVENTS_TAB ->
                switchToTab("events")
            RecoveryActionId.CREATE_STARTER_INSTRUCTIONS -> {
                AutonomyRuntimeHolder.projectStore(this, projectId).update { cur ->
                    cur.copy(projectInstructions = "Write clean, modular code with clear error handling, validate syntax before completing, and include focused unit tests.")
                }
                Toast.makeText(this, "Added starter project instructions", Toast.LENGTH_SHORT).show()
                render()
            }
            RecoveryActionId.CREATE_LOCAL_SNAPSHOT -> {
                runBg("Creating local Git snapshot…", "Local snapshot saved") {
                    val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
                    val commit = AutonomyRuntimeHolder.gitManager(this, projectId).recordLocalCommit(st.activeBranch, "Manual safety snapshot")
                    AutonomyRuntimeHolder.projectStore(this, projectId).update { cur -> cur.copy(commits = cur.commits + commit) }
                }
            }
            RecoveryActionId.RUN_SYNTAX_CHECK -> {
                val store = AutonomyRuntimeHolder.projectStore(this, projectId)
                val res = AutonomyRuntimeHolder.localBackend().runCommand(store.filesDir, "check-syntax")
                val msg = res.stdout + (if (res.stderr.isNotBlank()) "\n${res.stderr}" else "")
                Ui5.sheetDialog(this, if (res.ok) "Validation Passed" else "Validation Issues", Ui5.body(this, msg, role = "mono", color = "text"))
            }
            RecoveryActionId.RUN_HEALTH_AUDIT -> runHealthAuditAsync()
            RecoveryActionId.APPROVE_SPEC -> runBg("Saving approved specification…", "Specification approved") {
                AutonomyRuntimeHolder.engineFor(this, projectId).approveSpecification()
            }
            RecoveryActionId.GENERATE_PLAN -> runBg("Asking Project Manager to design full task DAG…", "Build plan ready") {
                AutonomyRuntimeHolder.engineFor(this, projectId).generateDevelopmentPlan()
            }
            RecoveryActionId.RUN_WORKERS -> startAutonomousRun()
            RecoveryActionId.PLAN_NEXT_PHASE -> runBg("Asking Project Manager to plan next phase…", "Next phase planned — tap Run Autonomous Workers") {
                AutonomyRuntimeHolder.engineFor(this, projectId).planNextPhase()
            }
            RecoveryActionId.EXPORT_ZIP -> exportProjectZip()
            RecoveryActionId.STOP_EXECUTION -> {
                AutonomyRuntimeHolder.cancelProject(projectId)
                Toast.makeText(this, "Cancellation signal sent", Toast.LENGTH_SHORT).show()
                render()
            }
            RecoveryActionId.CREATE_PROJECT -> finish()
        }
    }

    private fun render() {
        val stSnap = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        lastRenderedRev = stSnap.stateRevision
        lastRenderedRunning = AutonomyRuntimeHolder.isRunning(projectId)
        lastRenderedLive = AutonomyRuntimeHolder.liveStatus(projectId)
        content.removeAllViews()
        chatLoader = null
        renderProjectHeader()
        renderNextStepGuide()
        when (activeTab) {
            "team" -> renderTeam()
            "files" -> renderFilesAndGit()
            "events" -> renderEvents()
            else -> renderChat()
        }
    }

    private fun formatTokens(n: Int): String = when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.1fk", n / 1_000.0)
        else -> "$n"
    }

    private fun renderProjectHeader() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val done = st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val total = st.tasks.size
        val pct = if (total == 0) 0 else (done * 100) / total
        val active = st.tasks.count { it.status.isActive() }
        val thirdMetric = if (st.totalCostUsd() > 0.0) {
            "\$${String.format(Locale.US, "%.3f", st.totalCostUsd())}" to "EST. COST"
        } else {
            formatTokens(st.totalTokens()) to "TOKENS"
        }

        content.addView(Ui5.statRow(this, listOf(
            "$done/$total" to "TASKS DONE",
            "$active" to "ACTIVE",
            thirdMetric,
        )))
        if (total > 0) content.addView(Ui5.progressBar(this, pct))
    }

    private fun renderNextStepGuide() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val vault = AutonomyRuntimeHolder.secretVault(this)
        val isRunning = AutonomyRuntimeHolder.isRunning(projectId)
        val fileCount = if (st.tasks.isNotEmpty() && st.tasks.all { it.status.isTerminal() }) {
            AutonomyRuntimeHolder.localBackend().listFiles(store.filesDir).size
        } else 0
        val rec = SmartNextActionEngine.evaluate(
            projectId = projectId,
            state = st,
            config = cfg,
            isRunning = isRunning,
            liveStatus = AutonomyRuntimeHolder.liveStatus(projectId),
            lastRuntimeProblem = AutonomyRuntimeHolder.lastProblem(projectId),
            fileCount = fileCount,
            filesDir = store.filesDir,
            hasApiKey = { pid -> vault.has(pid) },
        )

        content.addView(Ui5.card(this).apply {
            if (isRunning) addView(LoadingShimmerBar(this@ProjectWorkspaceActivity))
            addView(Ui5.badge(this@ProjectWorkspaceActivity, rec.badgeText, rec.tone))
            addView(Ui5.title(this@ProjectWorkspaceActivity, rec.title))
            addView(Ui5.body(this@ProjectWorkspaceActivity, rec.summary, color = "text"))
            addView(Ui5.button(this@ProjectWorkspaceActivity, rec.primaryAction.label, primary = true) {
                executeRecoveryAction(rec.primaryAction)
            })
            val activeProb = rec.activeProblem
            if (activeProb != null) {
                addView(Ui5.button(this@ProjectWorkspaceActivity, "Explain Cause & Recovery Options") {
                    Ui5.problemDialog(this@ProjectWorkspaceActivity, activeProb) { act -> executeRecoveryAction(act) }
                })
            }
            for (sec in rec.secondaryActions.take(2)) {
                val skipSameTab = (sec.id == RecoveryActionId.OPEN_PM_CHAT && activeTab == "chat") ||
                    (sec.id == RecoveryActionId.OPEN_TEAM_TAB && activeTab == "team") ||
                    (sec.id == RecoveryActionId.OPEN_FILES_TAB && activeTab == "files")
                if (!skipSameTab) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, sec.label) {
                        executeRecoveryAction(sec)
                    })
                }
            }
        })
    }

    private fun renderChat() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val pmProfile = cfg.modelProfiles.firstOrNull { it.id == st.managerModelProfileId.ifEmpty { cfg.defaultManagerProfileId } }
            ?: cfg.modelProfiles.firstOrNull { it.enabled }

        if (st.spec.summary.isNotBlank()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.caps(this@ProjectWorkspaceActivity, "Project Specification"))
                addView(Ui5.badge(
                    this@ProjectWorkspaceActivity,
                    "${if (st.spec.approved) "APPROVED" else "DRAFT"} · ${pmProfile?.displayName ?: "No Model"}",
                    if (st.spec.approved) "ok" else "warn",
                ))
                addView(Ui5.title(this@ProjectWorkspaceActivity, st.spec.title.ifBlank { projectId }))
                addView(Ui5.body(this@ProjectWorkspaceActivity, st.spec.summary))
                addView(Ui5.button(this@ProjectWorkspaceActivity, "Inspect Full Specification") {
                    Ui5.sheetDialog(
                        this@ProjectWorkspaceActivity,
                        "PROJECT_SPEC.md",
                        Ui5.markdownView(this@ProjectWorkspaceActivity, st.spec.toMarkdown()),
                    )
                })
            })
        }

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Conversation with Project Manager"))
            if (st.conversations.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "Describe the software you want to build. The Project Manager will ask focused clarification questions before drafting your specification."))
            } else {
                for (msg in st.conversations.takeLast(18)) {
                    val isUser = msg.role == "user"
                    val time = msg.timestamp.takeLast(9).trimEnd('Z')
                    val bodyText = buildString {
                        append(msg.content)
                        if (msg.clarificationQuestions.isNotEmpty()) {
                            append("\n\nClarification questions:")
                            msg.clarificationQuestions.forEachIndexed { idx, q -> append("\n${idx + 1}. $q") }
                        }
                    }
                    addView(Ui5.chatBubble(this@ProjectWorkspaceActivity, if (isUser) "You" else "Project Manager", bodyText, isUser, time))
                }
            }

            // CICD-15: 1-tap executable APK Build button inside PM Chat whenever APK/workflow is discussed
            val lastUserChat = st.conversations.lastOrNull { it.role == "user" }?.content.orEmpty()
            val lastPmChat = st.conversations.lastOrNull { it.role == "manager" }?.content.orEmpty()
            val chatIntent = io.github.golshandvr.aiworkbench.autonomy.PmChatActionIntentDetector.detect(lastUserChat, lastPmChat)
            if (chatIntent.actionId == "build_apk_remote") {
                addView(Ui5.button(this@ProjectWorkspaceActivity, chatIntent.buttonLabel, primary = true) {
                    triggerAutonomousApkBuildOnGitHub()
                })
            }

            // Multi-stage animated API loader inside chat
            val loader = LiveStageLoader(this@ProjectWorkspaceActivity)
            chatLoader = loader
            addView(loader)

            val input = Ui5.input(this@ProjectWorkspaceActivity, "Describe your project, answer questions, or ask for new features…", minLines = 3)

            // Smart Quick-Reply Chips right above the input box
            val lastManagerMsg = st.conversations.lastOrNull { it.role == "manager" }
            val suggestions = when {
                lastManagerMsg != null && lastManagerMsg.clarificationQuestions.isNotEmpty() -> listOf(
                    "Use sensible defaults & draft spec now",
                    "Keep it minimal & offline-first",
                    "Include unit tests & clean docs",
                )
                st.conversations.isEmpty() -> listOf(
                    "Build a clean offline Kotlin calculator app",
                    "Build a Python CLI task manager with JSON storage",
                    "Build a responsive dark-mode web notes app",
                )
                else -> listOf(
                    "Draft the final specification now",
                    "Add unit tests for edge cases",
                    "Keep UI clean and mobile-first",
                )
            }
            val chipRow = LinearLayout(this@ProjectWorkspaceActivity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (s in suggestions) {
                chipRow.addView(Ui5Extras.chip(this@ProjectWorkspaceActivity, s) {
                    input.setText(s)
                    input.setSelection(s.length)
                })
            }
            addView(HorizontalScrollView(this@ProjectWorkspaceActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chipRow)
            })

            if (chatDraftText.isNotEmpty()) input.setText(chatDraftText)
            if (pendingChatImages.isNotEmpty() || pendingChatFileName.isNotEmpty()) {
                val attSummary = buildString {
                    if (pendingChatImages.isNotEmpty()) append("Images (${pendingChatImages.size}): ${pendingChatImages.joinToString(", ") { it.displayName }}")
                    if (pendingChatFileName.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append("File: $pendingChatFileName")
                    }
                }
                addView(Ui5.badge(this@ProjectWorkspaceActivity, "ATTACHED · $attSummary", "active"))
                val attActions = ArrayList<Ui5.ActionSpec>()
                if (pendingChatImages.isNotEmpty()) {
                    attActions.add(Ui5.ActionSpec("Create UI Fix Task", "primary") {
                        val pStore = AutonomyRuntimeHolder.projectStore(this@ProjectWorkspaceActivity, projectId)
                        val files = AutonomyRuntimeHolder.localBackend().listFiles(pStore.filesDir)
                        val caption = input.text.toString().trim()
                        val shotName = pendingChatImages.first().displayName
                        val fixTask = ScreenshotToFixEngine.buildUiFixTask(pStore.load(), caption, shotName, files)
                        pStore.update { it.copy(tasks = it.tasks + fixTask) }
                        pendingChatImages.clear()
                        Toast.makeText(this@ProjectWorkspaceActivity, "Queued ${fixTask.id}: ${fixTask.title}", Toast.LENGTH_LONG).show()
                        switchToTab("team")
                    })
                }
                attActions.add(Ui5.ActionSpec("Clear Attachment(s)", "secondary") {
                    pendingChatImages.clear()
                    pendingChatFileName = ""
                    pendingChatFileText = ""
                    chatDraftText = input.text.toString()
                    render()
                })
                addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, attActions))
            }
            addView(input)
            addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                Ui5.ActionSpec("Attach Image / File", "secondary") {
                    chatDraftText = input.text.toString()
                    pickChatAttachment()
                },
                Ui5.ActionSpec("Send to PM", "primary") {
                    val baseTxt = input.text.toString().trim()
                    if (baseTxt.isEmpty() && pendingChatImages.isEmpty() && pendingChatFileName.isEmpty()) return@ActionSpec
                    val fullTxt = buildString {
                        if (baseTxt.isNotEmpty()) append(baseTxt)
                        if (pendingChatFileName.isNotEmpty()) {
                            if (isNotEmpty()) append("\n\n")
                            append("[Attached file: $pendingChatFileName]\n```\n$pendingChatFileText\n```")
                        }
                    }
                    val imgsToSend = ArrayList(pendingChatImages)
                    pendingChatImages.clear()
                    pendingChatFileName = ""
                    pendingChatFileText = ""
                    chatDraftText = ""
                    input.setText("")
                    sendWithStreaming(fullTxt, pmProfile?.displayName ?: "API", imgsToSend)
                },
            )))
        })
    }

    private fun sendWithStreaming(txt: String, modelLabel: String, images: List<LlmImageAttachment> = emptyList()) {
        val loader = chatLoader
        loader?.start("Sending request to $modelLabel…")
        main.postDelayed({
            if (!isFinishing && !isDestroyed && loader?.visibility == android.view.View.VISIBLE) {
                loader.updateStage("Waiting for $modelLabel response…")
            }
        }, 550L)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }

        val acc = StringBuilder()
        var firstChunk = true
        executor.execute {
            val outcome = runCatching {
                AutonomyRuntimeHolder.engineFor(this, projectId).sendUserMessage(txt, images) { chunk ->
                    acc.append(chunk)
                    val snapshot = acc.toString()
                    val isFirst = firstChunk
                    firstChunk = false
                    main.post {
                        if (!isFinishing && !isDestroyed) {
                            if (isFirst) loader?.updateStage("Receiving stream from $modelLabel…")
                            loader?.updateStreamPreview(snapshot)
                        }
                    }
                }
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                loader?.stop()
                outcome.fold(
                    onSuccess = { render() },
                    onFailure = { e ->
                        val cfg = AutonomyRuntimeHolder.configStore(this).load()
                        val resetMs = cfg.providers.filter { it.enabled }.minOfOrNull { it.quota.effectiveResetMs() } ?: 0L
                        val prob = ProblemClassifier.fromThrowable(e, "Send message to Project Manager", projectId, quotaResetMs = resetMs)
                        Ui5.problemDialog(this, prob) { act -> executeRecoveryAction(act) }
                        render()
                    },
                )
            }
        }
    }

    private fun renderTeam() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val fallbackProfile = cfg.modelProfiles.firstOrNull { it.enabled }
        val pendingApprovals = st.approvals.filter { it.status == ApprovalStatus.PENDING }

        if (pendingApprovals.isNotEmpty()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.badge(this@ProjectWorkspaceActivity, "ACTION REQUIRED · ${pendingApprovals.size}", "warn"))
                for (apr in pendingApprovals) {
                    addView(Ui5.title(this@ProjectWorkspaceActivity, "${apr.action.wire} (${apr.taskId})"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "${apr.summary}\n${apr.details}"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Approve & Resume", primary = true) {
                        val eng = AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId)
                        eng.resolveApproval(apr.id, true)
                        AutonomyForegroundService.start(this@ProjectWorkspaceActivity, projectId, setOf(apr.action))
                        main.postDelayed(livePoller, 1200L)
                        render()
                    })
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Deny") {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).resolveApproval(apr.id, false)
                        render()
                    })
                }
            })
        }

        val openAssistance = AutonomyRuntimeHolder.assistanceStore(this, projectId).pending()
        if (openAssistance.isNotEmpty()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.badge(this@ProjectWorkspaceActivity, "HUMAN ASSISTANCE NEEDED · ${openAssistance.size}", "err"))
                for (req in openAssistance.take(3)) {
                    addView(Ui5.title(this@ProjectWorkspaceActivity, req.title))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, req.description, color = "text"))
                    addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                        Ui5.ActionSpec("Resolve & Resume", "primary") {
                            AutonomyRuntimeHolder.assistanceStore(this@ProjectWorkspaceActivity, projectId).resolve(req.id, "Resolved from AI Team")
                            AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).retryFailedTasks()
                            startAutonomousRun()
                        },
                        Ui5.ActionSpec("Details", "secondary") { openAssistanceQueueDialog() },
                    )))
                }
            })
        }

        val supEvents = st.events.filter { it.type == "supervisor" }
        content.addView(Ui5.card(this).apply {
            addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                Ui5.ActionSpec("v6.0 Engineering Suite (20 Tools)", "primary") { openV6EngineeringSuiteDialog() },
                Ui5.ActionSpec("Voice Command", "secondary") { startVoiceCommand() },
            )))
        })
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Execution Supervisor (PM ↔ Workers Bridge)"))
            addView(Ui5.badge(
                this@ProjectWorkspaceActivity,
                if (supEvents.isNotEmpty()) "ACTIVE · ${supEvents.size} AUTO-INTERVENTION(S)" else "MONITORING LIVE · AUTO-HEAL ON",
                if (supEvents.isNotEmpty()) "active" else "ok",
            ))
            addView(Ui5.body(
                this@ProjectWorkspaceActivity,
                if (supEvents.isEmpty()) "Monitors workers in real time, self-heals broken commands & impossible tasks, reassigns blocked agents, and escalates to you only as a last resort."
                else "Latest decision: " + supEvents.last().message,
                color = "text_dim",
            ))
        })

        if (st.tasks.isNotEmpty()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.caps(this@ProjectWorkspaceActivity, "Live Mission Map"))
                val mapInfo = Ui5.body(this@ProjectWorkspaceActivity, "Each lane is an AI role (e.g. Developer, QA) — all roles share your configured model unless you assign separate ones. Pinch to zoom, tap a circle for details.")
                addView(MissionMapView(this@ProjectWorkspaceActivity).apply {
                    model = AutonomyMissionBridge.buildMissionModel(st, cfg)
                    onTap = { nd ->
                        mapInfo.text = "${Json.str(nd["task_id"])}: ${Json.str(nd["title"])} · ${Json.str(nd["status"])}"
                    }
                    onLongPress = { nd ->
                        taskActionsDialog(Json.str(nd["task_id"]))
                    }
                })
                addView(mapInfo)
            })
        }

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Tasks & Workers (${st.tasks.size})"))
            if (st.tasks.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "No tasks yet. Follow the Step guide above to approve your spec and generate a plan."))
            }
            for (t in st.tasks) {
                val agent = cfg.agentTemplates.firstOrNull { it.id == t.ownerAgentId }
                val resolvedProfile = cfg.modelProfiles.firstOrNull { it.id == agent?.modelProfileId } ?: fallbackProfile
                val tone = when (t.status) {
                    WorkerTaskStatus.ACCEPTED, WorkerTaskStatus.COMPLETED -> "ok"
                    WorkerTaskStatus.RUNNING, WorkerTaskStatus.STARTING, WorkerTaskStatus.UNDER_REVIEW -> "active"
                    WorkerTaskStatus.WAITING_INPUT, WorkerTaskStatus.PAUSED -> "warn"
                    WorkerTaskStatus.FAILED, WorkerTaskStatus.REJECTED -> "err"
                    else -> "muted"
                }
                addView(Ui5.badge(this@ProjectWorkspaceActivity, "${t.id} · ${t.status.wire}", tone))
                addView(Ui5.title(this@ProjectWorkspaceActivity, t.title))
                addView(Ui5.body(
                    this@ProjectWorkspaceActivity,
                    "Worker: ${agent?.name ?: t.ownerAgentId} · Model: ${resolvedProfile?.displayName ?: "Unassigned"}\n" +
                        "Files: ${t.changedFiles.size} · Attempts: ${t.attemptCount}" +
                        (if (t.validationSummary.isNotBlank()) "\nGate: ${t.validationSummary}" else "") +
                        (if (t.lastError.isNotBlank() && t.lastError != t.validationSummary) "\nError: ${t.lastError}" else ""),
                    role = "mono",
                ))
                if (t.changedFiles.isNotEmpty()) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Inspect ${t.changedFiles.size} Changed File(s)", primary = true) {
                        inspectChangedFilesDialog(t.id, t.changedFiles)
                    })
                }
                if (t.status == WorkerTaskStatus.PAUSED || t.status == WorkerTaskStatus.FAILED) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Resume / Retry ${t.id}", primary = true) {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).resumeTask(t.id)
                        render()
                    })
                } else if (!t.status.isTerminal()) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Pause ${t.id}") {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).pauseTask(t.id)
                        render()
                    })
                }
                addView(Ui5.button(this@ProjectWorkspaceActivity, "Control ${t.id} (Instruct / Reassign / Cancel)") { taskActionsDialog(t.id) })
                addView(Ui5.divider(this@ProjectWorkspaceActivity))
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Refresh Status") { render() })
        })
    }

    private fun inspectChangedFilesDialog(taskId: String, files: List<String>) {
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listBox.addView(Ui5.body(this, "Tap any file below to read, copy, or edit its contents:"))
        for (rel in files) {
            listBox.addView(Ui5.button(this, rel) { openFileDialog(rel) })
        }
        Ui5.sheetDialog(this, "$taskId — Changed Files (${files.size})", listBox, "Close")
    }

    private fun taskActionsDialog(taskId: String) {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val options = arrayOf("Send extra instruction", "Reassign worker", "Cancel task")
        AlertDialog.Builder(this).setTitle("Control $taskId").setItems(options) { _, which ->
            val eng = AutonomyRuntimeHolder.engineFor(this, projectId)
            when (which) {
                0 -> {
                    val input = Ui5.input(this, "Additional instruction for worker", minLines = 2)
                    Ui5.sheetDialog(this, "Instruction for $taskId", input, "Save", {
                        eng.addTaskInstruction(taskId, input.text.toString())
                        render()
                    }, "Cancel")
                }
                1 -> {
                    val names = cfg.agentTemplates.map { "${it.name} (${it.role})" }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("Reassign $taskId").setItems(names) { _, idx ->
                        eng.reassignTask(taskId, cfg.agentTemplates[idx].id)
                        render()
                    }.show()
                }
                2 -> {
                    eng.cancelTask(taskId)
                    render()
                }
            }
        }.show()
    }

    private fun renderFilesAndGit() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val backend = AutonomyRuntimeHolder.localBackend()
        val git = AutonomyRuntimeHolder.gitManager(this, projectId)
        val files = backend.listFiles(store.filesDir)

        // Smart Workspace Tools Card: Health Audit, Code Search, Color-Coded Diff, ZIP Export
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Smart Workspace Tools"))
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Project Health Audit", primary = true) {
                runHealthAuditAsync()
            })
            addView(Ui5.button(this@ProjectWorkspaceActivity, "GitHub & Remote Execution") { openGitHubAndActionsDialog() })
            val labOn = AutonomyRuntimeHolder.moduleManager(this@ProjectWorkspaceActivity).isInstalledAndEnabled(OptionalModuleManager.VISUAL_TEST_LAB_ID)
            addView(Ui5.button(this@ProjectWorkspaceActivity, if (labOn) "Android Visual Test Lab (Installed)" else "Install Visual Test Lab (Optional)") {
                openVisualTestLabDialog()
            })
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Architecture & Knowledge Graph") { openArchitectureExplorerAsync() })
            val pendingHelp = AutonomyRuntimeHolder.assistanceStore(this@ProjectWorkspaceActivity, projectId).pending().size
            addView(Ui5.button(this@ProjectWorkspaceActivity, if (pendingHelp > 0) "Human Assistance Queue ($pendingHelp Pending)" else "Human Assistance Queue") {
                openAssistanceQueueDialog()
            })
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Search Code Across Project") { searchCodeDialog() })
            if (st.commits.isNotEmpty()) {
                addView(Ui5.button(this@ProjectWorkspaceActivity, "View Color-Coded Diff vs Last Commit") {
                    val lastSha = st.commits.last().sha
                    val diff = git.diffAgainstCommit(lastSha)
                    Ui5.sheetDialog(
                        this@ProjectWorkspaceActivity,
                        "Diff vs ${lastSha.take(8)}",
                        Ui5Extras.diffView(this@ProjectWorkspaceActivity, diff),
                    )
                })
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Export Project as ZIP") { exportProjectZip() })
        })

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Workspace File Explorer (${files.size} files)"))
            val curPrefix = if (currentBrowseDir.isEmpty()) "" else "$currentBrowseDir/"
            val crumb = if (currentBrowseDir.isEmpty()) "/ (Project Root)" else "/ ${currentBrowseDir.replace("/", " / ")}"
            addView(Ui5.badge(this@ProjectWorkspaceActivity, crumb, "active"))

            // Top Fixed Explorer Toolbar (always on top, never buried below files)
            val topActions = ArrayList<Ui5.ActionSpec>()
            if (currentBrowseDir.isNotEmpty()) {
                topActions.add(Ui5.ActionSpec("← Up", "secondary") {
                    currentBrowseDir = currentBrowseDir.substringBeforeLast('/', "")
                    render()
                })
            }
            topActions.add(Ui5.ActionSpec("+ New File", "primary") {
                createOrEditFileDialog(curPrefix, "")
            })
            topActions.add(Ui5.ActionSpec("+ Folder", "secondary") {
                val (fWrap, fIn) = Ui5.labeledInput(this@ProjectWorkspaceActivity, "Folder Name", "e.g. utils or res/drawable")
                Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Create Folder", fWrap, "Create", {
                    val clean = fIn.text.toString().trim().trim('/').replace("..", "")
                    if (clean.isNotEmpty()) {
                        val target = File(store.filesDir, curPrefix + clean)
                        target.mkdirs()
                        currentBrowseDir = (curPrefix + clean).trim('/')
                        render()
                    }
                }, "Cancel")
            })
            addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, topActions))
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Local Syntax Validation") {
                val res = backend.runCommand(store.filesDir, "check-syntax")
                val msg = res.stdout + (if (res.stderr.isNotBlank()) "\n${res.stderr}" else "")
                Ui5.sheetDialog(this@ProjectWorkspaceActivity, if (res.ok) "Validation Passed" else "Validation Issues", Ui5.body(this@ProjectWorkspaceActivity, msg, role = "mono", color = "text"))
            })
            addView(Ui5.divider(this@ProjectWorkspaceActivity))

            // Compute immediate child folders & immediate child files in currentBrowseDir
            val activeDir = if (currentBrowseDir.isEmpty()) store.filesDir else File(store.filesDir, currentBrowseDir)
            val diskSubDirs = activeDir.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".aiwb") && it.name != ".git" }
                .map { it.name }.toSet()
            val childFolders = LinkedHashMap<String, Int>()
            for (d in diskSubDirs) childFolders[d] = 0
            val directFiles = ArrayList<String>()

            for (rel in files) {
                if (curPrefix.isNotEmpty() && !rel.startsWith(curPrefix)) continue
                val rest = rel.removePrefix(curPrefix)
                val slash = rest.indexOf('/')
                if (slash > 0) {
                    val folderName = rest.substring(0, slash)
                    childFolders[folderName] = (childFolders[folderName] ?: 0) + 1
                } else if (rest.isNotEmpty()) {
                    directFiles.add(rel)
                }
            }

            if (childFolders.isEmpty() && directFiles.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "This folder is empty."))
            } else {
                // 1. Folders first
                for ((folderName, count) in childFolders.entries.sortedBy { it.key.lowercase(Locale.US) }) {
                    val countLabel = if (count == 1) "1 file" else "$count files"
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "📁  $folderName/   ($countLabel)") {
                        currentBrowseDir = if (currentBrowseDir.isEmpty()) folderName else "$currentBrowseDir/$folderName"
                        render()
                    }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL })
                }
                // 2. Direct files in current folder
                for (rel in directFiles.sortedBy { it.lowercase(Locale.US) }) {
                    val name = rel.substringAfterLast('/')
                    val f = File(store.filesDir, rel)
                    val sz = if (f.isFile) {
                        val b = f.length()
                        if (b >= 1024) "${String.format(Locale.US, "%.1f", b / 1024.0)} KB" else "$b B"
                    } else ""
                    val icon = when {
                        name.endsWith(".kt") || name.endsWith(".java") || name.endsWith(".py") -> "🧩"
                        name.endsWith(".xml") || name.endsWith(".json") || name.endsWith(".yml") || name.endsWith(".kts") -> "⚙️"
                        name.endsWith(".md") || name.endsWith(".txt") -> "📝"
                        else -> "📄"
                    }
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "$icon  $name   ($sz)") { openFileDialog(rel) }.apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    })
                }
            }
        })

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Local Git & Snapshots (${st.commits.size})"))
            addView(Ui5.badge(this@ProjectWorkspaceActivity, "BRANCH: ${st.activeBranch}", "active"))
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Create / Switch Branch") { switchBranchDialog() })
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Create Local Snapshot Commit") {
                val commit = git.recordLocalCommit(st.activeBranch, "Manual snapshot")
                store.update { it.copy(commits = it.commits + commit) }
                Toast.makeText(this@ProjectWorkspaceActivity, "Committed ${commit.sha.take(8)}", Toast.LENGTH_SHORT).show()
                render()
            })
            for (c in st.commits.reversed().take(10)) {
                addView(Ui5.button(this@ProjectWorkspaceActivity, "${c.sha.take(8)} [${c.branch}] ${c.message} (${c.files.size} files)") {
                    val details = Ui5.body(
                        this@ProjectWorkspaceActivity,
                        "Branch: ${c.branch}\nMessage: ${c.message}\nFiles: ${c.files.joinToString(", ")}\n\nRestore workspace files to this snapshot?",
                        color = "text",
                    )
                    Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Commit ${c.sha.take(8)}", details, "Restore Snapshot", {
                        runCatching { git.checkoutCommit(c.sha) }.fold(
                            onSuccess = { restored ->
                                Toast.makeText(this@ProjectWorkspaceActivity, "Restored ${restored.size} file(s)", Toast.LENGTH_SHORT).show()
                                render()
                            },
                            onFailure = { e -> Toast.makeText(this@ProjectWorkspaceActivity, e.message, Toast.LENGTH_LONG).show() },
                        )
                    }, "Cancel")
                })
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Open Classic Guided / GitHub Sync") {
                startActivity(Intent(this@ProjectWorkspaceActivity, StandaloneActivity::class.java).apply {
                    putExtra(StandaloneActivity.EXTRA_OPEN, projectId)
                })
            })
        })
    }

    private fun searchCodeDialog() {
        val queryIn = Ui5.input(this, "Search text or symbol (e.g. fun, TODO, class)")
        Ui5.sheetDialog(this, "Search Project Code", queryIn, "Search", {
            val q = queryIn.text.toString().trim()
            if (q.isEmpty()) return@sheetDialog
            val store = AutonomyRuntimeHolder.projectStore(this, projectId)
            val matches = AutonomyRuntimeHolder.localBackend().searchContent(store.filesDir, q, 40)
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            if (matches.isEmpty()) {
                box.addView(Ui5.body(this, "No matches found for '$q'.", color = "text"))
            } else {
                box.addView(Ui5.body(this, "Found ${matches.size} match(es). Tap any match to open file:"))
                for (m in matches) {
                    box.addView(Ui5.button(this, "${m.path}:${m.lineNumber}\n${m.lineText.take(80)}") { openFileDialog(m.path) })
                }
            }
            Ui5.sheetDialog(this, "Search: $q", box, "Close")
        }, "Cancel")
    }

    private fun openFileDialog(rel: String) {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val backend = AutonomyRuntimeHolder.localBackend()
        val body = runCatching { backend.readFile(store.filesDir, rel) }.getOrElse { it.message ?: "error" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui5.buttonRow(this, listOf(
            Ui5.ActionSpec("Copy Full File") {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(rel, body))
                Toast.makeText(this, "Copied $rel", Toast.LENGTH_SHORT).show()
            },
            Ui5.ActionSpec("Delete File", tone = "danger") {
                val confirm = Ui5.body(this, "Permanently delete '$rel' from this project?", color = "text")
                Ui5.sheetDialog(this, "Delete File", confirm, "Delete", {
                    runCatching { backend.deleteFile(store.filesDir, rel) }.fold(
                        onSuccess = {
                            Toast.makeText(this, "Deleted $rel", Toast.LENGTH_SHORT).show()
                            render()
                        },
                        onFailure = { e -> Toast.makeText(this, e.message, Toast.LENGTH_LONG).show() },
                    )
                }, "Cancel")
            },
        )))
        if (rel.endsWith(".md", true)) {
            box.addView(Ui5.markdownView(this, body.take(12_000)))
        } else {
            box.addView(Ui5.body(this, body.take(12_000), role = "mono", color = "text").apply { setTextIsSelectable(true) })
        }
        Ui5.sheetDialog(this, rel, box, "Close", null, "Edit") { createOrEditFileDialog(rel, body) }
    }

    private fun createOrEditFileDialog(initialPath: String, initialContent: String) {
        val pathIn = Ui5.input(this, "Relative path (e.g. src/App.kt)", initialPath)
        val bodyIn = Ui5.input(this, "File content", initialContent, minLines = 6)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(pathIn); addView(bodyIn)
        }
        Ui5.sheetDialog(this, if (initialPath.isEmpty()) "New File" else "Edit $initialPath", box, "Save", {
            val p = pathIn.text.toString().trim()
            if (p.isEmpty()) return@sheetDialog
            runCatching {
                val store = AutonomyRuntimeHolder.projectStore(this, projectId)
                AutonomyRuntimeHolder.localBackend().writeFile(store.filesDir, p, bodyIn.text.toString())
            }.fold(
                onSuccess = {
                    Toast.makeText(this, "Saved $p", Toast.LENGTH_SHORT).show()
                    render()
                },
                onFailure = { e -> Toast.makeText(this, e.message, Toast.LENGTH_LONG).show() },
            )
        }, "Cancel")
    }

    private fun switchBranchDialog() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val branchIn = Ui5.input(this, "Branch name (e.g. aiwb/feature-x)", st.activeBranch)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui5.body(this@ProjectWorkspaceActivity, "Existing: ${st.branches.joinToString(", ")}"))
            addView(branchIn)
        }
        Ui5.sheetDialog(this, "Create / Switch Branch", box, "Switch", {
            val raw = branchIn.text.toString().trim().replace(Regex("[^A-Za-z0-9/_.-]"), "-")
            if (raw.isEmpty() || raw in setOf("main", "master")) {
                Toast.makeText(this, "Use a safe project branch name (not protected main/master)", Toast.LENGTH_LONG).show()
                return@sheetDialog
            }
            store.update { cur -> cur.copy(activeBranch = raw, branches = (cur.branches + raw).distinct()) }
            render()
        }, "Cancel")
    }

    private fun renderEvents() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Usage & Cost"))
            addView(Ui5.statRow(this@ProjectWorkspaceActivity, listOf(
                "${st.usage.size}" to "API CALLS",
                formatTokens(st.totalTokens()) to "TOKENS",
                "\$${String.format(Locale.US, "%.4f", st.totalCostUsd())}" to "EST. USD",
            )))
        })
        val failedTasks = st.tasks.filter { it.status == WorkerTaskStatus.FAILED || it.lastError.isNotBlank() }
        val lastProb = AutonomyRuntimeHolder.lastProblem(projectId)
        if (lastProb != null || failedTasks.isNotEmpty()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.caps(this@ProjectWorkspaceActivity, "Smart Troubleshooting Center"))
                if (lastProb != null) {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "${lastProb.severity.label} · ${lastProb.code}", lastProb.severity.badgeTone))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, lastProb.title, color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Explain & Fix (${lastProb.primaryAction.label})", primary = true) {
                        Ui5.problemDialog(this@ProjectWorkspaceActivity, lastProb) { act -> executeRecoveryAction(act) }
                    })
                }
                for (ft in failedTasks.take(3)) {
                    val p = ProblemClassifier.fromTaskFailure(ft, projectId)
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Diagnose ${ft.id}: ${p.title}") {
                        Ui5.problemDialog(this@ProjectWorkspaceActivity, p) { act -> executeRecoveryAction(act) }
                    })
                }
            })
        }
        val obsStore = AutonomyRuntimeHolder.observabilityStore(this, projectId)
        val commMsgs = obsStore.loadAll()
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Diagnostics & Agent Observability (${commMsgs.size} Messages)"))
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Engineering Intelligence & Audit Suite (300 Tools)", primary = true) {
                val suiteBox = LinearLayout(this@ProjectWorkspaceActivity).apply { orientation = LinearLayout.VERTICAL }
                val outContainer = LinearLayout(this@ProjectWorkspaceActivity).apply { orientation = LinearLayout.VERTICAL }
                outContainer.addView(Ui5.markdownView(this@ProjectWorkspaceActivity, "Select an audit or intelligence tool below to analyze `${st.projectId}`."))
                val filesDir = AutonomyRuntimeHolder.projectStore(this@ProjectWorkspaceActivity, projectId).filesDir
                fun runReport(title: String, block: () -> String) {
                    val md = runCatching(block).getOrElse { "Error: ${it.message}" }
                    outContainer.removeAllViews()
                    outContainer.addView(Ui5.markdownView(this@ProjectWorkspaceActivity, md))
                }
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Health & Forecast") {
                        runReport("Health & Forecast") {
                            val card = io.github.golshandvr.aiworkbench.autonomy.AutonomousHealthCardBuilder.build(st)
                            val fc = io.github.golshandvr.aiworkbench.autonomy.CostToCompletionForecaster.forecast(st)
                            val digest = io.github.golshandvr.aiworkbench.autonomy.StakeholderDigestGenerator.buildDigest(st)
                            buildString {
                                appendLine("### ${card.summary}")
                                appendLine("- Remaining tasks: ${fc.remainingTasks} | Est. remaining: $${String.format(java.util.Locale.US, "%.4f", fc.estimatedRemainingUsd)} USD")
                                appendLine()
                                append(digest)
                            }
                        }
                    },
                    Ui5.ActionSpec("Secret Hygiene") {
                        runReport("Secret Hygiene") {
                            val fileMap = LinkedHashMap<String, String>()
                            filesDir.walkTopDown().filter { it.isFile && it.length() < 120_000L }.take(80).forEach { f ->
                                val rel = f.relativeTo(filesDir).path
                                fileMap[rel] = runCatching { f.readText() }.getOrDefault("")
                            }
                            val hits = io.github.golshandvr.aiworkbench.autonomy.HardcodedSecretScanner.scanFiles(fileMap)
                            if (hits.isEmpty()) "Secret Hygiene Audit: 0 hardcoded tokens or private keys detected across ${fileMap.size} file(s)."
                            else hits.joinToString("\n") { "- [${it.ruleName}] ${it.filePath}: ${it.maskedMatch}" }
                        }
                    },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Tech Debt Radar", "primary") { runReport("Tech Debt") { TechDebtRadarEngine.scan(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Supply-Chain Audit", "ghost") { runReport("Supply Chain") { LicenseAndSupplyChainAuditor.audit(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Privacy & PII Scan", "ghost") { runReport("Privacy") { PrivacyComplianceScanner.scan(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("i18n & RTL Audit", "ghost") { runReport("i18n") { I18nRtlAuditorEngine.audit(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Perf Budget", "ghost") { runReport("Perf") { PerformanceBudgetEngine.evaluate(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Velocity Digest", "ghost") { runReport("Velocity") { ProjectVelocityDigestEngine.generate(st).markdown } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Mission Replay", "ghost") { runReport("Replay") { MissionReplayController.buildSession(st).toTranscriptMarkdown() } },
                    Ui5.ActionSpec("Mermaid Arch", "ghost") { runReport("Arch") { "```mermaid\n" + ArchitectureDiagramEngine.generateMermaid(filesDir).mermaidCode + "\n```" } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Cost Forecast", "ghost") { runReport("Cost") { CostForecastEngine.forecast(st).markdown } },
                    Ui5.ActionSpec("SQL Audit", "ghost") { runReport("SQL") { SqlMigrationAuditorEngine.audit(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Entropy Secrets", "ghost") { runReport("Entropy") { EntropySecretScannerEngine.scan(filesDir).toMarkdown() } },
                    Ui5.ActionSpec(".env Validator", "ghost") { runReport("Env") { EnvConfigValidatorEngine.validate(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Post-Mortem", "ghost") { runReport("PostMortem") { IncidentPostMortemEngine.generate(st) } },
                    Ui5.ActionSpec("Onboarding Guide", "ghost") { runReport("Onboarding") { OnboardingGuideGeneratorEngine.generate(filesDir, projectId) } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Doc Coverage", "ghost") { runReport("Docs") { DocCoverageMeterEngine.measure(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("PR Composer", "ghost") { runReport("PR") { PrDescriptionComposerEngine.compose(projectId, st.commits.flatMap { it.files }.distinct(), st.tasks.filter { it.status == WorkerTaskStatus.ACCEPTED }) } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Layer Audit", "ghost") { runReport("Layers") { LayerBoundaryEnforcerEngine.enforce(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("A11y Audit", "ghost") { runReport("A11y") { AccessibilityAuditEngine.audit(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("SBOM CycloneDX", "ghost") { runReport("SBOM") { val r = SbomCycloneDxGeneratorEngine.generate(filesDir, projectId); "## CycloneDX SBOM (${r.componentCount} components)\n```json\n${r.cycloneDxJson.take(1500)}\n```" } },
                    Ui5.ActionSpec("Release Sign-Off", "ghost") { runReport("SignOff") { ReleaseSignOffGatekeeper.evaluate(filesDir, st.tasks.none { it.status == WorkerTaskStatus.FAILED }).markdown } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Injection Scan", "ghost") { runReport("Inject") { PromptInjectionGuardEngine.scanText(st.conversations.joinToString("\n") { it.content }).toMarkdown() } },
                    Ui5.ActionSpec("Artifact Pruner", "ghost") { runReport("Prune") { val pPlan = ArtifactPrunerEngine.planPrune(filesDir); "## Artifact Pruner\n- Candidates: ${pPlan.candidatePaths.size}\n- Reclaimable: ${pPlan.reclaimableKb} KB" } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Clone Detector", "ghost") { runReport("Clones") { CodeCloneDetectorEngine.detect(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Weak Crypto", "ghost") { runReport("Crypto") { WeakCryptoAuditorEngine.audit(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("SLO Budget", "ghost") { runReport("SLO") { val total = st.tasks.size.coerceAtLeast(1); val fail = st.tasks.count { it.status == WorkerTaskStatus.FAILED }; SloErrorBudgetEngine.evaluate(total, fail).markdown } },
                    Ui5.ActionSpec("Exec Brief", "ghost") { runReport("Brief") { ExecutiveReleaseBriefEngine.generate(projectId, "6.0.0", st.tasks.filter { it.status == WorkerTaskStatus.ACCEPTED }) } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Cost Attribution", "ghost") { runReport("CostAttr") { FeatureCostAttributionEngine.analyze(st).toMarkdown() } },
                    Ui5.ActionSpec("Coverage Gaps", "ghost") { runReport("CovGap") { TestCoverageGapPrioritizer.analyze(filesDir).toMarkdown() } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Actions Security", "ghost") { runReport("GHASec") { GithubActionsSecurityAuditor.audit(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Daily Standup", "ghost") { runReport("Standup") { DailyStandupComposerEngine.compose(st) } },
                )))
                suiteBox.addView(Ui5.button(this@ProjectWorkspaceActivity, "Onboarding Readiness Score") {
                    runReport("OnboardScore") { OnboardingReadinessScorer.score(filesDir).toMarkdown() }
                })
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("LOC Profile", "ghost") { runReport("LOC") { CodebaseLocProfilerEngine.profile(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Critical Path", "ghost") { runReport("CPM") { val cp = CriticalPathCalculatorEngine.compute(st.tasks); "## DAG Critical Path (Length ${cp.length})\n- " + cp.pathTaskIds.joinToString(" -> ").ifBlank { "No tasks yet" } } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Rollback Runbook", "ghost") { runReport("Rollback") { RollbackRunbookGenerator.generate(projectId, "v6.0.0", "Android/Python") } },
                    Ui5.ActionSpec("MD Link Check", "ghost") { runReport("MDLinks") { val b = MarkdownLinkValidatorEngine.validate(filesDir); "## Markdown Link Check\n- Broken links: ${b.size}\n" + b.take(8).joinToString("\n") { "- `${it.markdownFile}` -> `${it.targetPath}`" } } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("BiDi Trojan Scan", "ghost") { runReport("BiDi") { BidiTrojanSourceScanner.scan(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Sprint Retro", "ghost") { runReport("Retro") { SprintRetroSynthesizerEngine.synthesize(st) } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("ROI & Time Saved", "ghost") { runReport("ROI") { RoiTimeSavedEstimatorEngine.estimate(st).markdown } },
                    Ui5.ActionSpec("SQLi & WebView", "ghost") { runReport("SQLi") { val sqli = SqlInjectionPatternScanner.scan(filesDir); val wv = WebViewSecurityAuditorEngine.audit(filesDir); "## SQLi & WebView Security\n- SQLi hints: ${sqli.size}\n- WebView risks: ${wv.size}" } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Gradle Tuning", "ghost") { runReport("Gradle") { GradleMemoryConfigAuditor.audit(java.io.File(filesDir, "gradle.properties")).toMarkdown() } },
                    Ui5.ActionSpec("Mission ETA", "ghost") { runReport("ETA") { val rem = st.tasks.count { it.status != WorkerTaskStatus.ACCEPTED && it.status != WorkerTaskStatus.CANCELLED }; "## Mission ETA\n- " + TaskEtaPredictorEngine.predict(rem, 2.5, 2).summary } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Offline Self-Test", "primary") { runReport("SelfTest") { OfflineSelfTestRunnerEngine.run(filesDir).toMarkdown() } },
                    Ui5.ActionSpec("Immutability Audit", "ghost") { runReport("Immut") { val h = ImmutabilityAuditorEngine.scan(filesDir); "## Data-Class Immutability Audit\n- Mutable `var` fields found: ${h.size}\n" + h.take(8).joinToString("\n") { "- `${it.file}:${it.lineNumber}`: `${it.snippet}`" } } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("Assertion Density", "ghost") { runReport("Density") { TestAssertionDensityMeter.measure(filesDir).toMarkdown() } },
                    Ui5.ActionSpec(".gitignore Audit", "ghost") { runReport("Gitignore") { val g = GitignoreSecurityAuditor.audit(filesDir); "## .gitignore Security Audit\n- Secure: ${g.secure}\n- Missing: ${g.missingPatterns.joinToString(", ").ifBlank { "None" }}" } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("DAG Wave Plan", "ghost") { runReport("Waves") { val w = DagWavePlannerEngine.planWaves(st.tasks); "## DAG Execution Waves (${w.size})\n" + w.joinToString("\n") { "- Wave ${it.waveNumber}: ${it.taskIds.joinToString(", ")}" }.ifBlank { "No tasks" } } },
                    Ui5.ActionSpec("Cognitive Load", "ghost") { runReport("Cog") { val top = CognitiveComplexityEngine.rankWorkspace(filesDir, 8); "## Cognitive Complexity Top Files\n" + top.joinToString("\n") { "- `${it.path}`: score **${it.cognitiveScore}**" } } },
                )))
                suiteBox.addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                    Ui5.ActionSpec("UTF-8 BOM Scan", "ghost") { runReport("BOM") { val b = Utf8BomDetectorEngine.findFilesWithBom(filesDir); "## UTF-8 BOM Scan\n- Files with BOM: ${b.size}\n" + b.take(8).joinToString("\n") { "- `$it`" } } },
                    Ui5.ActionSpec("Bilingual Status", "ghost") { runReport("BiStatus") { BilingualStatusCardEngine.format(466, 0, 260, true) } },
                )))
                suiteBox.addView(outContainer)
                Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Engineering Intelligence Suite", suiteBox, "Close")
            })
            addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                Ui5.ActionSpec("Full Diagnostic Log", "primary") {
                    val report = ProjectDiagnosticLogBuilder.build(st, commMsgs, AutonomyRuntimeHolder.lastProblem(projectId))
                    var activeFilter = DiagnosticLogFilter.ALL
                    val logBox = LinearLayout(this@ProjectWorkspaceActivity).apply { orientation = LinearLayout.VERTICAL }
                    fun rebuild() {
                        logBox.removeAllViews()
                        logBox.addView(Ui5.statRow(this@ProjectWorkspaceActivity, listOf(
                            "${report.totalEvents}" to "EVENTS",
                            "${report.errorCount}" to "ERRORS",
                            "${report.toolCallCount}" to "TOOLS",
                        )))
                        logBox.addView(Ui5.segmentedControl(
                            this@ProjectWorkspaceActivity,
                            DiagnosticLogFilter.entries.map { it.label },
                            DiagnosticLogFilter.entries.indexOf(activeFilter),
                        ) { idx ->
                            activeFilter = DiagnosticLogFilter.entries[idx]
                            rebuild()
                        })
                        val txt = report.formatText(activeFilter, 250)
                        logBox.addView(Ui5.button(this@ProjectWorkspaceActivity, "Copy Full Log") {
                            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("AIWorkbench Log", txt))
                            Toast.makeText(this@ProjectWorkspaceActivity, "Diagnostic log copied", Toast.LENGTH_SHORT).show()
                        })
                        logBox.addView(Ui5.body(this@ProjectWorkspaceActivity, txt, role = "mono", color = "text").apply { setTextIsSelectable(true) })
                    }
                    rebuild()
                    Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Diagnostic Log — $projectId", logBox, "Close")
                },
                Ui5.ActionSpec("Comm Graph", "secondary") {
                    val g = CommunicationGraphBuilder.build(commMsgs)
                    Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Communication Graph", Ui5.markdownView(this@ProjectWorkspaceActivity, g.renderMarkdown()), "Close")
                },
            )))
            addView(Ui5.buttonRow(this@ProjectWorkspaceActivity, listOf(
                Ui5.ActionSpec("Mission Replay", "secondary") {
                    val mId = AutonomyRuntimeHolder.missionStore(this@ProjectWorkspaceActivity, projectId).loadAll().lastOrNull()?.missionId ?: projectId
                    val verifs = AutonomyRuntimeHolder.verificationStore(this@ProjectWorkspaceActivity, projectId).loadAll()
                    val replay = MissionReplayBuilder.build(mId, commMsgs, st.events, verifs)
                    Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Mission Replay", Ui5.markdownView(this@ProjectWorkspaceActivity, replay.renderMarkdown()), "Close")
                },
                Ui5.ActionSpec("Analytics", "secondary") {
                    val analytics = CollaborationAnalyticsEngine.analyze(commMsgs, st)
                    Ui5.sheetDialog(this@ProjectWorkspaceActivity, "Collaboration Analytics", Ui5.markdownView(this@ProjectWorkspaceActivity, analytics.renderMarkdown()), "Close")
                },
            )))
        })
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Execution Events (${st.events.size})"))
            if (st.events.isEmpty()) addView(Ui5.body(this@ProjectWorkspaceActivity, "No execution events recorded yet."))
            for (ev in st.events.reversed().take(50)) {
                val tone = when (ev.type) {
                    "task_completed", "approval" -> "ok"
                    "error", "test_failed" -> "err"
                    "needs_input", "recovery" -> "warn"
                    else -> "muted"
                }
                addView(Ui5.badge(this@ProjectWorkspaceActivity, "${ev.type} · ${ev.timestamp.takeLast(9).trimEnd('Z')}", tone))
                addView(Ui5.body(this@ProjectWorkspaceActivity, ev.message, role = "mono"))
            }
        })
    }

    private fun runBg(stageLabel: String, doneToast: String, work: () -> Unit) {
        globalLoader.start(stageLabel)
        executor.execute {
            val outcome = runCatching { work() }
            main.post {
                if (isFinishing || isDestroyed) return@post
                globalLoader.stop()
                outcome.fold(
                    onSuccess = {
                        Toast.makeText(this, doneToast, Toast.LENGTH_SHORT).show()
                        render()
                    },
                    onFailure = { e ->
                        val cfg = AutonomyRuntimeHolder.configStore(this).load()
                        val resetMs = cfg.providers.filter { it.enabled }.minOfOrNull { it.quota.effectiveResetMs() } ?: 0L
                        val prob = ProblemClassifier.fromThrowable(e, stageLabel, projectId, quotaResetMs = resetMs)
                        Ui5.problemDialog(this, prob) { act -> executeRecoveryAction(act) }
                        render()
                    },
                )
            }
        }
    }


    private fun openArchitectureExplorerAsync() {
        globalLoader.start("Indexing Project Knowledge Graph & Architecture Health…")
        executor.execute {
            val outcome = runCatching {
                val pStore = AutonomyRuntimeHolder.projectStore(this, projectId)
                val st = pStore.load()
                val intelStore = AutonomyRuntimeHolder.intelligenceStore(this, projectId)
                val adrs = AutonomyRuntimeHolder.adrStore(this, projectId).loadAll()
                val lastSha = st.commits.lastOrNull()?.sha.orEmpty()
                val graph = ProjectCodeIndexer.indexWorkspace(projectId, pStore.filesDir, AutonomyRuntimeHolder.localBackend(), intelStore.load(), lastSha)
                intelStore.save(graph)
                val archHealth = ArchitectureHealthAnalyzer.analyze(graph, adrs, st, pStore.filesDir, AutonomyRuntimeHolder.localBackend())
                Triple(graph, adrs, archHealth)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                globalLoader.stop()
                outcome.fold(
                    onSuccess = { (graph, _, archHealth) ->
                        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        box.addView(Ui5.statRow(this, listOf(
                            "${graph.observedFiles.size}" to "FILES",
                            "${graph.moduleDependencyMap().size}" to "MODULES",
                            "${archHealth.confirmedIssues.size}" to "ARCH ISSUES",
                        )))
                        box.addView(Ui5.button(this, "1. Architecture Tree", primary = true) {
                            Ui5.sheetDialog(this, "Architecture Tree", Ui5.markdownView(this, graph.renderArchitectureTree()), "Close")
                        })
                        box.addView(Ui5.button(this, "2. Dependency Graph") {
                            Ui5.sheetDialog(this, "Dependency Graph", Ui5.markdownView(this, graph.renderDependencyGraph()), "Close")
                        })
                        box.addView(Ui5.button(this, "3. Feature Map") {
                            Ui5.sheetDialog(this, "Feature Map", Ui5.markdownView(this, graph.renderFeatureMap()), "Close")
                        })
                        box.addView(Ui5.button(this, "4. Module Catalog") {
                            Ui5.sheetDialog(this, "Module Catalog", Ui5.markdownView(this, graph.renderModuleCatalog()), "Close")
                        })
                        box.addView(Ui5.button(this, "5. Architecture Decision History (ADRs)") {
                            val md = AutonomyRuntimeHolder.adrStore(this, projectId).renderHistoryMarkdown()
                            Ui5.sheetDialog(this, "ADR History", Ui5.markdownView(this, md), "Close")
                        })
                        box.addView(Ui5.button(this, "Multi-Dimensional Architecture Health") {
                            Ui5.sheetDialog(this, "Architecture Health", Ui5.markdownView(this, archHealth.toMarkdown()), "Close")
                        })
                        Ui5.sheetDialog(this, "Project Intelligence & Architecture", box, "Close")
                    },
                    onFailure = { e ->
                        val prob = ProblemClassifier.fromThrowable(e, "Index Project Knowledge Graph", projectId)
                        Ui5.problemDialog(this, prob) { act -> executeRecoveryAction(act) }
                    },
                )
            }
        }
    }

    private fun openAssistanceQueueDialog() {
        val store = AutonomyRuntimeHolder.assistanceStore(this, projectId)
        val pending = store.pending()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui5.body(this, store.pendingBatchSummary(), color = "text"))
        if (pending.isEmpty()) {
            box.addView(Ui5.body(this, "No pending human decisions or image requests. Workers are operating autonomously."))
        } else {
            for (req in pending) {
                val tone = if (req.priority.blockingByDefault) "err" else "warn"
                box.addView(Ui5.badge(this, "${req.priority.wire} · ${req.category.label}", tone))
                box.addView(Ui5.title(this, req.title))
                box.addView(Ui5.body(this, req.description, color = "text"))
                if (req.preparedInstructions.isNotBlank()) {
                    box.addView(Ui5.body(this, req.preparedInstructions, role = "mono", color = "text_dim"))
                }
                box.addView(Ui5.button(this, "Respond & Resolve ${req.id}", primary = req.priority.blockingByDefault) {
                    val replyIn = Ui5.input(this, "Your decision or note", minLines = 2)
                    Ui5.sheetDialog(this, "Resolve ${req.id}", replyIn, "Submit", {
                        store.resolve(req.id, replyIn.text.toString().trim().ifEmpty { "Approved by owner" })
                        Toast.makeText(this, "Resolved ${req.id}", Toast.LENGTH_SHORT).show()
                        render()
                    }, "Cancel")
                })
                box.addView(Ui5.divider(this))
            }
        }
        Ui5.sheetDialog(this, "Human Assistance Queue", box, "Close")
    }


    /**
     * End-to-End Self-Healing GitHub Actions APK Build & Workflow Dispatcher (CICD-01..CICD-20).
     *
     * Fixes all 5 root causes of workflow dispatch failures:
     * 1. Smartly discovers build.yml/android.yml/apk.yml/ci.yml (never hardcodes missing ci.yml)
     * 2. Auto-synthesizes modern Android APK workflow if absent
     * 3. Auto-upgrades deprecated @v2/@v3 actions to @v4 and injects workflow_dispatch: if missing
     * 4. Pushes workspace to activeBranch AND registers workflow on defaultBranch (GitHub 404 fix!)
     * 5. Dispatches on activeBranch with automatic indexing retry and logs ExplainableCiTimeline
     */
    private fun triggerAutonomousApkBuildOnGitHub() {
        val vault = TokenVault(this)
        val ghStore = AutonomyRuntimeHolder.githubBindingStore(this, projectId)
        val runStore = AutonomyRuntimeHolder.remoteExecutionStore(this, projectId)
        val binding = ghStore.load()
        if (!binding.isBound) {
            openGitHubAndActionsDialog()
            return
        }
        runBg("Auto-healing workflow, syncing GitHub & dispatching APK build…", "GitHub Actions APK build dispatched") {
            val tok = vault.load() ?: error("GitHub token missing. Connect GitHub in GitHub & Remote Execution first.")
            val store = AutonomyRuntimeHolder.projectStore(this, projectId)
            val localBackend = AutonomyRuntimeHolder.localBackend()
            val rels = localBackend.listFiles(store.filesDir)
            val fileMap = LinkedHashMap<String, String>()
            for (rel in rels.take(120)) {
                fileMap[rel] = localBackend.readFile(store.filesDir, rel)
            }
            val actionsBackend = GitHubActionsBackend(tok)
            val remoteWorkflows = runCatching { actionsBackend.discoverWorkflows(binding.owner, binding.repoName) }.getOrDefault(emptyList())

            // 1. Prepare, auto-synthesize, upgrade @v4, and inject workflow_dispatch:
            val prepared = io.github.golshandvr.aiworkbench.autonomy.AutonomousApkDeliveryOrchestrator.prepareWorkflowForDispatch(
                workspaceFiles = fileMap,
                remoteWorkflows = remoteWorkflows,
            )
            fileMap[prepared.workflowPath] = prepared.workflowYaml
            if (prepared.wasSynthesized || prepared.wasPatched) {
                localBackend.writeFile(store.filesDir, prepared.workflowPath, prepared.workflowYaml)
            }

            // 2. Duplicate workflow storm guard
            val activeBranch = binding.activeBranch.ifBlank { binding.defaultBranch.ifBlank { "main" } }
            val defaultBranch = binding.defaultBranch.ifBlank { "main" }
            val stormCheck = io.github.golshandvr.aiworkbench.autonomy.CiConcurrencyStormGuard.check(
                existingRuns = runStore.loadAll(),
                workflowFile = prepared.workflowFileName,
                targetRef = activeBranch,
            )
            if (!stormCheck.allowNewDispatch && stormCheck.existingActiveRun != null) {
                val polled = runCatching { actionsBackend.poll(stormCheck.existingActiveRun) }.getOrDefault(stormCheck.existingActiveRun)
                runStore.upsert(polled)
                return@runBg
            }

            // 3. Push full workspace to activeBranch AND register workflow on defaultBranch if needed
            val ghClient = GitHubLifecycleClient(tok)
            ghClient.pushBranchFiles(
                binding = binding,
                branch = activeBranch,
                files = fileMap,
                commitMessage = "AI Workbench auto-sync for APK build (${fileMap.size} file(s))",
            )
            val regPlan = io.github.golshandvr.aiworkbench.autonomy.DefaultBranchWorkflowRegistrationPlanner.plan(
                workflowFile = prepared.workflowFileName,
                activeBranch = activeBranch,
                defaultBranch = defaultBranch,
                remoteWorkflows = remoteWorkflows,
            )
            if (regPlan.mustRegisterOnDefaultBranch) {
                ghClient.pushBranchFiles(
                    binding = binding,
                    branch = defaultBranch,
                    files = linkedMapOf(prepared.workflowPath to prepared.workflowYaml),
                    commitMessage = "AI Workbench: register ${prepared.workflowFileName} on $defaultBranch for workflow_dispatch",
                )
            }

            // 4. Dispatch on activeBranch with automatic 1.5s retry if GitHub is still indexing a new workflow
            val req = RemoteExecutionRequest(
                projectId = projectId,
                repositoryId = binding.repositoryId,
                owner = binding.owner,
                repoName = binding.repoName,
                workflowFile = prepared.workflowFileName,
                ref = activeBranch,
                commitSha = "",
            )
            val run = try {
                actionsBackend.dispatch(req)
            } catch (firstErr: Exception) {
                val step = io.github.golshandvr.aiworkbench.autonomy.SelfHealingDispatchStateMachine.nextRecoveryStep(firstErr.message.orEmpty(), 1)
                if (step == io.github.golshandvr.aiworkbench.autonomy.DispatchRecoveryStep.REGISTER_WORKFLOW_ON_DEFAULT_BRANCH ||
                    step == io.github.golshandvr.aiworkbench.autonomy.DispatchRecoveryStep.BACKOFF_AND_RETRY
                ) {
                    runCatching { Thread.sleep(1500L) }
                    actionsBackend.dispatch(req)
                } else {
                    throw firstErr
                }
            }
            runStore.upsert(run)

            // 5. Post ExplainableCiTimeline directly into PM Chat for full transparency
            val timeline = io.github.golshandvr.aiworkbench.autonomy.ExplainableCiTimeline.formatStatus(
                repoFullName = binding.fullName,
                workflowFile = prepared.workflowFileName,
                branch = activeBranch,
                prepNotes = prepared.notes,
                run = run,
            )
            store.update { cur ->
                cur.copy(
                    conversations = cur.conversations + ChatMessage(
                        id = "MSG-${java.util.UUID.randomUUID().toString().take(8)}",
                        role = "manager",
                        content = timeline,
                        timestamp = io.github.golshandvr.aiworkbench.core.State.nowUtc(),
                    ),
                )
            }
        }
    }

    private fun openGitHubAndActionsDialog() {
        val vault = AutonomyRuntimeHolder.githubTokenVault(this)
        val bindStore = AutonomyRuntimeHolder.githubBindingStore(this, projectId)
        val runStore = AutonomyRuntimeHolder.remoteExecutionStore(this, projectId)
        val binding = bindStore.load()
        val runs = runStore.loadAll()

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui5.badge(this, if (vault.has()) "GITHUB CONNECTED (KEYSTORE)" else "NOT CONNECTED", if (vault.has()) "ok" else "warn"))
        val repoUrl = if (binding.isBound) binding.htmlUrl.ifEmpty { "https://github.com/${binding.fullName}" } else ""
        box.addView(Ui5.body(
            this,
            if (binding.isBound) "Repo: ${binding.fullName} (ID ${binding.repositoryId}, ${if (binding.isPrivate) "Private" else "Public"})\nURL: $repoUrl\nSync: ${binding.syncState.wire} · Branch: ${binding.activeBranch}"
            else "Local-only project. Connect GitHub to auto-create a private repository, push workspace files, or dispatch GitHub Actions.",
            role = "mono",
            color = "text",
        ).apply { setTextIsSelectable(true) })
        if (binding.isBound && repoUrl.isNotEmpty()) {
            box.addView(Ui5.buttonRow(this, listOf(
                Ui5.ActionSpec("Open on GitHub", "primary") { openExternalUrl(repoUrl) },
                Ui5.ActionSpec("Copy URL", "secondary") {
                    val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("GitHub Repo", repoUrl))
                    Toast.makeText(this, "Copied: $repoUrl", Toast.LENGTH_SHORT).show()
                },
                Ui5.ActionSpec("Releases / APKs", "secondary") { openExternalUrl("$repoUrl/releases") },
            )))
        }
        val tokenActions = ArrayList<Ui5.ActionSpec>()
        tokenActions.add(Ui5.ActionSpec(if (vault.has()) "Update Token" else "Connect GitHub", if (!vault.has()) "primary" else "secondary") {
            val (tokWrap, tokIn) = Ui5.labeledInput(this, "GitHub Fine-Grained Token", "ghp_... or github_pat_...")
            tokIn.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            Ui5.sheetDialog(this, "Connect GitHub", tokWrap, "Save Encrypted", {
                val tk = tokIn.text.toString().trim()
                if (tk.isNotEmpty()) {
                    vault.save(tk)
                    Toast.makeText(this, "GitHub token saved in Android Keystore", Toast.LENGTH_SHORT).show()
                    render()
                }
            }, "Cancel")
        })
        if (vault.has()) {
            tokenActions.add(Ui5.ActionSpec("Disconnect", "danger") {
                vault.clear()
                Toast.makeText(this, "GitHub token removed from Keystore", Toast.LENGTH_SHORT).show()
                render()
            })
        }
        box.addView(Ui5.buttonRow(this, tokenActions))

        box.addView(Ui5.button(this, "Run Pre-Push Release Readiness Audit") {
            globalLoader.start("Auditing syntax, secret leaks, CI workflow & readiness…")
            executor.execute {
                val res = runCatching {
                    val pStore = AutonomyRuntimeHolder.projectStore(this, projectId)
                    ReleaseReadinessAuditor.evaluate(
                        state = pStore.load(),
                        filesDir = pStore.filesDir,
                        backend = AutonomyRuntimeHolder.localBackend(),
                        githubBinding = bindStore.load(),
                    )
                }
                main.post {
                    if (isFinishing || isDestroyed) return@post
                    globalLoader.stop()
                    res.fold(
                        onSuccess = { report ->
                            val rBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                            val tone = if (report.readyToShip) "ok" else if (report.grade == "F") "err" else "warn"
                            rBox.addView(Ui5.badge(this, "SCORE ${report.score}/100 · GRADE ${report.grade}", tone))
                            rBox.addView(Ui5.markdownView(this, report.toMarkdown()))
                            Ui5.sheetDialog(this, "Release Readiness — $projectId", rBox, "Close")
                        },
                        onFailure = { e -> Toast.makeText(this, e.message ?: "Audit failed", Toast.LENGTH_LONG).show() },
                    )
                }
            }
        })
        box.addView(Ui5.button(this, "Generate CI Workflow (.github/workflows/ci.yml)") {
            runBg("Detecting project stack & generating CI workflow…", "Generated .github/workflows/ci.yml") {
                val pStore = AutonomyRuntimeHolder.projectStore(this, projectId)
                val backend = AutonomyRuntimeHolder.localBackend()
                val files = backend.listFiles(pStore.filesDir)
                val generated = CiWorkflowGenerator.generate(files, projectId)
                backend.writeFile(pStore.filesDir, generated.relativePath, generated.yamlContent)
                val check = backend.runCommand(pStore.filesDir, "validate-yaml ${generated.relativePath}")
                if (!check.ok) error("Generated YAML validation failed: ${check.stderr}")
            }
        })

        if (vault.has()) {
            box.addView(Ui5.button(this, if (binding.isBound) "Verify / Re-Sync Repository" else "Create Private GitHub Repo & Bind", primary = !binding.isBound) {
                runBg("Creating / binding private GitHub repository…", "GitHub repository bound") {
                    val tok = vault.load() ?: error("GitHub token missing")
                    val b = GitHubLifecycleClient(tok).createOrBindRepositoryIdempotent(projectId, projectId, isPrivate = true)
                    bindStore.update { b }
                    val url = b.htmlUrl.ifEmpty { "https://github.com/${b.fullName}" }
                    AutonomyRuntimeHolder.projectStore(this, projectId).update { cur ->
                        cur.copy(conversations = cur.conversations + ChatMessage(
                            id = "MSG-${UUID.randomUUID().toString().take(8)}",
                            role = "manager",
                            content = "GitHub repository bound successfully: $url (branch: ${b.activeBranch}, private: ${b.isPrivate}).",
                            timestamp = State.nowUtc(),
                        ))
                    }
                }
            })
        }
        if (binding.isBound && vault.has()) {
            box.addView(Ui5.buttonRow(this, listOf(
                Ui5.ActionSpec("Push Files to GitHub", "primary") {
                    runBg("Pushing workspace files to ${binding.fullName}…", "Workspace pushed to ${binding.activeBranch}") {
                        val tok = vault.load() ?: error("GitHub token missing")
                        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
                        val localBackend = AutonomyRuntimeHolder.localBackend()
                        val rels = localBackend.listFiles(store.filesDir)
                        if (rels.isEmpty()) error("No workspace files to push yet")
                        val fileMap = LinkedHashMap<String, String>()
                        for (rel in rels.take(120)) {
                            fileMap[rel] = localBackend.readFile(store.filesDir, rel)
                        }
                        GitHubLifecycleClient(tok).pushBranchFiles(
                            binding = binding,
                            branch = binding.activeBranch.ifEmpty { "aiwb/main" },
                            files = fileMap,
                            commitMessage = "AI Workbench sync: ${fileMap.size} file(s)",
                        )
                    }
                },
                Ui5.ActionSpec("Build APK / Run CI", "secondary") {
                    triggerAutonomousApkBuildOnGitHub()
                },
            )))
            if (runs.any { !it.state.isTerminal() && it.remoteRunId > 0L }) {
                box.addView(Ui5.button(this, "Refresh Active Workflow Status") {
                    runBg("Polling GitHub Actions runs…", "Workflow statuses updated") {
                        val tok = vault.load() ?: error("GitHub token missing")
                        val backend = GitHubActionsBackend(tok)
                        for (r in runs.filter { !it.state.isTerminal() && it.remoteRunId > 0L }) {
                            runStore.upsert(backend.poll(r))
                        }
                    }
                })
            }
        }
        if (runs.isNotEmpty()) {
            box.addView(Ui5.divider(this))
            box.addView(Ui5.caps(this, "Recent Remote Runs (${runs.size})"))
            for (r in runs.reversed().take(5)) {
                val label = "[${r.state.wire.uppercase(Locale.US)}] ${r.request.workflowFile} (#${r.remoteRunId}) ${r.conclusion}".trim()
                if (r.htmlUrl.startsWith("https://")) {
                    box.addView(Ui5.button(this, "$label  ↗") { openExternalUrl(r.htmlUrl) })
                } else {
                    box.addView(Ui5.body(this, label, role = "mono"))
                }
            }
        }
        Ui5.sheetDialog(this, "GitHub & Remote Execution", box, "Close")
    }

    private fun openVisualTestLabDialog() {
        val mgr = AutonomyRuntimeHolder.moduleManager(this)
        val installed = mgr.isInstalledAndEnabled(OptionalModuleManager.VISUAL_TEST_LAB_ID)
        val manifest = OptionalModuleManager.builtInVisualTestLabManifest("1.0.0")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui5.badge(this, if (installed) "INSTALLED · v${manifest.version} (DECLARATIVE)" else "NOT INSTALLED (OPTIONAL)", if (installed) "ok" else "muted"))
        box.addView(Ui5.body(this, manifest.description, color = "text"))
        if (!installed) {
            box.addView(Ui5.body(this, "Package SHA-256: ${manifest.packageSha256.take(24)}…\nZero executable code loaded; runs Android Emulator remotely via GitHub Actions.", role = "mono"))
            box.addView(Ui5.button(this, "Verify & Install Visual Test Lab", primary = true) {
                val (ok, msg) = mgr.installOrUpdate(manifest, manifest.packageSha256)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (ok) render()
            })
        } else {
            box.addView(Ui5.caps(this, "Available Remote Emulator Profiles"))
            for (prof in AndroidTestProfiles.PREDEFINED) {
                box.addView(Ui5.body(this, "• ${prof.label} (${prof.resolution}, ${prof.theme})", color = "text"))
            }
            box.addView(Ui5.button(this, "Uninstall Visual Test Lab (Keeps Project Data)") {
                mgr.uninstall(OptionalModuleManager.VISUAL_TEST_LAB_ID)
                Toast.makeText(this, "Visual Test Lab uninstalled", Toast.LENGTH_SHORT).show()
                render()
            })
        }
        Ui5.sheetDialog(this, "Android Visual Test Lab", box, "Close")
    }

    private fun startVoiceCommand() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a command (Persian or English)…")
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_VOICE_CMD)
        }.onFailure {
            val voiceIn = Ui5.input(this, "Speech recognizer unavailable — type voice command")
            Ui5.sheetDialog(this, "Voice Command", voiceIn, "Run", {
                val txt = voiceIn.text.toString().trim()
                if (txt.isNotEmpty()) handleVoiceCommand(txt)
            }, "Cancel")
        }
    }

    private fun handleVoiceCommand(transcript: String) {
        val parsed = VoiceCommandRouter.parse(transcript)
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        when (parsed.kind) {
            VoiceIntentKind.STATUS_BRIEFING -> {
                val msg = VoiceCommandRouter.buildSpokenBriefing(store.load(), AutonomyRuntimeHolder.isRunning(projectId))
                Ui5.sheetDialog(this, "Voice Briefing", Ui5.body(this, msg, color = "text"), "OK")
            }
            VoiceIntentKind.START_BUILD -> startAutonomousRun()
            VoiceIntentKind.STOP_BUILD -> {
                AutonomyRuntimeHolder.cancelProject(projectId)
                Toast.makeText(this, "Stopping build…", Toast.LENGTH_SHORT).show()
                render()
            }
            VoiceIntentKind.RUN_AUDIT -> openV6EngineeringSuiteDialog()
            VoiceIntentKind.OPEN_GITHUB -> openGitHubAndActionsDialog()
            VoiceIntentKind.CREATE_DEBUG_TASK -> {
                val st = store.load()
                val task = AutonomousTask(
                    id = "T${st.tasks.size + 1}",
                    title = "Voice Debug: ${parsed.extractedArg.take(48)}",
                    description = parsed.extractedArg,
                    ownerAgentId = "tpl-debugger",
                    status = WorkerTaskStatus.QUEUED,
                    priority = 95,
                )
                store.update { it.copy(tasks = it.tasks + task) }
                Toast.makeText(this, "Queued ${task.id} for Debugger", Toast.LENGTH_SHORT).show()
                render()
            }
            VoiceIntentKind.SEND_TO_PM -> {
                chatDraftText = parsed.extractedArg
                switchToTab("chat")
            }
        }
    }

    private fun openV6EngineeringSuiteDialog() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val backend = AutonomyRuntimeHolder.localBackend()
        val git = AutonomyRuntimeHolder.gitManager(this, projectId)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        box.addView(Ui5.caps(this, "CI, Vision & Crash Recovery (#0A, #0B, #1, #2, #4, #19)"))
        box.addView(Ui5.button(this, "1. CI Auto-Heal from Log Paste / Actions (#0A, #1)") {
            val logIn = Ui5.input(this, "Paste failing GitHub Actions job log or error output", minLines = 5)
            Ui5.sheetDialog(this, "CI Log Analyzer & Auto-Heal", logIn, "Create Auto-Heal Task", {
                val diag = GitHubActionsLogStreamer.analyzeLogText(0L, "ci-job", logIn.text.toString())
                val task = CiAutoHealEngine.buildAutoHealTask(store.load(), diag)
                store.update { it.copy(tasks = it.tasks + task) }
                Toast.makeText(this, "Created ${task.id}: ${task.title}", Toast.LENGTH_LONG).show()
                render()
            }, "Cancel")
        })
        box.addView(Ui5.button(this, "2. Crash-to-PR Stacktrace Triage (#19)") {
            val traceIn = Ui5.input(this, "Paste Logcat / Stacktrace or GitHub Issue crash", minLines = 5)
            Ui5.sheetDialog(this, "Crash-to-PR Engine", traceIn, "Create Regression & Fix Task", {
                val plan = CrashToPrEngine.triageCrash(store.load(), traceIn.text.toString(), backend.listFiles(store.filesDir))
                store.update { it.copy(tasks = it.tasks + plan.regressionTask) }
                Ui5.sheetDialog(this, "Crash Triage Ready", Ui5.markdownView(this, "**Task:** ${plan.regressionTask.id}\n**PR Title:** ${plan.suggestedPrTitle}\n\n${plan.suggestedPrBody}"), "OK")
                render()
            }, "Cancel")
        })
        box.addView(Ui5.button(this, "3. Visual Diff Timeline (#0B, #2)") {
            val snaps = AutonomyRuntimeHolder.visualTimelineStore(this, projectId).loadAll()
            val text = if (snaps.isEmpty()) "No emulator screenshots recorded yet. Run Visual Test Lab in GitHub Actions to capture Midnight/Daylight snapshots."
            else snaps.takeLast(12).joinToString("\n") { "[${it.verdict}] ${it.screenName} (${it.theme}) @ ${it.commitSha.take(8)} — ${it.visionNotes.take(80)}" }
            Ui5.sheetDialog(this, "Visual Diff Timeline", Ui5.body(this, text, role = "mono", color = "text"), "Close")
        })

        box.addView(Ui5.caps(this, "Code Intelligence, Security & Modernization (#5, #8, #13, #14, #15)"))
        box.addView(Ui5.button(this, "4. On-Device Symbol & Reference Graph (#5)") {
            val idx = OnDeviceSymbolGraph.indexWorkspace(store.filesDir, backend)
            Ui5.sheetDialog(this, "Symbol Graph (${idx.definitions.size})", Ui5.markdownView(this, idx.toMarkdown()), "Close")
        })
        box.addView(Ui5.button(this, "5. Interactive Mission Replay & Time-Travel (#8)") {
            val frames = MissionReplayEngine.buildTimeline(store.load(), AutonomyRuntimeHolder.observabilityStore(this, projectId).loadAll())
            val rBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            for (f in frames.reversed().take(20)) {
                if (f.rollbackSha.isNotEmpty()) {
                    rBox.addView(Ui5.button(this, "#${f.step} [ROLLBACK] ${f.summary}") {
                        MissionReplayEngine.timeTravelRollback(git, f.rollbackSha)
                        Toast.makeText(this, "Time-traveled workspace to ${f.rollbackSha.take(8)}", Toast.LENGTH_SHORT).show()
                        render()
                    })
                } else {
                    rBox.addView(Ui5.body(this, "#${f.step} [${f.actor}] ${f.summary}", role = "mono"))
                }
            }
            Ui5.sheetDialog(this, "Mission Replay (${frames.size} steps)", rBox, "Close")
        })
        box.addView(Ui5.button(this, "6. Deep Security & STRIDE Threat Audit (#15)") {
            val report = DeepSecurityThreatAuditor.audit(projectId, store.filesDir, backend)
            Ui5.sheetDialog(this, "STRIDE Security Audit", Ui5.markdownView(this, report.toMarkdown()), "Close")
        })
        box.addView(Ui5.button(this, "7. Legacy Modernization Plan (#14)") {
            val plan = LegacyModernizationEngine.analyze(store.filesDir, backend)
            Ui5.sheetDialog(this, "Legacy Modernization", Ui5.markdownView(this, plan.toMarkdown()), "Close")
        })
        box.addView(Ui5.button(this, "8. Generate Chaos & Resilience Test Task (#13)") {
            val task = ChaosTestGenerator.buildChaosTask(store.load(), backend.listFiles(store.filesDir))
            store.update { it.copy(tasks = it.tasks + task) }
            Toast.makeText(this, "Queued ${task.id}: ${task.title}", Toast.LENGTH_SHORT).show()
            render()
        })

        box.addView(Ui5.caps(this, "Autonomy, Memory & Release Studio (#3, #6, #11, #12, #16, #17)"))
        box.addView(Ui5.button(this, "9. Dual-Model Adversarial Review Plan (#3)") {
            val cfg = AutonomyRuntimeHolder.configStore(this).load()
            val plan = DualModelReviewCoordinator.buildReviewPlan(cfg, authorModelId = cfg.modelProfiles.firstOrNull()?.modelId.orEmpty(), diffs = emptyMap())
            val msg = if (plan == null) "Configure at least 1 enabled model first."
            else "Reviewer: ${plan.reviewerProfile.displayName} (${plan.reviewerProvider.name})\nIndependent model: ${plan.independentModelVerified}"
            Ui5.sheetDialog(this, "Dual-Model Adversarial Review", Ui5.body(this, msg, color = "text"), "Close")
        })
        box.addView(Ui5.button(this, "10. Overnight Sprint Policy & Morning Briefing (#11)") {
            val pStore = AutonomyRuntimeHolder.overnightPolicyStore(this)
            val pol = pStore.load()
            val briefing = OvernightSprintPlanner.buildMorningBriefing(store.load(), pol)
            Ui5.sheetDialog(this, "Overnight Sprint (${if (pol.enabled) "ON" else "OFF"})", Ui5.markdownView(this, briefing), if (pol.enabled) "Disable" else "Enable (Wi-Fi + Charging)", {
                pStore.save(pol.copy(enabled = !pol.enabled))
                Toast.makeText(this, "Overnight Sprint updated", Toast.LENGTH_SHORT).show()
            }, "Close")
        })
        box.addView(Ui5.button(this, "11. Cross-Project Engineering Memory (#12)") {
            val lessons = AutonomyRuntimeHolder.crossProjectMemoryStore(this).loadAll()
            val md = if (lessons.isEmpty()) "No cross-project lessons saved yet." else lessons.joinToString("\n") { "- **[${it.stack}]** ${it.errorPattern} -> ${it.provenFix} (from `${it.sourceProjectId}`)" }
            Ui5.sheetDialog(this, "Engineering Memory (${lessons.size})", Ui5.markdownView(this, md), "Close")
        })
        box.addView(Ui5.button(this, "12. Autonomous Release & Store Kit Studio (#16)") {
            val kit = ReleaseStoreKitGenerator.generate(store.load(), store.filesDir, backend, "v1.0.0")
            backend.writeFile(store.filesDir, "RELEASE_NOTES.md", kit.releaseNotesMd)
            Ui5.sheetDialog(this, "Release & Store Kit (Saved RELEASE_NOTES.md)", Ui5.markdownView(this, kit.releaseNotesMd), "Close")
        })
        box.addView(Ui5.button(this, "13. Declarative Plugin Marketplace (#20)") {
            startActivity(Intent(this, LibraryActivity::class.java))
        })

        Ui5.sheetDialog(this, "v6.0 Engineering Suite", box, "Close")
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
        const val EXTRA_OPEN_GITHUB = "open_github"
        private const val STATE_TAB = "active_tab"
        private const val STATE_BROWSE_DIR = "browse_dir"
        private const val STATE_CHAT_DRAFT = "chat_draft"
        private const val REQ_EXPORT_ZIP = 4301
        private const val REQ_ATTACH_CHAT_FILE = 4302
        private const val REQ_VOICE_CMD = 4303
        private const val MAX_ATTACHMENT_BYTES = 15 * 1024 * 1024

        private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (total < limit) {
                val n = read(buf, 0, minOf(buf.size, limit - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            return out.toByteArray()
        }
    }
}
