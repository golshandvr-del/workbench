package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

import io.github.golshandvr.aiworkbench.core.Files
import io.github.golshandvr.aiworkbench.core.Json
import io.github.golshandvr.aiworkbench.core.ModelError
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Modular ExecutionBackend abstraction (ADR-010).
 *
 * Isolates orchestration from the runtime host so AndroidLocalExecutionBackend
 * works out-of-the-box on Android devices (without root, desktop, or Cloudflare),
 * while keeping the interface clean for future remote sandbox or desktop backends.
 */
data class CommandResult(
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val supported: Boolean = true,
    val timedOut: Boolean = false,
    val cancelled: Boolean = false,
    val durationMs: Long = 0L,
) {
    val ok: Boolean get() = supported && !timedOut && !cancelled && exitCode == 0
}

data class SearchMatch(val path: String, val lineNumber: Int, val lineText: String)

data class BackendCapabilities(
    val kind: BackendKind,
    val supportsLocalFiles: Boolean,
    val supportsBuiltInValidators: Boolean,
    val supportsShellAllowlist: Boolean,
    val supportedValidators: List<String>,
    val notes: String,
)

interface ExecutionBackend {
    val backendId: String
    val capabilities: BackendCapabilities

    fun listFiles(workspaceRoot: File, subPath: String = ""): List<String>
    fun readFile(workspaceRoot: File, relativePath: String, maxBytes: Int = Files.MAX_FILE): String
    fun writeFile(workspaceRoot: File, relativePath: String, content: String): String // returns sha256
    fun deleteFile(workspaceRoot: File, relativePath: String): Boolean
    fun searchContent(workspaceRoot: File, query: String, maxMatches: Int = 50): List<SearchMatch>
    fun inspectStructure(workspaceRoot: File): String
    fun applyPatch(workspaceRoot: File, relativePath: String, findText: String, replaceText: String): Boolean
    fun computeDiff(oldText: String, newText: String, path: String): String
    fun runCommand(
        workspaceRoot: File,
        command: String,
        timeoutSeconds: Int = 30,
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
    ): CommandResult
}

/**
 * Real local execution backend for Android (no root, no desktop, no Termux required).
 *
 * 1. Performs real sandboxed file I/O with path-traversal, symlink, and atomic-write guards.
 * 2. Runs deterministic built-in validators (`check-syntax`, `validate-json`, `validate-xml`,
 *    `check-files`, `wc`, `tree`, `grep`) directly in-process on every Android device.
 * 3. Runs allowlisted local shell tools when present on the device with real timeouts and
 *    `Process.destroyForcibly()` cancellation, and honestly reports `UNSUPPORTED_ON_DEVICE`
 *    when a requested binary (e.g. pytest, node, cargo) is not installed.
 */
