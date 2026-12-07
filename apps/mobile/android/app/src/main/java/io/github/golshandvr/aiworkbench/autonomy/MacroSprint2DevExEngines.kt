package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale

// ============================================================================
// MACRO-SPRINT 2 — GROUP D: Developer Experience, Impact Analysis & Docs
// MS2-16: Refactoring Blast-Radius & Impact Analyzer
// MS2-17: Automated Pull Request Title, Summary & Checklist Composer
// MS2-18: Zero-Touch Project Onboarding Guide Generator
// MS2-19: Codebase Comment & Docstring Coverage Meter
// MS2-20: Interactive Diff Hunk Risk Classifier
// ============================================================================

/**
 * MS2-16: Refactoring Blast-Radius & Impact Analyzer.
 */
object RefactoringImpactAnalyzer {
    data class ImpactReport(
        val targetSymbol: String,
        val directDependents: List<String>,
        val riskLevel: String,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Refactoring Blast-Radius Analysis (`$targetSymbol`)")
            appendLine("- **Direct Dependents:** ${directDependents.size} | **Risk:** $riskLevel")
            directDependents.take(15).forEach { appendLine("- `$it`") }
        }
    }

    fun analyze(workspaceDir: File, targetSymbol: String): ImpactReport {
        val sym = targetSymbol.trim()
        if (sym.isEmpty()) return ImpactReport(sym, emptyList(), "LOW")
        val dependents = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "py", "ts", "js") && !it.path.contains(".git") }
            .filter { f ->
                val stem = f.nameWithoutExtension
                stem != sym && runCatching { f.readText() }.getOrDefault("").contains(sym)
            }
            .map { it.relativeTo(workspaceDir).path.replace('\\', '/') }
            .sorted()
            .toList()
        val risk = when {
            dependents.size >= 10 -> "HIGH"
            dependents.size >= 4 -> "MEDIUM"
            else -> "LOW"
        }
        return ImpactReport(sym, dependents, risk)
    }
}

/**
 * MS2-17: Automated Pull Request Title, Summary & Checklist Composer.
 */
object PrDescriptionComposerEngine {
    fun compose(projectId: String, changedFiles: List<String>, completedTasks: List<AutonomousTask>): String = buildString {
        val title = if (completedTasks.size == 1) {
            "feat($projectId): ${completedTasks.first().title}"
        } else {
            "feat($projectId): ${completedTasks.size} autonomous updates across ${changedFiles.size} file(s)"
        }
        appendLine("# $title")
        appendLine()
        appendLine("## Summary")
        if (completedTasks.isEmpty()) {
            appendLine("- Updated ${changedFiles.size} workspace file(s).")
        } else {
            completedTasks.forEach { appendLine("- **${it.title}** (`${it.id}`): ${it.description.take(120)}") }
        }
        appendLine()
        appendLine("## Modified Files (${changedFiles.size})")
        changedFiles.take(20).forEach { appendLine("- `$it`") }
        appendLine()
        appendLine("## Verification Checklist")
        appendLine("- [ ] Unit tests executed and passing")
        appendLine("- [ ] Static lint & secret leak checks clean")
        appendLine("- [ ] Backwards compatibility verified")
    }.trim()
}

/**
 * MS2-18: Zero-Touch Project Onboarding Guide Generator.
 */
object OnboardingGuideGeneratorEngine {
    fun generate(workspaceDir: File, projectName: String): String {
        val hasGradle = File(workspaceDir, "gradlew").exists() || workspaceDir.walkTopDown().any { it.name == "build.gradle" || it.name == "build.gradle.kts" }
        val hasPython = workspaceDir.walkTopDown().any { it.name == "requirements.txt" || it.name == "pyproject.toml" }
        val hasNode = workspaceDir.walkTopDown().any { it.name == "package.json" }
        val stacks = listOfNotNull(
            if (hasGradle) "Android / Gradle (Kotlin/Java)" else null,
            if (hasPython) "Python" else null,
            if (hasNode) "Node.js / TypeScript" else null,
        ).ifEmpty { listOf("General Software Workspace") }

        return buildString {
            appendLine("# Onboarding Guide — $projectName")
            appendLine()
            appendLine("## Detected Tech Stack")
            stacks.forEach { appendLine("- $it") }
            appendLine()
            appendLine("## Quickstart Commands")
            if (hasGradle) appendLine("- Build & Test Android: `./gradlew testDebugUnitTest lint assembleDebug`")
            if (hasPython) appendLine("- Run Python Tests: `python3 -m unittest discover`")
            if (hasNode) appendLine("- Install & Test Node: `npm ci && npm test`")
            appendLine()
            appendLine("## First Steps for New Contributors")
            appendLine("1. Run the test suite locally before making any edits.")
            appendLine("2. Review `README.md` and `AGENT_STATE.md` (if present) for architecture conventions.")
        }.trim()
    }
}

