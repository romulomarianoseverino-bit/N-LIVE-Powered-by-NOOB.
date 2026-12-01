package com.example.service

import android.content.Context
import android.graphics.Color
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

/**
 * Compact N LIVE floating bar. The options card is hidden until the user taps
 * the floating control (or its tools button).
 */
class FloatingControlOverlay(
    private val context: Context,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit,
    private val onStopRecording: () -> Unit,
    private val onStartRecording: () -> Unit,
    private val stateProvider: () -> Triple<Boolean, Boolean, Boolean>
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val barHeight = dp(62)
    private val bubbleSize = dp(46)

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, 0, 0, 0)
    }

    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(7), dp(8), dp(7))
        background = rounded(0xF20D1118.toInt(), 34)
        elevation = dp(8).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            barHeight
        )
    }

    private val pauseButton = circularButton("Ⅱ", 0xFFFFFFFF.toInt(), 0xFFE53945.toInt())
    private val toolsButton = circularButton("⚒", 0xFFFFFFFF.toInt(), 0xFFFF8A00.toInt())

    private val bubble = FrameLayout(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF252B35.toInt())
            setStroke(dp(2), 0xFFFF8A00.toInt())
        }
        clipToOutline = true
        contentDescription = "Abrir menu flutuante do N LIVE"
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(bubbleSize, bubbleSize).apply {
            marginStart = dp(10)
            marginEnd = dp(10)
        }
    }

    private val fallbackLabel = TextView(context).apply {
        text = "N"
        setTextColor(Color.WHITE)
        textSize = 23f
        gravity = Gravity.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }
    private val logoView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }
    private val liveTag = TextView(context).apply {
        text = "LIVE"
        setTextColor(Color.WHITE)
        textSize = 7f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(1), dp(4), dp(1))
        background = rounded(0xFFE53945.toInt(), 8)
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(1) }
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(14), dp(12), dp(14), dp(14))
        background = rounded(0xFFFAFAFC.toInt(), 20)
        elevation = dp(12).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            (context.resources.displayMetrics.widthPixels - dp(28)).coerceAtLeast(dp(250)),
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(9) }
    }

    private val panelTitle = TextView(context).apply {
        text = "Controles da Live"
        setTextColor(0xFF171A20.toInt())
        textSize = 16f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER_VERTICAL
    }
    private val closeButton = TextView(context).apply {
        text = "×"
        setTextColor(0xFF4B5059.toInt())
        textSize = 27f
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { setExpanded(false) }
    }
    private val recordButton = panelActionButton()
    private val localPauseButton = panelActionButton()
    private val stopButton = panelActionButton()
    private val statusText = TextView(context).apply {
        setTextColor(0xFF626873.toInt())
        textSize = 11f
        setPadding(0, dp(8), 0, 0)
    }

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
        bubble.addView(liveTag)

        toolbar.addView(pauseButton)
        toolbar.addView(bubble)
        toolbar.addView(toolsButton)
        root.addView(toolbar)
        root.addView(panel)

        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(panelTitle, LinearLayout.LayoutParams(0, dp(38), 1f))
            addView(closeButton)
        }
        panel.addView(titleRow)
        panel.addView(panelActionLabel("Gravação local"))
        panel.addView(recordButton)
        panel.addView(localPauseButton)
        panel.addView(stopButton)
        panel.addView(statusText)

        bubble.setOnClickListener { setExpanded(!expanded) }
        toolsButton.setOnClickListener { setExpanded(!expanded) }
        pauseButton.setOnClickListener { togglePause(); refresh() }

        recordButton.setOnClickListener { onStartRecording(); refresh() }
        localPauseButton.setOnClickListener { togglePause(); refresh() }
        stopButton.setOnClickListener { onStopRecording(); refresh() }

        installDrag()
        refresh()
        loadSavedLogo()
        // Explicitly keep the options card closed on every new overlay instance.
        setExpanded(false)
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

    private fun setExpanded(value: Boolean) {
        expanded = value
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        if (attached) root.post { keepWindowOnScreen() }
    }

    private fun togglePause() {
        val (recording, paused, _) = stateProvider()
        if (!recording) return
        if (paused) onResume() else onPause()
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
        recordButton.text = if (recording) "Gravação já está ativa" else "Iniciar gravação de vídeo"
        recordButton.isEnabled = !recording && streaming
        localPauseButton.text = if (paused) "Retomar gravação" else "Pausar gravação"
        localPauseButton.isEnabled = recording
        stopButton.text = "Encerrar gravação"
        stopButton.isEnabled = recording
        pauseButton.isEnabled = recording
        pauseButton.alpha = if (recording) 1f else 0.48f
        pauseButton.text = if (paused) "▶" else "Ⅱ"
        statusText.text = when {
            !streaming -> "Aguardando a transmissão/captura."
            paused -> "Gravação pausada."
            recording -> "Gravação local em andamento."
            else -> "Transmissão ativa."
        }
    }

    private fun installDrag() {
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        var moved = false
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        // Drag from the center logo only; button taps remain reliable.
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

    private fun circularButton(symbol: String, backgroundColor: Int, symbolColor: Int) =
        TextView(context).apply {
            text = symbol
            setTextColor(symbolColor)
            textSize = 21f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(backgroundColor)
            }
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }

    private fun panelActionLabel(label: String) = TextView(context).apply {
        text = label
        setTextColor(0xFF272B33.toInt())
        textSize = 12f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(8), 0, dp(5))
    }

    private fun panelActionButton() = TextView(context).apply {
        setTextColor(0xFF252A32.toInt())
        textSize = 13f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = rounded(0xFFEDEFF3.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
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
