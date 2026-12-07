package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

// ============================================================================
// MACRO-SPRINT 6 — GROUP A: AI Orchestration & Prompt Engineering
// MS6-01: Multi-Turn Conversation Summarizer & Memory Compressor
// MS6-02: Tool-Call Schema & Argument Validator
// MS6-03: Task Dependency Critical-Path Calculator (CPM)
// MS6-04: Agent Specialization & Role-Match Recommender
// MS6-05: Deterministic Prompt Template Interpolator
// ============================================================================

/**
 * MS6-01: Multi-Turn Conversation Summarizer & Memory Compressor.
 */
object ConversationCompressorEngine {
    data class CompressedConversation(
        val summaryHeader: String,
        val retainedRecent: List<ChatMessage>,
        val compressedCount: Int,
    )

    fun compress(messages: List<ChatMessage>, keepRecent: Int = 6): CompressedConversation {
        val safeKeep = keepRecent.coerceAtLeast(1)
        if (messages.size <= safeKeep) {
            return CompressedConversation("", messages, 0)
        }
        val older = messages.dropLast(safeKeep)
        val recent = messages.takeLast(safeKeep)
        val summary = buildString {
            appendLine("[Compressed ${older.size} earlier message(s)]:")
            older.takeLast(8).forEach { m ->
                appendLine("- ${m.role}: ${m.content.replace("\n", " ").take(90)}")
            }
        }.trim()
        return CompressedConversation(summary, recent, older.size)
    }
}

/**
 * MS6-02: Tool-Call Schema & Argument Validator.
 */
object ToolCallValidatorEngine {
    data class ToolSchema(val name: String, val requiredArgs: Set<String>)

    data class ValidationResult(val valid: Boolean, val errors: List<String>)

    fun validate(schema: ToolSchema, providedArgs: Map<String, Any?>): ValidationResult {
        val errors = mutableListOf<String>()
        for (req in schema.requiredArgs) {
            val v = providedArgs[req]
            if (v == null || (v is String && v.isBlank())) {
                errors.add("Tool '${schema.name}' missing required argument '$req'.")
            }
        }
        return ValidationResult(errors.isEmpty(), errors)
    }
}

/**
 * MS6-03: Task Dependency Critical-Path Calculator (CPM).
 */
object CriticalPathCalculatorEngine {
    data class CriticalPathResult(val pathTaskIds: List<String>, val length: Int)

    fun compute(tasks: List<AutonomousTask>): CriticalPathResult {
        val byId = tasks.associateBy { it.id }
        val memo = HashMap<String, List<String>>()

        fun longestTo(id: String, visiting: MutableSet<String>): List<String> {
            memo[id]?.let { return it }
            if (!visiting.add(id)) return listOf(id) // cycle guard
            val task = byId[id] ?: return emptyList()
            val bestDep = task.dependsOn
                .filter { it in byId }
                .map { longestTo(it, visiting) }
                .maxByOrNull { it.size }
                .orEmpty()
            visiting.remove(id)
            val full = bestDep + id
            memo[id] = full
            return full
        }

        val best = tasks.map { longestTo(it.id, mutableSetOf()) }.maxByOrNull { it.size }.orEmpty()
        return CriticalPathResult(best, best.size)
    }
}

/**
 * MS6-04: Agent Specialization & Role-Match Recommender.
 */
object AgentRoleMatcherEngine {
    fun recommend(task: AutonomousTask, templates: List<AgentTemplate>): AgentTemplate? {
        val enabled = templates.filter { it.enabled }
        if (enabled.isEmpty()) return null
        val hay = "${task.title} ${task.description}".lowercase(Locale.US)
        val desiredRole = when {
            hay.contains("test") || hay.contains("qa") -> "qa_tester"
            hay.contains("doc") || hay.contains("readme") -> "doc_writer"
            hay.contains("review") || hay.contains("audit") || hay.contains("security") -> "reviewer"
            hay.contains("debug") || hay.contains("fix") || hay.contains("crash") -> "debugger"
            hay.contains("architect") || hay.contains("design") -> "architect"
            else -> "developer"
        }
        return enabled.firstOrNull { it.role.equals(desiredRole, ignoreCase = true) }
            ?: enabled.firstOrNull { it.role.equals("developer", ignoreCase = true) }
            ?: enabled.firstOrNull()
    }
}

/**
 * MS6-05: Deterministic Prompt Template Interpolator.
 */
object PromptTemplateInterpolator {
    data class InterpolationResult(val rendered: String, val missingKeys: List<String>)

    private val PLACEHOLDER_RE = Regex("""\{\{\s*([A-Za-z0-9_.-]+)\s*\}\}""")

    fun render(template: String, variables: Map<String, String>): InterpolationResult {
        val missing = linkedSetOf<String>()
        val rendered = PLACEHOLDER_RE.replace(template) { m ->
            val key = m.groupValues[1]
            val value = variables[key]
            if (value == null) {
                missing.add(key)
                m.value
            } else {
                value
            }
        }
        return InterpolationResult(rendered, missing.toList())
    }
}