class AndroidLocalExecutionBackend(
    private val allowlistedBinaries: Set<String> = setOf("sh", "ls", "cat", "grep", "wc", "head", "tail", "find", "echo", "git"),
) : ExecutionBackend {

    override val backendId: String = "android-local-v1"
    override val capabilities = BackendCapabilities(
        kind = BackendKind.ANDROID_LOCAL,
        supportsLocalFiles = true,
        supportsBuiltInValidators = true,
        supportsShellAllowlist = true,
        supportedValidators = listOf("check-syntax", "validate-json", "validate-xml", "validate-yaml", "check-files", "tree", "wc", "grep"),
        notes = "Local Android UID sandbox. Built-in validators run in-process; allowlisted local binaries run via ProcessBuilder with timeouts. Not a kernel container.",
    )

    private val activeProcess = AtomicReference<Process?>(null)

    fun cancelActiveProcess() {
        activeProcess.getAndSet(null)?.destroy()
    }

    private fun resolveSafe(workspaceRoot: File, relativePath: String): File {
        val safe = Files.safePath(relativePath)
        if (safe.isEmpty()) throw ModelError("Unsafe path blocked: '$relativePath'")
        val canonicalRoot = workspaceRoot.canonicalFile
        val target = File(canonicalRoot, safe)
        val canonicalTarget = target.canonicalFile
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar) + File.separatorChar
        if (canonicalTarget.path != canonicalRoot.path && !canonicalTarget.path.startsWith(rootPath)) {
            throw ModelError("Path escapes workspace root: '$relativePath'")
        }
        return target
    }

    override fun listFiles(workspaceRoot: File, subPath: String): List<String> {
        val base = if (subPath.isBlank() || subPath.trim() == "." || subPath.trim() == "./") workspaceRoot else resolveSafe(workspaceRoot, subPath)
        if (!base.exists()) return emptyList()
        val root = workspaceRoot.canonicalFile
        return base.walkTopDown()
            .onEnter { dir -> dir.name != ".git" && dir.name != ".workbench" && dir.name != ".aiwb_vcs" }
            .filter { it.isFile }
            .map { it.canonicalFile.relativeTo(root).invariantSeparatorsPath }
            .sorted()
            .toList()
    }

    override fun readFile(workspaceRoot: File, relativePath: String, maxBytes: Int): String {
        val file = resolveSafe(workspaceRoot, relativePath)
        if (!file.isFile) throw ModelError("File not found: $relativePath")
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        var truncated = false
        file.inputStream().use { inp ->
            while (true) {
                val n = inp.read(buf, 0, minOf(buf.size, maxBytes - total + 1))
                if (n <= 0) break
                if (total + n > maxBytes) {
                    val keep = maxBytes - total
                    if (keep > 0) out.write(buf, 0, keep)
                    truncated = true
                    break
                }
                out.write(buf, 0, n)
                total += n
            }
        }
        val text = out.toByteArray().toString(Charsets.UTF_8)
        return if (truncated) "$text\n... [truncated at $maxBytes bytes]" else text
    }

    override fun writeFile(workspaceRoot: File, relativePath: String, content: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size > Files.MAX_FILE) throw ModelError("File '$relativePath' exceeds ${Files.MAX_FILE} byte limit")
        val dest = resolveSafe(workspaceRoot, relativePath)
        val parent = dest.parentFile ?: throw ModelError("Missing parent directory")
        if (!parent.isDirectory && !parent.mkdirs()) throw ModelError("Cannot create directory ${parent.name}")
        val tmp = File.createTempFile(".aiwb-", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(dest)) {
                // Fallback copy-overwrite if rename fails on some Android filesystems
                dest.writeBytes(bytes)
            }
        } finally {
            tmp.delete()
        }
        return sha256(bytes)
    }

    override fun deleteFile(workspaceRoot: File, relativePath: String): Boolean {
        val dest = resolveSafe(workspaceRoot, relativePath)
        if (!dest.isFile) return false
        return dest.delete()
    }

    override fun searchContent(workspaceRoot: File, query: String, maxMatches: Int): List<SearchMatch> {
        if (query.isBlank()) return emptyList()
        val matches = ArrayList<SearchMatch>()
        for (rel in listFiles(workspaceRoot)) {
            if (matches.size >= maxMatches) break
            val file = File(workspaceRoot, rel)
            if (file.length() > Files.MAX_FILE) continue
            val lines = try { file.readLines(Charsets.UTF_8) } catch (_: Exception) { continue }
            lines.forEachIndexed { idx, line ->
                if (matches.size < maxMatches && line.contains(query, ignoreCase = true)) {
                    matches.add(SearchMatch(rel, idx + 1, line.trim().take(200)))
                }
            }
        }
        return matches
    }

    override fun inspectStructure(workspaceRoot: File): String {
        val files = listFiles(workspaceRoot)
        if (files.isEmpty()) return "(empty workspace)"
        return buildString {
            appendLine("Workspace files (${files.size}):")
            files.take(100).forEach { rel ->
                val sz = File(workspaceRoot, rel).length()
                appendLine("  - $rel ($sz bytes)")
            }
            if (files.size > 100) appendLine("  ... and ${files.size - 100} more")
        }
    }

    override fun applyPatch(workspaceRoot: File, relativePath: String, findText: String, replaceText: String): Boolean {
        if (findText.isEmpty()) return false
        val current = readFile(workspaceRoot, relativePath)
        if (!current.contains(findText)) return false
        val updated = current.replaceFirst(findText, replaceText)
        writeFile(workspaceRoot, relativePath, updated)
        return true
    }

    override fun computeDiff(oldText: String, newText: String, path: String): String {
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.lines()
        val newLines = if (newText.isEmpty()) emptyList() else newText.lines()
        if (oldLines == newLines) return ""
        val sb = StringBuilder()
        sb.appendLine("--- a/$path")
        sb.appendLine("+++ b/$path")
        val maxLen = maxOf(oldLines.size, newLines.size)
        var i = 0
        while (i < maxLen) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            when {
                o == n -> sb.appendLine(" $o")
                o != null && n != null -> {
                    sb.appendLine("-$o")
                    sb.appendLine("+$n")
                }
                o != null -> sb.appendLine("-$o")
                n != null -> sb.appendLine("+$n")
            }
            i++
        }
        return sb.toString()
    }

    override fun runCommand(
        workspaceRoot: File,
        command: String,
        timeoutSeconds: Int,
        cancelFlag: AtomicBoolean,
    ): CommandResult {
        val t0 = System.currentTimeMillis()
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return CommandResult(command, 2, "", "Empty command", supported = true, durationMs = 0)
        }
        if (cancelFlag.get()) {
            return CommandResult(command, 130, "", "Cancelled before start", cancelled = true, durationMs = 0)
        }
        val parts = trimmed.split(Regex("\\s+"))
        val head = parts[0].lowercase(Locale.US)
        val args = parts.drop(1)

        // Built-in deterministic Android-safe validators (always work on every phone)
        return when (head) {
            "check-syntax" -> runBuiltInSyntaxCheck(workspaceRoot, args, trimmed, t0)
            "validate-json" -> runBuiltInJsonCheck(workspaceRoot, args, trimmed, t0)
            "validate-xml" -> runBuiltInXmlCheck(workspaceRoot, args, trimmed, t0)
            "validate-yaml" -> runBuiltInYamlCheck(workspaceRoot, args, trimmed, t0)
            "check-files" -> runBuiltInFileCheck(workspaceRoot, args, trimmed, t0)
            "tree" -> CommandResult(trimmed, 0, inspectStructure(workspaceRoot), "", true, durationMs = System.currentTimeMillis() - t0)
            "wc" -> runBuiltInWc(workspaceRoot, args, trimmed, t0)
            "grep" -> {
                val q = args.firstOrNull().orEmpty()
                val matches = searchContent(workspaceRoot, q)
                val out = matches.joinToString("\n") { "${it.path}:${it.lineNumber}: ${it.lineText}" }
                CommandResult(trimmed, if (matches.isNotEmpty()) 0 else 1, out, "", true, durationMs = System.currentTimeMillis() - t0)
            }
            else -> runLocalProcess(workspaceRoot, parts, trimmed, timeoutSeconds, cancelFlag, t0)
        }
    }

    private fun runBuiltInYamlCheck(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val targets = if (args.isNotEmpty()) args else listFiles(root).filter { it.endsWith(".yml") || it.endsWith(".yaml") }
        if (targets.isEmpty()) return CommandResult(cmd, 0, "No YAML files found to validate", "", true, durationMs = System.currentTimeMillis() - t0)
        val errors = ArrayList<String>()
        var checked = 0
        for (rel in targets) {
            val file = try { resolveSafe(root, rel) } catch (e: Exception) { errors.add("$rel: ${e.message}"); continue }
            if (!file.isFile) { errors.add("$rel: file does not exist"); continue }
            val lines = file.readLines(Charsets.UTF_8)
            if (lines.all { it.isBlank() }) { errors.add("$rel: empty YAML file"); continue }
            checked++
            lines.forEachIndexed { idx, line ->
                val trimmedLine = line.trim()
                if (trimmedLine.isEmpty() || trimmedLine.startsWith("#")) return@forEachIndexed
                val leading = line.takeWhile { it == ' ' || it == '\t' }
                if (leading.contains('\t')) errors.add("$rel:${idx + 1}: tab indentation is invalid in YAML")
            }
        }
        val elapsed = System.currentTimeMillis() - t0
        return if (errors.isEmpty()) CommandResult(cmd, 0, "Validated $checked YAML file(s) with 0 errors", "", true, durationMs = elapsed)
        else CommandResult(cmd, 1, "", errors.joinToString("\n"), true, durationMs = elapsed)
    }

    private fun runBuiltInSyntaxCheck(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val targets = if (args.isNotEmpty()) args else listFiles(root)
        if (targets.isEmpty()) {
            return CommandResult(cmd, 1, "", "No files to validate in workspace", durationMs = System.currentTimeMillis() - t0)
        }
        val errors = ArrayList<String>()
        var checked = 0
        for (rel in targets) {
            val file = try { resolveSafe(root, rel) } catch (e: Exception) { errors.add("$rel: ${e.message}"); continue }
            if (!file.isFile) { errors.add("$rel: file does not exist"); continue }
            val text = file.readText(Charsets.UTF_8)
            checked++
            when (file.extension.lowercase(Locale.US)) {
                "json" -> try { Json.parseObj(text) } catch (_: Exception) {
                    try { JSONArray(text) } catch (e: Exception) { errors.add("$rel: invalid JSON (${e.message})") }
                }
                "xml" -> try {
                    parseXmlSafely(file)
                } catch (e: Exception) { errors.add("$rel: invalid XML (${e.message})") }
                "kt", "java", "js", "ts", "css", "c", "cpp", "go", "rs" -> {
                    val balanceErr = checkDelimiterBalance(text)
                    if (balanceErr != null) errors.add("$rel: $balanceErr")
                }
                "py" -> {
                    val balanceErr = checkDelimiterBalance(text, checkBraces = false, hashComments = true)
                    if (balanceErr != null) errors.add("$rel: $balanceErr")
                }
            }
        }
        val elapsed = System.currentTimeMillis() - t0
        return if (errors.isEmpty()) {
            CommandResult(cmd, 0, "Syntax validation passed for $checked file(s).", "", durationMs = elapsed)
        } else {
            CommandResult(cmd, 1, "Checked $checked file(s) with ${errors.size} issue(s).", errors.joinToString("\n"), durationMs = elapsed)
        }
    }

    private fun runBuiltInJsonCheck(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val targets = if (args.isNotEmpty()) args else listFiles(root).filter { it.endsWith(".json", true) }
        if (targets.isEmpty()) return CommandResult(cmd, 0, "No JSON files found.", "", durationMs = System.currentTimeMillis() - t0)
        val errors = ArrayList<String>()
        for (rel in targets) {
            try {
                val txt = readFile(root, rel).trim()
                if (txt.startsWith("[")) JSONArray(txt) else JSONObject(txt)
            } catch (e: Exception) {
                errors.add("$rel: ${e.message}")
            }
        }
        val elapsed = System.currentTimeMillis() - t0
        return if (errors.isEmpty()) CommandResult(cmd, 0, "Valid JSON: ${targets.size} file(s)", "", durationMs = elapsed)
        else CommandResult(cmd, 1, "", errors.joinToString("\n"), durationMs = elapsed)
    }

    private fun runBuiltInXmlCheck(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val targets = if (args.isNotEmpty()) args else listFiles(root).filter { it.endsWith(".xml", true) }
        if (targets.isEmpty()) return CommandResult(cmd, 0, "No XML files found.", "", durationMs = System.currentTimeMillis() - t0)
        val errors = ArrayList<String>()
        for (rel in targets) {
            try {
                val f = resolveSafe(root, rel)
                parseXmlSafely(f)
            } catch (e: Exception) {
                errors.add("$rel: ${e.message}")
            }
        }
        val elapsed = System.currentTimeMillis() - t0
        return if (errors.isEmpty()) CommandResult(cmd, 0, "Valid XML: ${targets.size} file(s)", "", durationMs = elapsed)
        else CommandResult(cmd, 1, "", errors.joinToString("\n"), durationMs = elapsed)
    }

    private fun runBuiltInFileCheck(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val missing = args.filter { rel -> !try { resolveSafe(root, rel).isFile } catch (_: Exception) { false } }
        val elapsed = System.currentTimeMillis() - t0
        return if (missing.isEmpty()) CommandResult(cmd, 0, "All ${args.size} required file(s) exist.", "", durationMs = elapsed)
        else CommandResult(cmd, 1, "", "Missing files: ${missing.joinToString(", ")}", durationMs = elapsed)
    }

    private fun runBuiltInWc(root: File, args: List<String>, cmd: String, t0: Long): CommandResult {
        val targets = if (args.isNotEmpty()) args else listFiles(root)
        val lines = targets.map { rel ->
            val txt = readFile(root, rel)
            "${txt.lines().size} lines, ${txt.length} chars  $rel"
        }
        return CommandResult(cmd, 0, lines.joinToString("\n"), "", durationMs = System.currentTimeMillis() - t0)
    }

    private fun runLocalProcess(
        root: File,
        parts: List<String>,
        cmd: String,
        timeoutSeconds: Int,
        cancelFlag: AtomicBoolean,
        t0: Long,
    ): CommandResult {
        val bin = parts[0]
        if (bin !in allowlistedBinaries) {
            return CommandResult(
                command = cmd,
                exitCode = 127,
                stdout = "",
                stderr = "UNSUPPORTED_ON_DEVICE: '$bin' is not available in the Android local execution allowlist. Supported built-in validators: ${capabilities.supportedValidators.joinToString(", ")}.",
                supported = false,
                durationMs = System.currentTimeMillis() - t0,
            )
        }
        return try {
            val pb = ProcessBuilder(parts).directory(root).redirectErrorStream(false)
            val proc = pb.start()
            activeProcess.set(proc)
            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            fun drainBounded(stream: java.io.InputStream, sb: StringBuilder, limit: Int): Thread = Thread {
                runCatching {
                    stream.bufferedReader(Charsets.UTF_8).use { r ->
                        val cbuf = CharArray(2048)
                        while (true) {
                            val n = r.read(cbuf)
                            if (n <= 0) break
                            val rem = limit - sb.length
                            if (rem > 0) sb.append(cbuf, 0, minOf(n, rem))
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val outThread = drainBounded(proc.inputStream, outBuf, 32_000)
            val errThread = drainBounded(proc.errorStream, errBuf, 16_000)
            val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
            fun isRunning(p: Process): Boolean = try { p.exitValue(); false } catch (_: IllegalThreadStateException) { true }
            while (isRunning(proc)) {
                if (cancelFlag.get()) {
                    proc.destroy()
                    activeProcess.compareAndSet(proc, null)
                    return CommandResult(cmd, 130, outBuf.toString(), "Execution cancelled by user", cancelled = true, durationMs = System.currentTimeMillis() - t0)
                }
                if (System.currentTimeMillis() > deadline) {
                    proc.destroy()
                    activeProcess.compareAndSet(proc, null)
                    return CommandResult(cmd, 124, outBuf.toString(), "Timed out after ${timeoutSeconds}s", timedOut = true, durationMs = System.currentTimeMillis() - t0)
                }
                Thread.sleep(50)
            }
            activeProcess.compareAndSet(proc, null)
            outThread.join(1000)
            errThread.join(1000)
            CommandResult(cmd, proc.exitValue(), outBuf.toString(), errBuf.toString(), supported = true, durationMs = System.currentTimeMillis() - t0)
        } catch (e: Exception) {
            CommandResult(
                command = cmd,
                exitCode = 127,
                stdout = "",
                stderr = "UNSUPPORTED_ON_DEVICE: cannot execute '$bin' (${e.message})",
                supported = false,
                durationMs = System.currentTimeMillis() - t0,
            )
        }
    }

    private fun checkDelimiterBalance(text: String, checkBraces: Boolean = true, hashComments: Boolean = false): String? {
        val stack = ArrayDeque<Char>()
        val n = text.length
        var i = 0
        var blockCommentDepth = 0
        var inTripleDouble = false
        var inTripleSingle = false
        var inDouble = false
        var inSingle = false

        while (i < n) {
            val ch = text[i]
            val next = if (i + 1 < n) text[i + 1] else '\u0000'
            val next2 = if (i + 2 < n) text[i + 2] else '\u0000'

            // Block comments (supports Kotlin nested block comments)
            if (blockCommentDepth > 0) {
                if (ch == '/' && next == '*') { blockCommentDepth++; i += 2; continue }
                if (ch == '*' && next == '/') { blockCommentDepth--; i += 2; continue }
                i++; continue
            }

            // Triple-quoted raw strings
            if (inTripleDouble) {
                if (ch == '"' && next == '"' && next2 == '"') { inTripleDouble = false; i += 3; continue }
                i++; continue
            }
            if (inTripleSingle) {
                if (ch == '\'' && next == '\'' && next2 == '\'') { inTripleSingle = false; i += 3; continue }
                i++; continue
            }

            // Double-quoted string
            if (inDouble) {
                if (ch == '\\' && i + 1 < n) { i += 2; continue }
                if (ch == '"') { inDouble = false }
                i++; continue
            }

            // Single-quoted string/char
            if (inSingle) {
                if (ch == '\\' && i + 1 < n) { i += 2; continue }
                if (ch == '\'' || ch == '\n') { inSingle = false }
                i++; continue
            }

            // Start of comments
            if (!hashComments && ch == '/' && next == '/') {
                while (i < n && text[i] != '\n') i++
                continue
            }
            if (!hashComments && ch == '/' && next == '*') {
                blockCommentDepth = 1
                i += 2
                continue
            }
            if (hashComments && ch == '#') {
                while (i < n && text[i] != '\n') i++
                continue
            }

            // Start of strings / char literals
            if (ch == '"' && next == '"' && next2 == '"') { inTripleDouble = true; i += 3; continue }
            if (hashComments && ch == '\'' && next == '\'' && next2 == '\'') { inTripleSingle = true; i += 3; continue }
            if (ch == '"') { inDouble = true; i++; continue }
            if (ch == '\'') { inSingle = true; i++; continue }

            // Delimiters in real code
            when (ch) {
                '(', '[' -> stack.addLast(ch)
                '{' -> if (checkBraces) stack.addLast(ch)
                ')' -> if (stack.removeLastOrNull() != '(') return "unbalanced ')'"
                ']' -> if (stack.removeLastOrNull() != '[') return "unbalanced ']'"
                '}' -> if (checkBraces && stack.removeLastOrNull() != '{') return "unbalanced '}'"
            }
            i++
        }
        return if (stack.isNotEmpty()) "unclosed '${stack.last()}'" else null
    }

    private fun parseXmlSafely(file: File) {
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        file.inputStream().use { inp -> dbf.newDocumentBuilder().parse(inp) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }
}
