package io.github.golshandvr.aiworkbench

import java.util.Locale

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import io.github.golshandvr.aiworkbench.core.Tokens5
import kotlin.math.sin

/**
 * Native 60fps animated loading indicators and color-coded diff/chip widgets
 * for AI Workbench Mobile v4.4.0. Respects Android "Remove animations" setting.
 */
object Ui5Motion {
    fun reduceMotion(ctx: Context): Boolean = try {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    } catch (_: Exception) {
        false
    }
}

/**
 * Sleek indeterminate glowing sweep progress bar for active API calls,
 * plan generation, and background worker runs.
 */
class LoadingShimmerBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        val h = Ui5.dp(context, 6)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
            bottomMargin = Ui5.dp(context, 10)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!Ui5Motion.reduceMotion(context) && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1350L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        // Track
        paint.color = Ui5.c(context, "line")
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)

        // Sweeping glowing bar
        val segW = w * 0.38f
        val startX = -segW + phase * (w + segW)
        paint.color = Ui5.c(context, "active")
        rect.set(startX.coerceAtLeast(0f), 0f, (startX + segW).coerceAtMost(w), h)
        if (rect.right > rect.left) {
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

/**
 * Animated 3-dot wave indicator (like modern AI chat assistants).
 */
class TypingDotsView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        layoutParams = LinearLayout.LayoutParams(Ui5.dp(context, 42), Ui5.dp(context, 18))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!Ui5Motion.reduceMotion(context) && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cy = height / 2f
        val r = Ui5.dp(context, 3).toFloat().coerceAtLeast(3f)
        val spacing = Ui5.dp(context, 12).toFloat()
        val startX = Ui5.dp(context, 8).toFloat()
        val baseColor = Ui5.c(context, "active")

        for (i in 0..2) {
            val angle = (phase * 2.0 * Math.PI) - i * 0.85
            val wave = ((sin(angle) + 1.0) * 0.5).toFloat()
            val dy = -wave * Ui5.dp(context, 4).toFloat()
            paint.color = baseColor
            paint.alpha = (95 + (160 * wave).toInt()).coerceIn(95, 255)
            canvas.drawCircle(startX + i * spacing, cy + dy, r, paint)
        }
    }
}

/**
 * Multi-stage live loading card with shimmer bar, 3-dot wave, stage label,
 * and a ticking elapsed timer (e.g. "Waiting for API response… · 3.2s").
 */
class LiveStageLoader(context: Context) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private val stageText: TextView
    private val timerText: TextView
    private val previewText: TextView
    private var startMs = 0L
    private var running = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            val elapsedSec = (System.currentTimeMillis() - startMs) / 1000.0
            timerText.text = String.format(Locale.US, "%.1fs", elapsedSec)
            main.postDelayed(this, 200L)
        }
    }

    init {
        orientation = VERTICAL
        background = Ui5.shape(context, Ui5.c(context, "window"), 14, Ui5.c(context, "active"))
        val p = Ui5.dp(context, 12)
        setPadding(p, p, p, p)
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui5.dp(context, 10)
        }

        addView(LoadingShimmerBar(context))

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        row.addView(TypingDotsView(context))
        stageText = TextView(context).apply {
            textSize = Ui5.sp("body")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(Ui5.c(context, "text"))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = Ui5.dp(context, 6)
            }
        }
        timerText = TextView(context).apply {
            textSize = Ui5.sp("label_caps")
            typeface = Typeface.MONOSPACE
            setTextColor(Ui5.c(context, "text_faint"))
        }
        row.addView(stageText)
        row.addView(timerText)
        addView(row)

        previewText = TextView(context).apply {
            textSize = Ui5.sp("body")
            typeface = Typeface.SANS_SERIF
            setTextColor(Ui5.c(context, "text_dim"))
            setLineSpacing(0f, 1.18f)
            setPadding(0, Ui5.dp(context, 8), 0, 0)
            visibility = GONE
        }
        addView(previewText)
        visibility = GONE
    }

    fun start(initialStage: String) {
        startMs = System.currentTimeMillis()
        running = true
        stageText.text = initialStage
        contentDescription = "Loading: $initialStage"
        timerText.text = "0.0s"
        previewText.text = ""
        previewText.visibility = GONE
        visibility = VISIBLE
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun updateStage(stage: String) {
        stageText.text = stage
    }

    fun updateStreamPreview(text: String) {
        if (text.isNotBlank()) {
            previewText.visibility = VISIBLE
            previewText.text = text.takeLast(1200)
        }
    }

    fun stop() {
        running = false
        main.removeCallbacks(ticker)
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        running = false
        main.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }
}

/**
 * Extra phone-first visual helpers: color-coded unified Diff Viewer & Quick-Reply Chips.
 */
object Ui5Extras {
    fun chip(ctx: Context, label: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = label
        textSize = Ui5.sp("label_caps") + 1f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setTextColor(Ui5.c(ctx, "text"))
        background = Ui5.shape(ctx, Ui5.c(ctx, "raised_hi"), 16, Ui5.c(ctx, "line"))
        minHeight = Ui5.dp(ctx, 48)
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = "Quick reply: $label"
        val h = Ui5.dp(ctx, 14); val v = Ui5.dp(ctx, 10)
        setPadding(h, v, h, v)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = Ui5.dp(ctx, 8)
            bottomMargin = Ui5.dp(ctx, 6)
        }
        setOnClickListener { onClick() }
    }

    fun diffView(ctx: Context, unifiedDiff: String): LinearLayout {
        val isDark = Ui5.theme(ctx) != Tokens5.DAYLIGHT
        val addBg = if (isDark) Color.parseColor("#133322") else Color.parseColor("#DCFCE7")
        val addFg = if (isDark) Color.parseColor("#6EE7B7") else Color.parseColor("#166534")
        val delBg = if (isDark) Color.parseColor("#3B161B") else Color.parseColor("#FEE2E2")
        val delFg = if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#991B1B")
        val hdrFg = Ui5.c(ctx, "active")

        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (unifiedDiff.isBlank()) {
                addView(Ui5.body(ctx, "No differences detected — workspace matches the last commit.", color = "text"))
                return@apply
            }
            for (line in unifiedDiff.lines().take(250)) {
                val tv = TextView(ctx).apply {
                    text = line
                    textSize = Ui5.sp("mono")
                    typeface = Typeface.MONOSPACE
                    val h = Ui5.dp(ctx, 8); val v = Ui5.dp(ctx, 2)
                    setPadding(h, v, h, v)
                    when {
                        line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@") -> {
                            setTextColor(hdrFg)
                            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                        }
                        line.startsWith("+") -> {
                            setBackgroundColor(addBg)
                            setTextColor(addFg)
                        }
                        line.startsWith("-") -> {
                            setBackgroundColor(delBg)
                            setTextColor(delFg)
                        }
                        else -> setTextColor(Ui5.c(ctx, "text_dim"))
                    }
                }
                addView(tv)
            }
        }
    }
}
