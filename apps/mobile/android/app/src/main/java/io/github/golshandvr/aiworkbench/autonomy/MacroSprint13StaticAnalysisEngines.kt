package io.github.golshandvr.aiworkbench.autonomy

import java.io.File

// ============================================================================
// MACRO-SPRINT 13 — GROUP B: Static Analysis & Code Hygiene
// MS13-06: Android Layout Deep View-Hierarchy Detector
// MS13-07: Hardcoded Date/Timezone Assumption Scanner
// MS13-08: Kotlin Coroutine / Thread Safety Anti-Pattern Scanner
// MS13-09: Unused Dependency Declaration Detector
// MS13-10: File Encoding & UTF-8 BOM Detector
// ============================================================================

/**
 * MS13-06: Android Layout Deep View-Hierarchy Detector.
 */
object LayoutHierarchyDepthAuditor {
    data class DeepLayoutHit(val file: String, val maxDepth: Int)

    private val OPEN_TAG_RE = Regex("""<([A-Za-z0-9_.]+)(?:\s[^>]*)?>""")
    private val CLOSE_TAG_RE = Regex("""</([A-Za-z0-9_.]+)>""")

    fun scan(workspaceDir: File, maxAllowedDepth: Int = 5): List<DeepLayoutHit> {
        val out = mutableListOf<DeepLayoutHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension == "xml" && it.parentFile?.name?.startsWith("layout") == true && !it.path.contains("/build/") }
            .forEach { f ->
                var depth = 0
                var maxD = 0
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEach { line ->
                    val t = line.trim()
                    if (t.startsWith("<?") || t.startsWith("<!--")) return@forEach
                    val opens = OPEN_TAG_RE.findAll(t).count { !it.value.endsWith("/>") }
                    val closes = CLOSE_TAG_RE.findAll(t).count()
                    depth = (depth + opens - closes).coerceAtLeast(0)
                    if (depth > maxD) maxD = depth
                }
                if (maxD > maxAllowedDepth) {
                    out.add(DeepLayoutHit(f.relativeTo(workspaceDir).path.replace('\\', '/'), maxD))
                }
            }
        return out
    }
}

/**
 * MS13-07: Hardcoded Date/Timezone Assumption Scanner.
 */
object TimezoneHazardScannerEngine {
    data class DateHazard(val file: String, val lineNumber: Int, val snippet: String)

    private val SDF_RE = Regex("""SimpleDateFormat\s*\([^)]*\)""")

    fun scan(workspaceDir: File): List<DateHazard> {
        val out = mutableListOf<DateHazard>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    val m = SDF_RE.find(line) ?: return@forEachIndexed
                    if (!m.value.contains("Locale.")) {
                        out.add(DateHazard(rel, idx + 1, line.trim().take(100)))
                    }
                }
            }
        return out
    }
}

/**
 * MS13-08: Kotlin Coroutine / Thread Safety Anti-Pattern Scanner.
 */
object ConcurrencyAntipatternScanner {
    data class ConcurrencyHit(val file: String, val lineNumber: Int, val rule: String)

    fun scan(workspaceDir: File): List<ConcurrencyHit> {
        val out = mutableListOf<ConcurrencyHit>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.path.contains("/test/") && !it.path.contains(".git") }
            .forEach { f ->
                val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
                runCatching { f.readLines() }.getOrDefault(emptyList()).forEachIndexed { idx, line ->
                    if (line.contains("GlobalScope.launch") || line.contains("GlobalScope.async")) {
                        out.add(ConcurrencyHit(rel, idx + 1, "AVOID_GLOBAL_SCOPE"))
                    }
                }
            }
        return out
    }
}

/**
 * MS13-09: Unused Dependency Declaration Detector.
 */
object UnusedDependencyHintEngine {
    fun findUnused(declaredPackagePrefixes: Map<String, String>, sourceCorpus: String): List<String> =
        declaredPackagePrefixes.entries
            .filterNot { (_, pkgPrefix) -> sourceCorpus.contains(pkgPrefix) }
            .map { it.key }
            .sorted()
}

/**
 * MS13-10: File Encoding & UTF-8 BOM Detector.
 */
object Utf8BomDetectorEngine {
    fun findFilesWithBom(workspaceDir: File): List<String> {
        val out = mutableListOf<String>()
        workspaceDir.walkTopDown()
            .filter { it.isFile && it.length() >= 3 && !it.path.contains(".git") && !it.path.contains("/build/") }
            .forEach { f ->
                val header = runCatching {
                    f.inputStream().use { inp ->
                        val b = ByteArray(3)
                        if (inp.read(b) == 3) b else null
                    }
                }.getOrNull()
                if (header != null &&
                    (header[0].toInt() and 0xFF) == 0xEF &&
                    (header[1].toInt() and 0xFF) == 0xBB &&
                    (header[2].toInt() and 0xFF) == 0xBF
                ) {
                    out.add(f.relativeTo(workspaceDir).path.replace('\\', '/'))
                }
            }
        return out
    }
}
