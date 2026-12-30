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

    private val fluidEaseOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val fluidEaseIn = PathInterpolator(0.4f, 0f, 1f, 1f)

    private var windowContainer: FrameLayout? = null
    private var pillCard: LinearLayout? = null
    private var expandedPanel: LinearLayout? = null

    private var dotGlowView: View? = null
    private var dotCoreView: View? = null
    private var platformLabel: TextView? = null
    private var countTextView: TextView? = null
    private var timerBadgeView: TextView? = null
    private var healthRingView: BrainHealthMiniRing? = null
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
        return (getStatusBarHeight() * 0.25f).toInt() + dp(prefs.islandTopOffsetDp)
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

            val healthColor = when {
                brainHealth >= 65 -> Color.parseColor("#FF5C97")
                brainHealth >= 35 -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#EF4444")
            }

            val borderColor = when {
                dailyLimit > 0 && totalCount >= dailyLimit -> Color.parseColor("#CCEF4444")
                brainHealth < 40 -> Color.parseColor("#99F59E0B")
                else -> Color.parseColor("#3DFFFFFF")
            }

            applyPillSurface(borderColor)
            applyDotColors(Color.parseColor(accentHex))

            platformLabel?.text = feedLabel
            countTextView?.text = if (dailyLimit > 0) "$platformCount • $totalCount/$dailyLimit" else "$platformCount"
            countTextView?.setTextColor(
                when {
                    dailyLimit > 0 && totalCount >= dailyLimit -> Color.parseColor("#FCA5A5")
                    brainHealth < 40 -> Color.parseColor("#FDE68A")
                    else -> Color.WHITE
                }
            )

            timerBadgeView?.visibility = View.VISIBLE
            timerBadgeView?.text = formatTime(scrollSeconds)

            healthRingView?.visibility = View.VISIBLE
            healthRingView?.setProgressAnimated(brainHealth / 100f, healthColor)

            expandedStatusText?.text = "Brain Health $brainHealth%  •  $totalCount reels today"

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
            timerBadgeView?.text = formatTime(scrollSeconds)
        }
    }

    fun showAlert(message: String, accentHex: String = "#FF5C97", durationMs: Long = 2500L) {
        if (!Settings.canDrawOverlays(context)) return

        mainHandler.post {
            mainHandler.removeCallbacks(autoHideRunnable)
            mainHandler.removeCallbacks(autoCollapseRunnable)
            isHiding = false
            isExpanded = false
            ensureBuilt()

            expandedPanel?.visibility = View.GONE
            healthRingView?.visibility = View.GONE
            timerBadgeView?.visibility = View.GONE

            val accent = Color.parseColor(accentHex)
            applyPillSurface(accent)
            applyDotColors(accent)

            platformLabel?.text = "BrainPulse"
            countTextView?.text = message
            countTextView?.setTextColor(Color.WHITE)

            attachOrPulse(animateIncrement = true)
            mainHandler.postDelayed(autoHideRunnable, durationMs)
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
                .scaleX(0.76f)
                .scaleY(0.72f)
                .translationY(-dp(14).toFloat())
                .setDuration(190L)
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

    private fun setExpanded(expand: Boolean) {
        mainHandler.removeCallbacks(autoCollapseRunnable)
        val panel = expandedPanel ?: return
        val pill = pillCard ?: return

        isExpanded = expand
        if (expand) {
            panel.visibility = View.VISIBLE
            panel.alpha = 0f
            panel.animate().alpha(1f).setDuration(180L).setInterpolator(fluidEaseOut).start()
            pill.animate()
                .scaleX(1.03f)
                .scaleY(1.03f)
                .setDuration(120L)
                .withEndAction { pill.animate().scaleX(1f).scaleY(1f).setDuration(120L).start() }
                .start()
            mainHandler.postDelayed(autoCollapseRunnable, 4800L)
        } else {
            panel.animate().alpha(0f).setDuration(130L).withEndAction { panel.visibility = View.GONE }.start()
        }
    }

    private fun ensureBuilt() {
        if (windowContainer != null) return

        val container = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(10), dp(4), dp(10), dp(10))
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(13), dp(7), dp(13), dp(7))
            elevation = dp(14).toFloat()
            setOnClickListener { setExpanded(!isExpanded) }
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dotHolder = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(7) }
        }
        val glow = View(context).apply { layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER) }
        val core = View(context).apply { layoutParams = FrameLayout.LayoutParams(dp(7), dp(7), Gravity.CENTER) }
        dotHolder.addView(glow)
        dotHolder.addView(core)

        val label = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
        }

        val div = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(11)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
            setBackgroundColor(Color.parseColor("#2A3448"))
        }

        val countTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            maxLines = 1
        }

        val timeBadge = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(Color.parseColor("#161D30"))
            }
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }

        val ring = BrainHealthMiniRing(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginStart = dp(8) }
        }

        row.addView(dotHolder)
        row.addView(label)
        row.addView(div)
        row.addView(countTv)
        row.addView(timeBadge)
        row.addView(ring)

        // Expanded Interactive Controls
        val expanded = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(2), dp(8), dp(2), dp(2))
        }

        val statusTv = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            gravity = Gravity.CENTER
        }

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }

        val exitBtn = createPillBtn("Exit Reels", "#3F1426", "#FF85B3") {
            setExpanded(false)
            onExitFeedRequested?.invoke()
            hide()
        }

        val blockBtn = createPillBtn("Block Feed", "#3A260B", "#FDE047") {
            setExpanded(false)
            onBlockPlatformRequested?.invoke()
            hide()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(7) }
        }

        val appBtn = createPillBtn("BrainPulse", "#102820", "#34D399") {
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
            ).apply { marginStart = dp(7) }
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
        dotGlowView = glow
        dotCoreView = core
        platformLabel = label
        countTextView = countTv
        timerBadgeView = timeBadge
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
                cornerRadius = dp(40).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun applyPillSurface(strokeColor: Int) {
        pillCard?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(Color.parseColor("#FA06080F"))
            setStroke(dp(1), strokeColor)
        }
    }

    private fun applyDotColors(color: Int) {
        dotGlowView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(72, Color.red(color), Color.green(color), Color.blue(color)))
        }
        dotCoreView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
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
                pill.scaleX = 0.72f
                pill.scaleY = 0.72f
                pill.translationY = -dp(16).toFloat()
                windowManager.addView(container, params)
                isAddedToWindow = true
                pill.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(260L)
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
                pill.animate()
                    .scaleX(1.055f)
                    .scaleY(1.055f)
                    .setDuration(105L)
                    .setInterpolator(fluidEaseOut)
                    .withEndAction {
                        pill.animate().scaleX(1f).scaleY(1f).setDuration(160L).setInterpolator(fluidEaseOut).start()
                    }
                    .start()

                countTextView?.let { tv ->
                    tv.alpha = 0.4f
                    tv.translationY = dp(4).toFloat()
                    tv.animate().alpha(1f).translationY(0f).setDuration(175L).setInterpolator(fluidEaseOut).start()
                }
            }
        }
    }

    private class BrainHealthMiniRing(context: Context) : View(context) {
        private var progress = 1f
        private var animator: ValueAnimator? = null
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#242D42")
            strokeCap = Paint.Cap.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#FF5C97")
            strokeCap = Paint.Cap.ROUND
        }
        private val oval = RectF()

        fun setProgressAnimated(target: Float, color: Int) {
            fillPaint.color = color
            animator?.cancel()
            animator = ValueAnimator.ofFloat(progress, target.coerceIn(0f, 1f)).apply {
                duration = 260L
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
