package io.github.golshandvr.aiworkbench

import io.github.golshandvr.aiworkbench.autonomy.BilingualDigitNormalizer

import java.util.Locale

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.golshandvr.aiworkbench.core.Exports
import io.github.golshandvr.aiworkbench.core.Files
import io.github.golshandvr.aiworkbench.core.GitHubApi
import io.github.golshandvr.aiworkbench.core.Guide
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.MissionModel
import io.github.golshandvr.aiworkbench.core.TaskMenu
import io.github.golshandvr.aiworkbench.core.Project
import io.github.golshandvr.aiworkbench.core.ProjectBundle
import io.github.golshandvr.aiworkbench.core.ProjectStore
import io.github.golshandvr.aiworkbench.core.Timeline
import java.io.File

/**
 * Standalone mode (roadmap mobile 1.0.0): the whole guided loop runs on the phone, without the
 * desktop. Projects live in the app's private storage, use the same V2 document as the desktop,
 * and move between devices only as aiwb-bundle.v1 files chosen by the user (never merged).
 */
class StandaloneActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private var current: Project? = null
    // BF-074: only the id of the project being exported is remembered (and saved across a recreation); the bytes are
    // built when the system picker returns, so an Activity that was recreated or killed meanwhile loses nothing.
    private var exportProjectId: String? = null

    private var pasteBox: EditText? = null
    private var pasteDraft: String = ""

    private val projectsDir: File get() = File(filesDir, "projects").apply { mkdirs() }

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)  // 6.0.0: Midnight / Daylight
        super.onCreate(savedInstanceState)
        val pad = Ui5.dp(this, 16)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        status = TextView(this).apply { textSize = Ui5.sp("body"); setPadding(0, 8, 0, 16) }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(status)
        root.addView(body)
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui5.c(this@StandaloneActivity, "window")); addView(root) })
        title = getString(R.string.standalone_title)
        exportProjectId = savedInstanceState?.getString(STATE_EXPORT_ID)
        val restored = savedInstanceState?.getString(STATE_CURRENT)
        val wanted = restored?.takeIf { it in projectIds() } ?: intent?.getStringExtra(EXTRA_OPEN)
        if (wanted != null && wanted in projectIds()) open(wanted) else showProjects()
        savedInstanceState?.getString(STATE_PASTE)?.let { pasteDraft = it; pasteBox?.setText(it) }
    }

    /** BF-074: the open project, the export in progress and the pasted answer survive a rotation / theme change. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        current?.let { outState.putString(STATE_CURRENT, it.store.projectId) }
        exportProjectId?.let { outState.putString(STATE_EXPORT_ID, it) }
        pasteBox?.text?.toString()?.takeIf { it.isNotEmpty() }?.let { outState.putString(STATE_PASTE, it.take(MAX_SAVED_PASTE)) }
    }

    // ---------------------------------------------------------------- project list
    private fun projectIds(): List<String> =
        projectsDir.listFiles().orEmpty().filter { File(it, "state.json").isFile }.map { it.name }.sorted()

    private fun showProjects() {
        current = null
        body.removeAllViews()
        heading(getString(R.string.standalone_projects))
        val ids = projectIds()
        if (ids.isEmpty()) text(getString(R.string.standalone_no_projects))
        for (id in ids) button(id) { open(id) }
        button(getString(R.string.standalone_new_project)) { newProject() }
        button(getString(R.string.standalone_import_bundle)) { pickImport() }
    }

    private fun newProject() {
        val name = EditText(this).apply { hint = getString(R.string.standalone_project_name); inputType = InputType.TYPE_CLASS_TEXT }
        val goal = EditText(this).apply { hint = getString(R.string.standalone_goal); minLines = 3 }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(goal) }
        AlertDialog.Builder(this).setTitle(R.string.standalone_new_project).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val id = safeId(name.text.toString())
                if (id.isEmpty()) { say(getString(R.string.standalone_name_required)); return@setPositiveButton }
                val dir = File(projectsDir, id)
                if (File(dir, "state.json").isFile) { say(getString(R.string.standalone_exists, id)); return@setPositiveButton }
                dir.mkdirs()
                guard {
                    val p = Project(ProjectStore(dir, id))
                    p.installTemplates()
                    if (goal.text.isNotBlank()) p.setGoal(goal.text.toString())
                    open(id)
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    // ---------------------------------------------------------------- one project
    private fun open(id: String) {
        current = Project(ProjectStore(File(projectsDir, id), id))
        render()
    }

    private fun render(message: String = "") {
        val p = current ?: return showProjects()
        body.removeAllViews()
        if (message.isNotEmpty()) say(message)
        heading(p.store.projectId)
        // Phase bar (roadmap 4.0.0): where the project is in the owner's flowchart.
        try { text(p.flowText()) } catch (e: Exception) { say(e.message ?: e.toString()) }
        val steps = try { guide(p).steps() } catch (e: Exception) { say(e.message ?: e.toString()); emptyList() }
        steps.firstOrNull()?.let { stepCard(p, it, true) }
        if (steps.size > 1) {
            heading(getString(R.string.standalone_other_steps))
            steps.drop(1).take(6).forEach { stepCard(p, it, false) }
        }
        heading(getString(R.string.standalone_paste_answer))
        val paste = EditText(this).apply { minLines = 4; hint = getString(R.string.standalone_paste_hint); setText(pasteDraft) }
        pasteBox = paste
        body.addView(paste)
        button(getString(R.string.standalone_route)) {
            guard { val r = p.routeAnswer(paste.text.toString()); render(r.message) }
        }
        heading(getString(R.string.mission_map))
        val missionInfo = TextView(this).apply { text = getString(R.string.mission_hint) }
        body.addView(MissionMapView(this).apply {
            model = try { MissionModel.build(p.state()) } catch (e: Exception) { MissionModel.build(null) }
            onTap = { nd -> missionInfo.text = getString(R.string.mission_node, Json.str(nd["title"]), Json.str(nd["task_id"]), Json.str(nd["status"])) }
            onLongPress = { nd -> taskMenu(p, Json.str(nd["task_id"]), Json.str(nd["title"])) }
        })
        body.addView(missionInfo)
        heading(getString(R.string.standalone_timeline))
        val info = TextView(this)
        val tl = TimelineView(this).apply {
            model = Timeline.build(p.state())
            onSelect = { info.text = it }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 520)
        }
        body.addView(tl)
        body.addView(info)
        button(getString(R.string.standalone_files)) { showFiles(p) }
        button(getString(R.string.standalone_overview)) { showOverview(p) }
        button(getString(R.string.standalone_settings)) { editSettings(p) }
        button(getString(R.string.github_token)) { editToken() }
        button(getString(R.string.standalone_export_bundle)) { pickExport(p) }
        button(getString(R.string.standalone_back)) { showProjects() }
    }

    private fun stepCard(p: Project, s: Guide.Step, first: Boolean) {
        body.addView(TextView(this).apply {
            text = s.title; textSize = if (first) 18f else 15f; setTypeface(null, Typeface.BOLD); setPadding(0, 16, 0, 4)
        })
        text(s.explain)
        for (a in s.actions) {
            button(a.label) {
                if (a.id == "copy" && s.prompt.isNotEmpty()) copy(s.prompt)
                val needs = a.needs.filter { it != "text" || a.id != "paste" }
                if (a.id == "paste") ask(s, a, listOf("text") + needs, p) else if (needs.isEmpty()) run(p, s, a, emptyMap()) else ask(s, a, needs, p)
            }
        }
    }

    /** Long press on a Mission Map circle (6.1.0): the desktop's four items, enabled only when the Guide allows them. */
    private fun taskMenu(p: Project, taskId: String, title: String) {
        val g = guide(p)
        val rows = try { TaskMenu.forTask(g, taskId) } catch (e: Exception) { say(e.message ?: e.toString()); return }
        val labels = rows.map { if (it.enabled) "${it.label}  ·  ${it.hint}" else "${it.label}  —  ${it.hint}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle(title).setItems(labels) { _, i ->
            val r = rows[i]
            if (!r.enabled) { say(r.hint); return@setItems }
            val s = g.steps().firstOrNull { it.key == r.step } ?: return@setItems render(getString(R.string.mission_moved))
            val a = s.actions.firstOrNull { it.id == r.action } ?: return@setItems render(getString(R.string.mission_moved))
            if (a.id == "copy" && s.prompt.isNotEmpty()) copy(s.prompt)
            val needs = a.needs.filter { it != "text" || a.id != "paste" }
            if (a.id == "paste") ask(s, a, listOf("text") + needs, p) else if (needs.isEmpty()) run(p, s, a, emptyMap()) else ask(s, a, needs, p)
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun ask(s: Guide.Step, a: Guide.Action, needs: List<String>, p: Project) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8) }
        val fields = needs.distinct().associateWith { n ->
            EditText(this).apply {
                hint = Guide.INPUT_HINTS[n] ?: n.replace('_', ' ')
                inputType = when (n) { "text" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    "ais" -> InputType.TYPE_CLASS_NUMBER; else -> InputType.TYPE_CLASS_TEXT }
                if (n == "text") minLines = 4
            }.also { box.addView(it) }
        }
        AlertDialog.Builder(this).setTitle(a.label).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ -> run(p, s, a, fields.mapValues { it.value.text.toString() }) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // GitHub (mobile 1.6.0): token from the Keystore vault; without it every GitHub step stays manual.
    private val vault by lazy { TokenVault(this) }

    private fun guide(p: Project): Guide {
        val token = if (vault.has()) vault.load() else null
        return if (token.isNullOrEmpty()) Guide(p) else Guide(p) { o, r -> GitHubApi(token, o, r) }
    }

    private fun run(p: Project, s: Guide.Step, a: Guide.Action, inp: Map<String, String>) {
        if (!a.id.startsWith("send_")) return guard {
            val out = guide(p).perform(s.key, a.id, inp)
            if (out.prompt.isNotEmpty()) copy(out.prompt)
            render(out.message)
        }
        // A GitHub write: show exactly what is sent, then run it off the UI thread only after "Send".
        AlertDialog.Builder(this).setTitle(a.label).setMessage(getString(R.string.github_confirm, s.title, s.explain))
            .setPositiveButton(R.string.github_send) { _, _ ->
                say(getString(R.string.github_sending))
                Thread {
                    val msg = try { guide(p).perform(s.key, a.id, inp).message } catch (e: Exception) {
                        getString(R.string.standalone_error, e.message ?: e.javaClass.simpleName)
                    }
                    runOnUiThread { if (!isFinishing && !isDestroyed) render(msg) }
                }.start()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun editToken() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8) }
        box.addView(TextView(this).apply { text = getString(R.string.github_token_help); textSize = 12f })
        val field = EditText(this).apply {
            hint = getString(if (vault.has()) R.string.github_token_saved else R.string.github_token_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(field)
        AlertDialog.Builder(this).setTitle(R.string.github_token).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                guard { if (field.text.isNotBlank()) vault.save(field.text.toString()); render(getString(R.string.standalone_saved)) }
            }
            .setNeutralButton(R.string.github_token_remove) { _, _ -> vault.clear(); render(getString(R.string.github_token_removed)) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // ---------------------------------------------------------------- bundles (SAF, user-chosen files only)
    private fun pickExport(p: Project) = guard {
        exportProjectId = p.store.projectId
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "${p.store.projectId}.aiwb-bundle.json")
        }, REQ_EXPORT)
    }

    private fun pickImport() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
        }, REQ_IMPORT)
    }

    @Deprecated("Activity result API is not available without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_EXPORT -> guard {
                val bytes = Exports.bundleBytes(projectsDir, exportProjectId, BuildConfig.VERSION_NAME)
                writeChosen(uri, bytes, getString(R.string.standalone_exported))
            }
            REQ_ZIP_EXPORT -> guard {
                writeChosen(uri, Exports.zipBytes(projectsDir, exportProjectId), getString(R.string.standalone_files_saved))
            }
            REQ_ZIP_IMPORT -> guard {
                val p = current ?: Exports.project(projectsDir, exportProjectId) ?: run { say(getString(R.string.standalone_export_interrupted)); return@guard }
                val bytes = contentResolver.openInputStream(uri)?.use { s -> s.readBytes().also { if (it.size > MAX_BUNDLE) error("ZIP too large") } }
                    ?: return@guard
                val report = Files.importZip(p.store, bytes)
                current = p
                showFiles(p); say(report.message())
            }
            REQ_IMPORT -> guard {
                val bytes = contentResolver.openInputStream(uri)?.use { s -> s.readBytes().also { if (it.size > MAX_BUNDLE) error("bundle too large") } }
                    ?: return@guard
                val text = String(bytes, Charsets.UTF_8)
                val (b, st) = ProjectBundle.read(text)
                val id = safeId(Json(st["project_id"]).ifEmpty { Json((b["project"] as? Map<*, *>)?.get("name")) }).ifEmpty { "imported" }
                val store = ProjectStore(File(projectsDir, id).apply { mkdirs() }, id)
                val plan = ProjectBundle.planImport(if (store.exists()) store.load() else null, st)
                if (plan.safe || plan.kind == "same") {
                    ProjectBundle.importInto(store, text)
                    open(id); say(plan.message)
                } else {
                    AlertDialog.Builder(this).setTitle(R.string.standalone_import_bundle).setMessage(plan.message)
                        .setPositiveButton(R.string.standalone_replace) { _, _ ->
                            guard { ProjectBundle.importInto(store, text, force = true); open(id); say(plan.message) }
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }
            }
        }
    }

    // ---------------------------------------------------------------- project files (roadmap 4.3.0)
    private fun showFiles(p: Project) {
        body.removeAllViews()
        heading(getString(R.string.standalone_files))
        val list = Files.list(p.store)
        if (list.isEmpty()) text(getString(R.string.standalone_files_empty))
        for (e in list) button("${e.path}  (${e.size} B)") {
            guard {
                val t = Files.read(p.store, e.path)
                AlertDialog.Builder(this).setTitle(e.path)
                    .setView(ScrollView(this).apply {
                        addView(TextView(this@StandaloneActivity).apply {
                            text = if (t.length > 60_000) t.take(60_000) + "\n…" else t
                            typeface = Typeface.MONOSPACE; textSize = 12f; setPadding(24, 16, 24, 16); setTextIsSelectable(true)
                        })
                    })
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
        if (list.isNotEmpty()) button(getString(R.string.standalone_files_zip)) {
            guard {
                exportProjectId = p.store.projectId
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip"
                    putExtra(Intent.EXTRA_TITLE, "${p.store.projectId}-files.zip")
                }, REQ_ZIP_EXPORT)
            }
        }
        button(getString(R.string.standalone_files_unzip)) {
            exportProjectId = p.store.projectId   // BF-074: the import target also survives a recreation
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_ZIP_IMPORT)
        }
        button(getString(R.string.standalone_back)) { render() }
    }

    // ---------------------------------------------------------------- helpers
    private fun Json(v: Any?): String = (v as? String).orEmpty()

    private fun safeId(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9._-]+"), "-").trim('-', '.').take(60)

    /**
     * BF-074: write the export into the file the user just created. If it cannot be built (the project is gone) or the
     * write fails, the empty document the picker already created is deleted and the user is told to try again.
     */
    private fun writeChosen(uri: android.net.Uri, bytes: ByteArray?, done: String) {
        try {
            if (bytes == null) throw java.io.IOException("nothing to write")
            (contentResolver.openOutputStream(uri) ?: throw java.io.IOException("cannot open the chosen file")).use { it.write(bytes) }
            exportProjectId = null
            say(done)
        } catch (e: Exception) {
            try { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) } catch (cleanupErr: Exception) { android.util.Log.w("StandaloneActivity", "Cleanup of partial export URI failed", cleanupErr) }
            say(getString(R.string.standalone_export_interrupted))
        }
    }

    private fun guard(block: () -> Unit) {
        try { block() } catch (e: Exception) { say(getString(R.string.standalone_error, e.message ?: e.javaClass.simpleName)) }
    }

    private fun copy(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("AI Workbench", text))
    }

    private fun say(msg: String) {
        status.text = msg; status.visibility = View.VISIBLE
        status.setTextColor(Ui5.c(this, if (msg.startsWith(getString(R.string.standalone_error, "").trimEnd())) "danger" else "text"))
        (status.parent?.parent as? ScrollView)?.post { (status.parent?.parent as? ScrollView)?.smoothScrollTo(0, 0) }
    }

    // ---------------------------------------------------------------- settings + overview
    private fun editSettings(p: Project) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8) }
        box.addView(TextView(this).apply { text = getString(R.string.standalone_goal_label) })
        val goal = EditText(this).apply { setText(Json(p.state()["settings"].let { (it as? Map<*, *>)?.get("goal") })); minLines = 2 }
        box.addView(goal)
        box.addView(TextView(this).apply { text = getString(R.string.standalone_chats_label); setPadding(0, 16, 0, 0) })
        val chats = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(p.maxParallelChats().toString()) }
        box.addView(chats)
        box.addView(TextView(this).apply { text = getString(R.string.standalone_chats_help); textSize = 12f })
        AlertDialog.Builder(this).setTitle(R.string.standalone_settings).setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                guard {
                    p.setMaxParallelChats(BilingualDigitNormalizer.normalize(chats.text.toString()).trim().toIntOrNull() ?: error("1–12"))
                    if (goal.text.isNotBlank()) p.setGoal(goal.text.toString())
                    render(getString(R.string.standalone_saved))
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showOverview(p: Project) {
        val st = p.state()
        fun coll(k: String) = (st[k] as? Map<*, *>).orEmpty().values.mapNotNull { it as? Map<*, *> }
        val sb = StringBuilder()
        sb.append(getString(R.string.standalone_chats_label)).append(' ').append(p.maxParallelChats()).append("\n\n")
        sb.append("AI team\n")
        for (a in coll("agents").filter { it["enabled"] != false }.sortedBy { Json(it["agent_id"]) })
            sb.append("• ").append(Json(a["agent_id"])).append(" (").append(Json(a["role"])).append(")\n")
        sb.append("\nTasks\n")
        for (t in coll("tasks").sortedBy { Json(it["task_id"]) })
            sb.append("• ").append(Json(t["task_id"])).append(" [").append(Json(t["status"])).append("] ").append(Json(t["title"]))
                .append(" — ").append(Json(t["owner_agent_id"])).append("\n")
        sb.append("\nVersions\n")
        for (v in coll("versions").sortedBy { Json(it["version_id"]) })
            sb.append("• ").append(Json(v["label"])).append(" [").append(Json(v["status"])).append("]\n")
        val ch = (st["settings"] as? Map<*, *>)?.get("charter") as? Map<*, *>
        val qs = (ch?.get("questions_for_user") as? List<*>).orEmpty().mapNotNull { it as? String }
        if (qs.isNotEmpty()) { sb.append("\nQuestions for you\n"); qs.forEach { sb.append("• ").append(it).append("\n") } }
        AlertDialog.Builder(this).setTitle(R.string.standalone_overview)
            .setMessage(sb.toString().trim()).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun heading(t: String) = body.addView(TextView(this).apply {
        text = t; textSize = Ui5.sp("title"); setTypeface(null, Typeface.BOLD); setPadding(0, 24, 0, 8)
        setTextColor(Ui5.c(this@StandaloneActivity, "text"))
    })

    private fun text(t: String) = body.addView(Ui5.body(this, t))

    private fun button(label: String, onClick: () -> Unit) = body.addView(Ui5.button(this, label) { onClick() })

    companion object {
        /** Project id to open directly (Home → Continue, Projects → a project). */
        const val EXTRA_OPEN = "io.github.golshandvr.aiworkbench.OPEN_PROJECT"
        private const val REQ_EXPORT = 41
        private const val REQ_IMPORT = 42
        private const val REQ_ZIP_EXPORT = 43
        private const val REQ_ZIP_IMPORT = 44
        private const val MAX_BUNDLE = 25 * 1024 * 1024
        private const val MAX_SAVED_PASTE = 200_000   // a Bundle must stay well under the 1 MB transaction limit
        private const val STATE_CURRENT = "current_project"
        private const val STATE_EXPORT_ID = "export_project_id"
        private const val STATE_PASTE = "paste_draft"
    }
}
