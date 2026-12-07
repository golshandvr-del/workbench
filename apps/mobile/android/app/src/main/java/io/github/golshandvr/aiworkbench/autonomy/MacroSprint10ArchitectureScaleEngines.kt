package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 10 — GROUP B: Architecture, Modularity & Scale
// MS10-06: Package Cohesion & Coupling Metrics Calculator (Ca/Ce/Instability)
// MS10-07: Data-Class Immutability & Thread-Safety Auditor
// MS10-08: Event-Bus Topic Inventory & Orphan Event Detector
// MS10-09: API Rate-Quota Fairness Allocator Across Projects
// MS10-10: Workspace File-Tree Depth & Fan-Out Health Analyzer
// ============================================================================

/**
 * MS10-06: Package Cohesion & Coupling Metrics Calculator.
 */
object CohesionCouplingMetricsEngine {
    data class PackageMetric(val packageName: String, val afferentCa: Int, val efferentCe: Int, val instability: Double)

    fun compute(dependencies: Map<String, Set<String>>): List<PackageMetric> {
        val allPkgs = (dependencies.keys + dependencies.values.flatten()).distinct().sorted()
        return allPkgs.map { pkg ->
            val ce = dependencies[pkg]?.count { it != pkg } ?: 0
            val ca = dependencies.entries.count { (src, targets) -> src != pkg && pkg in targets }
            val inst = if (ca + ce == 0) 0.0 else ce.toDouble() / (ca + ce).toDouble()
            PackageMetric(pkg, ca, ce, inst)
        }
    }
}

/**
 * MS10-07: Data-Class Immutability & Thread-Safety Auditor.
 */
object ImmutabilityAuditorEngine {
    data class MutableDataClassHit(val file: String, val lineNumber: Int, val snippet: String)

    fun scan(workspaceDir: File): List<MutableDataClassHit> {
        val out = mutableListOf<MutableDataClassHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
                var inDataClassHeader = false
                lines.forEachIndexed { idx, line ->
                    val t = line.trim()
                    if (t.startsWith("data class ")) inDataClassHeader = true
                    if (inDataClassHeader) {
                        if (Regex("""\bvar\s+[A-Za-z0-9_]+\s*:""").containsMatchIn(t)) {
                            out.add(MutableDataClassHit(rel, idx + 1, t.take(100)))
                        }
                        if (t.contains(")")) inDataClassHeader = false
                    }
                }
            }
        return out
    }
}

/**
 * MS10-08: Event-Bus Topic Inventory & Orphan Event Detector.
 */
object EventTopicInventoryEngine {
    data class TopicAudit(val emittedTopics: Set<String>, val handledTopics: Set<String>, val orphanEmitted: List<String>)

    fun audit(emitted: Set<String>, handled: Set<String>): TopicAudit =
        TopicAudit(emitted, handled, (emitted - handled).sorted())
}

/**
 * MS10-09: API Rate-Quota Fairness Allocator Across Projects.
 */
object MultiProjectQuotaAllocator {
    fun allocateRequests(projectWeights: Map<String, Int>, totalDailyRequests: Int): Map<String, Int> {
        if (projectWeights.isEmpty() || totalDailyRequests <= 0) return emptyMap()
        val sum = projectWeights.values.sumOf { it.coerceAtLeast(1) }.coerceAtLeast(1)
        return projectWeights.mapValues { (_, w) ->
            ((w.coerceAtLeast(1).toDouble() / sum.toDouble()) * totalDailyRequests).toInt().coerceAtLeast(1)
        }
    }
}

/**
 * MS10-10: Workspace File-Tree Depth & Fan-Out Health Analyzer.
 */
object DirectoryStructureAuditor {
    data class DirectoryHealth(val maxDepth: Int, val crowdedFolders: List<String>)

    fun audit(workspaceDir: File, maxFilesPerFolder: Int = 40): DirectoryHealth {
        var maxDepth = 0
        val crowded = mutableListOf<String>()
        workspaceDir.walkTopDown()
            .filter { it.isDirectory && !it.path.contains(".git") && !it.path.contains("/build") }
            .forEach { dir ->
                val depth = if (dir == workspaceDir) 0 else dir.relativeTo(workspaceDir).path.replace('\\', '/').split('/').count { it.isNotEmpty() }
                if (depth > maxDepth) maxDepth = depth
                val directFiles = dir.listFiles().orEmpty().count { it.isFile }
                if (directFiles > maxFilesPerFolder) {
                    val rel = if (dir == workspaceDir) "." else dir.relativeTo(workspaceDir).path.replace('\\', '/')
                    crowded.add("$rel ($directFiles files)")
                }
            }
        return DirectoryHealth(maxDepth, crowded)
    }
}
