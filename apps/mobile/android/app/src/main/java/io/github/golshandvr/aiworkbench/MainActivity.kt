package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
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
import io.github.golshandvr.aiworkbench.autonomy.ProjectBlueprints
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

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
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
            val bp = ProjectBlueprints.ALL[bpSpinner.selectedItemPosition]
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
        card(getString(R.string.projects_caps)) {
            val ids = allProjectIds()
            if (ids.isEmpty()) addView(Ui5.body(this@MainActivity, getString(R.string.standalone_no_projects)))
            for (id in ids) {
                val st = AutonomyRuntimeHolder.projectStore(this@MainActivity, id).load()
                val summary = "${id} · ${st.tasks.count { it.status == WorkerTaskStatus.ACCEPTED }}/${st.tasks.size} tasks"
                addView(Ui5.button(this@MainActivity, summary) { openWorkspace(id) })
            }
            addView(Ui5.button(this@MainActivity, getString(R.string.standalone_new_project), primary = true) { createAutonomousProjectDialog() })
            addView(Ui5.button(this@MainActivity, getString(R.string.projects_manage)) { openStandalone() })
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
        val last = lastProject()
        if (last != null) {
            val st = AutonomyRuntimeHolder.projectStore(this, last).load()
            card("Recent Activity — $last") {
                if (st.events.isEmpty()) {
                    addView(Ui5.body(this@MainActivity, "No autonomous events yet."))
                } else {
                    for (ev in st.events.reversed().take(8)) {
                        addView(Ui5.body(this@MainActivity, "[${ev.type}] ${ev.message}", role = "mono"))
                    }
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
            update -> getString(R.string.mobile_update_available, mobile!!.version.toString())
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
        private fun formatBytes(bytes: Long): String = when {
            bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
            bytes >= 1_024 -> "%.0f KB".format(bytes / 1_024.0)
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
