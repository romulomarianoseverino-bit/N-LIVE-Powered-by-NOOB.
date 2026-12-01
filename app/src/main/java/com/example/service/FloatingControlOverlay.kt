package com.example.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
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
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = rounded(0xEE20242B.toInt(), 24)
    }
    private val bubble = TextView(context).apply {
        text = "N"
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        gravity = Gravity.CENTER
        background = rounded(0xFFE53955.toInt(), 28)
        layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
    }
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(4), dp(4), dp(4), dp(2))
    }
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
        root.addView(bubble)
        panel.addView(recordButton)
        panel.addView(pauseButton)
        panel.addView(stopButton)
        root.addView(panel)
        bubble.setOnClickListener {
            expanded = !expanded
            panel.visibility = if (expanded) View.VISIBLE else View.GONE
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
    }

    fun show() {
        if (attached) return
        windowManager.addView(root, params)
        attached = true
    }

    fun update() { if (attached) refresh() }

    fun hide() {
        if (!attached) return
        runCatching { windowManager.removeView(root) }
        attached = false
    }

    private fun refresh() {
        val (recording, paused, streaming) = stateProvider()
        recordButton.text = if (recording) "Gravação ativa" else if (streaming) "Gravar vídeo" else "Aguardando captura"
        recordButton.isEnabled = !recording && streaming
        pauseButton.text = if (paused) "Retomar gravação" else "Pausar gravação"
        pauseButton.isEnabled = recording
        stopButton.text = "Parar gravação"
        stopButton.isEnabled = recording
        bubble.alpha = if (recording) 1f else 0.85f
    }

    private fun installDrag() {
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        var moved = false
        bubble.setOnTouchListener { _, event ->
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
                    if (kotlin.math.abs(dx) > dp(4) || kotlin.math.abs(dy) > dp(4)) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    if (attached) runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) bubble.performClick()
                    true
                }
                else -> true
            }
        }
    }

    private fun makeButton() = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = rounded(0xFF343B46.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(dp(176), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
