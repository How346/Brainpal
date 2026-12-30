package com.brainpulse.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class BrainBreakOverlay(
    private val context: Context,
    private val onExitFeed: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val easeOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private var rootView: LinearLayout? = null
    private var isShowing = false
    private var pulseAnimator: ValueAnimator? = null
    private var countdownRunnable: Runnable? = null

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    fun showLimitLocked(
        platformName: String,
        todayCount: Int,
        dailyLimit: Int,
        brainHealth: Int,
        isAllDayBlock: Boolean,
        onTurnOffAllDay: (() -> Unit)? = null
    ) {
        if (!Settings.canDrawOverlays(context)) {
            onExitFeed()
            return
        }

        mainHandler.post {
            dismissImmediate()

            val container = createContainer {
                dismiss()
                onExitFeed()
            }

            val badge = TextView(context).apply {
                text = if (isAllDayBlock) "ALL-DAY REEL BLOCK" else "DAILY REEL CAP REACHED"
                setTextColor(Color.parseColor("#FF5C97"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = 0.14f
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(50).toFloat()
                    setColor(Color.parseColor("#24FF5C97"))
                    setStroke(dp(1), Color.parseColor("#66FF5C97"))
                }
            }

            val countHero = TextView(context).apply {
                text = "$todayCount"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 62f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, 0)
            }

            val titleTv = TextView(context).apply {
                text = if (isAllDayBlock) "$platformName Feed Locked" else "Your Brain Needs a Rest"
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(8))
            }

            val subTv = TextView(context).apply {
                text = if (dailyLimit > 0) {
                    "Limit $todayCount/$dailyLimit reached  \u2022  Brain Health $brainHealth%\nMessages & normal parts of $platformName still work."
                } else {
                    "Brain Health $brainHealth%  •  Only short videos are blocked."
                }
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), dp(28))
            }

            val exitBtn = TextView(context).apply {
                text = "Save My Brain (Exit Reels)"
                setTextColor(Color.parseColor("#0A0C16"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(15), dp(24), dp(15))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#FF5C97"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    dismiss()
                    onExitFeed()
                }
            }

            container.addView(badge)
            container.addView(countHero)
            container.addView(titleTv)
            container.addView(subTv)
            container.addView(exitBtn)

            if (isAllDayBlock && onTurnOffAllDay != null) {
                val turnOffBtn = TextView(context).apply {
                    text = "Turn All-Day Block Off"
                    setTextColor(Color.parseColor("#94A3B8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(16), dp(16), dp(8))
                    setOnClickListener {
                        dismiss()
                        onTurnOffAllDay()
                    }
                }
                container.addView(turnOffBtn)
            }

            attachContainer(container)
        }
    }

    fun showScrollBreak(
        todayCount: Int,
        brainHealth: Int,
        onStopScrolling: () -> Unit,
        onContinueScrolling: () -> Unit
    ) {
        if (!Settings.canDrawOverlays(context)) return

        mainHandler.post {
            dismissImmediate()

            val container = createContainer {
                dismiss()
                onStopScrolling()
            }

            val badge = TextView(context).apply {
                text = "DOPAMINE BREAK"
                setTextColor(Color.parseColor("#38BDF8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = 0.16f
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(50).toFloat()
                    setColor(Color.parseColor("#2038BDF8"))
                    setStroke(dp(1), Color.parseColor("#6638BDF8"))
                }
            }

            val orbHolder = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(132), dp(132)).apply {
                    topMargin = dp(24)
                    bottomMargin = dp(18)
                }
            }

            val halo = View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(106), dp(106), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#2BFF5C97"))
                }
            }

            val core = TextView(context).apply {
                text = "$brainHealth%"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#FF5C97"))
                }
            }

            orbHolder.addView(halo)
            orbHolder.addView(core)

            val titleTv = TextView(context).apply {
                text = "$todayCount Reels Scrolled Today"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
            }

            val subTv = TextView(context).apply {
                text = "Pause for 5 seconds. Are you scrolling on autopilot?"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(26))
            }

            val stopBtn = TextView(context).apply {
                text = "Stop Scrolling Now"
                setTextColor(Color.parseColor("#042616"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(22), dp(15), dp(22), dp(15))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#10B981"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    dismiss()
                    onStopScrolling()
                }
            }

            var secsLeft = 5
            val continueBtn = TextView(context).apply {
                text = "Breathe... (${secsLeft}s)"
                setTextColor(Color.parseColor("#64748B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                isEnabled = false
                setPadding(dp(16), dp(15), dp(16), dp(10))
                setOnClickListener {
                    if (isEnabled) {
                        dismiss()
                        onContinueScrolling()
                    }
                }
            }

            container.addView(badge)
            container.addView(orbHolder)
            container.addView(titleTv)
            container.addView(subTv)
            container.addView(stopBtn)
            container.addView(continueBtn)

            attachContainer(container)

            pulseAnimator = ValueAnimator.ofFloat(0.88f, 1.22f).apply {
                duration = 2400L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { a ->
                    val v = a.animatedValue as Float
                    halo.scaleX = v
                    halo.scaleY = v
                }
                start()
            }

            val ticker = object : Runnable {
                override fun run() {
                    if (!isShowing) return
                    secsLeft--
                    if (secsLeft <= 0) {
                        continueBtn.text = "Continue Scrolling"
                        continueBtn.setTextColor(Color.parseColor("#CBD5E1"))
                        continueBtn.isEnabled = true
                    } else {
                        continueBtn.text = "Breathe... (${secsLeft}s)"
                        mainHandler.postDelayed(this, 1000L)
                    }
                }
            }
            countdownRunnable = ticker
            mainHandler.postDelayed(ticker, 1000L)
        }
    }

    private fun createContainer(onBack: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    onBack()
                    true
                } else {
                    false
                }
            }
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F707080F"))
            setPadding(dp(28), dp(40), dp(28), dp(40))
        }
    }

    private fun attachContainer(container: LinearLayout) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            container.alpha = 0f
            windowManager.addView(container, params)
            rootView = container
            isShowing = true
            container.requestFocus()
            container.animate().alpha(1f).setDuration(210L).setInterpolator(easeOut).start()
        } catch (_: Exception) {
            isShowing = false
            onExitFeed()
        }
    }

    fun dismiss() {
        mainHandler.post {
            stopAnims()
            val v = rootView ?: return@post
            if (!isShowing) return@post
            isShowing = false
            v.animate()
                .alpha(0f)
                .setDuration(150L)
                .withEndAction {
                    try {
                        windowManager.removeViewImmediate(v)
                    } catch (_: Exception) {
                    }
                    if (rootView === v) rootView = null
                }
                .start()
        }
    }

    private fun stopAnims() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
    }

    private fun dismissImmediate() {
        stopAnims()
        val v = rootView ?: return
        try {
            windowManager.removeViewImmediate(v)
        } catch (_: Exception) {
        }
        rootView = null
        isShowing = false
    }
}
