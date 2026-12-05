package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import io.github.golshandvr.aiworkbench.autonomy.ApprovalStatus
import io.github.golshandvr.aiworkbench.autonomy.PermissionAction
import io.github.golshandvr.aiworkbench.autonomy.WorkerTaskStatus
import java.util.concurrent.Executors

/**
 * Phone-first Autonomous Project Workspace (ADR-010).
 *
 * Four focused sections for one project:
 * 1. PM Chat (natural-language Project Manager, clarification, structured spec approval, autonomous run)
 * 2. AI Team (live tasks/workers, pause/resume/cancel/reassign/instruct, pending approvals)
 * 3. Files & Git (real local workspace browser, live validation, local commits & restore, legacy guided view)
 * 4. Events & Usage (structured event feed + token/cost tracking)
 */
class ProjectWorkspaceActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var projectId: String
    private lateinit var content: LinearLayout
    private var activeTab = "chat"

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        projectId = intent?.getStringExtra(EXTRA_PROJECT_ID).orEmpty().ifEmpty { "default-project" }
        activeTab = savedInstanceState?.getString(STATE_TAB) ?: "chat"
        title = projectId

        // Crash/restart recovery: safely recover any interrupted running tasks
        AutonomyRuntimeHolder.projectStore(this, projectId).recoverInterruptedTasks()

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui5.c(this@ProjectWorkspaceActivity, "window"))
        }

        val tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = Ui5.dp(this@ProjectWorkspaceActivity, 8)
            setPadding(p, p, p, p)
        }
        for ((key, label) in listOf("chat" to "PM Chat", "team" to "AI Team", "files" to "Files & Git", "events" to "Events")) {
            tabsBar.addView(Ui5.button(this, label, primary = key == activeTab) {
                activeTab = key
                recreate()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = Ui5.dp(this@ProjectWorkspaceActivity, 8)
                }
            })
        }
        outer.addView(HorizontalScrollView(this).apply { addView(tabsBar) })

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProjectWorkspaceActivity, 16)
            setPadding(p, p, p, p)
        }
        outer.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(outer)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, activeTab)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun render() {
        content.removeAllViews()
        when (activeTab) {
            "team" -> renderTeam()
            "files" -> renderFilesAndGit()
            "events" -> renderEvents()
            else -> renderChat()
        }
    }

    private fun renderChat() {
        val store = AutonomyRuntimeHolder.projectStore(this, projectId)
        val st = store.load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val pmProfile = cfg.modelProfiles.firstOrNull { it.id == st.managerModelProfileId.ifEmpty { cfg.defaultManagerProfileId } }

        // Spec & Orchestration control card
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Project Manager"))
            addView(Ui5.body(this@ProjectWorkspaceActivity, "Model: ${pmProfile?.displayName ?: "Not configured (open API Settings)"} · Autonomy: ${st.autonomyPolicy.level.wire.uppercase()}"))
            if (st.spec.summary.isNotBlank()) {
                val badge = if (st.spec.approved) "APPROVED" else "DRAFT (awaiting your approval)"
                addView(Ui5.title(this@ProjectWorkspaceActivity, "${st.spec.title.ifBlank { projectId }} · $badge"))
                addView(Ui5.body(this@ProjectWorkspaceActivity, st.spec.summary))
                if (!st.spec.approved) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Approve Specification", primary = true) {
                        runBg("Specification approved") { AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).approveSpecification() }
                    })
                } else {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Generate Development Plan", primary = st.tasks.isEmpty()) {
                        runBg("Plan generated") { AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).generateDevelopmentPlan() }
                    })
                    if (st.tasks.isNotEmpty()) {
                        if (AutonomyRuntimeHolder.isRunning(projectId)) {
                            addView(Ui5.button(this@ProjectWorkspaceActivity, "Stop Autonomous Run") {
                                AutonomyRuntimeHolder.cancelProject(projectId)
                                Toast.makeText(this@ProjectWorkspaceActivity, "Cancellation signal sent", Toast.LENGTH_SHORT).show()
                                render()
                            })
                        } else {
                            addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Autonomous Workers", primary = true) {
                                AutonomyForegroundService.start(this@ProjectWorkspaceActivity, projectId)
                                Toast.makeText(this@ProjectWorkspaceActivity, "Autonomous execution started", Toast.LENGTH_SHORT).show()
                                main.postDelayed({ if (!isFinishing && !isDestroyed) render() }, 800)
                            })
                        }
                    }
                }
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Configure APIs & Models") {
                startActivity(Intent(this@ProjectWorkspaceActivity, ProvidersSettingsActivity::class.java))
            })
        })

        // Conversation feed
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Conversation"))
            if (st.conversations.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "Describe the software you want to build. The Project Manager will ask focused clarification questions before drafting your specification."))
            } else {
                for (msg in st.conversations.takeLast(16)) {
                    val who = if (msg.role == "user") "You" else "Project Manager"
                    addView(Ui5.title(this@ProjectWorkspaceActivity, who))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, msg.content, color = "text"))
                    if (msg.clarificationQuestions.isNotEmpty()) {
                        addView(Ui5.body(this@ProjectWorkspaceActivity, "Questions:\n" + msg.clarificationQuestions.joinToString("\n") { "• $it" }))
                    }
                }
            }
            val input = EditText(this@ProjectWorkspaceActivity).apply {
                hint = "Describe your project or answer the manager's questions…"
                minLines = 3
            }
            addView(input)
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Send to Project Manager", primary = true) {
                val txt = input.text.toString().trim()
                if (txt.isEmpty()) return@button
                input.setText("")
                runBg("Manager replied") {
                    AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).sendUserMessage(txt)
                }
            })
        })
    }

    private fun renderTeam() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val pendingApprovals = st.approvals.filter { it.status == ApprovalStatus.PENDING }

        if (pendingApprovals.isNotEmpty()) {
            content.addView(Ui5.card(this).apply {
                addView(Ui5.caps(this@ProjectWorkspaceActivity, "Pending Approvals (${pendingApprovals.size})"))
                for (apr in pendingApprovals) {
                    addView(Ui5.title(this@ProjectWorkspaceActivity, "${apr.action.wire} (${apr.taskId})"))
                    addView(Ui5.body(this@ProjectWorkspaceActivity, "${apr.summary}\n${apr.details}"))
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Approve & Resume", primary = true) {
                        val eng = AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId)
                        eng.resolveApproval(apr.id, true)
                        AutonomyForegroundService.start(this@ProjectWorkspaceActivity, projectId, setOf(apr.action))
                        render()
                    })
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Deny") {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).resolveApproval(apr.id, false)
                        render()
                    })
                }
            })
        }

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Tasks & Workers (${st.tasks.size})"))
            if (st.tasks.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "No tasks yet. Approve your project specification in PM Chat and generate a plan."))
            }
            for (t in st.tasks) {
                val agent = cfg.agentTemplates.firstOrNull { it.id == t.ownerAgentId }
                val profile = cfg.modelProfiles.firstOrNull { it.id == agent?.modelProfileId }
                addView(Ui5.title(this@ProjectWorkspaceActivity, "${t.id}: ${t.title} [${t.status.wire.uppercase()}]"))
                addView(Ui5.body(
                    this@ProjectWorkspaceActivity,
                    "Worker: ${agent?.name ?: t.ownerAgentId} · Model: ${profile?.displayName ?: "Default"}\n" +
                        "Changed: ${t.changedFiles.size} file(s) · Attempts: ${t.attemptCount}" +
                        (if (t.validationSummary.isNotBlank()) "\nValidation: ${t.validationSummary}" else "") +
                        (if (t.lastError.isNotBlank()) "\nError: ${t.lastError}" else ""),
                    role = "mono",
                ))
                if (t.status == WorkerTaskStatus.PAUSED || t.status == WorkerTaskStatus.FAILED) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Resume / Retry ${t.id}") {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).resumeTask(t.id)
                        render()
                    })
                } else if (!t.status.isTerminal()) {
                    addView(Ui5.button(this@ProjectWorkspaceActivity, "Pause ${t.id}") {
                        AutonomyRuntimeHolder.engineFor(this@ProjectWorkspaceActivity, projectId).pauseTask(t.id)
                        render()
                    })
                }
                addView(Ui5.button(this@ProjectWorkspaceActivity, "Instruct / Reassign ${t.id}") { taskActionsDialog(t.id) })
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Refresh Status") { render() })
        })
    }

    private fun taskActionsDialog(taskId: String) {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val options = arrayOf("Send extra instruction", "Reassign worker", "Cancel task")
        AlertDialog.Builder(this).setTitle("Control $taskId").setItems(options) { _, which ->
            val eng = AutonomyRuntimeHolder.engineFor(this, projectId)
            when (which) {
                0 -> {
                    val input = EditText(this).apply { hint = "Additional instruction for worker" }
                    AlertDialog.Builder(this).setTitle("Instruction for $taskId").setView(input)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            eng.addTaskInstruction(taskId, input.text.toString())
                            render()
                        }.setNegativeButton(android.R.string.cancel, null).show()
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

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Local Workspace Files (${files.size})"))
            if (files.isEmpty()) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "No files created yet."))
            }
            for (rel in files.take(30)) {
                addView(Ui5.button(this@ProjectWorkspaceActivity, rel) {
                    val body = runCatching { backend.readFile(store.filesDir, rel) }.getOrElse { it.message ?: "error" }
                    AlertDialog.Builder(this@ProjectWorkspaceActivity).setTitle(rel).setMessage(body.take(8000))
                        .setPositiveButton(android.R.string.ok, null).show()
                })
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Run Local Syntax Validation", primary = true) {
                val res = backend.runCommand(store.filesDir, "check-syntax")
                AlertDialog.Builder(this@ProjectWorkspaceActivity)
                    .setTitle(if (res.ok) "Validation Passed" else "Validation Issues")
                    .setMessage(res.stdout + (if (res.stderr.isNotBlank()) "\n${res.stderr}" else ""))
                    .setPositiveButton(android.R.string.ok, null).show()
            })
        })

        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Local Git & Commits (${st.commits.size})"))
            addView(Ui5.body(this@ProjectWorkspaceActivity, "Active branch: ${st.activeBranch}", role = "mono"))
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Create Local Snapshot Commit") {
                val commit = git.recordLocalCommit(st.activeBranch, "Manual snapshot")
                store.update { it.copy(commits = it.commits + commit) }
                Toast.makeText(this@ProjectWorkspaceActivity, "Committed ${commit.sha.take(8)}", Toast.LENGTH_SHORT).show()
                render()
            })
            for (c in st.commits.reversed().take(10)) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "${c.sha.take(8)} [${c.branch}] ${c.message} (${c.files.size} files)", role = "mono"))
            }
            addView(Ui5.button(this@ProjectWorkspaceActivity, "Open Classic Guided / Mission Map / GitHub Sync") {
                startActivity(Intent(this@ProjectWorkspaceActivity, StandaloneActivity::class.java).apply {
                    putExtra(StandaloneActivity.EXTRA_OPEN, projectId)
                })
            })
        })
    }

    private fun renderEvents() {
        val st = AutonomyRuntimeHolder.projectStore(this, projectId).load()
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Usage & Cost"))
            addView(Ui5.body(
                this@ProjectWorkspaceActivity,
                "API calls: ${st.usage.size} · Total tokens: ${st.totalTokens()} · Estimated cost: \$${"%.4f".format(st.totalCostUsd())}",
                role = "mono",
                color = "text",
            ))
        })
        content.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProjectWorkspaceActivity, "Execution Events (${st.events.size})"))
            if (st.events.isEmpty()) addView(Ui5.body(this@ProjectWorkspaceActivity, "No execution events recorded yet."))
            for (ev in st.events.reversed().take(40)) {
                addView(Ui5.body(this@ProjectWorkspaceActivity, "[${ev.timestamp.takeLast(9).trimEnd('Z')}] (${ev.type}) ${ev.message}", role = "mono"))
            }
        })
    }

    private fun runBg(doneToast: String, work: () -> Unit) {
        Toast.makeText(this, "Working…", Toast.LENGTH_SHORT).show()
        executor.execute {
            val outcome = runCatching { work() }
            main.post {
                if (isFinishing || isDestroyed) return@post
                outcome.fold(
                    onSuccess = {
                        Toast.makeText(this, doneToast, Toast.LENGTH_SHORT).show()
                        render()
                    },
                    onFailure = { e ->
                        AlertDialog.Builder(this).setTitle("Error").setMessage(e.message ?: e.javaClass.simpleName)
                            .setPositiveButton(android.R.string.ok, null).show()
                        render()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
        private const val STATE_TAB = "active_tab"
    }
}
