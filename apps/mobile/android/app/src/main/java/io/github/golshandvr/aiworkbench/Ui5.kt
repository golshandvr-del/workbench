package io.github.golshandvr.aiworkbench

import java.util.Locale

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.golshandvr.aiworkbench.core.Shell5
import io.github.golshandvr.aiworkbench.autonomy.HealthFinding
import io.github.golshandvr.aiworkbench.autonomy.ProblemSeverity
import io.github.golshandvr.aiworkbench.autonomy.ProjectHealthReport
import io.github.golshandvr.aiworkbench.autonomy.RecoveryAction
import io.github.golshandvr.aiworkbench.autonomy.UserFacingProblem
import io.github.golshandvr.aiworkbench.core.Tokens5
import kotlin.math.roundToInt

/**
 * The 5.x look on Android views (upgraded in v4.2.0):
 * Explicit SANS_SERIF typography across all OEMs, Midnight/Daylight themed cards,
 * rounded buttons, high-contrast inputs, status pill badges, KPI stat tiles,
 * progress bars, chat bubbles, custom themed sheet dialogs, and rich Markdown rendering.
 */
object Ui5 {
    private const val PREFS = "aiwb_ui"
    private const val KEY_THEME = "theme"
    private const val KEY_TAB = "tab"

    private val SANS_REGULAR: Typeface = Typeface.SANS_SERIF
    private val SANS_BOLD: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun theme(ctx: Context): String = Tokens5.theme(prefs(ctx).getString(KEY_THEME, null))

    fun setTheme(ctx: Context, name: String) = prefs(ctx).edit().putString(KEY_THEME, Tokens5.theme(name)).apply()

    fun tab(ctx: Context): String = Shell5.tab(prefs(ctx).getString(KEY_TAB, null))

    fun setTab(ctx: Context, key: String) = prefs(ctx).edit().putString(KEY_TAB, Shell5.tab(key)).apply()

    fun apply(activity: Activity) {
        val isLight = theme(activity) == Tokens5.DAYLIGHT
        activity.setTheme(if (isLight) R.style.Theme_AIWB_Daylight else R.style.Theme_AIWB_Midnight)
        activity.window?.let { win ->
            @Suppress("DEPRECATION")
            win.statusBarColor = c(activity, "window")
            @Suppress("DEPRECATION")
            win.navigationBarColor = c(activity, "raised")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.decorView.post {
                    val flags = if (isLight) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0
                    win.insetsController?.setSystemBarsAppearance(flags, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
                }
            } else {
                @Suppress("DEPRECATION")
                val vis = win.decorView.systemUiVisibility
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility = if (isLight) {
                    vis or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                } else {
                    vis and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                }
            }
        }
    }

