package com.brainpulse.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class BrainIslandOverlay(
    private val context: Context,
    private val onExitFeedRequested: (() -> Unit)? = null,
    private val onBlockPlatformRequested: (() -> Unit)? = null
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = PrefsManager(context)

    private val fluidEaseOut = PathInterpolator(0.2f, 0.9f, 0.2f, 1f)
    private val fluidEaseIn = PathInterpolator(0.4f, 0f, 1f, 1f)

    private var windowContainer: FrameLayout? = null
    private var pillCard: LinearLayout? = null
    private var expandedPanel: LinearLayout? = null

    private var dotView: View? = null
    private var platformLabel: TextView? = null
    private var countTextView: TextView? = null
    private var timerTextView: TextView? = null
    private var healthRingView: MiniProgressRing? = null
    private var expandedStatusText: TextView? = null

    private var isExpanded = false
    private var isHiding = false
    private var isAddedToWindow = false
    private var currentParams: WindowManager.LayoutParams? = null

    private val autoHideRunnable = Runnable { hide() }
    private val autoCollapseRunnable = Runnable { setExpanded(false) }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    private fun getStatusBarHeight(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(28)
    }

    private fun computeYOffset(): Int {
        return (getStatusBarHeight() * 0.22f).toInt() + dp(prefs.islandTopOffsetDp)
    }

    private fun formatTime(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    fun showLiveCounter(
        feedLabel: String,
        platformCount: Int,
        totalCount: Int,
        dailyLimit: Int,
        brainHealth: Int,
        scrollSeconds: Int,
        accentHex: String,
        animateIncrement: Boolean = true,
        autoHideAfterMs: Long = 0L
    ) {
        if (!Settings.canDrawOverlays(context)) return

        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            isHiding = false
            ensureBuilt()

            val pill = pillCard ?: return@post
            pill.animate().cancel()

            val statusColor = when {
                dailyLimit > 0 && totalCount >= dailyLimit -> Color.parseColor("#D65A54")
                dailyLimit > 0 && totalCount >= (dailyLimit * 0.75f).toInt() -> Color.parseColor("#D4A359")
                else -> Color.parseColor("#4EA87E")
            }

            val rimColor = when {
                dailyLimit > 0 && totalCount >= dailyLimit -> Color.parseColor("#66D65A54")
                else -> Color.parseColor("#24FFFFFF")
            }

            applyPillSurface(rimColor)
            dotView?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(accentHex))
            }

            platformLabel?.text = feedLabel
            countTextView?.text = if (dailyLimit > 0) "$platformCount \u00B7 $totalCount/$dailyLimit" else "$platformCount"
            countTextView?.setTextColor(
                if (dailyLimit > 0 && totalCount >= dailyLimit) Color.parseColor("#E89692")
                else Color.parseColor("#F4F5F7")
            )

            timerTextView?.visibility = View.VISIBLE
            timerTextView?.text = formatTime(scrollSeconds)

            healthRingView?.visibility = View.VISIBLE
            val progress = if (dailyLimit > 0) {
                (totalCount.toFloat() / dailyLimit.toFloat()).coerceIn(0f, 1f)
            } else {
                (brainHealth / 100f).coerceIn(0f, 1f)
            }
            healthRingView?.setProgressAnimated(progress, statusColor)

            expandedStatusText?.text = "Focus health $brainHealth% \u00B7 $totalCount today"

            attachOrPulse(animateIncrement)

            if (autoHideAfterMs > 0L) {
                mainHandler.postDelayed(autoHideRunnable, autoHideAfterMs)
            }
        }
    }

    fun updateLiveTimer(scrollSeconds: Int) {
        if (!isAddedToWindow || isHiding) return
        mainHandler.post {
            if (!isAddedToWindow || isHiding) return@post
            timerTextView?.text = formatTime(scrollSeconds)
        }
    }

    fun hide() {
        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            mainHandler.removeCallbacks(autoCollapseRunnable)
            val container = windowContainer ?: return@post
            val pill = pillCard ?: return@post
            if (!isAddedToWindow || isHiding) return@post

            isHiding = true
            isExpanded = false
            pill.animate().cancel()
            pill.animate()
                .alpha(0f)
                .scaleX(0.84f)
                .scaleY(0.82f)
                .translationY(-dp(10).toFloat())
                .setDuration(165L)
                .setInterpolator(fluidEaseIn)
                .withEndAction {
                    if (isHiding) {
                        try {
                            if (isAddedToWindow) windowManager.removeViewImmediate(container)
                        } catch (_: Exception) {
                        } finally {
                            isAddedToWindow = false
                        }
                        expandedPanel?.visibility = View.GONE
                        isHiding = false
                    }
                }
                .start()
        }
    }

    fun hideImmediate() {
        val action = {
            mainHandler.removeCallbacks(autoHideRunnable)
            mainHandler.removeCallbacks(autoCollapseRunnable)
            val container = windowContainer
            val pill = pillCard
            pill?.animate()?.cancel()
            if (container != null && isAddedToWindow) {
                try {
                    windowManager.removeViewImmediate(container)
                } catch (_: Exception) {
                }
            }
            isAddedToWindow = false
            isHiding = false
            isExpanded = false
            expandedPanel?.visibility = View.GONE
        }
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post { action() }
    }

    private fun setExpanded(expand: Boolean) {
        mainHandler.removeCallbacks(autoCollapseRunnable)
        val panel = expandedPanel ?: return
        val pill = pillCard ?: return

        isExpanded = expand
        if (expand) {
            panel.visibility = View.VISIBLE
            panel.alpha = 0f
            panel.animate().alpha(1f).setDuration(150L).setInterpolator(fluidEaseOut).start()
            pill.animate().scaleX(1.02f).scaleY(1.02f).setDuration(105L)
                .withEndAction { pill.animate().scaleX(1f).scaleY(1f).setDuration(105L).start() }
                .start()
            mainHandler.postDelayed(autoCollapseRunnable, 4500L)
        } else {
            panel.animate().alpha(0f).setDuration(110L).withEndAction { panel.visibility = View.GONE }.start()
        }
    }

    private fun ensureBuilt() {
        if (windowContainer != null) return

        val container = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(7), dp(12), dp(7))
            elevation = dp(10).toFloat()
            setOnClickListener { setExpanded(!isExpanded) }
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) }
        }

        val label = TextView(context).apply {
            setTextColor(Color.parseColor("#B5BBC7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }

        val div = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(10)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
            setBackgroundColor(Color.parseColor("#2A2D35"))
        }

        val countTv = TextView(context).apply {
            setTextColor(Color.parseColor("#F4F5F7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            maxLines = 1
        }

        val timerTv = TextView(context).apply {
            setTextColor(Color.parseColor("#868D9A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }

        val ring = MiniProgressRing(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginStart = dp(8) }
        }

        row.addView(dot)
        row.addView(label)
        row.addView(div)
        row.addView(countTv)
        row.addView(timerTv)
        row.addView(ring)

        val expanded = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(2), dp(8), dp(2), dp(2))
        }

        val statusTv = TextView(context).apply {
            setTextColor(Color.parseColor("#8B919E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            gravity = Gravity.CENTER
        }

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }

        val exitBtn = createPillBtn("Close feed", "#F4F5F7", "#090A0C") {
            hideImmediate()
            onExitFeedRequested?.invoke()
        }

        val blockBtn = createPillBtn("Block today", "#20232B", "#E2E5EB") {
            hideImmediate()
            onBlockPlatformRequested?.invoke()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        val appBtn = createPillBtn("Open", "#20232B", "#9FA6B3") {
            setExpanded(false)
            try {
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        btnRow.addView(exitBtn)
        btnRow.addView(blockBtn)
        btnRow.addView(appBtn)

        expanded.addView(statusTv)
        expanded.addView(btnRow)

        pill.addView(row)
        pill.addView(expanded)
        container.addView(
            pill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL
            )
        )

        windowContainer = container
        pillCard = pill
        expandedPanel = expanded
        dotView = dot
        platformLabel = label
        countTextView = countTv
        timerTextView = timerTv
        healthRingView = ring
        expandedStatusText = statusTv
    }

    private fun createPillBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun applyPillSurface(strokeColor: Int) {
        pillCard?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.parseColor("#FA050608"))
            setStroke(dp(1), strokeColor)
        }
    }

    private fun attachOrPulse(animateIncrement: Boolean) {
        val container = windowContainer ?: return
        val pill = pillCard ?: return
        val desiredY = computeYOffset()

        if (!isAddedToWindow) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = desiredY
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            currentParams = params
            try {
                pill.alpha = 0f
                pill.scaleX = 0.86f
                pill.scaleY = 0.86f
                pill.translationY = -dp(12).toFloat()
                windowManager.addView(container, params)
                isAddedToWindow = true
                pill.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(210L)
                    .setInterpolator(fluidEaseOut)
                    .start()
            } catch (_: Exception) {
                isAddedToWindow = false
            }
        } else {
            currentParams?.let { lp ->
                if (lp.y != desiredY) {
                    lp.y = desiredY
                    try {
                        windowManager.updateViewLayout(container, lp)
                    } catch (_: Exception) {
                    }
                }
            }
            pill.alpha = 1f
            pill.translationY = 0f
            if (animateIncrement) {
                pill.animate().scaleX(1.035f).scaleY(1.035f).setDuration(85L).setInterpolator(fluidEaseOut)
                    .withEndAction {
                        pill.animate().scaleX(1f).scaleY(1f).setDuration(135L).setInterpolator(fluidEaseOut).start()
                    }
                    .start()
                countTextView?.let { tv ->
                    tv.alpha = 0.45f
                    tv.translationY = dp(3).toFloat()
                    tv.animate().alpha(1f).translationY(0f).setDuration(150L).setInterpolator(fluidEaseOut).start()
                }
            }
        }
    }

    private class MiniProgressRing(context: Context) : View(context) {
        private var progress = 0f
        private var animator: ValueAnimator? = null
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#2A2D35")
            strokeCap = Paint.Cap.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#4EA87E")
            strokeCap = Paint.Cap.ROUND
        }
        private val oval = RectF()

        fun setProgressAnimated(target: Float, color: Int) {
            fillPaint.color = color
            animator?.cancel()
            animator = ValueAnimator.ofFloat(progress, target.coerceIn(0f, 1f)).apply {
                duration = 230L
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val stroke = width * 0.16f
            trackPaint.strokeWidth = stroke
            fillPaint.strokeWidth = stroke
            val half = stroke / 2f + 1f
            oval.set(half, half, width - half, height - half)
            canvas.drawArc(oval, -90f, 360f, false, trackPaint)
            canvas.drawArc(oval, -90f, 360f * progress, false, fillPaint)
        }
    }
}
