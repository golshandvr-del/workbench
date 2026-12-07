package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.Obj
import io.github.golshandvr.aiworkbench.core.State
import io.github.golshandvr.aiworkbench.core.StrictJson
import java.io.File
import java.security.MessageDigest

/**
 * Persistent Project Intelligence & Knowledge Graph (v4.8.0).
 *
 * Strictly separates:
 * A. Observed Technical Facts ([CodeFileFact]) deterministically extracted from real source files.
 * B. Semantic Project Knowledge ([SemanticFeatureNode], [ModuleResponsibility], [TechnicalDebtItem])
 *    carrying source evidence, confidence, last verified commit/timestamp, and staleness detection.
 *
 * Provides 5 complementary views: Architecture Tree, Dependency Graph, Feature Map,
 * Module Catalog, and Architecture Decision History.
 */
enum class KnowledgeConfidence(val wire: String) {
    VERIFIED("verified"),
    HIGH("high"),
    MEDIUM("medium"),
    LOW("low"),
    ;

    companion object {
        fun parse(raw: String): KnowledgeConfidence = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: MEDIUM
    }
}

enum class VerificationState(val wire: String) {
    VERIFIED("verified"),
    STALE("stale"),
    UNVERIFIED("unverified"),
    ;

    companion object {
        fun parse(raw: String): VerificationState = entries.firstOrNull { it.wire == raw.lowercase(Locale.US) } ?: UNVERIFIED
    }
}

data class CodeFileFact(
    val path: String,
    val sha256: String,
    val language: String,
    val lineCount: Int,
    val moduleName: String,
    val layer: String,
    val packageName: String = "",
    val imports: List<String> = emptyList(),
    val symbols: List<String> = emptyList(),
    val isTestFile: Boolean = false,
    val indexedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "path" to path,
        "sha256" to sha256,
        "language" to language,
        "line_count" to lineCount.toLong(),
        "module_name" to moduleName,
        "layer" to layer,
        "package_name" to packageName,
        "imports" to imports,
        "symbols" to symbols,
        "is_test_file" to isTestFile,
        "indexed_at" to indexedAt,
    )

    companion object {
        fun fromMap(m: Obj): CodeFileFact = CodeFileFact(
            path = Json.str(m["path"]),
            sha256 = Json.str(m["sha256"]),
            language = Json.str(m["language"]),
            lineCount = Json.int(m["line_count"]),
            moduleName = Json.str(m["module_name"]).ifEmpty { "root" },
            layer = Json.str(m["layer"]).ifEmpty { "general" },
            packageName = Json.str(m["package_name"]),
            imports = Json.strs(m["imports"]),
            symbols = Json.strs(m["symbols"]),
            isTestFile = (m["is_test_file"] as? Boolean) ?: false,
            indexedAt = Json.str(m["indexed_at"]),
        )
    }
}

