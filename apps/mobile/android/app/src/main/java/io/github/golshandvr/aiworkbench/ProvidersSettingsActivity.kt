package io.github.golshandvr.aiworkbench

import java.util.Locale

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import io.github.golshandvr.aiworkbench.autonomy.ApiFormat
import io.github.golshandvr.aiworkbench.autonomy.AutonomyLevel
import io.github.golshandvr.aiworkbench.autonomy.ModelProfile
import io.github.golshandvr.aiworkbench.autonomy.ProviderConnection
import io.github.golshandvr.aiworkbench.autonomy.ProviderQuotaStatus
import io.github.golshandvr.aiworkbench.autonomy.ConfigDependencyChecker
import io.github.golshandvr.aiworkbench.autonomy.DiscoveredModel
import io.github.golshandvr.aiworkbench.autonomy.ModelDiscoveryService
import io.github.golshandvr.aiworkbench.autonomy.ArenaCandidateOutcome
import io.github.golshandvr.aiworkbench.autonomy.LlmMessage
import io.github.golshandvr.aiworkbench.autonomy.LlmRequest
import io.github.golshandvr.aiworkbench.autonomy.BilingualDigitNormalizer
import io.github.golshandvr.aiworkbench.autonomy.ModelArenaEngine
import io.github.golshandvr.aiworkbench.autonomy.ModelTelemetryAggregator
import io.github.golshandvr.aiworkbench.autonomy.ModelTestRunner
import io.github.golshandvr.aiworkbench.autonomy.PricingTier
import io.github.golshandvr.aiworkbench.autonomy.LlmGateway
import io.github.golshandvr.aiworkbench.autonomy.ProviderUrlNormalizer
import io.github.golshandvr.aiworkbench.autonomy.QuotaParser
import io.github.golshandvr.aiworkbench.core.State
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Phone-first API Quota, Auto-Failover, Model Profiles, and Automation Control Center (v4.6.0).
 */
class ProvidersSettingsActivity : Activity() {
    private val executor = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var testLoader: LiveStageLoader

    private data class ProviderPreset(val name: String, val format: ApiFormat, val baseUrl: String, val sampleModel: String)

