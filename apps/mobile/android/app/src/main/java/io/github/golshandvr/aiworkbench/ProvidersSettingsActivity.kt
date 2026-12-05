package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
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
 * Phone-first configuration screen for API Provider Connections, Model Profiles,
 * and global Automation Policy (ADR-010).
 */
class ProvidersSettingsActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        title = getString(R.string.providers_title)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16)
            setPadding(p, p, p, p)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui5.c(this@ProvidersSettingsActivity, "window"))
            addView(root)
        })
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

        // 1. Provider Connections
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.providers_caps)))
            addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_security_note)))
            if (cfg.providers.isEmpty()) {
                addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.providers_empty)))
            }
            for (p in cfg.providers) {
                val hasKey = if (vault.has(p.id)) "Key stored (Keystore)" else "No key"
                addView(Ui5.title(this@ProvidersSettingsActivity, "${p.name} (${p.format.wire})"))
                addView(Ui5.body(this@ProvidersSettingsActivity, "${p.baseUrl}\nStatus: ${p.status} · $hasKey", role = "mono"))
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_test)) { testProvider(p) })
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_delete)) { deleteProvider(p.id) })
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.provider_add), primary = true) { addProviderDialog() })
        })

        // 2. Model Profiles
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.models_caps)))
            if (cfg.modelProfiles.isEmpty()) {
                addView(Ui5.body(this@ProvidersSettingsActivity, getString(R.string.models_empty)))
            }
            for (m in cfg.modelProfiles) {
                val pName = cfg.providers.firstOrNull { it.id == m.providerId }?.name ?: m.providerId
                val isDefaultPm = if (cfg.defaultManagerProfileId == m.id) " · [Default PM]" else ""
                addView(Ui5.title(this@ProvidersSettingsActivity, "${m.displayName}$isDefaultPm"))
                addView(Ui5.body(this@ProvidersSettingsActivity, "Provider: $pName · Model: ${m.modelId} · MaxTokens: ${m.maxTokens}", role = "mono"))
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_set_pm)) {
                    AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update { it.copy(defaultManagerProfileId = m.id) }
                    render()
                })
                addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_delete)) { deleteModel(m.id) })
            }
            addView(Ui5.button(this@ProvidersSettingsActivity, getString(R.string.model_add), primary = true) { addModelDialog() })
        })

        // 3. Automation Policy
        root.addView(Ui5.card(this).apply {
            val pol = cfg.defaultPolicy
            addView(Ui5.caps(this@ProvidersSettingsActivity, getString(R.string.policy_caps)))
            addView(Ui5.title(this@ProvidersSettingsActivity, "Autonomy level: ${pol.level.wire.uppercase()}"))
            addView(Ui5.body(this@ProvidersSettingsActivity, "Parallel workers: ${pol.maxParallelWorkers} · Budget limit: \$${"%.2f".format(pol.maxBudgetUsd)} · Max retries: ${pol.maxRetriesPerTask}"))
            for (lvl in AutonomyLevel.entries) {
                addView(Ui5.button(this@ProvidersSettingsActivity, "Set ${lvl.wire.uppercase()}", primary = pol.level == lvl) {
                    AutonomyRuntimeHolder.configStore(this@ProvidersSettingsActivity).update {
                        it.copy(defaultPolicy = it.defaultPolicy.copy(level = lvl))
                    }
                    render()
                })
            }
        })
    }

    private fun addProviderDialog() {
        val nameInput = EditText(this).apply { hint = "Provider name (e.g. OpenAI, OpenRouter, Ollama)" }
        val urlInput = EditText(this).apply {
            hint = "Base URL (e.g. https://api.openai.com/v1)"
            setText("https://api.openai.com/v1")
        }
        val keyInput = EditText(this).apply {
            hint = "API Key (encrypted in Android Keystore)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val formatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ProvidersSettingsActivity, android.R.layout.simple_spinner_dropdown_item, ApiFormat.entries.map { it.wire })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16)
            setPadding(p, p, p, p)
            addView(nameInput); addView(formatSpinner); addView(urlInput); addView(keyInput)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.provider_add)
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
                if (key.isNotEmpty()) {
                    AutonomyRuntimeHolder.secretVault(this).put(id, key)
                }
                AutonomyRuntimeHolder.configStore(this).update { cfg ->
                    cfg.copy(providers = cfg.providers + ProviderConnection(id = id, name = name, format = fmt, baseUrl = url))
                }
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun testProvider(provider: ProviderConnection) {
        Toast.makeText(this, "Testing ${provider.name}…", Toast.LENGTH_SHORT).show()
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
        val displayInput = EditText(this).apply { hint = "Display name (e.g. GPT-4o Manager)" }
        val modelIdInput = EditText(this).apply { hint = "Model identifier (e.g. gpt-4o-mini, claude-3-5-sonnet)" }
        val providerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ProvidersSettingsActivity, android.R.layout.simple_spinner_dropdown_item, cfg.providers.map { it.name })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@ProvidersSettingsActivity, 16)
            setPadding(p, p, p, p)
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
