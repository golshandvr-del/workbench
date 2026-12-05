package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.golshandvr.aiworkbench.autonomy.ApprovalStatus
import io.github.golshandvr.aiworkbench.autonomy.AutonomyMissionBridge
import io.github.golshandvr.aiworkbench.autonomy.ProjectHealthAudit
import io.github.golshandvr.aiworkbench.autonomy.QuotaParser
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

    private val tabs = listOf("chat" to "PM Chat", "team" to "AI Team", "files" to "Files", "events" to "Events")

    private val livePoller = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            if (AutonomyRuntimeHolder.isRunning(projectId)) {
                if (activeTab == "team" || activeTab == "events") render()
                main.postDelayed(this, 1500L)
            } else {
                render()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        projectId = intent?.getStringExtra(EXTRA_PROJECT_ID).orEmpty().ifEmpty { "default-project" }
        activeTab = savedInstanceState?.getString(STATE_TAB) ?: "chat"
        title = projectId

        AutonomyRuntimeHolder.projectStore(this, projectId).recoverInterruptedTasks()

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
        }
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
        AutonomyForegroundService.start(this, projectId)
        switchToTab("team")
        main.removeCallbacks(livePoller)
        main.postDelayed(livePoller, 1200L)
        Toast.makeText(this, "Autonomous workers started — watching live progress", Toast.LENGTH_SHORT).show()
    }

    private fun render() {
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
        n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
        n >= 1_000 -> "%.1fk".format(n / 1_000.0)
        else -> "$n"
    }

    private fun renderProjectHeader() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val done = st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
        val total = st.tasks.size
        val pct = if (total == 0) 0 else (done * 100) / total
        val active = st.tasks.count { it.status.isActive() }
        val thirdMetric = if (st.totalCostUsd() > 0.0) {
            "\$${"%.3f".format(st.totalCostUsd())}" to "EST. COST"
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
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val hasModel = cfg.providers.any { it.enabled } && cfg.modelProfiles.any { it.enabled }
        val isRunning = AutonomyRuntimeHolder.isRunning(projectId)
        val pendingApprovals = st.approvals.count { it.status == ApprovalStatus.PENDING }
        val openTasks = st.tasks.count { !it.status.isTerminal() }
        val acceptedTasks = st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }

        content.addView(Ui5.card(this).apply {
            when {
                !hasModel -> {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 1/5 · CONNECT AI", "warn"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "Add at least 1 API provider and model profile. One model automatically powers both the Project Manager and all Workers.", color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Configure API & Model", primary = true) {
                        startActivity(Intent(this@ProjectWorkspaceActivity, ProvidersSettingsActivity::class.java))
                    })
                }
                !isRunning && cfg.providers.filter { it.enabled }.all { it.quota.isInCooldown() } -> {
                    val soonestReset = cfg.providers.filter { it.enabled }.minOfOrNull { it.quota.effectiveResetMs() } ?: 0L
                    val countdown = QuotaParser.formatCountdown(soonestReset)
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "API QUOTA LIMIT REACHED · RESETS IN $countdown", "err"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "All configured API providers hit their rate limit. Add a free backup API (e.g. Groq or Gemini) so Auto-Failover continues immediately, or wait for the reset.", color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Add Backup API / Check Quota", primary = true) {
                        startActivity(Intent(this@ProjectWorkspaceActivity, ProvidersSettingsActivity::class.java))
                    })
                }
                isRunning -> {
                    val liveMsg = AutonomyRuntimeHolder.liveStatus(projectId).ifEmpty { "Autonomous workers are building your project…" }
                    addView(LoadingShimmerBar(this@ProjectWorkspaceActivity))
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 4/5 · BUILDING LIVE", "active"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, liveMsg, color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Stop Execution") {
                        AutonomyRuntimeHolder.cancelProject(projectId)
                        Toast.makeText(this@ProjectWorkspaceActivity, "Cancellation signal sent", Toast.LENGTH_SHORT).show()
                        render()
                    })
                }
                pendingApprovals > 0 -> {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "ACTION REQUIRED · $pendingApprovals APPROVAL(S)", "warn"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "A worker paused for your permission before proceeding.", color = "text"))
                    if (activeTab != "team") {
                        addView(Ui5.button(this@ProjectWorkspaceActivity, "Review Pending Approvals", primary = true) { switchToTab("team") })
                    }
                }
                st.spec.summary.isBlank() -> {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 2/5 · DESCRIBE PROJECT", "active"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "Tell the Project Manager what you want to build in PM Chat. It will ask short clarifying questions before drafting your spec.", color = "text"))
                    if (activeTab != "chat") {
                        addView(Ui5.button(this@ProjectWorkspaceActivity, "Open PM Chat", primary = true) { switchToTab("chat") })
                    }
                }
                !st.spec.approved -> {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 2/5 · APPROVE SPECIFICATION", "warn"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "Your specification draft is ready. Inspect it or approve it so the manager can create your full build plan.", color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Approve Specification", primary = true) {
                        runBg("Saving approved specification…", "Specification approved") {
                            AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).approveSpecification()
                        }
                    })
                }
                st.tasks.isEmpty() -> {
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 3/5 · CREATE BUILD PLAN", "active"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "Specification approved! Next, generate a multi-step development plan for your AI team.", color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Generate Full Build Plan", primary = true) {
                        runBg("Asking Project Manager to design full task DAG…", "Build plan ready") {
                            AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).generateDevelopmentPlan()
                        }
                    })
                }
                openTasks > 0 -> {
                    val errored = st.tasks.filter { it.lastError.isNotBlank() && !it.status.isTerminal() }
                    if (errored.isNotEmpty()) {
                        addView(Ui5.badge(this@ProjectWorkspaceActivity, "NEEDS ATTENTION · ${errored.size} TASK ERROR(S)", "err"))
                        val summary = errored.take(2).joinToString("\n") { "${it.id}: ${it.lastError.take(140)}" }
                        addView(Ui5.body(this@ProjectWorkspaceActivity, summary, color = "text"))
                        addView(Ui5.button(this@ProjectWorkspaceActivity, "Retry Failed & Continue Building", primary = true) {
                            AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).retryFailedTasks()
                            startAutonomousRun()
                        })
                    } else {
                        addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 4/5 · READY TO BUILD ($openTasks OPEN)", "active"))
                        addView(Ui5.body(this@ProjectWorkspaceActivity, "$openTasks task(s) are queued and ready. Tap below to run your autonomous workers.", color = "text"))
                        addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Autonomous Workers", primary = true) { startAutonomousRun() })
                    }
                }
                else -> {
                    val fileCount = AutonomyRuntimeHolder.localBackend().listFiles(AutonomyRuntimeHolder.projectStore(this@ProjectWorkspaceActivity, projectId).filesDir).size
                    addView(Ui5.badge(this@ProjectWorkspaceActivity, "STEP 5/5 · PHASE COMPLETE ($acceptedTasks DONE · $fileCount FILES)", "ok"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "All planned tasks passed the quality gate. Continue building the next phase, inspect your code, or export a ZIP.", color = "text"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Plan Next Phase (Continue Building)", primary = true) {
                        runBg("Asking Project Manager to plan next phase…", "Next phase planned — tap Run Autonomous Workers") {
                            AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).planNextPhase()
                        }
                    })
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Export Project as ZIP") { exportProjectZip() })
                    if (activeTab != "files") {
                        addView(Ui5.button(this@ProjectWorkspaceActivity, "Browse Project Files ($fileCount)") { switchToTab("files") })
                    }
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

            addView(input)
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Send to Project Manager", primary = true) {
                val txt = input.text.toString().trim()
                if (txt.isEmpty()) return@button
                input.setText("")
                sendWithStreaming(txt, pmProfile?.displayName ?: "API")
            })
        })
    }

    private fun sendWithStreaming(txt: String, modelLabel: String) {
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
                AutonomyRuntimeHolder.engineFor(this, projectId).sendUserMessage(txt) { chunk ->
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
                        Ui5.sheetDialog(this, "Manager Error", Ui5.body(this, e.message ?: e.javaClass.simpleName, color = "text"))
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
                val report = ProjectHealthAudit.analyze(st, store.filesDir, backend)
                Ui5.sheetDialog(
                    this@ProjectWorkspaceActivity,
                    "Project Health · ${report.score}% (${report.grade})",
                    Ui5.markdownView(this@ProjectWorkspaceActivity, report.toMarkdown()),
                )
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
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Local Workspace Files (${files.size})"))
            if (files.isEmpty()) addView(Ui5.body(this@ProjectWorkspaceActivity, "No files created yet."))
            for (rel in files.take(40)) {
                addView(Ui5.button(this@ProjectWorkspaceActivity, rel) { openFileDialog(rel) })
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "New File") { createOrEditFileDialog("", "") })
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Local Syntax Validation") {
                val res = backend.runCommand(store.filesDir, "check-syntax")
                val msg = res.stdout + (if (res.stderr.isNotBlank()) "\n${res.stderr}" else "")
                Ui5.sheetDialog(this@ProjectWorkspaceActivity, if (res.ok) "Validation Passed" else "Validation Issues", Ui5.body(this@ProjectWorkspaceActivity, msg, role = "mono", color = "text"))
            })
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
        box.addView(Ui5.button(this, "Copy Full File to Clipboard") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(rel, body))
            Toast.makeText(this, "Copied $rel", Toast.LENGTH_SHORT).show()
        })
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
                "\$${"%.4f".format(st.totalCostUsd())}" to "EST. USD",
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
                        Ui5.sheetDialog(this, "Error", Ui5.body(this, e.message ?: e.javaClass.simpleName, color = "text"))
                        render()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
        private const val STATE_TAB = "active_tab"
        private const val REQ_EXPORT_ZIP = 4301
    }
}