data class SemanticFeatureNode(
    val featureId: String,
    val name: String,
    val description: String,
    val status: String = "planned", // planned | in_progress | implemented | verified
    val modules: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val testFiles: List<String> = emptyList(),
    val relatedAdrIds: List<String> = emptyList(),
    val sourceEvidence: String = "",
    val confidence: KnowledgeConfidence = KnowledgeConfidence.MEDIUM,
    val verificationStatus: VerificationState = VerificationState.UNVERIFIED,
    val verifiedFileHashes: Map<String, String> = emptyMap(),
    val verifiedAtCommitSha: String = "",
    val lastVerifiedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "feature_id" to featureId,
        "name" to name,
        "description" to description,
        "status" to status,
        "modules" to modules,
        "files" to files,
        "test_files" to testFiles,
        "related_adr_ids" to relatedAdrIds,
        "source_evidence" to sourceEvidence,
        "confidence" to confidence.wire,
        "verification_status" to verificationStatus.wire,
        "verified_file_hashes" to verifiedFileHashes,
        "verified_at_commit_sha" to verifiedAtCommitSha,
        "last_verified_at" to lastVerifiedAt,
    )

    companion object {
        fun fromMap(m: Obj): SemanticFeatureNode {
            val hashObj = Json.obj(m["verified_file_hashes"])
            val hashes = LinkedHashMap<String, String>()
            for ((k, v) in hashObj) hashes[k] = Json.str(v)
            return SemanticFeatureNode(
                featureId = Json.str(m["feature_id"]),
                name = Json.str(m["name"]),
                description = Json.str(m["description"]),
                status = Json.str(m["status"]).ifEmpty { "planned" },
                modules = Json.strs(m["modules"]),
                files = Json.strs(m["files"]),
                testFiles = Json.strs(m["test_files"]),
                relatedAdrIds = Json.strs(m["related_adr_ids"]),
                sourceEvidence = Json.str(m["source_evidence"]),
                confidence = KnowledgeConfidence.parse(Json.str(m["confidence"])),
                verificationStatus = VerificationState.parse(Json.str(m["verification_status"])),
                verifiedFileHashes = hashes,
                verifiedAtCommitSha = Json.str(m["verified_at_commit_sha"]),
                lastVerifiedAt = Json.str(m["last_verified_at"]),
            )
        }
    }
}

data class ModuleResponsibility(
    val moduleName: String,
    val layer: String,
    val responsibility: String,
    val publicContracts: List<String> = emptyList(),
    val constraints: List<String> = emptyList(),
    val sourceEvidence: String = "",
    val confidence: KnowledgeConfidence = KnowledgeConfidence.MEDIUM,
    val verificationStatus: VerificationState = VerificationState.UNVERIFIED,
    val lastVerifiedAt: String = State.nowUtc(),
) {
    fun toMap(): Obj = linkedMapOf(
        "module_name" to moduleName,
        "layer" to layer,
        "responsibility" to responsibility,
        "public_contracts" to publicContracts,
        "constraints" to constraints,
        "source_evidence" to sourceEvidence,
        "confidence" to confidence.wire,
        "verification_status" to verificationStatus.wire,
        "last_verified_at" to lastVerifiedAt,
    )

    companion object {
        fun fromMap(m: Obj): ModuleResponsibility = ModuleResponsibility(
            moduleName = Json.str(m["module_name"]),
            layer = Json.str(m["layer"]).ifEmpty { "general" },
            responsibility = Json.str(m["responsibility"]),
            publicContracts = Json.strs(m["public_contracts"]),
            constraints = Json.strs(m["constraints"]),
            sourceEvidence = Json.str(m["source_evidence"]),
            confidence = KnowledgeConfidence.parse(Json.str(m["confidence"])),
            verificationStatus = VerificationState.parse(Json.str(m["verification_status"])),
            lastVerifiedAt = Json.str(m["last_verified_at"]),
        )
    }
}

data class TechnicalDebtItem(
    val id: String,
    val title: String,
    val moduleName: String,
    val filePath: String = "",
    val severity: ProblemSeverity = ProblemSeverity.WARNING,
    val evidence: String = "",
    val detectedAt: String = State.nowUtc(),
    val resolved: Boolean = false,
) {
    fun toMap(): Obj = linkedMapOf(
        "id" to id,
        "title" to title,
        "module_name" to moduleName,
        "file_path" to filePath,
        "severity" to severity.wire,
        "evidence" to evidence,
        "detected_at" to detectedAt,
        "resolved" to resolved,
    )

    companion object {
        fun fromMap(m: Obj): TechnicalDebtItem = TechnicalDebtItem(
            id = Json.str(m["id"]),
            title = Json.str(m["title"]),
            moduleName = Json.str(m["module_name"]),
            filePath = Json.str(m["file_path"]),
            severity = ProblemSeverity.entries.firstOrNull { it.wire == Json.str(m["severity"]) } ?: ProblemSeverity.WARNING,
            evidence = Json.str(m["evidence"]),
            detectedAt = Json.str(m["detected_at"]),
            resolved = (m["resolved"] as? Boolean) ?: false,
        )
    }
}

