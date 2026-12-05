package io.github.golshandvr.aiworkbench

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
import io.github.golshandvr.aiworkbench.core.State
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Phone-first configuration screen for API Provider Connections (with 1-tap presets),
 * Model Profiles, and editable Automation Policy (ADR-010, upgraded v4.1.0).
 */
class ProvidersSettingsActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var testLoader: LiveStageLoader

    private data class ProviderPreset(val name: String, val format: ApiFormat, val baseUrl: String, val sampleModel: String)

    private val presets = listOf(
        ProviderPreset("OpenAI", ApiFormat.OPENAI_COMPATIBLE, "https://api.openai.com/v1", "gpt-4o-mini"),
        ProviderPreset("Anthropic", ApiFormat.ANTHROPIC, "https://api.anthropic.com/v1", "claude-3-5-sonnet-latest"),
        ProviderPreset("Google Gemini", ApiFormat.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"),
        ProviderPreset("OpenRouter", ApiFormat.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1", "anthropic/claude-3.5-sonnet"),
        ProviderPreset("DeepSeek", ApiFormat.OPENAI_COMPATIBLE, "https://api.deepseek.com/v1", "deepseek-chat"),
        ProviderPreset("Groq", ApiFormat.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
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

    private fun render() {
        root.removeAllViews()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val vault = AutonomyRuntimeHolder.secretVault(this)

        // Zero-friction readiness banner when at least 1 provider + 1 model exist
        if (cfg.providers.isNotEmpty() && cfg.modelProfiles.isNotEmpty()) {
            val pm = cfg.modelProfiles.firstOrNull { it.id == cfg.defaultManagerProfileId } ?: cfg.modelProfiles.first()
            root.addView(Ui5.card(this).apply {
                addView(Ui5.badge(this@ProvidersSettingsActivity, "READY TO BUILD", "ok"))
                addView(Ui5.body(
                    this@ProvidersSettingsActivity,
                    "Model '${pm.displayName}' is active for both the Project Manager and all Workers automatically. Adding extra models is optional.",
                    color = "text",
                ))
                addView(Ui5.button(this@ProvidersSettingsActivity, "Done — Back to Project", primary = true) { finish() })
            })
        }

        // 1. Provider Connections
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.providers_caps)))
            addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_security_note)))
            if (cfg.providers.isEmpty()) {
                addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_empty)))
            }
            for (p in cfg.providers) {
                val tone = when (p.status) {
                    "ok" -> "ok"
                    "error" -> "err"
                    else -> "muted"
                }
                val hasKey = if (vault.has(p.id)) "Keystore AES-256" else "No key"
                addView(Ui5.badge(this@ProvidersSettingsActivity, "${p.status} · ${p.format.wire} · $hasKey", tone))
                addView(Ui5.title(this@ProvidersSettingsActivity, p.name))
                addView(Ui5.body(this@ProvidersSettingsActivity, p.baseUrl + (if (p.lastError.isNotBlank()) "\n${p.lastError}" else ""), role = "mono"))
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_test)) { testProvider(p) })
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_delete)) { deleteProvider(p.id) })
                addView(Ui5.divider(this@ProvidersSettingsActivity))
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, "Quick Add from Preset", primary = true) { presetPickerDialog() })
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_add)) { addProviderDialog(null) })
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
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_delete)) { deleteModel(m.id) })
                addView(Ui5.divider(this@ProvidersSettingsActivity))
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_add), primary = true) { addModelDialog() })
        })

        // 3. Automation Policy & Limits
        root.addView(Ui5.card(this).apply {
            val pol = cfg.defaultPolicy
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.policy_caps)))
            addView(Ui5.statRow(this@ProvidersSettingsActivity, listOf(
                pol.level.wire.uppercase() to "AUTONOMY",
                "${pol.maxParallelWorkers}" to "PARALLEL",
                "\$${"%.2f".format(pol.maxBudgetUsd)}" to "BUDGET CAP",
            )))
            for (lvl in AutonomyLevel.entries) {
                addView(Ui5.button(this@ProvidersSettingsActivity, "Mode: ${lvl.wire.uppercase()}", primary = pol.level == lvl) {
                    AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update {
                        it.copy(defaultPolicy = it.defaultPolicy.copy(level = lvl))
                    }
                    render()
                })
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, "Edit Parallel Workers & Budget Cap") { editLimitsDialog() })
        })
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
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16); setPadding(p, p, p, p)
            addView(nameInput); addView(formatSpinner); addView(urlInput); addView(keyInput)
        }
        AlertDialog.Builder(this)
            .setTitle(preset?.let { "Add ${it.name}" } ?: getString(R.string.provider_add))
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = nameInput.text.toString().trim()
                val url = urlInput.text.toString().trim()
                val key = keyInput.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) {
                    Toast.makeText(this, "Name and Base URL are required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val id = "prov-${UUID.randomUUID().toString().take(8)}"
                val fmt = ApiFormat.entries[formatSpinner.selectedItemPosition]
                if (key.isNotEmpty()) AutonomyRuntimeHolder.secretVault(this).put(id, key)
                AutonomyRuntimeHolder.configStore(this).update { cfg ->
                    val nextProviders = cfg.providers + ProviderConnection(id = id, name = name, format = fmt, baseUrl = url)
                    val nextProfiles = if (preset != null) {
                        val mp = ModelProfile("prof-${UUID.randomUUID().toString().take(8)}", "${preset.name} Default", id, preset.sampleModel)
                        cfg.modelProfiles + mp
                    } else cfg.modelProfiles
                    val nextPm = cfg.defaultManagerProfileId.ifEmpty { nextProfiles.firstOrNull()?.id ?: "" }
                    cfg.copy(providers = nextProviders, modelProfiles = nextProfiles, defaultManagerProfileId = nextPm)
                }
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun editLimitsDialog() {
        val pol = AutonomyRuntimeHolder.configStore(this).load().defaultPolicy
        val parIn = Ui5.input(this, "Max parallel workers (1-4)", pol.maxParallelWorkers.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val budIn = Ui5.input(this, "Max budget USD (e.g. 5.00)", pol.maxBudgetUsd.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val retIn = Ui5.input(this, "Max retries per task (0-5)", pol.maxRetriesPerTask.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16); setPadding(p, p, p, p)
            addView(parIn); addView(budIn); addView(retIn)
        }
        AlertDialog.Builder(this).setTitle("Automation Limits").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val par = parIn.text.toString().toIntOrNull()?.coerceIn(1, 4) ?: pol.maxParallelWorkers
                val bud = budIn.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: pol.maxBudgetUsd
                val ret = retIn.text.toString().toIntOrNull()?.coerceIn(0, 5) ?: pol.maxRetriesPerTask
                AutonomyRuntimeHolder.configStore(this).update { cfg ->
                    cfg.copy(defaultPolicy = cfg.defaultPolicy.copy(maxParallelWorkers = par, maxBudgetUsd = bud, maxRetriesPerTask = ret))
                }
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun testProvider(provider: ProviderConnection) {
        testLoader.start("Connecting to ${provider.name} (${provider.format.wire})…")
        executor.execute {
            val res = AutonomyRuntimeHolder.gateway(this).testConnection(provider)
            AutonomyRuntimeHolder.configStore(this).update { cfg ->
                cfg.copy(
                    providers = cfg.providers.map { p ->
                        if (p.id == provider.id) {
                            p.copy(
                                status = if (res.ok) "ok" else "error",
                                lastTestedAt = State.nowUtc(),
                                lastError = if (res.ok) "" else res.message,
                            )
                        } else p
                    },
                )
            }
            main.post {
                if (isFinishing || isDestroyed) return@post
                testLoader.stop()
                Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                render()
            }
        }
    }

    private fun deleteProvider(providerId: String) {
        AutonomyRuntimeHolder.secretVault(this).remove(providerId)
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(
                providers = cfg.providers.filterNot { it.id == providerId },
                modelProfiles = cfg.modelProfiles.filterNot { it.providerId == providerId },
            )
        }
        render()
    }

    private fun addModelDialog() {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        if (cfg.providers.isEmpty()) {
            Toast.makeText(this, "Add a Provider Connection first", Toast.LENGTH_SHORT).show()
            return
        }
        val displayInput = Ui5.input(this, "Display name (e.g. Claude Reviewer)")
        val modelIdInput = Ui5.input(this, "Model ID (e.g. gpt-4o-mini, claude-3-5-sonnet)")
        val providerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ProvidersSettingsActivity, android.R.layout.simple_spinner_dropdown_item, cfg.providers.map { it.name })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16); setPadding(p, p, p, p)
            addView(providerSpinner); addView(displayInput); addView(modelIdInput)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.model_add)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val disp = displayInput.text.toString().trim()
                val mid = modelIdInput.text.toString().trim()
                if (disp.isEmpty() || mid.isEmpty()) {
                    Toast.makeText(this, "Display name and Model ID are required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val prov = cfg.providers[providerSpinner.selectedItemPosition]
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
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteModel(profileId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(
                modelProfiles = cfg.modelProfiles.filterNot { it.id == profileId },
                defaultManagerProfileId = if (cfg.defaultManagerProfileId == profileId) "" else cfg.defaultManagerProfileId,
            )
        }
        render()
    }
}
