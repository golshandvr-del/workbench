package io.github.golshandvr.aiworkbench.autonomy

import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// ============================================================================
// MACRO-SPRINT 3 — GROUP C: Accessibility, UX Polish & Localization
// MS3-11: Android Accessibility & ContentDescription Auditor
// MS3-12: Color Contrast WCAG AA/AAA Checker
// MS3-13: Smart Error-to-Action Humanizer (EN + FA)
// MS3-14: Keyboard Shortcut & Power-User Command Palette Registry
// MS3-15: Adaptive Notification Digest & Quiet-Hours Scheduler
// ============================================================================

/**
 * MS3-11: Android Accessibility & ContentDescription Auditor.
 */
object AccessibilityAuditEngine {
    data class A11yIssue(val file: String, val rule: String, val detail: String)

    data class A11yReport(val layoutsScanned: Int, val issues: List<A11yIssue>, val score: Int) {
        fun toMarkdown(): String = buildString {
            appendLine("## Android Accessibility (A11y) Audit")
            appendLine("- **Layouts Scanned:** $layoutsScanned | **Score:** $score / 100")
            if (issues.isEmpty()) appendLine("- No accessibility issues detected in XML layouts.")
            issues.take(10).forEach { appendLine("- `${it.file}` (${it.rule}): ${it.detail}") }
        }
    }

    private val IMG_TAG_RE = Regex("""<(?:ImageView|ImageButton)\b[^>]*>""")
    private val SMALL_TOUCH_RE = Regex("""android:layout_(?:width|height)="(1[0-9]|2[0-9]|3[0-9]|4[0-7])dp"""")

    fun audit(workspaceDir: File): A11yReport {
        val xmls = workspaceDir.walkTopDown()
            .filter { it.isFile && it.extension == "xml" && it.parentFile?.name?.startsWith("layout") == true && !it.path.contains("/build/") }
            .toList()
        val issues = mutableListOf<A11yIssue>()
        for (f in xmls) {
            val rel = f.relativeTo(workspaceDir).path.replace('\\', '/')
            val text = runCatching { f.readText() }.getOrDefault("")
            IMG_TAG_RE.findAll(text).forEach { m ->
                if (!m.value.contains("contentDescription")) {
                    issues.add(A11yIssue(rel, "MISSING_CONTENT_DESCRIPTION", "ImageView/ImageButton lacks android:contentDescription."))
                }
            }
            if (text.contains("Button") && SMALL_TOUCH_RE.containsMatchIn(text)) {
                issues.add(A11yIssue(rel, "SMALL_TOUCH_TARGET", "Interactive element may be smaller than 48dp minimum touch target."))
            }
        }
        val score = (100 - issues.size * 10).coerceAtLeast(0)
        return A11yReport(xmls.size, issues, score)
    }
}

/**
 * MS3-12: Color Contrast WCAG AA/AAA Checker.
 */
object WcagContrastCheckerEngine {
    data class ContrastResult(
        val ratio: Double,
        val passesAA: Boolean,
        val passesAAA: Boolean,
        val passesLargeTextAA: Boolean,
    )