data class StaleKnowledgeFinding(
    val entityType: String, // feature | module | adr
    val entityId: String,
    val title: String,
    val reason: String,
    val changedFiles: List<String> = emptyList(),
)

data class ProjectKnowledgeGraph(
    val schemaVersion: Int = 1,
    val projectId: String,
    val indexedCommitSha: String = "",
    val indexedAt: String = State.nowUtc(),
    val observedFiles: List<CodeFileFact> = emptyList(),
    val features: List<SemanticFeatureNode> = emptyList(),
    val modules: List<ModuleResponsibility> = emptyList(),
    val technicalDebt: List<TechnicalDebtItem> = emptyList(),
) {
    /** Observed production module -> set of other modules imported by its non-test files. */
    fun moduleDependencyMap(): Map<String, Set<String>> {
        val prodFiles = observedFiles.filterNot { it.isTestFile }
        val allModules = prodFiles.map { it.moduleName }.toSet()
        val symbolToModule = HashMap<String, String>()
        val pkgToModule = HashMap<String, String>()
        for (f in prodFiles) {
            if (f.packageName.isNotBlank()) pkgToModule[f.packageName] = f.moduleName
            for (sym in f.symbols) symbolToModule[sym] = f.moduleName
        }

        val deps = LinkedHashMap<String, MutableSet<String>>()
        for (m in allModules.sorted()) deps[m] = LinkedHashSet()

        for (f in prodFiles) {
            val fromMod = f.moduleName
            val set = deps.getOrPut(fromMod) { LinkedHashSet() }
            for (imp in f.imports) {
                val tail = imp.substringAfterLast('.').substringAfterLast('/')
                val pkg = imp.substringBeforeLast('.', "")
                val targetMod = symbolToModule[tail]
                    ?: pkgToModule[pkg]
                    ?: allModules.firstOrNull { it != fromMod && (imp.contains(".$it.") || imp.endsWith(".$it") || imp.contains("/$it/")) }
                if (targetMod != null && targetMod != fromMod) {
                    set.add(targetMod)
                }
            }
        }
        return deps
    }

    /** Reverse dependency query: which modules depend on [targetModule]? */
    fun dependentsOfModule(targetModule: String): List<String> {
        val map = moduleDependencyMap()
        return map.filterValues { targetModule in it }.keys.sorted()
    }

    /** Reverse dependency query: which files reference symbols or paths from [filePath]? */
    fun filesDependingOn(filePath: String): List<CodeFileFact> {
        val target = observedFiles.firstOrNull { it.path == filePath } ?: return emptyList()
        val targetSyms = target.symbols.toSet()
        val baseName = filePath.substringAfterLast('/').substringBeforeLast('.')
        return observedFiles.filter { f ->
            f.path != filePath && (
                f.imports.any { imp ->
                    imp.endsWith(".$baseName") || imp.contains("/$baseName") ||
                        (target.packageName.isNotBlank() && imp.startsWith(target.packageName) && targetSyms.any { imp.endsWith(".$it") })
                }
            )
        }
    }

    fun modulesForFeature(featureId: String): List<String> {
        val feat = features.firstOrNull { it.featureId == featureId } ?: return emptyList()
        val fromFiles = feat.files.mapNotNull { fp -> observedFiles.firstOrNull { it.path == fp }?.moduleName }
        return (feat.modules + fromFiles).distinct().sorted()
    }

    fun filesForModule(moduleName: String): List<CodeFileFact> =
        observedFiles.filter { it.moduleName == moduleName }.sortedBy { it.path }

    fun testsForModule(moduleName: String): List<CodeFileFact> {
        val modFiles = filesForModule(moduleName)
        val modSymbols = modFiles.flatMap { it.symbols }.toSet()
        return observedFiles.filter { f ->
            f.isTestFile && (
                f.moduleName == moduleName ||
                    f.path.contains(moduleName, ignoreCase = true) ||
                    f.imports.any { imp -> modSymbols.any { sym -> imp.endsWith(".$sym") } }
            )
        }.sortedBy { it.path }
    }

    fun detectModuleCycles(): List<List<String>> {
        val deps = moduleDependencyMap()
        val visited = HashSet<String>()
        val onStack = HashSet<String>()
        val stack = ArrayList<String>()
        val cycles = ArrayList<List<String>>()

        fun dfs(u: String) {
            visited.add(u)
            onStack.add(u)
            stack.add(u)
            for (v in deps[u].orEmpty()) {
                if (v !in visited) {
                    dfs(v)
                } else if (v in onStack) {
                    val idx = stack.indexOf(v)
                    if (idx >= 0) cycles.add(stack.subList(idx, stack.size) + v)
                }
            }
            stack.removeAt(stack.lastIndex)
            onStack.remove(u)
        }

        for (m in deps.keys) {
            if (m !in visited) dfs(m)
        }
        return cycles
    }

    fun detectStaleKnowledge(): List<StaleKnowledgeFinding> {
        val fileMap = observedFiles.associateBy { it.path }
        val findings = ArrayList<StaleKnowledgeFinding>()
        for (feat in features) {
            val missing = feat.files.filter { it !in fileMap }
            val modified = feat.verifiedFileHashes.entries.filter { (path, oldHash) ->
                val cur = fileMap[path]
                cur != null && oldHash.isNotEmpty() && cur.sha256 != oldHash
            }.map { it.key }
            if (missing.isNotEmpty() || modified.isNotEmpty()) {
                findings.add(
                    StaleKnowledgeFinding(
                        entityType = "feature",
                        entityId = feat.featureId,
                        title = feat.name,
                        reason = buildString {
                            if (missing.isNotEmpty()) append("Missing file(s): ${missing.joinToString(", ")}. ")
                            if (modified.isNotEmpty()) append("Modified since verification: ${modified.joinToString(", ")}.")
                        }.trim(),
                        changedFiles = (missing + modified).distinct(),
                    ),
                )
            }
        }
        val observedModules = observedFiles.map { it.moduleName }.toSet()
        for (mod in modules) {
            if (mod.moduleName !in observedModules && observedFiles.isNotEmpty()) {
                findings.add(
                    StaleKnowledgeFinding(
                        entityType = "module",
                        entityId = mod.moduleName,
                        title = "Module '${mod.moduleName}'",
                        reason = "Documented module has no matching source files in the current workspace.",
                    ),
                )
            }
        }
        return findings
    }

    fun lowUnderstandingAreas(): List<String> {
        val documented = modules.map { it.moduleName }.toSet()
        return observedFiles.map { it.moduleName }.distinct().sorted().filter { it !in documented }
    }

    fun search(query: String): List<CodeFileFact> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return observedFiles.take(30)
        return observedFiles.filter { f ->
            f.path.lowercase(Locale.US).contains(q) ||
                f.moduleName.lowercase(Locale.US).contains(q) ||
                f.layer.lowercase(Locale.US).contains(q) ||
                f.symbols.any { it.lowercase(Locale.US).contains(q) }
        }
    }

    // --- 5 Complementary Views ---

    fun renderArchitectureTree(): String = buildString {
        appendLine("# Architecture Tree (${observedFiles.size} observed files)")
        if (observedFiles.isEmpty()) {
            appendLine("- No source files indexed yet.")
            return@buildString
        }
        val byLayer = observedFiles.groupBy { it.layer }.toSortedMap()
        for ((layer, files) in byLayer) {
            appendLine()
            appendLine("## Layer: $layer (${files.size} files)")
            for ((mod, mFiles) in files.groupBy { it.moduleName }.toSortedMap()) {
                val lines = mFiles.sumOf { it.lineCount }
                appendLine("- **$mod/** (${mFiles.size} files, $lines LOC)")
                for (f in mFiles.take(12)) {
                    val symHint = if (f.symbols.isNotEmpty()) " [${f.symbols.take(3).joinToString(", ")}]" else ""
                    appendLine("  - ${f.path}$symHint")
                }
            }
        }
    }

    fun renderDependencyGraph(): String = buildString {
        appendLine("# Dependency Graph")
        val deps = moduleDependencyMap()
        if (deps.isEmpty()) {
            appendLine("- No module dependencies observed yet.")
            return@buildString
        }
        val cycles = detectModuleCycles()
        if (cycles.isNotEmpty()) {
            appendLine()
            appendLine("## Cycles Detected (${cycles.size})")
            cycles.forEach { c -> appendLine("- CYCLE: ${c.joinToString(" -> ")}") }
        }
        appendLine()
        appendLine("## Module Edges")
        for ((mod, targets) in deps) {
            val tStr = if (targets.isEmpty()) "(no internal dependencies)" else targets.joinToString(", ")
            appendLine("- $mod -> $tStr")
        }
    }

    fun renderFeatureMap(): String = buildString {
        appendLine("# Feature Map (${features.size} tracked)")
        if (features.isEmpty()) {
            appendLine("- No semantic features registered yet. Run Project Intelligence indexing or approve a specification.")
            return@buildString
        }
        val staleIds = detectStaleKnowledge().filter { it.entityType == "feature" }.map { it.entityId }.toSet()
        for (f in features) {
            val staleTag = if (f.featureId in staleIds) " [STALE]" else ""
            appendLine()
            appendLine("## ${f.featureId}: ${f.name} (${f.status}$staleTag)")
            appendLine("- Description: ${f.description}")
            appendLine("- Modules: ${f.modules.joinToString(", ").ifEmpty { "unassigned" }}")
            appendLine("- Files: ${f.files.joinToString(", ").ifEmpty { "none" }}")
            appendLine("- Tests: ${f.testFiles.joinToString(", ").ifEmpty { "none linked" }}")
            appendLine("- Confidence: ${f.confidence.wire} · Verification: ${f.verificationStatus.wire}")
        }
    }

    fun renderModuleCatalog(): String = buildString {
        appendLine("# Module Catalog")
        val observedMods = observedFiles.groupBy { it.moduleName }.toSortedMap()
        val respMap = modules.associateBy { it.moduleName }
        val deps = moduleDependencyMap()
        if (observedMods.isEmpty() && modules.isEmpty()) {
            appendLine("- No modules discovered yet.")
            return@buildString
        }
        for (mod in (observedMods.keys + respMap.keys).sorted()) {
            val files = observedMods[mod].orEmpty()
            val resp = respMap[mod]
            appendLine()
            appendLine("## $mod (${resp?.layer ?: files.firstOrNull()?.layer ?: "general"})")
            appendLine("- Responsibility: ${resp?.responsibility ?: "Undocumented (observed from code only)"}")
            appendLine("- Files: ${files.size} · Depends on: ${deps[mod].orEmpty().joinToString(", ").ifEmpty { "none" }}")
            val rev = dependentsOfModule(mod)
            if (rev.isNotEmpty()) appendLine("- Depended on by: ${rev.joinToString(", ")}")
            val tests = testsForModule(mod)
            appendLine("- Related tests: ${tests.size}")
        }
    }

    fun toJson(): String = StrictJson.stringify(
        linkedMapOf<String, Any?>(
            "schema_version" to schemaVersion.toLong(),
            "project_id" to projectId,
            "indexed_commit_sha" to indexedCommitSha,
            "indexed_at" to indexedAt,
            "observed_files" to observedFiles.map { it.toMap() },
            "features" to features.map { it.toMap() },
            "modules" to modules.map { it.toMap() },
            "technical_debt" to technicalDebt.map { it.toMap() },
        ),
    )

    companion object {
        fun fromJson(raw: String, fallbackProjectId: String): ProjectKnowledgeGraph {
            val m = Json.parseObj(raw)
            return ProjectKnowledgeGraph(
                schemaVersion = Json.int(m["schema_version"]).takeIf { it > 0 } ?: 1,
                projectId = Json.str(m["project_id"]).ifEmpty { fallbackProjectId },
                indexedCommitSha = Json.str(m["indexed_commit_sha"]),
                indexedAt = Json.str(m["indexed_at"]),
                observedFiles = Json.list(m["observed_files"]).map { CodeFileFact.fromMap(Json.obj(it)) },
                features = Json.list(m["features"]).map { SemanticFeatureNode.fromMap(Json.obj(it)) },
                modules = Json.list(m["modules"]).map { ModuleResponsibility.fromMap(Json.obj(it)) },
                technicalDebt = Json.list(m["technical_debt"]).map { TechnicalDebtItem.fromMap(Json.obj(it)) },
            )
        }
    }
}

