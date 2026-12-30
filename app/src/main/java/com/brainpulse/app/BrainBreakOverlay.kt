package com.brainpulse.app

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
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

class BrainBreakOverlay(
    private val context: Context,
    private val onExitFeed: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val easeOut = PathInterpolator(0.2f, 0.9f, 0.2f, 1f)

    private var rootView: LinearLayout? = null
    private var isShowing = false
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
            dismissImmediateSync()

            val container = createContainer {
                dismissImmediateSync()
                onExitFeed()
            }

            val label = TextView(context).apply {
                text = if (isAllDayBlock) "Feed blocked" else "Daily limit reached"
                setTextColor(Color.parseColor("#D65A54"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
            }

            val countHero = TextView(context).apply {
                text = "$todayCount"
                setTextColor(Color.parseColor("#F4F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 68f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(2))
            }

            val titleTv = TextView(context).apply {
                text = if (isAllDayBlock) {
                    "$platformName short videos are off"
                } else {
                    "You reached your cap for today"
                }
                setTextColor(Color.parseColor("#F4F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(8))
            }

            val subTv = TextView(context).apply {
                text = if (dailyLimit > 0) {
                    "$todayCount of $dailyLimit watched \u00B7 Focus health $brainHealth%.\nMessages and other sections of $platformName stay accessible."
                } else {
                    "Focus health $brainHealth%. Only short-video feeds are closed."
                }
                setTextColor(Color.parseColor("#8B919E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), dp(40))
            }

            val exitBtn = TextView(context).apply {
                text = "Close feed"
                setTextColor(Color.parseColor("#090A0C"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(15), dp(24), dp(15))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#F4F5F7"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    // Remove overlay synchronously so focus returns to underlying app BEFORE closing feed
                    dismissImmediateSync()
                    onExitFeed()
                }
            }

            container.addView(label)
            container.addView(countHero)
            container.addView(titleTv)
            container.addView(subTv)
            container.addView(exitBtn)

            if (isAllDayBlock && onTurnOffAllDay != null) {
                val turnOffBtn = TextView(context).apply {
                    text = "Turn off feed block"
                    setTextColor(Color.parseColor("#8B919E"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(20), dp(16), dp(8))
                    setOnClickListener {
                        dismissImmediateSync()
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
            dismissImmediateSync()

            val container = createContainer {
                dismissImmediateSync()
                onStopScrolling()
            }

            val label = TextView(context).apply {
                text = "Pacing check-in"
                setTextColor(Color.parseColor("#D4A359"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
            }

            val countTv = TextView(context).apply {
                text = "$todayCount"
                setTextColor(Color.parseColor("#F4F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 66f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(4))
            }

            val titleTv = TextView(context).apply {
                text = "short videos watched today"
                setTextColor(Color.parseColor("#F4F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
            }

            val subTv = TextView(context).apply {
                text = "Focus health $brainHealth%. Pause briefly before deciding to keep scrolling."
                setTextColor(Color.parseColor("#8B919E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(36))
            }

            val stopBtn = TextView(context).apply {
                text = "Close feed"
                setTextColor(Color.parseColor("#090A0C"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(22), dp(15), dp(22), dp(15))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#F4F5F7"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    // Synchronous removal FIRST so WindowManager returns focus immediately
                    dismissImmediateSync()
                    onStopScrolling()
                }
            }

            var secsLeft = 5
            val continueBtn = TextView(context).apply {
                text = "Continue in ${secsLeft}s"
                setTextColor(Color.parseColor("#555C69"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                isEnabled = false
                setPadding(dp(16), dp(20), dp(16), dp(10))
                setOnClickListener {
                    if (isEnabled) {
                        dismissImmediateSync()
                        onContinueScrolling()
                    }
                }
            }

            container.addView(label)
            container.addView(countTv)
            container.addView(titleTv)
            container.addView(subTv)
            container.addView(stopBtn)
            container.addView(continueBtn)

            attachContainer(container)

            val ticker = object : Runnable {
                override fun run() {
                    if (!isShowing) return
                    secsLeft--
                    if (secsLeft <= 0) {
                        continueBtn.text = "Keep watching"
                        continueBtn.setTextColor(Color.parseColor("#CFD4DC"))
                        continueBtn.isEnabled = true
                    } else {
                        continueBtn.text = "Continue in ${secsLeft}s"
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
            setBackgroundColor(Color.parseColor("#F8090A0C"))
            setPadding(dp(32), dp(40), dp(32), dp(40))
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
            container.animate().alpha(1f).setDuration(190L).setInterpolator(easeOut).start()
        } catch (_: Exception) {
            isShowing = false
            onExitFeed()
        }
    }

    fun dismiss() {
        mainHandler.post {
            stopTimers()
            val v = rootView ?: return@post
            if (!isShowing) return@post
            isShowing = false
            v.animate()
                .alpha(0f)
                .setDuration(130L)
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

    fun dismissImmediate() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissImmediateSync()
        } else {
            mainHandler.post { dismissImmediateSync() }
        }
    }

    private fun dismissImmediateSync() {
        stopTimers()
        val v = rootView ?: return
        v.animate().cancel()
        try {
            windowManager.removeViewImmediate(v)
        } catch (_: Exception) {
        }
        rootView = null
        isShowing = false
    }

    private fun stopTimers() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
    }
}
