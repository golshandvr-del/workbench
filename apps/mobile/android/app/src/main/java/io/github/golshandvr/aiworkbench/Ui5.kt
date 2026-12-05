package io.github.golshandvr.aiworkbench

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import io.github.golshandvr.aiworkbench.core.Shell5
import io.github.golshandvr.aiworkbench.core.Tokens5
import kotlin.math.roundToInt

/**
 * The 5.x look on Android views (roadmap 6.0.0 / mobile 3.0.0, expanded in 4.1.0):
 * theme preference, colours from [Tokens5], and phone-first building blocks —
 * cards, caps labels, titles, body text, rounded buttons, styled inputs, status badges,
 * KPI stat rows, horizontal progress bars, and chat bubbles — in Midnight or Daylight.
 */
object Ui5 {
    private const val PREFS = "aiwb_ui"
    private const val KEY_THEME = "theme"
    private const val KEY_TAB = "tab"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The stored theme; Midnight (dark) when nothing was chosen yet. */
    fun theme(ctx: Context): String = Tokens5.theme(prefs(ctx).getString(KEY_THEME, null))

    fun setTheme(ctx: Context, name: String) = prefs(ctx).edit().putString(KEY_THEME, Tokens5.theme(name)).apply()

    fun tab(ctx: Context): String = Shell5.tab(prefs(ctx).getString(KEY_TAB, null))

    fun setTab(ctx: Context, key: String) = prefs(ctx).edit().putString(KEY_TAB, Shell5.tab(key)).apply()

    /** Call before `super.onCreate` so the window, status bar and default widgets use the chosen theme. */
    fun apply(activity: Activity) = activity.setTheme(
        if (theme(activity) == Tokens5.DAYLIGHT) R.style.Theme_AIWB_Daylight else R.style.Theme_AIWB_Midnight,
    )

    fun c(ctx: Context, role: String): Int = Tokens5.color(theme(ctx), role)

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).roundToInt()

    /** Desktop points → phone sp (the desktop type scale, read at arm's length). */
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

    /** A raised panel with a thin border (desktop card). */
    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(ctx, c(ctx, "raised"), Tokens5.GEOMETRY.getValue("radius_bubble"), c(ctx, "line"))
        val p = dp(ctx, 16)
        setPadding(p, p, p, p)
        layoutParams = matchWrap(ctx, 12)
    }

    /** Small upper-case section label (desktop `label_caps`). */
    fun caps(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text.uppercase()
        textSize = sp("label_caps")
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.08f
        setTextColor(c(ctx, "text_faint"))
        layoutParams = matchWrap(ctx, 6)
    }

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sp("title")
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(c(ctx, "text"))
        layoutParams = matchWrap(ctx, 4)
    }

    fun body(ctx: Context, text: String, role: String = "body", color: String = "text_dim"): TextView = TextView(ctx).apply {
        this.text = text
        textSize = sp(role)
        setTextColor(c(ctx, color))
        if (role.startsWith("mono")) typeface = Typeface.MONOSPACE
        setLineSpacing(0f, 1.15f)
        layoutParams = matchWrap(ctx, 8)
    }

    /** A rounded button: blue for the main action of a card, a quiet raised one otherwise. */
    fun button(ctx: Context, text: String, primary: Boolean = false, onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text
        isAllCaps = false
        textSize = sp("body")
        stateListAnimator = null
        val radius = Tokens5.GEOMETRY.getValue("radius_ctl")
        val fill = if (primary) c(ctx, "active") else c(ctx, "raised_hi")
        val press = if (primary) c(ctx, "active_hi") else c(ctx, "selection")
        background = RippleDrawable(ColorStateList.valueOf(press), shape(ctx, fill, radius, if (primary) null else c(ctx, "line")), null)
        setTextColor(if (primary) c(ctx, "active_text") else c(ctx, "text"))
        gravity = Gravity.CENTER
        minHeight = dp(ctx, 44)
        val h = dp(ctx, 14)
        setPadding(h, 0, h, 0)
        layoutParams = matchWrap(ctx, 8)
        setOnClickListener { onClick() }
    }

    /** High-contrast rounded text input styled cleanly for Midnight and Daylight. */
    fun input(ctx: Context, hintText: String, initial: String = "", minLines: Int = 1): EditText = EditText(ctx).apply {
        hint = hintText
        if (initial.isNotEmpty()) setText(initial)
        this.minLines = minLines
        textSize = sp("body")
        setTextColor(c(ctx, "text"))
        setHintTextColor(c(ctx, "text_faint"))
        background = shape(ctx, c(ctx, "window"), Tokens5.GEOMETRY.getValue("radius_ctl"), c(ctx, "line"))
        val h = dp(ctx, 12)
        val v = dp(ctx, 10)
        setPadding(h, v, h, v)
        layoutParams = matchWrap(ctx, 10)
    }

    /** Color-coded status pill badge: ok | active | warn | err | muted. */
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
            this.text = text.uppercase()
            textSize = sp("label_caps")
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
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

    /** Compact horizontal row of KPI metric tiles. */
    fun statRow(ctx: Context, items: List<Pair<String, String>>): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = matchWrap(ctx, 10)
        items.forEachIndexed { idx, (value, label) ->
            val tile = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = shape(ctx, c(ctx, "window"), Tokens5.GEOMETRY.getValue("radius_ctl"), c(ctx, "line"))
                val p = dp(ctx, 10)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < items.lastIndex) rightMargin = dp(ctx, 8)
                }
                addView(TextView(ctx).apply {
                    text = value
                    textSize = sp("title")
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(c(ctx, "text"))
                })
                addView(TextView(ctx).apply {
                    text = label
                    textSize = sp("label_caps")
                    setTextColor(c(ctx, "text_faint"))
                })
            }
            addView(tile)
        }
    }

    /** Sleek rounded horizontal progress bar (0..100). */
    fun progressBar(ctx: Context, percent: Int): LinearLayout {
        val pct = percent.coerceIn(0, 100)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = shape(ctx, c(ctx, "window"), 6, c(ctx, "line"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 10)).apply {
                bottomMargin = dp(ctx, 10)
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

    /** Phone-first chat bubble for Project Manager conversations. */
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
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(if (isUser) c(ctx, "active_text") else c(ctx, "text_faint"))
                setPadding(0, 0, 0, dp(ctx, 4))
            })
            addView(TextView(ctx).apply {
                this.text = text
                textSize = sp("body")
                setTextColor(if (isUser) c(ctx, "active_text") else c(ctx, "text"))
                setLineSpacing(0f, 1.18f)
                setTextIsSelectable(true)
            })
        }
        wrap.addView(bubble)
        return wrap
    }

    /** Thin hairline divider inside cards. */
    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(c(ctx, "line"))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1).coerceAtLeast(1)).apply {
            topMargin = dp(ctx, 6)
            bottomMargin = dp(ctx, 10)
        }
    }
}