object ProjectCodeIndexer {
    private val pkgRegex = Regex("""^\s*package\s+([A-Za-z0-9_.]+)""", RegexOption.MULTILINE)
    private val ktJavaImportRegex = Regex("""^\s*import\s+([A-Za-z0-9_.*]+)""", RegexOption.MULTILINE)
    private val pyImportRegex = Regex("""^\s*(?:from|import)\s+([A-Za-z0-9_.]+)""", RegexOption.MULTILINE)
    private val jsImportRegex = Regex("""(?:import\s+.*?from\s+|require\()['"]([^'"]+)['"]""")
    private val symbolRegex = Regex("""^\s*(?:public\s+|internal\s+|private\s+|data\s+|sealed\s+|enum\s+|abstract\s+|export\s+)?(?:class|interface|object|fun|def|function)\s+([A-Za-z_][A-Za-z0-9_]*)""", RegexOption.MULTILINE)

    fun indexWorkspace(
        projectId: String,
        filesDir: File,
        backend: ExecutionBackend,
        existing: ProjectKnowledgeGraph? = null,
        commitSha: String = "",
    ): ProjectKnowledgeGraph {
        val paths = backend.listFiles(filesDir)
        val facts = ArrayList<CodeFileFact>(paths.size)
        val debt = ArrayList<TechnicalDebtItem>()

        for (rel in paths) {
            val text = runCatching { backend.readFile(filesDir, rel) }.getOrNull() ?: continue
            val ext = rel.substringAfterLast('.', "").lowercase(Locale.US)
            val lang = when (ext) {
                "kt", "kts" -> "kotlin"
                "java" -> "java"
                "py" -> "python"
                "js", "jsx" -> "javascript"
                "ts", "tsx" -> "typescript"
                "json" -> "json"
                "xml" -> "xml"
                "md" -> "markdown"
                else -> ext.ifEmpty { "text" }
            }
            val lines = text.lines()
            val pkg = pkgRegex.find(text)?.groupValues?.get(1).orEmpty()
            val imports = when (lang) {
                "kotlin", "java" -> ktJavaImportRegex.findAll(text).map { it.groupValues[1] }.toList()
                "python" -> pyImportRegex.findAll(text).map { it.groupValues[1] }.toList()
                "javascript", "typescript" -> jsImportRegex.findAll(text).map { it.groupValues[1] }.toList()
                else -> emptyList()
            }.distinct().take(60)
            val symbols = if (lang in setOf("kotlin", "java", "python", "javascript", "typescript")) {
                symbolRegex.findAll(text).map { it.groupValues[1] }.distinct().take(40).toList()
            } else emptyList()

            val moduleName = inferModuleName(rel, pkg)
            val layer = inferLayer(rel, moduleName)
            val isTest = rel.contains("test", ignoreCase = true) || rel.endsWith("Test.kt") || rel.endsWith("_test.py") || rel.endsWith(".test.ts")
            val hash = sha256Hex(text)

            facts.add(
                CodeFileFact(
                    path = rel,
                    sha256 = hash,
                    language = lang,
                    lineCount = lines.size,
                    moduleName = moduleName,
                    layer = layer,
                    packageName = pkg,
                    imports = imports,
                    symbols = symbols,
                    isTestFile = isTest,
                ),
            )

            // Detect real maintainability debt deterministically
            if (lang in setOf("kotlin", "java", "python", "javascript", "typescript") && lines.size > 500) {
                debt.add(
                    TechnicalDebtItem(
                        id = "DEBT-LOC-${rel.hashCode().toUInt().toString(16)}",
                        title = "Oversized source file (${lines.size} lines)",
                        moduleName = moduleName,
                        filePath = rel,
                        severity = ProblemSeverity.WARNING,
                        evidence = "$rel has ${lines.size} lines (threshold: 500)",
                    ),
                )
            }
        }

        // Mark existing features stale if backing files changed or disappeared
        val factByPath = facts.associateBy { it.path }
        val updatedFeatures = existing?.features.orEmpty().map { feat ->
            val anyMissing = feat.files.any { it !in factByPath }
            val anyChanged = feat.verifiedFileHashes.any { (fp, oldHash) ->
                val cur = factByPath[fp]
                cur != null && oldHash.isNotEmpty() && cur.sha256 != oldHash
            }
            if (anyMissing || anyChanged) feat.copy(verificationStatus = VerificationState.STALE) else feat
        }

        return ProjectKnowledgeGraph(
            schemaVersion = 1,
            projectId = projectId,
            indexedCommitSha = commitSha,
            indexedAt = State.nowUtc(),
            observedFiles = facts,
            features = updatedFeatures,
            modules = existing?.modules.orEmpty(),
            technicalDebt = debt,
        )
    }