    fun c(ctx: Context, role: String): Int = Tokens5.color(theme(ctx), role)

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).roundToInt()

    fun sp(role: String): Float = Tokens5.TYPE.getValue(role).pt * 1.5f

    fun shape(ctx: Context, fill: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (stroke != null) setStroke(dp(ctx, 1).coerceAtLeast(1), stroke)
    }

    private fun matchWrap(ctx: Context, bottomDp: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(ctx, bottomDp)
        }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(ctx, c(ctx, "raised"), Tokens5.GEOMETRY.getValue("radius_bubble"), c(ctx, "line"))
        elevation = if (theme(ctx) == Tokens5.DAYLIGHT) dp(ctx, 2).toFloat() else 0f
        val p = dp(ctx, 16)
        setPadding(p, p, p, p)
        layoutParams = matchWrap(ctx, 12)
    }

    fun caps(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text.uppercase(Locale.US)
        textSize = sp("label_caps")
        typeface = SANS_BOLD
        letterSpacing = 0.08f
        setTextColor(c(ctx, "text_faint"))
        layoutParams = matchWrap(ctx, 6)
    }

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sp("title")
        typeface = SANS_BOLD
        setTextColor(c(ctx, "text"))
        layoutParams = matchWrap(ctx, 4)
    }

    fun body(ctx: Context, text: String, role: String = "body", color: String = "text_dim"): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sp(role)
        typeface = if (role.startsWith("mono")) Typeface.MONOSPACE else SANS_REGULAR
        setTextColor(c(ctx, color))
        setLineSpacing(0f, 1.18f)
        layoutParams = matchWrap(ctx, 8)
    }

    fun button(ctx: Context, text: String, primary: Boolean = false, onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text
        isAllCaps = false
        textSize = sp("body")
        typeface = if (primary) SANS_BOLD else SANS_REGULAR
        stateListAnimator = null
        val radius = Tokens5.GEOMETRY.getValue("radius_ctl")
        val fill = if (primary) c(ctx, "active") else c(ctx, "raised_hi")
        val press = if (primary) c(ctx, "active_hi") else c(ctx, "selection")
        background = RippleDrawable(ColorStateList.valueOf(press), shape(ctx, fill, radius, if (primary) null else c(ctx, "line")), null)
        setTextColor(if (primary) c(ctx, "active_text") else c(ctx, "text"))
        gravity = Gravity.CENTER
        minHeight = dp(ctx, 48)
        minimumHeight = dp(ctx, 48)
        val h = dp(ctx, 14)
        val v = dp(ctx, 8)
        setPadding(h, v, h, v)
        layoutParams = matchWrap(ctx, 8)
        setOnClickListener { onClick() }
    }

    fun input(ctx: Context, hintText: String, initial: String = "", minLines: Int = 1): EditText = EditText(ctx).apply {
        hint = hintText
        if (initial.isNotEmpty()) setText(initial)
        this.minLines = minLines
        textSize = sp("body")
        typeface = SANS_REGULAR
        setTextColor(c(ctx, "text"))
        setHintTextColor(c(ctx, "text_faint"))
        background = shape(ctx, c(ctx, "window"), Tokens5.GEOMETRY.getValue("radius_ctl"), c(ctx, "line"))
        val h = dp(ctx, 12)
        val v = dp(ctx, 10)
        setPadding(h, v, h, v)
        layoutParams = matchWrap(ctx, 10)
    }

    /** Input with a permanent uppercase caption label above it (never disappears when pre-filled). */
    fun labeledInput(ctx: Context, label: String, hintText: String, initial: String = "", minLines: Int = 1): Pair<LinearLayout, EditText> {
        val field = input(ctx, hintText, initial, minLines)
        val wrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = matchWrap(ctx, 4)
            addView(caps(ctx, label).apply {
                layoutParams = matchWrap(ctx, 4)
            })
            addView(field)
        }
        return wrap to field
    }

    data class ActionSpec(
        val label: String,
        val tone: String = "secondary", // primary | secondary | danger
        val onClick: () -> Unit,
    )

    /** Compact horizontal button bar (2–3 balanced buttons side by side instead of vertical stacks). */
    fun buttonRow(ctx: Context, items: List<ActionSpec>): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = matchWrap(ctx, 8)
        val isDark = theme(ctx) != Tokens5.DAYLIGHT
        items.forEachIndexed { idx, spec ->
            val btn = Button(ctx).apply {
                text = spec.label
                isAllCaps = false
                textSize = 13.5f
                typeface = if (spec.tone == "primary") SANS_BOLD else SANS_REGULAR
                stateListAnimator = null
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                val radius = Tokens5.GEOMETRY.getValue("radius_ctl")
                val (fill, stroke, fg) = when (spec.tone) {
                    "primary" -> Triple(c(ctx, "active"), null, c(ctx, "active_text"))
                    "danger" -> Triple(
                        if (isDark) Color.parseColor("#3B161B") else Color.parseColor("#FEE2E2"),
                        if (isDark) Color.parseColor("#7F1D1D") else Color.parseColor("#FCA5A5"),
                        if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#991B1B"),
                    )
                    else -> Triple(c(ctx, "raised_hi"), c(ctx, "line"), c(ctx, "text"))
                }
                val press = if (spec.tone == "primary") c(ctx, "active_hi") else c(ctx, "selection")
                background = RippleDrawable(ColorStateList.valueOf(press), shape(ctx, fill, radius, stroke), null)
                setTextColor(fg)
                gravity = Gravity.CENTER
                minHeight = dp(ctx, 42)
                minimumHeight = dp(ctx, 42)
                setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < items.lastIndex) rightMargin = dp(ctx, 8)
                }
                setOnClickListener { spec.onClick() }
            }
            addView(btn)
        }
    }

    /** Modern pill-style segmented control for modes and filters. */
    fun segmentedControl(ctx: Context, labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        background = shape(ctx, c(ctx, "window"), Tokens5.GEOMETRY.getValue("radius_ctl"), c(ctx, "line"))
        val p = dp(ctx, 4)
        setPadding(p, p, p, p)
        layoutParams = matchWrap(ctx, 10)
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val seg = TextView(ctx).apply {
                text = label
                textSize = 12.5f
                typeface = if (active) SANS_BOLD else SANS_REGULAR
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (active) c(ctx, "active_text") else c(ctx, "text_dim"))
                background = if (active) shape(ctx, c(ctx, "active"), 8) else null
                setPadding(dp(ctx, 8), dp(ctx, 9), dp(ctx, 8), dp(ctx, 9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { if (!active) onSelect(idx) }
            }
            addView(seg)
        }
    }

    fun badge(ctx: Context, text: String, tone: String = "muted"): TextView {
        val isDark = theme(ctx) != Tokens5.DAYLIGHT
        val (bg, fg) = when (tone) {
            "ok" -> (if (isDark) Color.parseColor("#163826") else Color.parseColor("#DCFCE7")) to
                (if (isDark) Color.parseColor("#6EE7B7") else Color.parseColor("#166534"))
            "active" -> (if (isDark) Color.parseColor("#172C4D") else Color.parseColor("#DBEAFE")) to
                (if (isDark) Color.parseColor("#93C5FD") else Color.parseColor("#1E40AF"))
            "warn" -> (if (isDark) Color.parseColor("#422D0E") else Color.parseColor("#FEF3C7")) to
                (if (isDark) Color.parseColor("#FCD34D") else Color.parseColor("#92400E"))
            "err" -> (if (isDark) Color.parseColor("#45181C") else Color.parseColor("#FEE2E2")) to
                (if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#991B1B"))
            else -> c(ctx, "raised_hi") to c(ctx, "text_dim")
        }
        return TextView(ctx).apply {
            this.text = text.uppercase(Locale.US)
            contentDescription = "Status: $text"
            textSize = sp("label_caps")
            typeface = SANS_BOLD
            letterSpacing = 0.05f
            setTextColor(fg)
            background = shape(ctx, bg, 12)
            val h = dp(ctx, 10); val v = dp(ctx, 4)
            setPadding(h, v, h, v)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(ctx, 6)
                rightMargin = dp(ctx, 6)
            }
        }
    }

    fun statRow(ctx: Context, items: List<Pair<String, String>>): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = matchWrap(ctx, 10)
        items.forEachIndexed { idx, (value, label) ->
            val tile = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = shape(ctx, c(ctx, "raised"), Tokens5.GEOMETRY.getValue("radius_ctl"), c(ctx, "line"))
                val p = dp(ctx, 10)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < items.lastIndex) rightMargin = dp(ctx, 8)
                }
                addView(TextView(ctx).apply {
                    text = value
                    textSize = if (value.length > 7) 13.5f else sp("title")
                    typeface = SANS_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(c(ctx, "text"))
                })
                addView(TextView(ctx).apply {
                    text = label
                    textSize = sp("label_caps")
                    typeface = SANS_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(c(ctx, "text_faint"))
                })
            }
            addView(tile)
        }
    }

    fun progressBar(ctx: Context, percent: Int): LinearLayout {
        val pct = percent.coerceIn(0, 100)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = shape(ctx, c(ctx, "raised"), 6, c(ctx, "line"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 8)).apply {
                bottomMargin = dp(ctx, 12)
            }
            if (pct > 0) {
                addView(View(ctx).apply {
                    background = shape(ctx, c(ctx, "active"), 6)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct.toFloat())
                })
            }
            if (pct < 100) {
                addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - pct).toFloat())
                })
            }
        }
    }

    fun chatBubble(ctx: Context, sender: String, text: String, isUser: Boolean, meta: String = ""): LinearLayout {
        val wrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser) Gravity.END else Gravity.START
            layoutParams = matchWrap(ctx, 10)
        }
        val bubble = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val fill = if (isUser) c(ctx, "active") else c(ctx, "window")
            val stroke = if (isUser) null else c(ctx, "line")
            background = shape(ctx, fill, 14, stroke)
            val p = dp(ctx, 12)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (isUser) leftMargin = dp(ctx, 32) else rightMargin = dp(ctx, 20)
            }
            addView(TextView(ctx).apply {
                this.text = if (meta.isNotEmpty()) "$sender · $meta" else sender
                textSize = sp("label_caps")
                typeface = SANS_BOLD
                setTextColor(if (isUser) c(ctx, "active_text") else c(ctx, "text_faint"))
                setPadding(0, 0, 0, dp(ctx, 4))
            })
            addView(TextView(ctx).apply {
                this.text = text
                textSize = sp("body")
                typeface = SANS_REGULAR
                setTextColor(if (isUser) c(ctx, "active_text") else c(ctx, "text"))
                setLineSpacing(0f, 1.2f)
                setTextIsSelectable(true)
            })
        }
        wrap.addView(bubble)
        return wrap
    }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(c(ctx, "line"))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1).coerceAtLeast(1)).apply {
            topMargin = dp(ctx, 6)
            bottomMargin = dp(ctx, 10)
        }
    }

    /** Renders lightweight Markdown (headings, bullets, body) in clean Midnight/Daylight typography. */
    fun markdownView(ctx: Context, markdown: String): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        for (raw in markdown.lines()) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(1, dp(ctx, 6))
                })
                line.startsWith("# ") -> addView(TextView(ctx).apply {
                    text = line.removePrefix("# ").trim()
                    textSize = sp("title") + 2f
                    typeface = SANS_BOLD
                    setTextColor(c(ctx, "text"))
                    layoutParams = matchWrap(ctx, 6)
                })
                line.startsWith("## ") -> addView(TextView(ctx).apply {
                    text = line.removePrefix("## ").trim().uppercase(Locale.US)
                    textSize = sp("label_caps")
                    typeface = SANS_BOLD
                    letterSpacing = 0.08f
                    setTextColor(c(ctx, "active"))
                    setPadding(0, dp(ctx, 8), 0, dp(ctx, 2))
                    layoutParams = matchWrap(ctx, 4)
                })
                line.startsWith("- ") || line.startsWith("* ") -> addView(TextView(ctx).apply {
                    text = "• " + line.substring(2).trim()
                    textSize = sp("body")
                    typeface = SANS_REGULAR
                    setTextColor(c(ctx, "text"))
                    setLineSpacing(0f, 1.18f)
                    setPadding(dp(ctx, 6), 0, 0, 0)
                    layoutParams = matchWrap(ctx, 4)
                })
                else -> addView(TextView(ctx).apply {
                    text = line
                    textSize = sp("body")
                    typeface = SANS_REGULAR
                    setTextColor(c(ctx, "text_dim"))
                    setLineSpacing(0f, 1.18f)
                    layoutParams = matchWrap(ctx, 4)
                })
            }
        }
    }

    /** Custom Midnight/Daylight themed dialog replacing flat grey Android AlertDialogs. */
    fun sheetDialog(
        ctx: Context,
        titleText: String,
        bodyView: View,
        positiveLabel: String = "OK",
        onPositive: (() -> Unit)? = null,
        secondaryLabel: String? = null,
        onSecondary: (() -> Unit)? = null,
    ) {
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(ctx, c(ctx, "raised"), 16, c(ctx, "line"))
            val p = dp(ctx, 18)
            setPadding(p, p, p, p)
        }
        container.addView(TextView(ctx).apply {
            text = titleText
            textSize = sp("title") + 1f
            typeface = SANS_BOLD
            setTextColor(c(ctx, "text"))
            layoutParams = matchWrap(ctx, 10)
        })
        container.addView(divider(ctx))
        val maxBodyPx = (ctx.resources.displayMetrics.heightPixels * 0.65f).toInt()
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(maxBodyPx, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            addView(bodyView)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        container.addView(scroll)
        container.addView(divider(ctx))
        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = matchWrap(ctx, 0)
        }
        if (secondaryLabel != null) {
            actions.addView(button(ctx, secondaryLabel, primary = false) {
                dlg.dismiss()
                onSecondary?.invoke()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(ctx, 8)
                }
            })
        }
        actions.addView(button(ctx, positiveLabel, primary = true) {
            dlg.dismiss()
            onPositive?.invoke()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        container.addView(actions)

        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val m = dp(ctx, 14)
            setPadding(m, m, m, m)
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dlg.setContentView(outer)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    /**
     * Structured actionable problem dialog (v4.7.0).
     * Shows plain-language explanation, data-safety reassurance, likely cause,
     * one-tap primary & alternative recovery actions, and expandable technical details.
     */
    fun problemDialog(
        ctx: Context,
        problem: UserFacingProblem,
        onAction: (RecoveryAction) -> Unit,
    ) {
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(badge(ctx, "${problem.severity.label} · ${problem.code}", problem.severity.badgeTone))
        body.addView(body(ctx, problem.explanation, color = "text"))
        body.addView(badge(ctx, "DATA SAFETY", "ok"))
        body.addView(body(ctx, problem.dataSafetyNote, color = "text_dim"))
        if (problem.likelyCause.isNotBlank()) {
            body.addView(caps(ctx, "Most Likely Cause"))
            body.addView(body(ctx, problem.likelyCause, color = "text"))
        }
        if (problem.primaryAction.description.isNotBlank()) {
            body.addView(caps(ctx, "Recommended Fix"))
            body.addView(body(ctx, problem.primaryAction.description, color = "text_dim"))
        }
        body.addView(button(ctx, problem.primaryAction.label, primary = true) {
            dlg.dismiss()
            onAction(problem.primaryAction)
        })
        for (alt in problem.alternativeActions) {
            body.addView(button(ctx, alt.label, primary = false) {
                dlg.dismiss()
                onAction(alt)
            })
        }
        val techBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(caps(ctx, "Diagnostic Reference: ${problem.diagnosticId}"))
            addView(body(
                ctx,
                "Attempted: ${problem.attemptedAction}\nBlocker: ${problem.blockerReason}" +
                    (if (problem.technicalDetails.isNotBlank()) "\nDetails: ${problem.technicalDetails.take(1200)}" else ""),
                role = "mono",
                color = "text_dim",
            ).apply { setTextIsSelectable(true) })
        }
        val toggleBtn = button(ctx, "Show Technical Details (${problem.diagnosticId})") {
            techBox.visibility = if (techBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        body.addView(divider(ctx))
        body.addView(toggleBtn)
        body.addView(techBox)

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(ctx, c(ctx, "raised"), 16, c(ctx, "line"))
            val p = dp(ctx, 18)
            setPadding(p, p, p, p)
        }
        container.addView(TextView(ctx).apply {
            text = problem.title
            textSize = sp("title") + 1f
            typeface = SANS_BOLD
            setTextColor(c(ctx, "text"))
            layoutParams = matchWrap(ctx, 10)
        })
        container.addView(divider(ctx))
        container.addView(ScrollView(ctx).apply {
            isFillViewport = true
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        container.addView(divider(ctx))
        container.addView(button(ctx, "Dismiss") { dlg.dismiss() })

        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val m = dp(ctx, 14)
            setPadding(m, m, m, m)
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        dlg.setContentView(outer)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt())
        }
        dlg.show()
    }

    /** Actionable Project Health Audit dialog with direct one-tap fix buttons (v4.7.0). */
    fun healthAuditDialog(
        ctx: Context,
        report: ProjectHealthReport,
        onAction: (RecoveryAction) -> Unit,
    ) {
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val tone = when (report.grade) {
            "HEALTHY" -> "ok"
            "GOOD" -> "active"
            "NOT_VERIFIED" -> "muted"
            else -> "err"
        }
        body.addView(badge(ctx, "${report.grade} · ${report.checksExecuted} CHECK(S) RUN", tone))
        body.addView(statRow(ctx, listOf(
            "${report.fileCount}" to "FILES",
            "${report.verifiedFailures.size}" to "FAILURES",
            "${report.warnings.size}" to "WARNINGS",
        )))
        body.addView(body(
            ctx,
            "Accepted tasks: ${report.acceptedTasks}/${report.totalTasks} · Local snapshots: ${report.commitCount} · Lines: ${report.totalLines}",
            color = "text_dim",
        ))

        fun addGroup(header: String, items: List<HealthFinding>) {
            if (items.isEmpty()) return
            body.addView(divider(ctx))
            body.addView(caps(ctx, "$header (${items.size})"))
            for (f in items) {
                body.addView(badge(ctx, f.severity.label, f.severity.badgeTone))
                body.addView(title(ctx, f.title))
                body.addView(body(ctx, f.explanation, color = "text"))
                if (f.evidence.isNotBlank()) {
                    body.addView(body(ctx, "Evidence: ${f.evidence}", role = "mono", color = "text_dim"))
                }
                body.addView(body(ctx, "Fix: ${f.recommendedSolution}", color = "text_dim"))
                val act = f.recoveryAction
                if (act != null) {
                    body.addView(button(ctx, act.label, primary = f.severity == ProblemSeverity.BLOCKING_ERROR || f.safeAutoRepair) {
                        dlg.dismiss()
                        onAction(act)
                    })
                }
            }
        }

        addGroup("Verified Failures", report.verifiedFailures)
        addGroup("Warnings", report.warnings)
        addGroup("Unknown / Not Verified", report.unknownConditions)
        addGroup("Recommendations", report.recommendations)

        if (report.structuredFindings.isEmpty()) {
            body.addView(divider(ctx))
            body.addView(body(ctx, "All executed checks passed with no issues found.", color = "text"))
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(ctx, c(ctx, "raised"), 16, c(ctx, "line"))
            val p = dp(ctx, 18)
            setPadding(p, p, p, p)
        }
        container.addView(TextView(ctx).apply {
            text = "Project Health Audit"
            textSize = sp("title") + 1f
            typeface = SANS_BOLD
            setTextColor(c(ctx, "text"))
            layoutParams = matchWrap(ctx, 10)
        })
        container.addView(divider(ctx))
        container.addView(ScrollView(ctx).apply {
            isFillViewport = true
            addView(body)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        container.addView(divider(ctx))
        container.addView(button(ctx, "Close", primary = true) { dlg.dismiss() })

        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val m = dp(ctx, 14)
            setPadding(m, m, m, m)
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        dlg.setContentView(outer)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt())
        }
        dlg.show()
    }
}
