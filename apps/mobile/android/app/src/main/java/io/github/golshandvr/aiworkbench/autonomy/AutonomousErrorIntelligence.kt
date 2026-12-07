package io.github.golshandvr.aiworkbench.autonomy

import java.util.Locale

/**
 * Autonomous Error Intelligence (ERR-01 .. ERR-05)
 *
 * Deep root-cause diagnosis, error-signature fingerprinting, identical-error loop breaking,
 * pre-dispatch task feasibility preflight validation, multi-attempt trajectory analysis,
 * and structured error-context diff extraction.
 */

// ---------------------------------------------------------------------------
// ERR-01: Error Signature Fingerprinter
// ---------------------------------------------------------------------------
data class ErrorSignature(
    val fingerprint: String,
    val normalizedMessage: String,
    val category: String,
    val referencedPath: String = "",
)

object ErrorSignatureFingerprinter {
    private val UUID_REGEX = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val TIMESTAMP_REGEX = Regex("\\d{4}-\\d{2}-\\d{2}[tT ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?[zZ]?")
    private val ATTEMPT_ID_REGEX = Regex("\\b(?:att|sup|evt|msg|req)-[0-9a-z]+\\b", RegexOption.IGNORE_CASE)
    private val LINE_COL_REGEX = Regex(":\\d+(?::\\d+)?\\b")
    private val HEX_ADDR_REGEX = Regex("0x[0-9a-fA-F]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val PATH_REGEX = Regex("(?:[A-Za-z0-9_.-]+/)+[A-Za-z0-9_.-]+\\.[A-Za-z0-9]{1,8}")

    fun fingerprint(error: String, category: String = ""): ErrorSignature {
        val raw = error.trim()
        val extractedPath = PATH_REGEX.find(raw)?.value ?: ""
        val normalized = raw
            .lowercase(Locale.US)
            .replace(UUID_REGEX, "<uuid>")
            .replace(TIMESTAMP_REGEX, "<ts>")
            .replace(ATTEMPT_ID_REGEX, "<id>")
            .replace(LINE_COL_REGEX, ":<line>")
            .replace(HEX_ADDR_REGEX, "<hex>")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .take(180)
        val seed = "${category.lowercase(Locale.US)}|$normalized"
        val hash = fnv1a32(seed)
        return ErrorSignature(
            fingerprint = String.format(Locale.US, "fp-%08x", hash),
            normalizedMessage = normalized,
            category = category.lowercase(Locale.US),
            referencedPath = extractedPath,
        )
    }

    private fun fnv1a32(input: String): Int {
        var h = 0x811c9dc5.toInt()
        for (ch in input) {
            h = h xor ch.code
            h *= 0x01000193
        }
        return h
    }
}

// ---------------------------------------------------------------------------
// ERR-02: Identical-Error Loop Breaker
// ---------------------------------------------------------------------------
enum class LoopBreakVerdict(val wire: String) {
    CONTINUE_LOCAL_RETRY("continue_local_retry"),
    ESCALATE_TO_PM_REPLAN("escalate_to_pm_replan"),
}

data class LoopBreakDecision(
    val verdict: LoopBreakVerdict,
    val repeatedCount: Int,
    val oscillating: Boolean,
    val signature: ErrorSignature,
    val reason: String,
)

object IdenticalErrorLoopBreaker {
    /**
     * Inspects prior error history + current error. If the exact same normalized error fingerprint
     * repeats 2+ times, or oscillates A -> B -> A, breaks the blind retry loop immediately and
     * routes the task to PM for Mission Map repair.
     */
    fun evaluate(
        previousErrors: List<String>,
        currentError: String,
        category: String,
        repeatThreshold: Int = 2,
    ): LoopBreakDecision {
        val currentSig = ErrorSignatureFingerprinter.fingerprint(currentError, category)
        val priorSigs = previousErrors.map { ErrorSignatureFingerprinter.fingerprint(it, "") }
        val sameNormalizedCount = priorSigs.count {
            it.normalizedMessage == currentSig.normalizedMessage || it.fingerprint == currentSig.fingerprint
        } + 1

        val oscillating = priorSigs.size >= 2 &&
            priorSigs[priorSigs.size - 2].normalizedMessage == currentSig.normalizedMessage &&
            priorSigs[priorSigs.size - 1].normalizedMessage != currentSig.normalizedMessage

        if (oscillating) {
            return LoopBreakDecision(
                verdict = LoopBreakVerdict.ESCALATE_TO_PM_REPLAN,
                repeatedCount = sameNormalizedCount,
                oscillating = true,
                signature = currentSig,
                reason = "Error trajectory is oscillating (A -> B -> A) on [${currentSig.fingerprint}]. Coordinating with PM to restructure the task.",
            )
        }
        if (sameNormalizedCount >= repeatThreshold) {
            return LoopBreakDecision(
                verdict = LoopBreakVerdict.ESCALATE_TO_PM_REPLAN,
                repeatedCount = sameNormalizedCount,
                oscillating = false,
                signature = currentSig,
                reason = "Identical root-cause error repeated $sameNormalizedCount time(s) [${currentSig.fingerprint}]. Local retries cannot resolve an impossible or broken task contract.",
            )
        }
        return LoopBreakDecision(
            verdict = LoopBreakVerdict.CONTINUE_LOCAL_RETRY,
            repeatedCount = sameNormalizedCount,
            oscillating = false,
            signature = currentSig,
            reason = "First occurrence of [${currentSig.fingerprint}]; local self-heal retry permitted.",
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-03: Pre-Dispatch Task Feasibility Preflight Validator
// ---------------------------------------------------------------------------
data class PreflightIssue(
    val code: String,
    val severity: String, // auto_fixed | requires_pm_replan
    val detail: String,
)

data class PreflightResult(
    val task: AutonomousTask,
    val issues: List<PreflightIssue>,
    val autoFixed: Boolean,
    val requiresPmReplan: Boolean,
)

object TaskFeasibilityPreflightValidator {
    private val IMPOSSIBLE_GOAL_PHRASES = listOf(
        "compile apk locally",
        "run ./gradlew assemble",
        "execute docker build",
        "install android sdk locally",
        "run adb install",
    )

    /**
     * Audits a queued task BEFORE dispatching a worker. Auto-fixes safe contract flaws
     * (unsupported validator commands, impossible local binary deliverables when source files exist,
     * narrow permissions on write tasks) and flags genuinely impossible tasks for PM replanning.
     */
    fun validateAndPreHeal(
        task: AutonomousTask,
        allTasks: List<AutonomousTask>,
        workspaceFiles: List<String>,
        agents: Map<String, AgentTemplate>,
    ): PreflightResult {
        val issues = ArrayList<PreflightIssue>()
        var current = task
        var autoFixed = false
        var requiresPmReplan = false

        val allIds = allTasks.map { it.id }.toSet()
        val missingDeps = current.dependsOn.filter { it !in allIds }
        if (missingDeps.isNotEmpty()) {
            issues.add(
                PreflightIssue(
                    code = "DANGLING_DEPENDENCY",
                    severity = "auto_fixed",
                    detail = "Removed non-existent prerequisite IDs: ${missingDeps.joinToString(", ")}",
                ),
            )
            current = current.copy(dependsOn = current.dependsOn.filter { it in allIds })
            autoFixed = true
        }

        val impossibleBins = current.requiredFiles.filter { ExecutionSupervisor.isImpossibleLocalDeliverable(it) }
        if (impossibleBins.isNotEmpty()) {
            val remaining = current.requiredFiles.filterNot { ExecutionSupervisor.isImpossibleLocalDeliverable(it) }
            if (remaining.isNotEmpty()) {
                issues.add(
                    PreflightIssue(
                        code = "IMPOSSIBLE_BINARY_STRIPPED",
                        severity = "auto_fixed",
                        detail = "Stripped impossible on-device binary deliverables (${impossibleBins.joinToString(", ")}) before dispatch.",
                    ),
                )
                current = current.copy(
                    requiredFiles = remaining,
                    validationCommand = ValidationCommandAutoSynthesizer.synthesizeForFiles(remaining),
                    extraInstructions = appendDirective(
                        current.extraInstructions,
                        "PREFLIGHT: Local APK/binary compilation is unavailable on Android; deliver the source/workflow files only.",
                    ),
                )
                autoFixed = true
            } else {
                issues.add(
                    PreflightIssue(
                        code = "ONLY_IMPOSSIBLE_BINARY",
                        severity = "requires_pm_replan",
                        detail = "Task requires ONLY impossible on-device binary output (${impossibleBins.joinToString(", ")}).",
                    ),
                )
                requiresPmReplan = true
            }
        }

        val combinedText = "${current.title} ${current.description}".lowercase(Locale.US)
        if (IMPOSSIBLE_GOAL_PHRASES.any { combinedText.contains(it) } && current.requiredFiles.isEmpty()) {
            issues.add(
                PreflightIssue(
                    code = "IMPOSSIBLE_ON_DEVICE_GOAL",
                    severity = "requires_pm_replan",
                    detail = "Task description mandates an unsupported local build/Docker/ADB operation on Android.",
                ),
            )
            requiresPmReplan = true
        }

        if (ExecutionSupervisor.isUnsupportedCommandFailure(current.validationCommand)) {
            val synthesized = ValidationCommandAutoSynthesizer.synthesizeForFiles(current.requiredFiles + workspaceFiles.take(10))
            issues.add(
                PreflightIssue(
                    code = "UNSUPPORTED_VALIDATOR_REPLACED",
                    severity = "auto_fixed",
                    detail = "Replaced unsupported validationCommand '${current.validationCommand}' with '$synthesized'.",
                ),
            )
            current = current.copy(validationCommand = synthesized)
            autoFixed = true
        }

        val owner = agents[current.ownerAgentId]
        if (owner != null && current.requiredFiles.isNotEmpty() && "write_file" !in owner.allowedTools) {
            val dev = agents.values.firstOrNull { it.enabled && it.role == "developer" && "write_file" in it.allowedTools }
            if (dev != null) {
                issues.add(
                    PreflightIssue(
                        code = "READONLY_OWNER_REASSIGNED",
                        severity = "auto_fixed",
                        detail = "Reassigned write task from read-only '${owner.name}' to '${dev.name}' before dispatch.",
                    ),
                )
                current = current.copy(
                    ownerAgentId = dev.id,
                    allowedTools = (current.allowedTools + listOf("write_file", "apply_patch", "complete_task")).distinct(),
                )
                autoFixed = true
            }
        }

        return PreflightResult(
            task = current,
            issues = issues,
            autoFixed = autoFixed,
            requiresPmReplan = requiresPmReplan,
        )
    }

    private fun appendDirective(existing: String, directive: String): String =
        if (existing.isBlank()) directive else "$existing\n$directive"
}

// ---------------------------------------------------------------------------
// ERR-04: Multi-Attempt Error Trajectory Analyzer
// ---------------------------------------------------------------------------
enum class ErrorTrajectory(val wire: String) {
    INITIAL("initial"),
    CONVERGING("converging"),
    STAGNANT("stagnant"),
    OSCILLATING("oscillating"),
    REGRESSING("regressing"),
}

data class TrajectoryAssessment(
    val trajectory: ErrorTrajectory,
    val uniqueSignatures: Int,
    val totalFailures: Int,
    val recommendPmReplan: Boolean,
    val summary: String,
)

object MultiAttemptTrajectoryAnalyzer {
    fun analyze(errorHistory: List<String>, currentError: String, category: String): TrajectoryAssessment {
        val allErrors = errorHistory + currentError
        if (allErrors.size <= 1) {
            return TrajectoryAssessment(
                trajectory = ErrorTrajectory.INITIAL,
                uniqueSignatures = 1,
                totalFailures = 1,
                recommendPmReplan = false,
                summary = "Initial failure; local self-heal attempt is appropriate.",
            )
        }
        val sigs = allErrors.map { ErrorSignatureFingerprinter.fingerprint(it, "") }
        val fps = sigs.map { it.fingerprint }
        val uniqueCount = fps.toSet().size
        val last = fps.last()
        val prev = fps[fps.size - 2]

        if (last == prev) {
            return TrajectoryAssessment(
                trajectory = ErrorTrajectory.STAGNANT,
                uniqueSignatures = uniqueCount,
                totalFailures = allErrors.size,
                recommendPmReplan = true,
                summary = "Stagnant failure trajectory: identical error repeated across consecutive attempts ($last).",
            )
        }
        if (fps.size >= 3 && fps[fps.size - 3] == last) {
            return TrajectoryAssessment(
                trajectory = ErrorTrajectory.OSCILLATING,
                uniqueSignatures = uniqueCount,
                totalFailures = allErrors.size,
                recommendPmReplan = true,
                summary = "Oscillating failure trajectory (A -> B -> A) across ${allErrors.size} attempts.",
            )
        }
        val lowerCurrent = currentError.lowercase(Locale.US)
        val isStructuralRegression = category.equals(FailureCategory.MISSING_DELIVERABLE.wire, ignoreCase = true) ||
            lowerCurrent.contains("does not exist") ||
            lowerCurrent.contains("cannot find") ||
            lowerCurrent.contains("impossible")
        if (allErrors.size >= 3 && isStructuralRegression) {
            return TrajectoryAssessment(
                trajectory = ErrorTrajectory.REGRESSING,
                uniqueSignatures = uniqueCount,
                totalFailures = allErrors.size,
                recommendPmReplan = true,
                summary = "Regressing/structural failure after ${allErrors.size} attempts; PM Mission Map repair recommended.",
            )
        }
        return TrajectoryAssessment(
            trajectory = ErrorTrajectory.CONVERGING,
            uniqueSignatures = uniqueCount,
            totalFailures = allErrors.size,
            recommendPmReplan = allErrors.size >= 4,
            summary = "Error signature changed ($prev -> $last); progress observed across ${allErrors.size} attempts.",
        )
    }
}

// ---------------------------------------------------------------------------
// ERR-05: Structured Error-Context Diff Extractor
// ---------------------------------------------------------------------------
data class ExtractedErrorContext(
    val filePath: String,
    val lineNumber: Int,
    val symbolOrToken: String,
    val diagnosticExcerpt: String,
    val surroundingSnippet: String = "",
)

object ErrorContextDiffExtractor {
    private val FILE_LINE_REGEX = Regex("([A-Za-z0-9_./-]+\\.[A-Za-z0-9]{1,8}):(\\d+)(?::(\\d+))?")
    private val QUOTED_TOKEN_REGEX = Regex("['\"`]([A-Za-z0-9_./:-]{2,64})['\"`]")

    fun extract(error: String, fileContentsProvider: ((String) -> String?)? = null): ExtractedErrorContext {
        val match = FILE_LINE_REGEX.find(error)
        val filePath = match?.groupValues?.getOrNull(1) ?: ErrorSignatureFingerprinter.fingerprint(error).referencedPath
        val lineNum = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        val token = QUOTED_TOKEN_REGEX.find(error)?.groupValues?.getOrNull(1) ?: ""

        var snippet = ""
        if (filePath.isNotBlank() && lineNum > 0 && fileContentsProvider != null) {
            val content = runCatching { fileContentsProvider(filePath) }.getOrNull()
            if (!content.isNullOrBlank()) {
                val lines = content.lines()
                val from = (lineNum - 3).coerceAtLeast(1)
                val to = (lineNum + 2).coerceAtMost(lines.size)
                if (from <= to && from <= lines.size) {
                    snippet = (from..to).joinToString("\n") { idx ->
                        val marker = if (idx == lineNum) ">>" else "  "
                        "$marker $idx | ${lines[idx - 1]}"
                    }
                }
            }
        }
        return ExtractedErrorContext(
            filePath = filePath,
            lineNumber = lineNum,
            symbolOrToken = token,
            diagnosticExcerpt = error.trim().take(280),
            surroundingSnippet = snippet,
        )
    }
}