    private fun inferModuleName(relPath: String, packageName: String): String {
        val parts = relPath.split('/').filter { it.isNotBlank() }
        val skip = setOf("src", "main", "test", "java", "kotlin", "app", "lib", "pkg")
        val meaningful = parts.dropLast(1).firstOrNull { it.lowercase(Locale.US) !in skip }
        if (meaningful != null) return meaningful
        if (packageName.isNotBlank()) return packageName.substringAfterLast('.')
        return "root"
    }

    private fun inferLayer(relPath: String, moduleName: String): String {
        val lower = "$relPath $moduleName".lowercase(Locale.US)
        return when {
            lower.contains("test") -> "verification"
            lower.contains("ui") || lower.contains("view") || lower.contains("screen") || lower.contains("activity") -> "presentation"
            lower.contains("domain") || lower.contains("engine") || lower.contains("autonomy") || lower.contains("core") -> "domain"
            lower.contains("data") || lower.contains("repo") || lower.contains("store") || lower.contains("db") || lower.contains("api") -> "data"
            lower.endsWith(".md") || lower.contains("doc") -> "documentation"
            else -> "application"
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}

class ProjectIntelligenceStore(private val file: File, private val projectId: String) {
    private val lock: Any get() = fileLockFor(file)

    fun load(): ProjectKnowledgeGraph = synchronized(lock) {
        if (!file.isFile) return ProjectKnowledgeGraph(projectId = projectId)
        return try {
            ProjectKnowledgeGraph.fromJson(file.readText(Charsets.UTF_8), projectId)
        } catch (_: Exception) {
            backupCorrupt(file)
            ProjectKnowledgeGraph(projectId = projectId)
        }
    }

    fun save(graph: ProjectKnowledgeGraph) = synchronized(lock) {
        atomicWrite(file, graph.toJson())
    }

    fun update(transform: (ProjectKnowledgeGraph) -> ProjectKnowledgeGraph): ProjectKnowledgeGraph = synchronized(lock) {
        val next = transform(load())
        save(next)
        next
    }
}