    private val presets = listOf(
        ProviderPreset("OpenRouter (Free / Paid)", ApiFormat.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free"),
        ProviderPreset("Groq (Fast Free Tier)", ApiFormat.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        ProviderPreset("Google Gemini (Free Tier)", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"),
        ProviderPreset("OpenAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1", "gpt-4o-mini"),
        ProviderPreset("Anthropic", ApiFormat.ANTHROPIC, "https://api.anthropic.com/v1", "claude-3-5-sonnet-latest"),
        ProviderPreset("DeepSeek", ApiFormat.OPENAI_COMPATIBLE, "https://api.deepseek.com/v1", "deepseek-chat"),
        ProviderPreset("Ollama (Local LAN)", ApiFormat.OPENAI_COMPATIBLE, "http://192.168.1.10:11434/v1", "qwen2.5-coder:7b"),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        title = getString(R.string.providers_title)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16)
            setPadding(p, p, p, p)
        }
        testLoader = LiveStageLoader(this).apply {
            val h = Ui5.dp(this@ProvidersSettingsActivity, 16)
            (layoutParams as LinearLayout.LayoutParams).setMargins(h, h, h, 0)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui5.c(this@ProvidersSettingsActivity, "window"))
            addView(testLoader)
            addView(ScrollView(this@ProvidersSettingsActivity).apply { addView(root) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(wrap)
        render()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun formatTokens(n: Long): String = when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.1fk", n / 1_000.0)
        else -> "$n"
    }

    private fun render() {
        root.removeAllViews()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val vault = AutonomyRuntimeHolder.secretVault(this)
        val now = System.currentTimeMillis()
        val healthyCount = cfg.providers.count { it.enabled && !it.quota.isInCooldown(now) }
        val reqsToday = cfg.providers.sumOf { it.quota.requestsToday }
        val toksToday = cfg.providers.sumOf { it.quota.tokensToday }

        // 0. Readiness + Smart Failover & Economy Mode Dashboard
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, "Smart API Pool & Economy"))
            addView(Ui5.statRow(this@ProvidersSettingsActivity, listOf(
                "$healthyCount/${cfg.providers.size}" to "HEALTHY APIS",
                "$reqsToday" to "REQS TODAY",
                formatTokens(toksToday.toLong()) to "TOKENS TODAY",
            )))
            addView(Ui5.button(
                this@ProvidersSettingsActivity,
                "Auto-Failover Across APIs: ${if (cfg.autoFailover) "ON" else "OFF"}",
                primary = cfg.autoFailover,
            ) {
                AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(autoFailover = !it.autoFailover) }
                render()
            })
            addView(Ui5.button(
                this@ProvidersSettingsActivity,
                "Free-Tier Request Saver (Economy Mode): ${if (cfg.economyMode) "ON" else "OFF"}",
                primary = cfg.economyMode,
            ) {
                AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(economyMode = !it.economyMode) }
                render()
            })
            addView(Ui5.button(
                this@ProvidersSettingsActivity,
                "Dynamic Cost-Aware Model Routing: ${if (cfg.dynamicCostRouting) "ON" else "OFF"}",
                primary = cfg.dynamicCostRouting,
            ) {
                AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(dynamicCostRouting = !it.dynamicCostRouting) }
                render()
            })
            addView(Ui5.button(
                this@ProvidersSettingsActivity,
                "Dual-Model Adversarial Review Gate: ${if (cfg.adversarialReviewEnabled) "ON" else "OFF"}",
                primary = cfg.adversarialReviewEnabled,
            ) {
                AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(adversarialReviewEnabled = !it.adversarialReviewEnabled) }
                render()
            })
            if (cfg.providers.isNotEmpty() && cfg.modelProfiles.isNotEmpty()) {
                val pm = cfg.modelProfiles.firstOrNull { it.id == cfg.defaultManagerProfileId } ?: cfg.modelProfiles.first()
                addView(Ui5.body(
                    this@ProvidersSettingsActivity,
                    "Active default model: ${pm.displayName}. Tip: add a 2nd free API (e.g. Groq or Gemini) so Auto-Failover switches seamlessly on HTTP 429.",
                    color = "text",
                ))
                if (cfg.modelProfiles.count { it.enabled } >= 2) {
                    addView(Ui5.button(this@ProvidersSettingsActivity, "Run Live Model A/B Arena") { openModelArenaDialog(cfg) })
                }
                addView(Ui5.button(this@ProvidersSettingsActivity, "Done — Back to Project") { finish() })
            }
        })

        // 0.5 Model Performance & Reliability Leaderboard (aggregated from real UsageRecords + ModelTestStore)
        if (cfg.modelProfiles.isNotEmpty()) {
            val allUsage = AutonomyRuntimeHolder.projectsRoot(this).listFiles().orEmpty()
                .filter { it.isDirectory }
                .flatMap { dir -> AutonomyRuntimeHolder.projectStore(this, dir.name).load().usage }
            val testReports = AutonomyRuntimeHolder.modelTestStore(this).loadAll()
            val stats = ModelTelemetryAggregator.aggregate(cfg, allUsage, testReports)
            if (stats.any { it.totalCalls > 0 || it.lastTestStatus != "UNTESTED" }) {
                root.addView(Ui5.card(this).apply {
                    addView(Ui5.caps(this@ProvidersSettingsActivity, "Model Performance & Reliability"))
                    for (s in stats.take(6)) {
                        val rateStr = if (s.successRatePct >= 0) "${s.successRatePct}% ok (${s.totalCalls} calls · ${s.avgLatencyMs}ms)" else "No live calls yet"
                        val tokStr = "${formatTokens(s.totalTokens)} tok · \$${String.format(Locale.US, "%.4f", s.totalCostUsd)} · Probe: ${s.lastTestStatus}"
                        addView(Ui5.body(this@ProvidersSettingsActivity, "• ${s.displayName} (${s.providerName})\n  $rateStr\n  $tokStr", role = "mono", color = "text"))
                    }
                })
            }
        }

        // 1. Provider Connections (sorted by failover priority)
        val sortedProviders = cfg.providers.sortedWith(compareBy<ProviderConnection> { it.priority }.thenBy { it.name })
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.providers_caps)))
            addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_security_note)))
            if (sortedProviders.isEmpty()) {
                addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_empty)))
            }
            sortedProviders.forEachIndexed { idx, p ->
                val (healthText, healthTone) = p.quota.healthLabel(now)
                val hasKey = if (vault.has(p.id)) "Keystore AES-256" else "No key"
                addView(Ui5.badge(this@ProvidersSettingsActivity, "#${idx + 1} · $healthText", healthTone))
                addView(Ui5.title(this@ProvidersSettingsActivity, "${p.name} (${p.format.wire})"))

                // Visual remaining quota bar if provider reported limit & remaining
                val lim = p.quota.limitRequests
                val rem = p.quota.remainingRequests
                if (lim != null && lim > 0 && rem != null) {
                    val pct = ((rem.coerceIn(0, lim) * 100) / lim)
                    addView(Ui5.progressBar(this@ProvidersSettingsActivity, pct))
                }

                val detailLines = buildString {
                    append(p.baseUrl)
                    append("\nKey: $hasKey · Today: ${p.quota.requestsToday} req / ${formatTokens(p.quota.tokensToday.toLong())} tok")
                    if (p.quota.creditsRemainingUsd != null) {
                        append("\nCredits remaining: \$${String.format(Locale.US, "%.3f", p.quota.creditsRemainingUsd)}")
                    }
                    if (p.quota.isInCooldown(now)) {
                        val resetInfo = if (p.quota.hasProviderResetTime(now)) {
                            "Quota resets in: ${QuotaParser.formatCountdown(p.quota.resetAtEpochMs, now)}"
                        } else {
                            "Cooling down (~${QuotaParser.formatCountdown(p.quota.cooldownUntilEpochMs, now)}; exact reset time not provided)"
                        }
                        append("\n$resetInfo")
                    }
                    if (p.lastError.isNotBlank()) append("\nLast error: ${p.lastError.take(120)}")
                }
                addView(Ui5.body(this@ProvidersSettingsActivity, detailLines, role = "mono"))
                addView(Ui5.button(this@ProvidersSettingsActivity, "Test & Refresh Quota / Credits") { testProvider(p) })
                addView(Ui5.button(this@ProvidersSettingsActivity, "Discover Available Models") { discoverModelsForProvider(p) })
                addView(Ui5.button(this@ProvidersSettingsActivity, "Edit Provider Connection") { editProviderDialog(p) })
                if (idx > 0) {
                    addView(Ui5.button(this@ProvidersSettingsActivity, "Promote Priority (Use Earlier in Failover)") {
                        promoteProvider(p.id)
                    })
                }
                if (p.quota.isInCooldown(now)) {
                    addView(Ui5.button(this@ProvidersSettingsActivity, "Clear Cooldown Now") { clearCooldown(p.id) })
                }
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_delete)) { deleteProvider(p.id) })
                addView(Ui5.divider(this@ProvidersSettingsActivity))
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, "Quick Add from Preset (OpenRouter / Groq / Gemini…)", primary = true) { presetPickerDialog() })
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_add)) { addProviderDialog(null) })
            addView(Ui5.button(this@ProvidersSettingsActivity, "Setup Help: Base URL, Tool Calling & Autonomy") {
                val helpMd = "# Quick Setup Guide\n\n" +
                    "## What is a Base URL?\n" +
                    "- The API endpoint of your AI provider (e.g. https://openrouter.ai/api/v1 or https://api.groq.com/openai/v1). Presets fill this automatically.\n\n" +
                    "## Tool-Calling Compatibility\n" +
                    "- Autonomous workers need models that support function/tool calling (such as Llama 3.3 70B, Gemini 2.5 Flash, GPT-4o-mini, or Claude 3.5 Sonnet).\n\n" +
                    "## Autonomy Levels\n" +
                    "- MANUAL: Asks permission before file writes and commands.\n" +
                    "- SUPERVISED (recommended): Runs workspace writes automatically, pauses for deletions, large edits, or installs.\n" +
                    "- AUTONOMOUS: Runs within your project workspace and budget limits automatically."
                Ui5.sheetDialog(this@ProvidersSettingsActivity, "Setup & Autonomy Help", Ui5.markdownView(this@ProvidersSettingsActivity, helpMd), "Got It")
            })
        })

        // 2. Model Profiles
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.models_caps)))
            if (cfg.modelProfiles.isEmpty()) {
                addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.models_empty)))
            }
            for (m in cfg.modelProfiles) {
                val pName = cfg.providers.firstOrNull { it.id == m.providerId }?.name ?: m.providerId
                val isDefaultPm = cfg.defaultManagerProfileId == m.id
                if (isDefaultPm) addView(Ui5.badge(this@ProvidersSettingsActivity, "DEFAULT PROJECT MANAGER", "active"))
                addView(Ui5.title(this@ProvidersSettingsActivity, m.displayName))
                addView(Ui5.body(this@ProvidersSettingsActivity, "Provider: $pName · Model: ${m.modelId} · MaxTokens: ${m.maxTokens}", role = "mono"))
                if (!isDefaultPm) {
                    addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_set_pm)) {
                        AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(defaultManagerProfileId = m.id) }
                        render()
                    })
                }
                addView(Ui5.buttonRow(this@ProvidersSettingsActivity, listOf(
                    Ui5.ActionSpec("Test Model", "primary") { testSingleModel(m) },
                    Ui5.ActionSpec(if (m.enabled) "Disable" else "Enable", "secondary") { toggleModelEnabled(m.id) },
                    Ui5.ActionSpec("Delete", "danger") { deleteModel(m.id) },
                )))
                addView(Ui5.divider(this@ProvidersSettingsActivity))
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_add), primary = true) { addModelDialog() })
        })

        // 3. Automation Policy & Limits
        root.addView(Ui5.card(this).apply {
            val pol = cfg.defaultPolicy
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.policy_caps)))
            addView(Ui5.statRow(this@ProvidersSettingsActivity, listOf(
                pol.level.wire.uppercase(Locale.US) to "AUTONOMY",
                "${pol.maxParallelWorkers}" to "PARALLEL",
                "\$${String.format(Locale.US, "%.2f", pol.maxBudgetUsd)}" to "BUDGET CAP",
            )))
            addView(Ui5.segmentedControl(
                this@ProvidersSettingsActivity,
                AutonomyLevel.entries.map { it.wire.uppercase(Locale.US) },
                AutonomyLevel.entries.indexOf(pol.level),
            ) { idx ->
                val lvl = AutonomyLevel.entries[idx]
                AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update {
                    it.copy(defaultPolicy = it.defaultPolicy.copy(level = lvl))
                }
                render()
            })
            addView(Ui5.button(this@ProvidersSettingsActivity, "Edit Parallel Workers & Budget Cap") { editLimitsDialog() })
        })
    }

    private fun promoteProvider(providerId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            val minP = cfg.providers.minOfOrNull { it.priority } ?: 10
            cfg.copy(providers = cfg.providers.map { p ->
                if (p.id == providerId) p.copy(priority = (minP - 1).coerceAtLeast(1)) else p.copy(priority = p.priority + 1)
            })
        }
        render()
    }

    private fun clearCooldown(providerId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(providers = cfg.providers.map { p ->
                if (p.id == providerId) p.copy(quota = p.quota.copy(cooldownUntilEpochMs = 0L, resetAtEpochMs = 0L, lastMessage = "Cooldown cleared"))
                else p
            })
        }
        render()
    }

    private fun presetPickerDialog() {
        val labels = presets.map { "${it.name} (${it.format.wire})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose API Provider Preset")
            .setItems(labels) { _, which -> addProviderDialog(presets[which]) }
            .show()
    }

    private fun addProviderDialog(preset: ProviderPreset?) {
        val nameInput = Ui5.input(this, "Provider name", preset?.name ?: "")
        val urlInput = Ui5.input(this, "Base URL", preset?.baseUrl ?: "https://api.openai.com/v1")
        val keyInput = Ui5.input(this, "API Key (encrypted in Android Keystore)").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val formatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ProvidersSettingsActivity, android.R.layout.simple_spinner_dropdown_item, ApiFormat.entries.map { it.wire })
            if (preset != null) setSelection(ApiFormat.entries.indexOf(preset.format))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameInput); addView(formatSpinner); addView(urlInput); addView(keyInput)
        }
        Ui5.sheetDialog(this, preset?.let { "Add ${it.name}" } ?: getString(R.string.provider_add), box, "Save Provider", {
            val name = nameInput.text.toString().trim()
            val url = ProviderUrlNormalizer.normalizeBaseUrl(urlInput.text.toString())
            val key = keyInput.text.toString().trim()
            if (name.isEmpty() || url.isEmpty()) {
                Toast.makeText(this, "Name and Base URL are required", Toast.LENGTH_SHORT).show()
                return@sheetDialog
            }
            val id = "prov-${UUID.randomUUID().toString().take(8)}"
            val fmt = ApiFormat.entries.getOrElse(formatSpinner.selectedItemPosition) { ApiFormat.OPENAI_COMPATIBLE }
            if (key.isNotEmpty()) AutonomyRuntimeHolder.secretVault(this).put(id, key)
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                val nextPriority = (cfg.providers.maxOfOrNull { it.priority } ?: 0) + 10
                val nextProviders = cfg.providers + ProviderConnection(id = id, name = name, format = fmt, baseUrl = url, priority = nextPriority)
                val nextProfiles = if (preset != null) {
                    val mp = ModelProfile("prof-${UUID.randomUUID().toString().take(8)}", "${preset.name} Default", id, preset.sampleModel)
                    cfg.modelProfiles + mp
                } else cfg.modelProfiles
                val nextPm = cfg.defaultManagerProfileId.ifEmpty { nextProfiles.firstOrNull()?.id ?: "" }
                cfg.copy(providers = nextProviders, modelProfiles = nextProfiles, defaultManagerProfileId = nextPm)
            }
            render()
        }, "Cancel")
    }

    private fun editLimitsDialog() {
        val pol = AutonomyRuntimeHolder.configStore(this).load().defaultPolicy
        val (parWrap, parIn) = Ui5.labeledInput(this, "Max Parallel Workers (1–4)", "e.g. 2", pol.maxParallelWorkers.toString())
        parIn.inputType = InputType.TYPE_CLASS_NUMBER
        val (budWrap, budIn) = Ui5.labeledInput(this, "Max Budget Cap (USD)", "e.g. 5.00", pol.maxBudgetUsd.toString())
        budIn.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val (retWrap, retIn) = Ui5.labeledInput(this, "Max Auto-Retries Per Task (0–5)", "e.g. 3", pol.maxRetriesPerTask.toString())
        retIn.inputType = InputType.TYPE_CLASS_NUMBER
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(parWrap); addView(budWrap); addView(retWrap)
        }
        Ui5.sheetDialog(this, "Automation Limits", box, "Save", {
            val par = BilingualDigitNormalizer.normalize(parIn.text.toString()).trim().toIntOrNull()?.coerceIn(1, 4) ?: pol.maxParallelWorkers
            val bud = BilingualDigitNormalizer.normalize(budIn.text.toString()).trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: pol.maxBudgetUsd
            val ret = BilingualDigitNormalizer.normalize(retIn.text.toString()).trim().toIntOrNull()?.coerceIn(0, 5) ?: pol.maxRetriesPerTask
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                cfg.copy(defaultPolicy = cfg.defaultPolicy.copy(maxParallelWorkers = par, maxBudgetUsd = bud, maxRetriesPerTask = ret))
            }
            render()
        }, "Cancel")
    }

    private fun testProvider(provider: ProviderConnection) {
        testLoader.start("Testing ${provider.name} & checking quota…")
        executor.execute {
            val outcome = runCatching {
                val gw = AutonomyRuntimeHolder.gateway(this)
                val res = gw.testConnection(provider)
                val quota = gw.probeQuota(provider)
                AutonomyRuntimeHolder.configStore(this).update { cfg ->
                    cfg.copy(
                        providers = cfg.providers.map { p ->
                            if (p.id == provider.id) {
                                p.copy(
                                    status = if (res.ok) "ok" else "error",
                                    lastTestedAt = State.nowUtc(),
                                    lastError = if (res.ok) "" else res.message,
                                    quota = quota,
                                )
                            } else p
                        },
                    )
                }
                res
            }
            main.post {
                testLoader.stop()
                if (isFinishing || isDestroyed) return@post
                outcome.fold(
                    onSuccess = { res ->
                        Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                        render()
                    },
                    onFailure = { e ->
                        Toast.makeText(this, e.message ?: "Connection test failed", Toast.LENGTH_LONG).show()
                        render()
                    },
                )
            }
        }
    }

    private fun deleteProvider(providerId: String) {
        val cfgNow = AutonomyRuntimeHolder.configStore(this).load()
        val prov = cfgNow.providers.firstOrNull { it.id == providerId } ?: return
        val impact = ConfigDependencyChecker.checkProviderDeletion(providerId, cfgNow)
        val note = if (impact.hasActiveDependencies) {
            "Delete provider '${prov.name}' and its API key?\n\nAffected: ${impact.summary()}."
        } else {
            "Delete provider '${prov.name}' and its encrypted API key?"
        }
        Ui5.sheetDialog(this, "Delete Provider", Ui5.body(this, note, color = "text"), "Delete", {
            AutonomyRuntimeHolder.secretVault(this).remove(providerId)
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                val remainingModels = cfg.modelProfiles.filterNot { it.providerId == providerId }
                val nextPm = if (remainingModels.any { it.id == cfg.defaultManagerProfileId }) {
                    cfg.defaultManagerProfileId
                } else {
                    remainingModels.firstOrNull { it.enabled }?.id ?: remainingModels.firstOrNull()?.id ?: ""
                }
                cfg.copy(
                    providers = cfg.providers.filterNot { it.id == providerId },
                    modelProfiles = remainingModels,
                    defaultManagerProfileId = nextPm,
                )
            }
            render()
        }, "Cancel")
    }

    private fun addModelDialog() {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        if (cfg.providers.isEmpty()) {
            Toast.makeText(this, "Add a Provider Connection first", Toast.LENGTH_SHORT).show()
            return
        }
        val displayInput = Ui5.input(this, "Display name (e.g. Groq Llama 3.3)")
        val modelIdInput = Ui5.input(this, "Model ID (e.g. llama-3.3-70b-versatile, gemini-2.5-flash)")
        val providerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ProvidersSettingsActivity, android.R.layout.simple_spinner_dropdown_item, cfg.providers.map { it.name })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(providerSpinner); addView(displayInput); addView(modelIdInput)
        }
        Ui5.sheetDialog(this, getString(R.string.model_add), box, "Add Model", {
            val disp = displayInput.text.toString().trim()
            val mid = modelIdInput.text.toString().trim()
            if (disp.isEmpty() || mid.isEmpty()) {
                Toast.makeText(this, "Display name and Model ID are required", Toast.LENGTH_SHORT).show()
                return@sheetDialog
            }
            val prov = cfg.providers.getOrElse(providerSpinner.selectedItemPosition) { cfg.providers.first() }
            val profile = ModelProfile(
                id = "prof-${UUID.randomUUID().toString().take(8)}",
                displayName = disp,
                providerId = prov.id,
                modelId = mid,
            )
            AutonomyRuntimeHolder.configStore(this).update { cur ->
                cur.copy(
                    modelProfiles = cur.modelProfiles + profile,
                    defaultManagerProfileId = cur.defaultManagerProfileId.ifEmpty { profile.id },
                )
            }
            render()
        }, "Cancel")
    }

    private fun deleteModel(profileId: String) {
        val cfgNow = AutonomyRuntimeHolder.configStore(this).load()
        val model = cfgNow.modelProfiles.firstOrNull { it.id == profileId } ?: return
        val impact = ConfigDependencyChecker.checkModelDeletion(profileId, cfgNow)
        val note = if (impact.hasActiveDependencies) {
            "Delete model '${model.displayName}'?\n\nAffected: ${impact.summary()}."
        } else {
            "Delete model profile '${model.displayName}'?"
        }
        Ui5.sheetDialog(this, "Delete Model", Ui5.body(this, note, color = "text"), "Delete", {
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                val remaining = cfg.modelProfiles.filterNot { it.id == profileId }
                val nextPm = if (cfg.defaultManagerProfileId == profileId) {
                    remaining.firstOrNull { it.enabled }?.id ?: remaining.firstOrNull()?.id ?: ""
                } else cfg.defaultManagerProfileId
                cfg.copy(
                    modelProfiles = remaining,
                    defaultManagerProfileId = nextPm,
                )
            }
            render()
        }, "Cancel")
    }

    private fun editProviderDialog(existing: ProviderConnection) {
        val nameInput = Ui5.input(this, "Provider name", existing.name)
        val urlInput = Ui5.input(this, "Base URL", existing.baseUrl)
        val keyInput = Ui5.input(this, "New API Key (leave blank to keep existing key)").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui5.body(this@ProvidersSettingsActivity, "Editing preserves all existing Model Profiles and execution history."))
            addView(nameInput); addView(urlInput); addView(keyInput)
        }
        Ui5.sheetDialog(this, "Edit ${existing.name}", box, "Save Changes", {
            val newName = nameInput.text.toString().trim().ifEmpty { existing.name }
            val newUrl = ProviderUrlNormalizer.normalizeBaseUrl(urlInput.text.toString()).ifEmpty { existing.baseUrl }
            val newKey = keyInput.text.toString().trim()
            if (newKey.isNotEmpty()) AutonomyRuntimeHolder.secretVault(this).put(existing.id, newKey)
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                cfg.copy(providers = cfg.providers.map { p ->
                    if (p.id == existing.id) p.copy(name = newName, baseUrl = newUrl) else p
                })
            }
            Toast.makeText(this, "Updated $newName (models preserved)", Toast.LENGTH_SHORT).show()
            render()
        }, "Cancel")
    }

    private fun discoverModelsForProvider(provider: ProviderConnection) {
        testLoader.start("Discovering models from ${provider.name}…")
        executor.execute {
            val res = ModelDiscoveryService.discover(provider, AutonomyRuntimeHolder.secretVault(this))
            if (res.ok && res.discovered.isNotEmpty()) {
                AutonomyRuntimeHolder.modelCatalogStore(this).mergeRefresh(provider.id, res.discovered)
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                testLoader.stop()
                if (!res.ok) {
                    Ui5.sheetDialog(this, "Model Discovery (${provider.name})", Ui5.body(this, res.message, color = "text"), "Close")
                } else {
                    showDiscoveredModelsDialog(provider, res.discovered, initialFreeOnly = false)
                }
            }
        }
    }

    private fun showDiscoveredModelsDialog(provider: ProviderConnection, allModels: List<DiscoveredModel>, initialFreeOnly: Boolean) {
        var freeOnly = initialFreeOnly
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuildList() {
            box.removeAllViews()
            val list = if (freeOnly) allModels.filter { it.pricingTier in setOf(PricingTier.FREE, PricingTier.FREE_TIER_LIMITED) } else allModels
            box.addView(Ui5.body(this, "Showing ${list.size} of ${allModels.size} model(s). Tap any model to register it.", color = "text"))
            box.addView(Ui5.button(this, if (freeOnly) "Showing Free Only (${list.size}) — Tap to Show All" else "Filter: Free Models Only", primary = freeOnly) {
                freeOnly = !freeOnly
                rebuildList()
            })
            if (list.isEmpty()) {
                box.addView(Ui5.body(this, "No models matched this filter."))
            }
            for (m in list.take(50)) {
                val tag = "${m.pricingTier.label}${if (m.contextWindow > 0) " · ${m.contextWindow / 1000}k ctx" else ""}"
                box.addView(Ui5.button(this, "${m.displayName}\n${m.modelId} [$tag]") {
                    AutonomyRuntimeHolder.configStore(this).update { cfg ->
                        if (cfg.modelProfiles.any { it.providerId == provider.id && it.modelId == m.modelId }) cfg
                        else {
                            val mp = ModelProfile(
                                id = "prof-${UUID.randomUUID().toString().take(8)}",
                                displayName = m.displayName,
                                providerId = provider.id,
                                modelId = m.modelId,
                                costPer1kInputUsd = (m.inputPricePerMillionUsd ?: 0.0) / 1000.0,
                                costPer1kOutputUsd = (m.outputPricePerMillionUsd ?: 0.0) / 1000.0,
                            )
                            cfg.copy(
                                modelProfiles = cfg.modelProfiles + mp,
                                defaultManagerProfileId = cfg.defaultManagerProfileId.ifEmpty { mp.id },
                            )
                        }
                    }
                    Toast.makeText(this, "Added ${m.displayName}", Toast.LENGTH_SHORT).show()
                    render()
                })
            }
        }
        rebuildList()
        Ui5.sheetDialog(this, "Discovered Models — ${provider.name}", box, "Close")
    }

    private fun toggleModelEnabled(profileId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(modelProfiles = cfg.modelProfiles.map { m -> if (m.id == profileId) m.copy(enabled = !m.enabled) else m })
        }
        render()
    }

    private fun openModelArenaDialog(cfg: io.github.golshandvr.aiworkbench.autonomy.GlobalAutonomyConfig) {
        val enabled = cfg.modelProfiles.filter { it.enabled }
        if (enabled.size < 2) {
            Toast.makeText(this, "Enable at least 2 models to run A/B Arena", Toast.LENGTH_SHORT).show()
            return
        }
        val promptIn = Ui5.input(this, "Test prompt to compare top 2 enabled models", "Write a 5-line Kotlin function to safely parse an ISO-8601 UTC timestamp.", minLines = 3)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui5.body(this@ProvidersSettingsActivity, "Comparing: ${enabled[0].displayName} vs ${enabled[1].displayName}", color = "text"))
            addView(promptIn)
        }
        Ui5.sheetDialog(this, "Live Model A/B Arena", box, "Run A/B Test", {
            val prompt = promptIn.text.toString().trim().ifEmpty { "Reply with a concise Kotlin hello world." }
            val provMap = cfg.providers.associateBy { it.id }
            val pA = provMap[enabled[0].providerId] ?: return@sheetDialog
            val pB = provMap[enabled[1].providerId] ?: return@sheetDialog
            testLoader.start("Running A/B Arena: ${enabled[0].displayName} vs ${enabled[1].displayName}…")
            executor.execute {
                val gw = LlmGateway(secrets = AutonomyRuntimeHolder.secretVault(this), maxRetries = 0)
                fun probe(prov: ProviderConnection, prof: ModelProfile): ArenaCandidateOutcome {
                    val t0 = System.currentTimeMillis()
                    return runCatching {
                        val r = gw.complete(prov, prof.copy(maxTokens = 256), LlmRequest("arena", messages = listOf(LlmMessage("user", prompt)), readTimeoutMs = 20_000))
                        val dt = System.currentTimeMillis() - t0
                        ArenaCandidateOutcome(prof.id, prof.displayName, r.content.isNotBlank(), 0, dt, r.inputTokens + r.outputTokens, r.usageRecord?.estimatedCostUsd ?: 0.0, r.content.take(120))
                    }.getOrElse { e ->
                        ArenaCandidateOutcome(prof.id, prof.displayName, false, 0, System.currentTimeMillis() - t0, 0, 0.0, e.message ?: "failed")
                    }
                }
                val report = ModelArenaEngine.compare("LIVE-AB", probe(pA, enabled[0]), probe(pB, enabled[1]))
                main.post {
                    testLoader.stop()
                    if (isFinishing || isDestroyed) return@post
                    Ui5.sheetDialog(this, "A/B Arena Results", Ui5.markdownView(this, report.toMarkdown()), "Close")
                }
            }
        }, "Cancel")
    }

    private fun testSingleModel(profile: ModelProfile) {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val prov = cfg.providers.firstOrNull { it.id == profile.providerId } ?: return
        testLoader.start("Testing ${profile.displayName} (${profile.modelId}) — max 15s…")
        executor.execute {
            val outcome = runCatching {
                val fastGateway = LlmGateway(secrets = AutonomyRuntimeHolder.secretVault(this), maxRetries = 0)
                ModelTestRunner.runBasicTextTest(
                    provider = prov,
                    profile = profile,
                    gateway = fastGateway,
                    testStore = AutonomyRuntimeHolder.modelTestStore(this),
                    capabilityStore = AutonomyRuntimeHolder.capabilityStore(this),
                )
            }
            main.post {
                testLoader.stop()
                if (isFinishing || isDestroyed) return@post
                outcome.fold(
                    onSuccess = { report ->
                        val msg = "Status: ${report.status.wire.uppercase(Locale.US)}\nError Class: ${report.errorClass.wire}\nLatency: ${report.durationMs}ms\nTokens: ${report.inputTokens} in / ${report.outputTokens} out\nEvidence: ${report.evidence}"
                        Ui5.sheetDialog(this, "Model Test — ${profile.displayName}", Ui5.body(this, msg, role = "mono", color = "text"), "OK")
                    },
                    onFailure = { e ->
                        Ui5.sheetDialog(this, "Model Test Failed", Ui5.body(this, e.message ?: e.javaClass.simpleName, role = "mono", color = "text"), "OK")
                    },
                )
            }
        }
    }
}
