package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import io.github.golshandvr.aiworkbench.autonomy.AgentSkillPackManager
import io.github.golshandvr.aiworkbench.autonomy.AgentTemplate
import io.github.golshandvr.aiworkbench.autonomy.DeclarativePluginMarketplace
import io.github.golshandvr.aiworkbench.autonomy.SkillDefinition
import io.github.golshandvr.aiworkbench.autonomy.SkillSecurityScanner
import io.github.golshandvr.aiworkbench.autonomy.SkillSecurityStatus
import io.github.golshandvr.aiworkbench.core.State
import java.util.UUID

/**
 * Phone-first Agent Template & Skill Registry manager (ADR-010).
 *
 * Users can create, edit, duplicate, enable/disable, delete Agent Templates,
 * assign any Model Profile to any worker, attach skills, create/import skills,
 * and preview the exact instructions a worker will receive.
 */
class LibraryActivity : Activity() {
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui5.apply(this)
        super.onCreate(savedInstanceState)
        title = getString(R.string.library_title)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui5.dp(this@LibraryActivity, 16)
            setPadding(p, p, p, p)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui5.c(this@LibraryActivity, "window"))
            addView(root)
        })
        render()
    }

    private fun render() {
        root.removeAllViews()
        val cfg = AutonomyRuntimeHolder.configStore(this).load()

        // 1. Agent Templates
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@LibraryActivity, getString(R.string.library_agents_caps)))
            for (agent in cfg.agentTemplates) {
                val modelName = cfg.modelProfiles.firstOrNull { it.id == agent.modelProfileId }?.displayName ?: "Auto / Default"
                val stateLabel = if (agent.enabled) "Enabled" else "Disabled"
                addView(Ui5.title(this@LibraryActivity, "${agent.name} (${agent.role}) · $stateLabel"))
                addView(Ui5.body(this@LibraryActivity, "Model: $modelName · Skills: ${agent.attachedSkillIds.size} · Tools: ${agent.allowedTools.size}", role = "mono"))
                addView(Ui5.buttonRow(this@LibraryActivity, listOf(
                    Ui5.ActionSpec("Assign Model", "primary") { assignModelDialog(agent) },
                    Ui5.ActionSpec("Preview", "secondary") { previewAgent(agent) },
                )))
                addView(Ui5.buttonRow(this@LibraryActivity, listOf(
                    Ui5.ActionSpec("Duplicate", "secondary") { duplicateAgent(agent) },
                    Ui5.ActionSpec(if (agent.enabled) "Disable" else "Enable", "secondary") { toggleAgent(agent.id) },
                )))
                addView(Ui5.divider(this@LibraryActivity))
            }
            addView(Ui5.button(this@LibraryActivity, getString(R.string.library_add_agent), primary = true) { addAgentDialog() })
        })

        // 2. Skill Registry
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@LibraryActivity, getString(R.string.library_skills_caps)))
            for (skill in cfg.skills) {
                val tag = if (skill.untrustedImported) " [Imported]" else ""
                val st = if (skill.enabled) "Enabled" else "Disabled"
                addView(Ui5.title(this@LibraryActivity, "${skill.name} v${skill.version}$tag · $st"))
                addView(Ui5.body(this@LibraryActivity, "[${skill.category}] ${skill.description}"))
                addView(Ui5.buttonRow(this@LibraryActivity, listOf(
                    Ui5.ActionSpec(if (skill.enabled) "Disable" else "Enable", "secondary") { toggleSkill(skill.id) },
                    Ui5.ActionSpec("Delete", "danger") { deleteSkill(skill.id) },
                )))
                addView(Ui5.divider(this@LibraryActivity))
            }
            addView(Ui5.button(this@LibraryActivity, getString(R.string.library_add_skill), primary = true) { addSkillDialog() })
        })

        // 3. Shareable Agent & Skill Starter Packs (#10)
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@LibraryActivity, "Shareable Agent & Skill Packs"))
            for (pack in AgentSkillPackManager.BUILT_IN_PACKS) {
                addView(Ui5.button(this@LibraryActivity, "Install ${pack.name} (${pack.agents.size} agent, ${pack.skills.size} skill)") {
                    AutonomyRuntimeHolder.configStore(this@LibraryActivity).update { cur ->
                        AgentSkillPackManager.installPackIntoConfig(cur, pack)
                    }
                    Toast.makeText(this@LibraryActivity, "Installed ${pack.name}", Toast.LENGTH_SHORT).show()
                    render()
                })
            }
        })

        // 4. Declarative Plugin & Workflow Marketplace (#20)
        val modMgr = AutonomyRuntimeHolder.moduleManager(this)
        root.addView(Ui5.card(this).apply {
            addView(Ui5.caps(this@LibraryActivity, "Declarative Plugin & Workflow Marketplace (${DeclarativePluginMarketplace.CATALOG.size})"))
            for (manifest in DeclarativePluginMarketplace.CATALOG) {
                val installed = modMgr.isInstalledAndEnabled(manifest.moduleId)
                addView(Ui5.button(this@LibraryActivity, "${if (installed) "[INSTALLED] " else ""}${manifest.displayName}") {
                    if (installed) {
                        modMgr.uninstall(manifest.moduleId)
                        Toast.makeText(this@LibraryActivity, "Uninstalled ${manifest.displayName}", Toast.LENGTH_SHORT).show()
                    } else {
                        val (_, msg) = modMgr.installOrUpdate(manifest, manifest.packageSha256)
                        Toast.makeText(this@LibraryActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                    render()
                })
            }
        })
    }

    private fun assignModelDialog(agent: AgentTemplate) {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        if (cfg.modelProfiles.isEmpty()) {
            Toast.makeText(this, "Configure a Model Profile in API Settings first", Toast.LENGTH_SHORT).show()
            return
        }
        val names = (listOf("Auto / Default (Smart Router)") + cfg.modelProfiles.map { "${it.displayName} (${it.modelId})" }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Assign Model Profile to ${agent.name}")
            .setItems(names) { _, which ->
                val nextId = if (which == 0) "" else cfg.modelProfiles.getOrNull(which - 1)?.id.orEmpty()
                AutonomyRuntimeHolder.configStore(this).update { cur ->
                    cur.copy(agentTemplates = cur.agentTemplates.map {
                        if (it.id == agent.id) it.copy(modelProfileId = nextId) else it
                    })
                }
                render()
            }
            .show()
    }

    private fun previewAgent(agent: AgentTemplate) {
        val cfg = AutonomyRuntimeHolder.configStore(this).load()
        val skills = cfg.skills.filter { it.enabled && it.id in agent.attachedSkillIds }
        val text = buildString {
            appendLine("Role: ${agent.role}")
            appendLine("Allowed Tools: ${agent.allowedTools.joinToString(", ")}")
            appendLine("Allowed Paths: ${agent.allowedPaths.joinToString(", ")}")
            appendLine()
            appendLine("--- System Instructions ---")
            appendLine(agent.systemInstructions)
            if (agent.agentMd.isNotBlank()) {
                appendLine()
                appendLine("--- agent.md ---")
                appendLine(agent.agentMd)
            }
            if (skills.isNotEmpty()) {
                appendLine()
                appendLine("--- Attached Skills ---")
                skills.forEach { appendLine("[${it.name}] ${it.content}") }
            }
        }
        Ui5.sheetDialog(this, agent.name, Ui5.body(this, text, role = "mono", color = "text").apply { setTextIsSelectable(true) }, "Close")
    }

    private fun duplicateAgent(agent: AgentTemplate) {
        val copy = agent.copy(id = "tpl-${UUID.randomUUID().toString().take(8)}", name = "${agent.name} Copy")
        AutonomyRuntimeHolder.configStore(this).update { it.copy(agentTemplates = it.agentTemplates + copy) }
        render()
    }

    private fun toggleAgent(agentId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(agentTemplates = cfg.agentTemplates.map { if (it.id == agentId) it.copy(enabled = !it.enabled) else it })
        }
        render()
    }

    private fun addAgentDialog() {
        val (nameWrap, nameIn) = Ui5.labeledInput(this, "Agent Name", "e.g. Kotlin Specialist")
        val (roleWrap, roleIn) = Ui5.labeledInput(this, "Role", "e.g. developer, reviewer, qa_tester")
        val (instWrap, instIn) = Ui5.labeledInput(this, "System Instructions", "Describe how this worker should operate", minLines = 3)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameWrap); addView(roleWrap); addView(instWrap)
        }
        Ui5.sheetDialog(this, getString(R.string.library_add_agent), box, "Add Agent", {
            val n = nameIn.text.toString().trim()
            if (n.isEmpty()) {
                Toast.makeText(this, "Agent name is required", Toast.LENGTH_SHORT).show()
                return@sheetDialog
            }
            val tpl = AgentTemplate(
                id = "tpl-${UUID.randomUUID().toString().take(8)}",
                name = n,
                role = roleIn.text.toString().trim().ifEmpty { "developer" },
                systemInstructions = instIn.text.toString().trim().ifEmpty { "You are a helpful software engineering agent." },
            )
            AutonomyRuntimeHolder.configStore(this).update { it.copy(agentTemplates = it.agentTemplates + tpl) }
            render()
        }, "Cancel")
    }

    private fun toggleSkill(skillId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(skills = cfg.skills.map { if (it.id == skillId) it.copy(enabled = !it.enabled, updatedAt = State.nowUtc()) else it })
        }
        render()
    }

    private fun deleteSkill(skillId: String) {
        AutonomyRuntimeHolder.configStore(this).update { cfg ->
            cfg.copy(skills = cfg.skills.filterNot { it.id == skillId })
        }
        render()
    }

    private fun addSkillDialog() {
        val nameIn = Ui5.input(this, "Skill name (e.g. Android Room Migrations)")
        val catSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@LibraryActivity, android.R.layout.simple_spinner_dropdown_item, listOf("engineering", "architecture", "quality", "security", "docs"))
        }
        val descIn = Ui5.input(this, "Short description")
        val bodyIn = Ui5.input(this, "Skill instructions (SKILL.md content)", minLines = 4)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameIn); addView(catSpinner); addView(descIn); addView(bodyIn)
        }
        Ui5.sheetDialog(this, getString(R.string.library_add_skill), box, "Scan & Save Skill", {
            val n = nameIn.text.toString().trim()
            val content = bodyIn.text.toString().trim()
            if (n.isEmpty() || content.isEmpty()) {
                Toast.makeText(this, "Name and instructions are required", Toast.LENGTH_SHORT).show()
                return@sheetDialog
            }
            val syntheticMd = "---\nname: $n\ndescription: ${descIn.text.toString().trim().ifEmpty { n }}\ncategory: ${catSpinner.selectedItem}\n---\n$content"
            val (_, scanReport) = SkillSecurityScanner.validateAndScan(syntheticMd)
            if (scanReport.securityStatus == SkillSecurityStatus.HIGH_RISK) {
                Ui5.sheetDialog(
                    this,
                    "Blocked High-Risk Skill",
                    Ui5.body(this, "Security scanner blocked this skill:\n" + scanReport.securityFindings.joinToString("\n"), color = "text"),
                    "OK",
                )
                return@sheetDialog
            }
            val skill = SkillDefinition(
                id = "skill-${UUID.randomUUID().toString().take(8)}",
                name = n,
                category = catSpinner.selectedItem?.toString() ?: "engineering",
                description = descIn.text.toString().trim(),
                content = content,
                untrustedImported = true,
            )
            AutonomyRuntimeHolder.configStore(this).update { it.copy(skills = it.skills + skill) }
            Toast.makeText(this, "Skill validated and saved", Toast.LENGTH_SHORT).show()
            render()
        }, "Cancel")
    }
}
