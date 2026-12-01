package com.example.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Movable N LIVE controls displayed over other apps after explicit Android permission. */
class FloatingControlOverlay(
    private val context: Context,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit,
    private val onStopRecording: () -> Unit,
    private val onStartRecording: () -> Unit,
    private val stateProvider: () -> Triple<Boolean, Boolean, Boolean>
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val bubbleSize = dp(52)
    private val bubble = FrameLayout(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFE53955.toInt())
        }
        clipToOutline = true
        contentDescription = "Abrir controles do N LIVE"
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(bubbleSize, bubbleSize)
    }
    private val fallbackLabel = TextView(context).apply {
        text = "N"
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 18f
        gravity = Gravity.CENTER
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }
    private val logoView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = rounded(0xEE20242B.toInt(), 18)
    }
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setPadding(dp(2), dp(4), dp(2), dp(2))
        // Reserve a width that fits the display instead of letting fixed-size
        // buttons push the floating window beyond the screen edge.
        layoutParams = LinearLayout.LayoutParams(
            (context.resources.displayMetrics.widthPixels - dp(36)).coerceAtLeast(dp(240)),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(5), dp(4), dp(5), dp(4))
        background = rounded(0xEE101319.toInt(), 28)
    }
    private val toolbarPauseButton = makeToolbarButton("Ⅱ")
    private val toolbarToolsButton = makeToolbarButton("⚙")
    private val recordButton = makeButton()
    private val pauseButton = makeButton()
    private val stopButton = makeButton()
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dp(12)
        y = dp(180)
    }
    private var attached = false
    private var expanded = false

    init {
        bubble.addView(fallbackLabel)
        bubble.addView(logoView)
        toolbar.addView(toolbarPauseButton)
        toolbar.addView(bubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize).apply { marginStart = dp(8); marginEnd = dp(8) })
        toolbar.addView(toolbarToolsButton)
        root.addView(toolbar)
        panel.addView(recordButton)
        panel.addView(pauseButton)
        panel.addView(stopButton)
        root.addView(panel)

        toolbarToolsButton.setOnClickListener {
            expanded = !expanded
            panel.visibility = if (expanded) View.VISIBLE else View.GONE
            refresh()
            root.post { keepWindowOnScreen() }
        }
        bubble.setOnClickListener {
            expanded = !expanded
            panel.visibility = if (expanded) View.VISIBLE else View.GONE
            refresh()
            root.post { keepWindowOnScreen() }
        }
        toolbarPauseButton.setOnClickListener {
            val (recording, paused, _) = stateProvider()
            if (recording && paused) onResume() else if (recording) onPause()
            refresh()
        }
        recordButton.setOnClickListener { onStartRecording(); refresh() }
        pauseButton.setOnClickListener {
            val (recording, paused, _) = stateProvider()
            if (recording && paused) onResume() else onPause()
            refresh()
        }
        stopButton.setOnClickListener { onStopRecording(); refresh() }
        installDrag()
        refresh()
        loadSavedLogo()
    }

    fun show() {
        if (attached) return
        runCatching {
            windowManager.addView(root, params)
            attached = true
            root.post { keepWindowOnScreen() }
        }
    }

    fun update() { if (attached) refresh() }

    fun hide() {
        if (!attached) return
        runCatching { windowManager.removeView(root) }
        attached = false
    }

    private fun loadSavedLogo() {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOGO_URI, null)
        if (saved.isNullOrBlank()) return
        runCatching {
            logoView.setImageURI(Uri.parse(saved))
            if (logoView.drawable != null) {
                logoView.visibility = View.VISIBLE
                fallbackLabel.visibility = View.GONE
            }
        }
    }

    private fun refresh() {
        val (recording, paused, streaming) = stateProvider()
        recordButton.text = if (recording) "Gravação ativa" else if (streaming) "Gravar vídeo" else "Aguardando captura"
        recordButton.isEnabled = !recording && streaming
        pauseButton.text = if (paused) "Retomar gravação" else "Pausar gravação"
        pauseButton.isEnabled = recording
        stopButton.text = "Parar gravação"
        stopButton.isEnabled = recording
        bubble.alpha = if (recording) 1f else 0.9f
        toolbarPauseButton.text = if (paused) "▶" else "Ⅱ"
        toolbarPauseButton.isEnabled = recording
    }

    private fun installDrag() {
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        var moved = false
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        bubble.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!moved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) moved = true
                    if (moved) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        keepWindowOnScreen()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) view.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun keepWindowOnScreen() {
        if (!attached) return
        val metrics = context.resources.displayMetrics
        val maxX = (metrics.widthPixels - root.width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - root.height).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun makeToolbarButton(symbol: String) = TextView(context).apply {
        text = symbol
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 22f
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = rounded(0xFF303640.toInt(), 24)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    }

    private fun makeButton() = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 12f
        gravity = Gravity.CENTER
        maxLines = 2
        setPadding(dp(5), dp(9), dp(5), dp(9))
        background = rounded(0xFF343B46.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ).apply {
            marginStart = dp(3)
            marginEnd = dp(3)
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFS_NAME = "n_live_floating_controls"
        private const val KEY_LOGO_URI = "bubble_logo_uri"
    }
}
