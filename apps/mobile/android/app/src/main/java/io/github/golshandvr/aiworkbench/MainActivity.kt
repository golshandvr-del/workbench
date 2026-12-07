package io.github.golshandvr.aiworkbench

import java.util.Locale

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.ArrayAdapter
import android.widget.Spinner
import io.github.golshandvr.aiworkbench.autonomy.ApprovalStatus
import io.github.golshandvr.aiworkbench.autonomy.AutonomyLevel
import io.github.golshandvr.aiworkbench.autonomy.DiagnosticLogFilter
import io.github.golshandvr.aiworkbench.autonomy.GitHubLifecycleClient
import io.github.golshandvr.aiworkbench.autonomy.GlobalActivityFilter
import io.github.golshandvr.aiworkbench.autonomy.WorkspaceAnalyticsEngine
import io.github.golshandvr.aiworkbench.autonomy.ProjectArchiveManager
import io.github.golshandvr.aiworkbench.autonomy.ProjectBlueprints
import io.github.golshandvr.aiworkbench.autonomy.ProjectDiagnosticLogBuilder
import io.github.golshandvr.aiworkbench.autonomy.RecoveryActionId
import io.github.golshandvr.aiworkbench.autonomy.SmartNextActionEngine
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import io.github.golshandvr.aiworkbench.core.Project
import io.github.golshandvr.aiworkbench.core.ProjectStore
import io.github.golshandvr.aiworkbench.core.Shell5
import io.github.golshandvr.aiworkbench.core.Tokens5
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Main phone-first shell of AI Workbench Mobile 4.0.0 (ADR-010).
 *
 * Preserves the five shared Workbench destinations — Home · Projects · Agents · History · Settings —
 * in Midnight/Daylight tokens while elevating the phone into an autonomous, local-first,
 * multi-agent AI software development platform. Legacy Standalone & Desktop Companion remain
 * fully accessible.
 */