    private fun linearize(channel255: Int): Double {
        val s = channel255 / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(rgb: Int): Double {
        val r = linearize((rgb ushr 16) and 0xFF)
        val g = linearize((rgb ushr 8) and 0xFF)
        val b = linearize(rgb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun evaluate(foregroundRgb: Int, backgroundRgb: Int): ContrastResult {
        val l1 = luminance(foregroundRgb)
        val l2 = luminance(backgroundRgb)
        val ratio = (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
        return ContrastResult(
            ratio = ratio,
            passesAA = ratio >= 4.5,
            passesAAA = ratio >= 7.0,
            passesLargeTextAA = ratio >= 3.0,
        )
    }
}

/**
 * MS3-13: Smart Error-to-Action Humanizer (Bilingual EN/FA).
 */
object ErrorHumanizerEngine {
    data class HumanizedError(
        val category: String,
        val messageEn: String,
        val messageFa: String,
        val suggestedAction: String,
    )

    fun humanize(rawError: String): HumanizedError {
        val low = rawError.lowercase(Locale.US)
        return when {
            low.contains("429") || low.contains("rate limit") -> HumanizedError(
                "RATE_LIMIT",
                "API rate limit reached on the active provider.",
                "سهمیه درخواست لحظه‌ای ارائه‌دهنده API پر شده است.",
                "Enable Auto-Failover or add a secondary free-tier provider in API Settings.",
            )
            low.contains("timeout") || low.contains("sockettimeout") -> HumanizedError(
                "NETWORK_TIMEOUT",
                "The upstream model server did not respond in time.",
                "پاسخ سرور مدل هوش مصنوعی با وقفه زمانی (Timeout) مواجه شد.",
                "Retry with a faster model or check internet connectivity.",
            )
            low.contains("outofmemory") || low.contains("oom") -> HumanizedError(
                "MEMORY_PRESSURE",
                "Device memory limit reached while processing a large payload.",
                "حافظه دستگاه هنگام پردازش فایل حجیم پر شد.",
                "Downscale image attachments or compact workspace context.",
            )
            low.contains("401") || low.contains("unauthorized") || low.contains("invalid api key") -> HumanizedError(
                "AUTH_ERROR",
                "API key was rejected by the provider.",
                "کلید API توسط ارائه‌دهنده رد شد.",
                "Verify and update your key in Providers & API Settings.",
            )
            else -> HumanizedError(
                "GENERIC_ERROR",
                "Execution encountered an unexpected error: ${rawError.take(120)}",
                "خطای پیش‌بینی‌نشده در اجرا رخ داد.",
                "Open Full Diagnostic Log and let Execution Supervisor attempt auto-heal.",
            )
        }
    }
}

/**
 * MS3-14: Keyboard Shortcut & Power-User Command Palette Registry.
 */
object CommandPaletteRegistryEngine {
    data class PaletteCommand(val id: String, val title: String, val category: String, val shortcut: String)

    val BUILT_IN_COMMANDS = listOf(
        PaletteCommand("run_audit", "Run Release Readiness Audit", "Release", "Ctrl+Shift+R"),
        PaletteCommand("tech_debt", "Open Tech Debt Radar", "Quality", "Ctrl+Shift+D"),
        PaletteCommand("cost_forecast", "Show Mission Cost Forecast", "Finance", "Ctrl+Shift+C"),
        PaletteCommand("model_arena", "Launch Live Model A/B Arena", "AI Models", "Ctrl+Shift+A"),
        PaletteCommand("sbom_export", "Generate CycloneDX SBOM", "Security", "Ctrl+Shift+S"),
    )

    fun search(query: String, commands: List<PaletteCommand> = BUILT_IN_COMMANDS): List<PaletteCommand> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return commands
        return commands.filter {
            it.title.lowercase(Locale.US).contains(q) ||
                it.category.lowercase(Locale.US).contains(q) ||
                it.id.lowercase(Locale.US).contains(q)
        }
    }
}

/**
 * MS3-15: Adaptive Notification Digest & Quiet-Hours Scheduler.
 */
object NotificationQuietHoursEngine {
    enum class Urgency { LOW, NORMAL, CRITICAL }

    data class DeliveryDecision(val deliverNow: Boolean, val reason: String)

    fun shouldDeliver(localHour24: Int, urgency: Urgency, quietStartHour: Int = 22, quietEndHour: Int = 7): DeliveryDecision {
        if (urgency == Urgency.CRITICAL) {
            return DeliveryDecision(true, "Critical blocker bypasses quiet hours.")
        }
        val inQuiet = if (quietStartHour > quietEndHour) {
            localHour24 >= quietStartHour || localHour24 < quietEndHour
        } else {
            localHour24 in quietStartHour until quietEndHour
        }
        return if (inQuiet) {
            DeliveryDecision(false, "Batched for morning digest (quiet hours $quietStartHour:00–$quietEndHour:00).")
        } else {
            DeliveryDecision(true, "Active daytime hours — deliver immediately.")
        }
    }
}