/**
 * MS2-19: Codebase Comment & Docstring Coverage Meter.
 */
object DocCoverageMeterEngine {
    data class DocCoverageReport(
        val totalPublicDeclarations: Int,
        val documentedDeclarations: Int,
        val coveragePercent: Double,
        val undocumentedSamples: List<String>,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("## Documentation & KDoc Coverage")
            appendLine("- **Documented Declarations:** $documentedDeclarations / $totalPublicDeclarations (${String.format(Locale.US, "%.1f", coveragePercent)}%)")
            if (undocumentedSamples.isNotEmpty()) {
                appendLine("- **Undocumented Samples:** ${undocumentedSamples.take(8).joinToString(", ")}")
            }
        }
    }

    private val DECL_RE = Regex("""^\s*(?:public\s+)?(?:class|object|interface|fun)\s+([A-Za-z0-9_]+)""")

    fun measure(workspaceDir: File): DocCoverageReport {
        var total = 0
        var documented = 0
        val missing = mutableListOf<String>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                lines.forEachIndexed { idx, line ->
                    if (line.trimStart().startsWith("private ") || line.trimStart().startsWith("internal ")) return@forEachIndexed
                    val m = DECL_RE.find(line) ?: return@forEachIndexed
                    total++
                    val prev = lines.getOrNull(idx - 1)?.trim().orEmpty()
                    val prev2 = lines.getOrNull(idx - 2)?.trim().orEmpty()
                    if (prev.endsWith("*/") || prev.startsWith("//") || ((prev.startsWith("@") || prev.isEmpty()) && prev2.endsWith("*/"))) {
                        documented++
                    } else {
                        missing.add("$rel:${m.groupValues[1]}")
                    }
                }
            }
        val pct = if (total == 0) 100.0 else (documented.toDouble() / total.toDouble()) * 100.0
        return DocCoverageReport(total, documented, pct, missing)
    }
}

/**
 * MS2-20: Interactive Diff Hunk Risk Classifier.
 */
object DiffHunkRiskClassifier {
    data class HunkRisk(
        val file: String,
        val addedLines: Int,
        val removedLines: Int,
        val riskLevel: String, // LOW, MEDIUM, HIGH
        val reasons: List<String>,
    )

    private val SENSITIVE_PATH_RE = Regex("""(auth|security|crypto|vault|keystore|manifest|gradle|sql|migration|payment)""", RegexOption.IGNORE_CASE)

    fun classify(file: String, unifiedDiff: String): HunkRisk {
        val lines = unifiedDiff.lines()
        val added = lines.count { it.startsWith("+") && !it.startsWith("+++") }
        val removed = lines.count { it.startsWith("-") && !it.startsWith("---") }
        val reasons = mutableListOf<String>()
        var score = 0
        if (SENSITIVE_PATH_RE.containsMatchIn(file)) {
            score += 50
            reasons.add("Touches security/build/schema sensitive file")
        }
        if (removed > 25 && removed > added * 2) {
            score += 30
            reasons.add("Large net deletion ($removed removed vs $added added)")
        }
        if (added + removed > 120) {
            score += 25
            reasons.add("Large diff surface (${added + removed} changed lines)")
        }
        val level = when {
            score >= 50 -> "HIGH"
            score >= 25 -> "MEDIUM"
            else -> "LOW"
        }
        return HunkRisk(file, added, removed, level, reasons.ifEmpty { listOf("Standard low-risk change") })
    }
}