class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var page: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var bar: BottomBar5
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var checkButton: Button
    private var pendingExportProjectId: String? = null
    private var pendingExportLogProjectId: String? = null
    private var pendingExportLogFilter: DiagnosticLogFilter = DiagnosticLogFilter.ALL
    private var projectsFilter: String = "all"
    private var historyFilter: GlobalActivityFilter = GlobalActivityFilter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            pendingExportProjectId = savedInstanceState.getString(STATE_EXPORT_PROJECT_ID)
            pendingExportLogProjectId = savedInstanceState.getString(STATE_EXPORT_LOG_PROJECT_ID)
            val savedFilter = savedInstanceState.getString(STATE_EXPORT_LOG_FILTER)
            pendingExportLogFilter = DiagnosticLogFilter.entries.firstOrNull { it.name == savedFilter } ?: DiagnosticLogFilter.ALL
            projectsFilter = savedInstanceState.getString(STATE_PROJECTS_FILTER) ?: "all"
            val savedHist = savedInstanceState.getString(STATE_HISTORY_FILTER)
            historyFilter = GlobalActivityFilter.entries.firstOrNull { it.name == savedHist } ?: GlobalActivityFilter.ALL
        }
        val labels = listOf(
            R.string.tab_home,
            R.string.tab_projects,
            R.string.tab_agents,
            R.string.tab_history,
            R.string.tab_settings,
        ).map(::getString)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }
        bar = BottomBar5(this, labels).apply {
            selected = Shell5.KEYS.indexOf(Ui5.tab(this@MainActivity))
            onSelect = { show(Shell5.KEYS[it]) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui5.c(this@MainActivity, "window"))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        show(Ui5.tab(this))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingExportProjectId?.let { outState.putString(STATE_EXPORT_PROJECT_ID, it) }
        pendingExportLogProjectId?.let { outState.putString(STATE_EXPORT_LOG_PROJECT_ID, it) }
        outState.putString(STATE_EXPORT_LOG_FILTER, pendingExportLogFilter.name)
        outState.putString(STATE_PROJECTS_FILTER, projectsFilter)
        outState.putString(STATE_HISTORY_FILTER, historyFilter.name)
    }

    override fun onResume() {
        super.onResume()
        val cur = Shell5.tab(Ui5.tab(this))
        if (cur in setOf("home", "projects", "agents", "settings")) show(cur)
    }

    // ---------------------------------------------------------------- pages
    private fun show(key: String) {
        Ui5.setTab(this, key)
        page.removeAllViews()
        page.addView(header(getString(when (key) {
            "projects" -> R.string.tab_projects
            "agents" -> R.string.tab_agents
            "history" -> R.string.tab_history
            "settings" -> R.string.tab_settings
            else -> R.string.app_name
        })))
        when (key) {
            "projects" -> projectsPage()
            "agents" -> agentsPage()
            "history" -> historyPage()
            "settings" -> settingsPage()
            else -> homePage()
        }
        scroll.scrollTo(0, 0)
    }

    private fun header(text: String) = TextView(this).apply {
        this.text = text
        textSize = 24f
        setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
        setTextColor(Ui5.c(this@MainActivity, "text"))
        setPadding(0, Ui5.dp(this@MainActivity, 8), 0, Ui5.dp(this@MainActivity, 16))
    }

    private fun card(caps: String, build: LinearLayout.() -> Unit) {
        page.addView(Ui5.card(this).apply { addView(Ui5.caps(this@MainActivity, caps)); build() })
    }

    private fun allProjectIds(): List<String> = File(filesDir, "projects").listFiles().orEmpty()
        .filter { it.isDirectory && (File(it, "autonomy_state.json").isFile || File(it, "state.json").isFile) }
        .map { it.name }.sorted()

    private fun lastProject(): String? = File(filesDir, "projects").listFiles().orEmpty()
        .filter { it.isDirectory && (File(it, "autonomy_state.json").isFile || File(it, "state.json").isFile) }
        .maxByOrNull { maxOf(File(it, "autonomy_state.json").lastModified(), File(it, "state.json").lastModified()) }?.name

    private fun openWorkspace(projectId: String) {
        startActivity(Intent(this, ProjectWorkspaceActivity::class.java).apply {
            putExtra(ProjectWorkspaceActivity.EXTRA_PROJECT_ID, projectId)
        })
    }

    private fun openStandalone(project: String? = null) {
        startActivity(Intent(this, StandaloneActivity::class.java).apply {
            if (project != null) putExtra(StandaloneActivity.EXTRA_OPEN, project)
        })
    }

    private fun createAutonomousProjectDialog() {
        val nameIn = Ui5.input(this, getString(R.string.standalone_project_name)).apply { inputType = InputType.TYPE_CLASS_TEXT }
        val bpSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, ProjectBlueprints.ALL.map { "${it.title} — ${it.description}" })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui5.caps(this@MainActivity, "Project Name"))
            addView(nameIn)
            addView(Ui5.caps(this@MainActivity, "Starter Blueprint (Optional)"))
            addView(bpSpinner)
        }
        Ui5.sheetDialog(this, getString(R.string.standalone_new_project), box, "Create Project", {
            val raw = nameIn.text.toString().trim().replace(Regex("[^A-Za-z0-9_.-]+"), "-").trim('-').take(60)
            if (raw.isEmpty()) {
                Toast.makeText(this, R.string.standalone_name_required, Toast.LENGTH_SHORT).show()
                return@sheetDialog
            }
            val bp = ProjectBlueprints.ALL.getOrElse(bpSpinner.selectedItemPosition) { ProjectBlueprints.ALL.first() }
            val dir = File(AutonomyRuntimeHolder.projectsRoot(this), raw).apply { mkdirs() }
            runCatching {
                val legacy = Project(ProjectStore(dir, raw))
                if (!legacy.store.exists()) legacy.installTemplates()
            }
            val cfg = AutonomyRuntimeHolder.configStore(this).load()
            AutonomyRuntimeHolder.projectStore(this, raw).update {
                it.copy(
                    autonomyPolicy = cfg.defaultPolicy,
                    managerModelProfileId = cfg.defaultManagerProfileId,
                    projectInstructions = bp.projectInstructions,
                )
            }
            openWorkspace(raw)
        }, "Cancel")
    }

    private fun homePage() {
        val last = lastProject()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val vault = AutonomyRuntimeHolder.secretVault(this)
        val lastStore = last?.let { AutonomyRuntimeHolder.projectStore(this, it) }
        val lastState = lastStore?.load()
        val rec = SmartNextActionEngine.evaluate(
            projectId = last,
            state = lastState,
            config = cfg,
            isRunning = last != null && AutonomyRuntimeHolder.isRunning(last),
            liveStatus = last?.let { AutonomyRuntimeHolder.liveStatus(it) }.orEmpty(),
            lastRuntimeProblem = last?.let { AutonomyRuntimeHolder.lastProblem(it) },
            filesDir = lastStore?.filesDir,
            hasApiKey = { pid -> vault.has(pid) },
        )

        card("Smart Next Step") {
            addView(Ui5.badge(this@MainActivity, rec.badgeText, rec.tone))
            addView(Ui5.title(this@MainActivity, rec.title))
            addView(Ui5.body(this@MainActivity, rec.summary, color = "text"))
            addView(Ui5.button(this@MainActivity, rec.primaryAction.label, primary = true) {
                when (rec.primaryAction.id) {
                    RecoveryActionId.OPEN_PROVIDER_SETTINGS ->
                        startActivity(Intent(this@MainActivity, ProvidersSettingsActivity::class.java))
                    RecoveryActionId.OPEN_AGENTS_LIBRARY ->
                        startActivity(Intent(this@MainActivity, LibraryActivity::class.java))
                    RecoveryActionId.CREATE_PROJECT ->
                        createAutonomousProjectDialog()
                    else -> if (last != null) openWorkspace(last) else createAutonomousProjectDialog()
                }
            })
        }

        card(getString(R.string.home_caps)) {
            addView(Ui5.statRow(this@MainActivity, listOf(
                "${cfg.providers.count { it.enabled }}" to "APIS",
                "${cfg.modelProfiles.count { it.enabled }}" to "MODELS",
                "${cfg.agentTemplates.count { it.enabled }}" to "WORKERS",
            )))
            addView(Ui5.badge(this@MainActivity, "MODE: ${cfg.defaultPolicy.level.wire}", "active"))
            if (last != null && lastState != null) {
                val activeCount = lastState.tasks.count { it.status.isActive() }
                val doneCount = lastState.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
                val pendingApr = lastState.approvals.count { it.status == ApprovalStatus.PENDING }
                addView(Ui5.title(this@MainActivity, getString(R.string.home_recent, last)))
                addView(Ui5.body(this@MainActivity, "Tasks: $doneCount/${lastState.tasks.size} accepted · Active: $activeCount · Pending approvals: $pendingApr"))
                addView(Ui5.button(this@MainActivity, getString(R.string.home_continue, last)) { openWorkspace(last) })
            }
            addView(Ui5.button(this@MainActivity, getString(R.string.standalone_new_project)) { createAutonomousProjectDialog() })
        }
    }

    private fun projectsPage() {
        val ids = allProjectIds()
        val snapshots = ids.map { id ->
            val store = AutonomyRuntimeHolder.projectStore(this, id)
            val st = store.load()
            val files = AutonomyRuntimeHolder.localBackend().listFiles(store.filesDir)
            val gh = AutonomyRuntimeHolder.githubBindingStore(this, id).load()
            Triple(id, st, files.size to gh)
        }
        val totalDone = snapshots.sumOf { (_, st, _) -> st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED } }
        val totalTasks = snapshots.sumOf { (_, st, _) -> st.tasks.size }
        val totalFiles = snapshots.sumOf { (_, _, meta) -> meta.first }

        // Overview KPI + Quick Actions card
        card("Projects Hub") {
            addView(Ui5.statRow(this@MainActivity, listOf(
                "${ids.size}" to "PROJECTS",
                "$totalDone/$totalTasks" to "TASKS DONE",
                "$totalFiles" to "FILES",
            )))
            addView(Ui5.buttonRow(this@MainActivity, listOf(
                Ui5.ActionSpec("+ New Project", "primary") { createAutonomousProjectDialog() },
                Ui5.ActionSpec("Import .zip / Bundle", "secondary") { pickImportProject() },
            )))
            val filterKeys = listOf("all", "attention", "active", "done")
            val filterLabels = listOf("All", "Attention", "Active", "Done")
            addView(Ui5.segmentedControl(this@MainActivity, filterLabels, filterKeys.indexOf(projectsFilter).coerceAtLeast(0)) { idx ->
                projectsFilter = filterKeys[idx]
                show("projects")
            })
        }

        if (snapshots.isEmpty()) {
            card("Get Started") {
                addView(Ui5.title(this@MainActivity, "No projects yet"))
                addView(Ui5.body(this@MainActivity, "Create a new autonomous project or import an existing .zip project archive to get started."))
            }
            return
        }

        val visibleSnapshots = snapshots.filter { (id, st, _) ->
            val done = st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
            val total = st.tasks.size
            val failed = st.tasks.count { it.status == WorkerTaskStatus.FAILED }
            val paused = st.tasks.count { it.status == WorkerTaskStatus.PAUSED }
            val running = AutonomyRuntimeHolder.isRunning(id)
            when (projectsFilter) {
                "attention" -> failed > 0 || paused > 0
                "active" -> running || (total > 0 && done < total && failed == 0 && paused == 0)
                "done" -> total > 0 && done == total
                else -> true
            }
        }
        if (visibleSnapshots.isEmpty()) {
            card("No Matching Projects") {
                addView(Ui5.body(this@MainActivity, "No projects match the '$projectsFilter' filter. Tap All to view every project."))
            }
        }
        for ((id, st, meta) in visibleSnapshots) {
            val (fileCount, gh) = meta
            val done = st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }
            val total = st.tasks.size
            val failed = st.tasks.count { it.status == WorkerTaskStatus.FAILED }
            val paused = st.tasks.count { it.status == WorkerTaskStatus.PAUSED }
            val running = AutonomyRuntimeHolder.isRunning(id)
            val pct = if (total > 0) (done * 100) / total else 0
            val errEvents = st.events.count { it.type in setOf("error", "test_failed") }

            val (statusLabel, statusTone) = when {
                running -> "RUNNING" to "active"
                failed > 0 -> "$failed FAILED" to "err"
                paused > 0 -> "$paused PAUSED" to "warn"
                total > 0 && done == total -> "COMPLETED" to "ok"
                total > 0 -> "IN PROGRESS" to "active"
                else -> "READY" to "muted"
            }

            val summaryText = st.spec.summary.trim()
                .ifEmpty { st.projectInstructions.trim() }
                .ifEmpty { "No project summary yet — tap Edit to add a description or instructions." }
                .take(180)

            page.addView(Ui5.card(this).apply {
                val badgeRow = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(Ui5.badge(this@MainActivity, statusLabel, statusTone))
                    addView(Ui5.badge(this@MainActivity, st.autonomyPolicy.level.wire, "muted"))
                    if (gh.isBound) addView(Ui5.badge(this@MainActivity, "GITHUB", "ok"))
                }
                addView(badgeRow)
                addView(Ui5.title(this@MainActivity, id))
                addView(Ui5.body(this@MainActivity, summaryText, color = "text_dim"))
                if (total > 0) addView(Ui5.progressBar(this@MainActivity, pct))
                val totalTok = st.usage.sumOf { it.inputTokens.toLong() + it.outputTokens.toLong() }
                val tokStr = if (totalTok >= 1000) "${String.format(Locale.US, "%.1f", totalTok / 1000.0)}k tok" else "$totalTok tok"
                val errStr = if (errEvents > 0) " · $errEvents err" else ""
                val metaLine = "Tasks: $done/$total · Files: $fileCount · $tokStr$errStr" +
                    (if (gh.isBound) "\nRepo: ${gh.fullName}" else "")
                addView(Ui5.body(this@MainActivity, metaLine, role = "mono", color = "text_faint"))

                addView(Ui5.buttonRow(this@MainActivity, listOf(
                    Ui5.ActionSpec("Open", "primary") { openWorkspace(id) },
                    Ui5.ActionSpec("GitHub", "secondary") {
                        startActivity(Intent(this@MainActivity, ProjectWorkspaceActivity::class.java).apply {
                            putExtra(ProjectWorkspaceActivity.EXTRA_PROJECT_ID, id)
                            putExtra(ProjectWorkspaceActivity.EXTRA_OPEN_GITHUB, true)
                        })
                    },
                    Ui5.ActionSpec("Edit", "secondary") { editProjectDetailsDialog(id) },
                )))
                addView(Ui5.buttonRow(this@MainActivity, listOf(
                    Ui5.ActionSpec("Full Log", "secondary") { showProjectDiagnosticLogDialog(id) },
                    Ui5.ActionSpec("Export .zip", "secondary") { pickExportProject(id) },
                    Ui5.ActionSpec("Delete", "danger") { confirmDeleteProject(id) },
                )))
            })
        }
    }

    private fun editProjectDetailsDialog(projectId: String) {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val (nameBox, nameIn) = Ui5.labeledInput(this, "Project Name", "e.g. calculator-app", projectId)
        val (summaryBox, summaryIn) = Ui5.labeledInput(this, "Project Summary / Goal", "Brief description of what this project builds", st.spec.summary, minLines = 2)
        val (instrBox, instrIn) = Ui5.labeledInput(this, "Project Instructions", "Coding rules, architecture notes, or constraints for agents", st.projectInstructions, minLines = 3)
        var selectedLevel = st.autonomyPolicy.level
        val levelLabels = AutonomyLevel.entries.map { it.wire.uppercase(Locale.US) }
        val segHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuildSeg() {
            segHolder.removeAllViews()
            segHolder.addView(Ui5.segmentedControl(this, levelLabels, AutonomyLevel.entries.indexOf(selectedLevel)) { idx ->
                selectedLevel = AutonomyLevel.entries[idx]
                rebuildSeg()
            })
        }
        rebuildSeg()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameBox)
            addView(summaryBox)
            addView(instrBox)
            addView(Ui5.caps(this@MainActivity, "Autonomy Mode"))
            addView(segHolder)
        }
        box.addView(Ui5.button(this, "Clone / Duplicate Project") {
            runCatching {
                ProjectArchiveManager.duplicateProject(AutonomyRuntimeHolder.projectsRoot(this), projectId, "$projectId-copy")
            }.fold(
                onSuccess = { newId ->
                    Toast.makeText(this, "Cloned as '$newId'", Toast.LENGTH_SHORT).show()
                    show("projects")
                },
                onFailure = { e -> Toast.makeText(this, e.message ?: "Clone failed", Toast.LENGTH_LONG).show() },
            )
        })
        Ui5.sheetDialog(this, "Edit Project — $projectId", box, "Save Changes", {
            runCatching {
                val targetId = ProjectArchiveManager.renameProject(AutonomyRuntimeHolder.projectsRoot(this), projectId, nameIn.text.toString())
                AutonomyRuntimeHolder.projectStore(this, targetId).update { cur ->
                    cur.copy(
                        spec = cur.spec.copy(summary = summaryIn.text.toString().trim()),
                        projectInstructions = instrIn.text.toString().trim(),
                        autonomyPolicy = cur.autonomyPolicy.copy(level = selectedLevel),
                    )
                }
                Toast.makeText(this, "Saved project '$targetId'", Toast.LENGTH_SHORT).show()
                show("projects")
            }.onFailure { e ->
                Toast.makeText(this, e.message ?: "Could not update project", Toast.LENGTH_LONG).show()
            }
        }, "Cancel")
    }

    private fun showProjectDiagnosticLogDialog(projectId: String) {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val comms = AutonomyRuntimeHolder.observabilityStore(this, projectId).loadAll()
        val lastProb = AutonomyRuntimeHolder.lastProblem(projectId)
        val report = ProjectDiagnosticLogBuilder.build(st, comms, lastProb)

        var activeFilter = DiagnosticLogFilter.ALL
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuildLog() {
            box.removeAllViews()
            box.addView(Ui5.statRow(this, listOf(
                "${report.totalEvents}" to "EVENTS",
                "${report.errorCount}" to "ERRORS",
                "${report.toolCallCount}" to "TOOLS",
            )))
            box.addView(Ui5.segmentedControl(
                this,
                DiagnosticLogFilter.entries.map { it.label },
                DiagnosticLogFilter.entries.indexOf(activeFilter),
            ) { idx ->
                activeFilter = DiagnosticLogFilter.entries[idx]
                rebuildLog()
            })
            val formatted = report.formatText(activeFilter, maxEntries = 250)
            box.addView(Ui5.buttonRow(this, listOf(
                Ui5.ActionSpec("Copy Log", "secondary") {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("AIWorkbench Log", formatted))
                    Toast.makeText(this, "Diagnostic log copied to clipboard", Toast.LENGTH_SHORT).show()
                },
                Ui5.ActionSpec("Export .txt", "secondary") {
                    pickExportLog(projectId, activeFilter)
                },
            )))
            box.addView(Ui5.body(this, formatted, role = "mono", color = "text").apply { setTextIsSelectable(true) })
        }
        rebuildLog()
        Ui5.sheetDialog(this, "Diagnostic Log — $projectId", box, "Close")
    }

    private fun confirmDeleteProject(projectId: String) {
        val body = Ui5.body(
            this,
            "Delete project '$projectId' and all its local workspace files and logs? Tip: export a .zip backup first if you may need it later.",
            color = "text",
        )
        Ui5.sheetDialog(this, "Delete Project?", body, "Delete", {
            if (AutonomyRuntimeHolder.isRunning(projectId)) {
                AutonomyRuntimeHolder.cancelProject(projectId)
            }
            runCatching {
                ProjectArchiveManager.deleteProject(AutonomyRuntimeHolder.projectsRoot(this), projectId)
                Toast.makeText(this, "Deleted '$projectId'", Toast.LENGTH_SHORT).show()
                show("projects")
            }.onFailure { e ->
                Toast.makeText(this, e.message ?: "Delete failed", Toast.LENGTH_LONG).show()
            }
        }, "Cancel")
    }

    private fun pickExportProject(projectId: String) {
        pendingExportProjectId = projectId
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "$projectId-aiwb-project.zip")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_EXPORT_PROJECT_ZIP)
    }

    private fun pickExportLog(projectId: String, filter: DiagnosticLogFilter = DiagnosticLogFilter.ALL) {
        pendingExportLogProjectId = projectId
        pendingExportLogFilter = filter
        val suffix = if (filter == DiagnosticLogFilter.ALL) "" else "-${filter.label.lowercase(Locale.US)}"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "$projectId-diagnostic-log$suffix.txt")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_EXPORT_PROJECT_LOG)
    }

    private fun pickImportProject() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_IMPORT_PROJECT)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT_PROJECT_ZIP -> {
                val pid = pendingExportProjectId ?: return
                pendingExportProjectId = null
                executor.execute {
                    val res = runCatching {
                        val dir = File(AutonomyRuntimeHolder.projectsRoot(this), pid)
                        contentResolver.openOutputStream(uri)?.use { out ->
                            ProjectArchiveManager.exportProjectZip(dir, pid, out, BuildConfig.VERSION_NAME)
                        } ?: throw IOException("Could not open export destination")
                    }
                    main.post {
                        res.fold(
                            onSuccess = { s ->
                                Toast.makeText(this, "Exported ${s.projectId} (${s.fileCount} files, ${formatBytes(s.totalBytes)})", Toast.LENGTH_LONG).show()
                            },
                            onFailure = { e ->
                                Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                            },
                        )
                    }
                }
            }
            REQ_EXPORT_PROJECT_LOG -> {
                val pid = pendingExportLogProjectId ?: return
                pendingExportLogProjectId = null
                executor.execute {
                    val res = runCatching {
                        val st = AutonomyRuntimeHolder.projectStore(this, pid).load()
                        val comms = AutonomyRuntimeHolder.observabilityStore(this, pid).loadAll()
                        val filter = pendingExportLogFilter
                        val txt = ProjectDiagnosticLogBuilder.build(st, comms, AutonomyRuntimeHolder.lastProblem(pid))
                            .formatText(filter, 1000)
                        contentResolver.openOutputStream(uri)?.use { out -> out.write(txt.toByteArray(Charsets.UTF_8)) }
                            ?: throw IOException("Could not open log destination")
                    }
                    main.post {
                        res.fold(
                            onSuccess = { Toast.makeText(this, "Exported diagnostic log for $pid", Toast.LENGTH_LONG).show() },
                            onFailure = { e -> Toast.makeText(this, "Log export failed: ${e.message}", Toast.LENGTH_LONG).show() },
                        )
                    }
                }
            }
            REQ_IMPORT_PROJECT -> {
                executor.execute {
                    val res = runCatching {
                        contentResolver.openInputStream(uri)?.use { inp ->
                            ProjectArchiveManager.importProject(AutonomyRuntimeHolder.projectsRoot(this), inp)
                        } ?: throw IOException("Could not read selected file")
                    }
                    main.post {
                        res.fold(
                            onSuccess = { s ->
                                Toast.makeText(this, "Imported '${s.projectId}' (${s.fileCount} file(s))", Toast.LENGTH_LONG).show()
                                show("projects")
                            },
                            onFailure = { e ->
                                Toast.makeText(this, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                            },
                        )
                    }
                }
            }
        }
    }

    private fun agentsPage() {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        card("AI Team & Skill Library") {
            addView(Ui5.body(this@MainActivity, "Configure autonomous worker templates, assign Model Profiles, and manage reusable skills."))
            addView(Ui5.body(
                this@MainActivity,
                "Templates: ${cfg.agentTemplates.size} (${cfg.agentTemplates.count { it.enabled }} enabled) · Skills: ${cfg.skills.size}",
                role = "mono",
            ))
            addView(Ui5.button(this@MainActivity, getString(R.string.library_open), primary = true) {
                startActivity(Intent(this@MainActivity, LibraryActivity::class.java))
            })
        }
        card(getString(R.string.agents_caps)) {
            addView(Ui5.body(this@MainActivity, getString(R.string.agents_lead)))
            addView(Ui5.button(this@MainActivity, getString(R.string.companion_open)) {
                startActivity(Intent(this@MainActivity, CompanionActivity::class.java))
            })
        }
    }

    private fun historyPage() {
        val allStates = allProjectIds().map { AutonomyRuntimeHolder.projectStore(this, it).load() }
        val portfolio = WorkspaceAnalyticsEngine.summarize(allStates)
        card("Global Mission Control & Activity") {
            val tokStr = if (portfolio.totalTokens >= 1_000_000) String.format(Locale.US, "%.1fM", portfolio.totalTokens / 1_000_000.0)
            else if (portfolio.totalTokens >= 1_000) String.format(Locale.US, "%.1fk", portfolio.totalTokens / 1_000.0)
            else "${portfolio.totalTokens}"
            addView(Ui5.statRow(this@MainActivity, listOf(
                tokStr to "ALL TOKENS",
                "\$${String.format(Locale.US, "%.3f", portfolio.totalCostUsd)}" to "EST. USD",
                "${portfolio.supervisorInterventions}/${portfolio.totalCommits}" to "HEALS/COMMITS",
            )))
            val filters = GlobalActivityFilter.entries
            addView(Ui5.segmentedControl(this@MainActivity, filters.map { it.label }, filters.indexOf(historyFilter).coerceAtLeast(0)) { idx ->
                historyFilter = filters[idx]
                show("history")
            })
            val items = portfolio.filteredFeed(historyFilter).take(15)
            if (items.isEmpty()) {
                addView(Ui5.body(this@MainActivity, "No activity matching '${historyFilter.label}' yet."))
            } else {
                for (item in items) {
                    val ts = item.timestamp.take(19).replace('T', ' ')
                    addView(Ui5.button(this@MainActivity, "${item.projectId} · $ts\n${item.summary}") {
                        openWorkspace(item.projectId)
                    })
                }
            }
        }
        card(getString(R.string.history_caps)) {
            addView(Ui5.body(this@MainActivity, getString(R.string.history_lead)))
            checkButton = Ui5.button(this@MainActivity, getString(R.string.check_updates), primary = true) { checkReleases() }
            addView(checkButton)
            status = Ui5.body(this@MainActivity, "", color = "text")
            addView(status)
            results = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(results)
        }
    }

    private fun settingsPage() {
        val theme = Ui5.theme(this)
        fun name(t: String) = getString(if (t == Tokens5.DAYLIGHT) R.string.theme_daylight else R.string.theme_midnight)
        card(getString(R.string.providers_caps)) {
            addView(Ui5.body(this@MainActivity, "Configure OpenAI-compatible, Anthropic, or Gemini providers, Model Profiles, and autonomy permissions."))
            addView(Ui5.button(this@MainActivity, getString(R.string.providers_open), primary = true) {
                startActivity(Intent(this@MainActivity, ProvidersSettingsActivity::class.java))
            })
            addView(Ui5.button(this@MainActivity, getString(R.string.library_open)) {
                startActivity(Intent(this@MainActivity, LibraryActivity::class.java))
            })
        }
        val ghVault = AutonomyRuntimeHolder.githubTokenVault(this)
        card("GitHub Account & Integrations") {
            val connected = ghVault.has()
            addView(Ui5.badge(this@MainActivity, if (connected) "CONNECTED (KEYSTORE AES-256)" else "NOT CONNECTED", if (connected) "ok" else "muted"))
            addView(Ui5.body(this@MainActivity, "Connect your GitHub account once to auto-create private repositories, push project code, and run GitHub Actions / Visual Test Lab."))
            val ghBtns = ArrayList<Ui5.ActionSpec>()
            ghBtns.add(Ui5.ActionSpec(if (connected) "Update Token" else "Connect GitHub", if (!connected) "primary" else "secondary") {
                val (tokWrap, tokIn) = Ui5.labeledInput(this@MainActivity, "GitHub Fine-Grained Token", "ghp_... or github_pat_...")
                tokIn.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                Ui5.sheetDialog(this@MainActivity, "Connect GitHub Account", tokWrap, "Save Encrypted", {
                    val tk = tokIn.text.toString().trim()
                    if (tk.isNotEmpty()) {
                        ghVault.save(tk)
                        Toast.makeText(this@MainActivity, "GitHub token saved in Keystore", Toast.LENGTH_SHORT).show()
                        show("settings")
                    }
                }, "Cancel")
            })
            if (connected) {
                ghBtns.add(Ui5.ActionSpec("Verify", "secondary") {
                    executor.execute {
                        val res = runCatching {
                            val tk = ghVault.load() ?: error("Token unavailable")
                            GitHubLifecycleClient(tk).fetchAuthenticatedAccount()
                        }
                        main.post {
                            if (isFinishing || isDestroyed) return@post
                            res.fold(
                                onSuccess = { acc -> Toast.makeText(this@MainActivity, "GitHub verified: @${acc.login}", Toast.LENGTH_LONG).show() },
                                onFailure = { e -> Toast.makeText(this@MainActivity, "GitHub check failed: ${e.message}", Toast.LENGTH_LONG).show() },
                            )
                        }
                    }
                })
                ghBtns.add(Ui5.ActionSpec("Disconnect", "danger") {
                    ghVault.clear()
                    Toast.makeText(this@MainActivity, "GitHub disconnected", Toast.LENGTH_SHORT).show()
                    show("settings")
                })
            }
            addView(Ui5.buttonRow(this@MainActivity, ghBtns))
        }
        card(getString(R.string.settings_appearance)) {
            addView(Ui5.title(this@MainActivity, getString(R.string.theme_current, name(theme))))
            addView(Ui5.button(this@MainActivity, getString(R.string.theme_switch, name(Shell5.toggled(theme)))) {
                Ui5.setTheme(this@MainActivity, Shell5.toggled(theme))
                recreate()
            })
        }
        card(getString(R.string.settings_build)) {
            addView(Ui5.body(this@MainActivity, getString(
                R.string.build_info_template,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
                BuildConfig.CHANNEL,
                BuildConfig.COMMIT_SHA.take(12),
                BuildConfig.BUILD_REF,
            ), role = "mono", color = "text").apply { setTextIsSelectable(true) })
            addView(Ui5.button(this@MainActivity, getString(R.string.open_repository)) {
                openUrl("https://github.com/${BuildConfig.GITHUB_REPOSITORY}")
            })
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun checkReleases() {
        checkButton.isEnabled = false
        status.setText(R.string.checking)
        results.removeAllViews()
        executor.execute {
            val outcome = try {
                Result.success(ReleaseInfo.parseReleases(fetchReleasesJson()))
            } catch (e: Exception) {
                Result.failure(e)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                checkButton.isEnabled = true
                outcome.fold(::showReleases) { e ->
                    status.text = getString(R.string.check_failed, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private fun fetchReleasesJson(): String {
        val url = URL("https://api.github.com/repos/${BuildConfig.GITHUB_REPOSITORY}/releases?per_page=50")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", "AIWorkbench-Mobile/${BuildConfig.VERSION_NAME}")
            val code = conn.responseCode
            if (code == 403 || code == 429) throw IOException(getString(R.string.rate_limited))
            if (code != 200) throw IOException("HTTP $code")
            val length = conn.contentLengthLong
            if (length > MAX_RESPONSE_BYTES) throw IOException("response too large")
            return conn.inputStream.use { stream ->
                val bytes = stream.readNBytesCompat(MAX_RESPONSE_BYTES + 1)
                if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("response too large")
                String(bytes, Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun showReleases(releases: List<Release>) {
        val desktop = ReleaseInfo.latest(releases, ReleaseInfo.DESKTOP)
        val mobile = ReleaseInfo.latest(releases, ReleaseInfo.MOBILE)
        val update = ReleaseInfo.isUpdateAvailable(BuildConfig.VERSION_NAME, mobile)
        status.text = when {
            mobile == null && desktop == null -> getString(R.string.no_releases)
            update && mobile != null -> getString(R.string.mobile_update_available, mobile.version.toString())
            else -> getString(R.string.mobile_up_to_date)
        }
        desktop?.let { addReleaseRow(getString(R.string.desktop_label), it, preferredAsset = it.assets.firstOrNull { a -> a.name.endsWith("_Setup.bat") }) }
        mobile?.let { addReleaseRow(getString(R.string.mobile_label), it, preferredAsset = ReleaseInfo.apkAsset(it)) }
    }

    private fun addReleaseRow(label: String, release: Release, preferredAsset: ReleaseAsset?) {
        results.addView(Ui5.title(this, getString(R.string.release_row, label, release.version.toString(), release.publishedAt.take(10))))
        if (preferredAsset != null) {
            results.addView(Ui5.button(this, getString(R.string.download_asset, preferredAsset.name, ReleaseInfo.humanSize(preferredAsset.size)), primary = true) {
                openUrl(preferredAsset.downloadUrl)
            })
        }
        results.addView(Ui5.button(this, getString(R.string.open_release_page)) { openUrl(release.htmlUrl) })
    }

    private fun openUrl(url: String) {
        if (!ReleaseInfo.isTrustedReleaseUrl(url)) {
            Toast.makeText(this, R.string.untrusted_link, Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 1_048_576
        private const val REQ_EXPORT_PROJECT_ZIP = 5101
        private const val REQ_IMPORT_PROJECT = 5102
        private const val REQ_EXPORT_PROJECT_LOG = 5103
        private const val STATE_EXPORT_PROJECT_ID = "pending_export_project_id"
        private const val STATE_EXPORT_LOG_PROJECT_ID = "pending_export_log_project_id"
        private const val STATE_EXPORT_LOG_FILTER = "pending_export_log_filter"
        private const val STATE_PROJECTS_FILTER = "projects_filter"
        private const val STATE_HISTORY_FILTER = "history_filter"
        private fun formatBytes(bytes: Long): String = when {
            bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
            bytes >= 1_024 -> String.format(Locale.US, "%.0f KB", bytes / 1_024.0)
            else -> "$bytes B"
        }
        private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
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
