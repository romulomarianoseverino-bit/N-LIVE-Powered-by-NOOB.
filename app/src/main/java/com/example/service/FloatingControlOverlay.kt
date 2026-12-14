package com.example.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast


/**
 * Emblema vetorial do canal, renderizado em Canvas para funcionar offline.
 * Ajuste as cores neste bloco. O cronômetro é uma camada independente por cima.
 */
private class NoobNosGamesBadgeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun d(v: Float) = v * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) * .49f
        val outer = RectF(cx-radius, cy-radius, cx+radius, cy+radius)

        p.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(0xFF101A2B.toInt(), 0xFF253B59.toInt(), 0xFF10131D.toInt()),
            null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, radius, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = d(2.2f)
        p.color = 0xFF070B12.toInt()
        canvas.drawCircle(cx, cy, radius-d(1.5f), p)
        p.style = Paint.Style.FILL

        val save = canvas.save()
        val clip = Path().apply { addCircle(cx, cy, radius-d(4f), Path.Direction.CW) }
        canvas.clipPath(clip)

        // Fundo ilustrado com luzes suaves e silhueta de cenário.
        p.color = 0xFF172A43.toInt()
        canvas.drawOval(RectF(cx-radius*.85f, cy-radius*.15f, cx+radius*.85f, cy+radius*1.15f), p)
        p.color = 0xFF0D1727.toInt()
        canvas.drawOval(RectF(cx-radius*.9f, cy+radius*.38f, cx+radius*.9f, cy+radius*1.18f), p)

        // Casal estilizado: rapaz à esquerda, moça à direita.
        drawPerson(canvas, cx-radius*.25f, cy+radius*.04f, radius*.34f, false)
        drawPerson(canvas, cx+radius*.25f, cy+radius*.04f, radius*.34f, true)

        // Texto curvo superior: NOOB em azul gelo com contorno escuro.
        val topPath = Path().apply {
            addArc(RectF(cx-radius*.76f, cy-radius*.82f, cx+radius*.76f, cy+radius*.62f), 205f, 130f)
        }
        drawArcText(canvas, "NOOB", topPath, d(11f), 0xFFBDEBFF.toInt(), 0xFF07111F.toInt())

        // Texto curvo inferior: NOS GAMES em vermelho/laranja.
        val bottomPath = Path().apply {
            addArc(RectF(cx-radius*.82f, cy-radius*.38f, cx+radius*.82f, cy+radius*1.12f), 45f, 90f)
        }
        drawArcText(canvas, "NOS GAMES", bottomPath, d(8.5f), 0xFFFF6B3D.toInt(), 0xFF1A0808.toInt())
        canvas.restoreToCount(save)
    }

    private fun drawPerson(canvas: Canvas, x: Float, y: Float, scale: Float, woman: Boolean) {
        val headR = scale*.27f
        // Ombros e tronco.
        p.color = if (woman) 0xFFB66D64.toInt() else 0xFF647C9C.toInt()
        canvas.drawRoundRect(RectF(x-scale*.48f, y+scale*.45f, x+scale*.48f, y+scale*1.55f),
            d(8f), d(8f), p)
        // Pescoço e rosto.
        p.color = 0xFFE8B99D.toInt()
        canvas.drawRoundRect(RectF(x-headR*.42f, y+headR*.48f, x+headR*.42f, y+headR*1.35f),
            d(3f), d(3f), p)
        canvas.drawCircle(x, y, headR, p)
        // Cabelo escuro; a moça recebe cabelo mais longo.
        p.color = if (woman) 0xFF211923.toInt() else 0xFF171A22.toInt()
        canvas.drawArc(RectF(x-headR*1.08f, y-headR*1.08f, x+headR*1.08f, y+headR*1.08f),
            180f, 180f, true, p)
        if (woman) {
            canvas.drawRoundRect(RectF(x-headR*1.02f, y-headR*.15f, x-headR*.55f, y+headR*2.35f),
                d(5f), d(5f), p)
            canvas.drawRoundRect(RectF(x+headR*.55f, y-headR*.15f, x+headR*1.02f, y+headR*2.35f),
                d(5f), d(5f), p)
        }
        // Braços cruzados sobre o peito.
        p.color = if (woman) 0xFFE5B197.toInt() else 0xFFD8AA91.toInt()
        p.strokeWidth = d(5f)
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x-scale*.38f, y+scale*.78f, x+scale*.32f, y+scale*1.05f, p)
        canvas.drawLine(x+scale*.38f, y+scale*.78f, x-scale*.32f, y+scale*1.05f, p)
    }

    private fun drawArcText(canvas: Canvas, text: String, path: Path, size: Float, fill: Int, stroke: Int) {
        p.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        p.textSize = size
        p.textAlign = Paint.Align.CENTER
        p.style = Paint.Style.STROKE
        p.strokeWidth = d(2.6f)
        p.color = stroke
        canvas.drawTextOnPath(text, path, 0f, 0f, p)
        p.style = Paint.Style.FILL
        p.color = fill
        canvas.drawTextOnPath(text, path, 0f, -d(1f), p)
    }
}

/**
 * Floating N LIVE controls:
 * - compact circular floating bubble while streaming;
 * - main controls panel;
 * - separate settings/status page.
 *
 * Live pause keeps RTMP connected while the outgoing video is muted and audio silenced.
 * Local recording pause remains a separate control.
 */
class FloatingControlOverlay(
    private val context: Context,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit,
    private val onStopRecording: () -> Unit,
    private val onStartRecording: () -> Unit,
    private val onStopLive: () -> Unit,
    private val onPauseLive: () -> Unit,
    private val onResumeLive: () -> Unit,
    private val livePausedProvider: () -> Boolean,
    private val canPauseLiveProvider: () -> Boolean,
    private val stateProvider: () -> Triple<Boolean, Boolean, Boolean>,
    private val screenRecordingArmedProvider: () -> Boolean,
    private val connectingProvider: () -> Boolean,
    private val audioVolumeProvider: () -> Triple<Float, Float, Float>,
    private val onMicVolumeChange: (Float) -> Unit,
    private val onMusicVolumeChange: (Float) -> Unit,
    private val onInternalAudioVolumeChange: (Float) -> Unit,
    private val diagnosticsSummaryProvider: () -> String,
    private val onShowDiagnostics: () -> Unit,
    private val onShareDiagnostics: () -> Unit,
    private val onShareLive: () -> Unit,
    private val onAutoRepair: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    // Collapsed logo bubble matches the ~50dp circle in the One UI reference.
    // Expanded controls keep the same circular style, with a modestly larger logo.
    // Ajuste aqui o diâmetro da bolinha principal e o tamanho dos controles laterais.
    private val bubbleSize = dp(88)
    private val expandedSideSize = dp(54)
    private val expandedCenterSize = dp(88)

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private val toolbar = LinearLayout(context).apply {
        // Closed: avatar only. Expanded: reference layout with three upper circles
        // and two lower action circles, matching the supplied "Como deve ficar" image.
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, 0)
        background = null
        elevation = 0f
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }
    private val expandedTopRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }
    private val expandedBottomRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    private val liveDot = TextView(context).apply {
        text = "●"
        setTextColor(0xFFFF4351.toInt())
        textSize = 12f
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(17), dp(28))
    }

    private val liveLabel = TextView(context).apply {
        text = "AO VIVO"
        setTextColor(Color.WHITE)
        textSize = 10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(-2, dp(28))
    }

    private val viewersLabel = TextView(context).apply {
        text = "  ◉ —"
        setTextColor(0xFFE4E8EF.toInt())
        textSize = 11f
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(-2, dp(28)).apply {
            marginStart = dp(9)
        }
    }

    private val elapsedLabel = TextView(context).apply {
        text = "00:00"
        setTextColor(0xFFE4E8EF.toInt())
        textSize = 11f
        typeface = android.graphics.Typeface.MONOSPACE
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(-2, dp(28)).apply {
            marginStart = dp(9)
            marginEnd = dp(10)
        }
    }

    private val profileBubble = FrameLayout(context).apply {
        // Emblema NOOB NOS GAMES desenhado localmente: não depende de imagens externas.
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF111722.toInt(), 0xFF343B49.toInt(), 0xFF111722.toInt())
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(3), 0xFF090D14.toInt())
        }
        clipToOutline = true
        contentDescription = "Emblema NOOB NOS GAMES — abrir controles"
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(bubbleSize, bubbleSize)
    }

    private val badgeArtwork = NoobNosGamesBadgeView(context).apply {
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }

    private val timerLabel = TextView(context).apply {
        text = "00:00"
        setTextColor(Color.WHITE)
        textSize = 10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(5), dp(1), dp(5), dp(1))
        background = rounded(0xCC171A20.toInt(), 8)
        layoutParams = FrameLayout.LayoutParams(-2, dp(15), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(5)
        }
    }

    private val panel = createPanel()
    private val settingsPanel = createPanel().apply {
        visibility = View.VISIBLE
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable().apply {
            setColor(0xF21B1E23.toInt())
            cornerRadius = dp(28).toFloat()
            setStroke(dp(1), 0xFF4A5059.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(
            minOf(context.resources.displayMetrics.widthPixels - dp(24), dp(380)).coerceAtLeast(dp(220)),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    private val settingsScroll = ScrollView(context).apply {
        isFillViewport = false
        clipToPadding = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        // Keep the tools panel inside the visible phone area; the old nearly-full
        // screen height was added below the floating bar and got clipped.
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        layoutParams = LinearLayout.LayoutParams(
            minOf(screenWidth - dp(24), dp(380)).coerceAtLeast(dp(220)),
            minOf((screenHeight - dp(100)).coerceAtLeast(dp(220)), dp(600))
        ).apply { topMargin = dp(8) }
        addView(settingsPanel)
        visibility = View.GONE
    }
    private val panelTitle = titleText("Controles da Live")
    private val settingsTitle = titleText("Configurações")
    private val closeButton = actionText("×", 27f).apply {
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { showPage(Page.CLOSED) }
    }
    private val closeSettingsButton = actionText("×", 27f).apply {
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { showPage(Page.CLOSED) }
    }

    private val livePauseButton = panelActionButton()
    private val recordButton = panelActionButton()
    private val localPauseButton = panelActionButton()
    private val stopRecordingButton = panelActionButton()
    private val settingsButton = panelActionButton()
    private val stopLiveButton = panelActionButton()
    private val settingsLivePauseButton = panelActionButton()
    private val settingsStopLiveButton = panelActionButton()
    // Android Views cannot belong to two parents. Keep dedicated controls for
    // the settings page instead of reusing the main-panel recording buttons.
    private val settingsRecordButton = panelActionButton()
    private val settingsLocalPauseButton = panelActionButton()
    private val settingsStopRecordingButton = panelActionButton()
    private val shareLiveButton = panelActionButton()
    private val statusText = bodyText()
    private val settingsStatus = bodyText()
    private val micVolumeLabel = bodyText()
    private val musicVolumeLabel = bodyText()
    private val internalAudioVolumeLabel = bodyText()
    private val diagnosticsStatus = bodyText()
    private val diagnosticsDetail = bodyText().apply { visibility = View.GONE }
    private val diagnosticsButton = panelActionButton()
    private val diagnosticsShareButton = panelActionButton()
    private val autoRepairButton = panelActionButton()
    private val quickPauseButton = quickCircleButton("●", "Iniciar ou pausar gravação")
    private val quickToolsButton = quickCircleButton("⚒", "Abrir ferramentas")
    private val quickStopButton = quickCircleButton("■", "Encerrar transmissão").apply {
        setTextColor(0xFFFF4351.toInt())
    }
    private val quickBrushButton = quickCircleButton("🖌", "Recolher controles flutuantes")
    private val quickSettingsButton = quickCircleButton("⚙", "Abrir configurações")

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

    private enum class Page { CLOSED, MAIN, SETTINGS }
    private var page = Page.CLOSED
    private var attached = false
    private var dockedToRight = false
    private var liveStartedAtElapsed: Long? = null
    private var recordingStartedAtElapsed: Long? = null
    private var previousStreamingState: Boolean? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (!attached) return
            refresh()
            handler.postDelayed(this, 1_000L)
        }
    }

    init {
        profileBubble.addView(badgeArtwork)
        profileBubble.addView(timerLabel)

        // The closed state is only the circular channel avatar. The elapsed timer
        // is rendered inside that circle; no label or timer sits beside it.
        toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
        root.addView(toolbar)
        // The old "Controles da Live" panel below the bubble is intentionally
        // removed. The compact floating controls are the only live control surface.
        root.addView(settingsScroll)

        val mainHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(panelTitle, LinearLayout.LayoutParams(0, dp(38), 1f))
            addView(closeButton)
        }
        panel.addView(mainHeader)
        panel.addView(panelActionLabel("STATUS DA TRANSMISSÃO"))
        panel.addView(statusText)
        panel.addView(panelActionLabel("TRANSMISSÃO AO VIVO"))
        panel.addView(livePauseButton)
        panel.addView(panelActionLabel("GRAVAÇÃO LOCAL (OPCIONAL)"))
        panel.addView(recordButton)
        panel.addView(localPauseButton)
        panel.addView(stopRecordingButton)
        settingsButton.text = "🔧  Ferramentas"
        panel.addView(settingsButton)
        panel.addView(stopLiveButton)

        val settingsHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(settingsTitle, LinearLayout.LayoutParams(0, dp(38), 1f))
            addView(closeSettingsButton)
        }
        settingsTitle.text = "Ferramentas"
        settingsTitle.setTextColor(0xFFF1F2F4.toInt())
        closeSettingsButton.setTextColor(0xFFF1F2F4.toInt())
        settingsPanel.addView(settingsHeader)
        val toolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        }
        toolsRow.addView(toolTile("▣", "Captura de tela", true, null), LinearLayout.LayoutParams(0, -2, 1f))
        toolsRow.addView(toolTile("◎", "Câmera Facial", false, null), LinearLayout.LayoutParams(0, -2, 1f))
        toolsRow.addView(toolTile("✎", "Escova", false, null), LinearLayout.LayoutParams(0, -2, 1f))
        settingsPanel.addView(toolsRow)

        val controlsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF25292F.toInt())
                setStroke(dp(1), 0xFF4A5059.toInt())
                cornerRadius = dp(22).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        }
        controlsCard.addView(TextView(context).apply {
            text = "Configurações de Controles"
            setTextColor(0xFFF1F2F4.toInt())
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        })
        val audioDetails = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(4))
        }
        val audioRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(8))
            addView(TextView(context).apply {
                text = "◖))"
                textSize = 20f
                setTextColor(0xFF9BA4B0.toInt())
            })
            addView(TextView(context).apply {
                text = "Definições de Áudio"
                textSize = 14f
                setTextColor(0xFFE4E7EB.toInt())
                setPadding(dp(10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "🎙 " + (audioVolumeProvider().first * 100).toInt() + "%  ›"
                textSize = 13f
                setTextColor(0xFFC5CBD3.toInt())
                setOnClickListener {
                    audioDetails.visibility = if (audioDetails.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            })
        }
        controlsCard.addView(audioRow)
        controlsCard.addView(settingStatusRow("♧", "Público"))
        controlsCard.addView(settingStatusRow("□", "Comentários"))
        settingsPanel.addView(controlsCard)

        audioDetails.addView(volumeStepper("MICROFONE", micVolumeLabel, { delta ->
            val current = audioVolumeProvider().first
            onMicVolumeChange((current + delta).coerceIn(0f, 1.2f))
            refresh()
        }))
        audioDetails.addView(volumeStepper("MÚSICA DO CANAL", musicVolumeLabel, { delta ->
            val current = audioVolumeProvider().second
            onMusicVolumeChange((current + delta).coerceIn(0f, 1f))
            refresh()
        }))
        audioDetails.addView(volumeStepper("ÁUDIO INTERNO / JOGO", internalAudioVolumeLabel, { delta ->
            val current = audioVolumeProvider().third
            onInternalAudioVolumeChange((current + delta).coerceIn(0f, 1f))
            refresh()
        }))
        settingsPanel.addView(audioDetails)
        settingsStatus.apply {
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(0xFF242830.toInt(), 12)
        }
        shareLiveButton.text = "Compartilhar minha Live"
        shareLiveButton.background = GradientDrawable().apply {
            setColor(0xFF302319.toInt())
            setStroke(dp(1), 0xFFFF861F.toInt())
            cornerRadius = dp(28).toFloat()
        }
        shareLiveButton.setTextColor(0xFFFFA45B.toInt())
        shareLiveButton.textSize = 15f
        shareLiveButton.setPadding(dp(14), dp(15), dp(14), dp(15))
        shareLiveButton.setOnClickListener { onShareLive() }
        settingsPanel.addView(shareLiveButton)

        autoRepairButton.text = "Verificar e corrigir problemas"
        autoRepairButton.setOnClickListener { onAutoRepair() }
        settingsStatus.visibility = View.GONE
        diagnosticsStatus.visibility = View.GONE
        diagnosticsButton.text = "Ver detalhes do diagnóstico"
        diagnosticsShareButton.text = "Compartilhar relatório técnico"
        diagnosticsShareButton.visibility = View.GONE
        settingsPanel.addView(settingsStatus)
        settingsPanel.addView(diagnosticsStatus)
        settingsPanel.addView(diagnosticsDetail)
        settingsPanel.addView(autoRepairButton)
        settingsPanel.addView(diagnosticsButton)
        settingsPanel.addView(diagnosticsShareButton)
        diagnosticsButton.setOnClickListener { onShowDiagnostics() }
        diagnosticsShareButton.setOnClickListener { onShareDiagnostics() }
        diagnosticsButton.setOnLongClickListener { onShareDiagnostics(); true }

        // Attach drag handling to the actual bubble: child touch events do not
        // reliably bubble to the toolbar container. A tap toggles the panel;
        // a drag moves the overlay and docks it to the nearest horizontal edge.
        profileBubble.setOnTouchListener { view, event ->
            handleBubbleTouch(view, event)
        }
        toolbar.setOnClickListener { showPage(if (page == Page.CLOSED) Page.MAIN else Page.CLOSED) }
        quickPauseButton.setOnClickListener {
            val (recording, paused, streaming) = stateProvider()
            when {
                screenRecordingArmedProvider() -> onStartRecording()
                recording -> if (paused) onResume() else onPause()
                streaming -> if (livePausedProvider()) onResumeLive() else onPauseLive()
            }
            refresh()
        }
        quickToolsButton.setOnClickListener {
            showPage(Page.SETTINGS)
        }
        quickStopButton.setOnClickListener {
            val (recording, _, streaming) = stateProvider()
            when {
                streaming -> onStopLive()
                recording -> onStopRecording()
            }
            refresh()
        }
        quickBrushButton.setOnClickListener { showPage(Page.CLOSED) }
        quickSettingsButton.setOnClickListener { showPage(Page.SETTINGS) }
        settingsButton.setOnClickListener { showPage(Page.SETTINGS) }
        recordButton.setOnClickListener {
            onStartRecording()
            refresh()
        }
        settingsRecordButton.setOnClickListener {
            onStartRecording()
            refresh()
        }
        settingsLocalPauseButton.setOnClickListener {
            toggleLocalRecordingPause()
            refresh()
        }
        settingsStopRecordingButton.setOnClickListener {
            onStopRecording()
            refresh()
        }
        livePauseButton.setOnClickListener {
            if (livePausedProvider()) onResumeLive() else onPauseLive()
            refresh()
        }
        localPauseButton.setOnClickListener {
            toggleLocalRecordingPause()
            refresh()
        }
        stopRecordingButton.setOnClickListener {
            onStopRecording()
            refresh()
        }
        stopLiveButton.setOnClickListener { onStopLive() }

        installDrag()
        refresh()
        showPage(Page.CLOSED)
    }

    fun show() {
        if (root.parent != null) {
            if (root.isAttachedToWindow) {
                attached = true
                handler.removeCallbacks(ticker)
                handler.post(ticker)
                return
            }
            runCatching { windowManager.removeViewImmediate(root) }
            attached = false
        }
        windowManager.addView(root, params)
        attached = true
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        root.post { keepWindowOnScreen() }
    }

    /** Reattaches or refreshes only this UI window; it never changes stream state. */
    fun repairWindowSafely(): Boolean = runCatching {
        if (root.parent == null || !root.isAttachedToWindow) {
            attached = false
            show()
        } else {
            attached = true
            refresh()
            root.post { keepWindowOnScreen() }
        }
        attached && root.isAttachedToWindow
    }.onFailure {
        com.example.diagnostics.StartupFailureRecorder.recordException(
            "FLOATING_UI_AUTO_REPAIR_FAILED",
            "Falha na tentativa segura de recuperar a janela de controles",
            it
        )
    }.getOrDefault(false)

    fun update() {
        if (attached) refresh()
    }

    fun showDiagnostics() {
        showPage(Page.SETTINGS)
        diagnosticsStatus.text = diagnosticsSummaryProvider()
        diagnosticsStatus.visibility = View.VISIBLE
        diagnosticsDetail.text = com.example.diagnostics.StartupFailureRecorder.reportText(context)
        diagnosticsDetail.visibility = View.VISIBLE
        diagnosticsShareButton.visibility = View.VISIBLE
        if (attached) root.post { keepWindowOnScreen() }
    }

    fun hide() {
        handler.removeCallbacks(ticker)
        if (root.parent != null) runCatching { windowManager.removeViewImmediate(root) }
        attached = false
    }

    private fun detachFromCurrentParent(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun showPage(next: Page) {
        val previousPage = page
        com.example.diagnostics.StartupFailureRecorder.stage("floating_ui_page_open_requested page=$next")
        try {
            page = next
            // Each page owns its own content surface. Hiding MAIN unconditionally
            // made both the main controls and the route into settings disappear.
            panel.visibility = View.GONE // The approved floating layout has no large controls panel.
            settingsScroll.visibility = if (page == Page.SETTINGS) View.VISIBLE else View.GONE
            settingsPanel.visibility = if (page == Page.SETTINGS) View.VISIBLE else View.GONE
            // Some controls are nested inside temporary row containers in MAIN.
            // Removing the row from the toolbar does not detach its children.
            // Detach every reusable view before moving between MAIN/SETTINGS/CLOSED,
            // otherwise Android throws "The specified child already has a parent"
            // and the fallback bubble can disappear together with the settings panel.
            listOf(
                profileBubble,
                quickPauseButton,
                quickToolsButton,
                quickStopButton,
                quickBrushButton,
                quickSettingsButton
            ).forEach(::detachFromCurrentParent)
            toolbar.removeAllViews()
            expandedTopRow.removeAllViews()
            expandedBottomRow.removeAllViews()
            if (page == Page.CLOSED) {
                timerLabel.textSize = 12f
                timerLabel.background = rounded(0xCC171A20.toInt(), 8)
                timerLabel.setPadding(dp(5), dp(1), dp(5), dp(1))
                timerLabel.layoutParams = FrameLayout.LayoutParams(-2, dp(15), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = dp(5)
                }
                toolbar.background = null
                toolbar.setPadding(0, 0, 0, 0)
                expandedBottomRow.visibility = View.GONE
                val screenWidth = context.resources.displayMetrics.widthPixels
                params.x = if (dockedToRight) (screenWidth - bubbleSize).coerceAtLeast(0) else 0
                toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
            } else if (page == Page.MAIN) {
                // Full-width two-row arrangement from the user's reference:
                // large pause — channel avatar/timer — tools; stop and brush below.
                // Sizes adapt to the phone width so all three upper circles fit.
                toolbar.background = null
                toolbar.setPadding(dp(4), dp(4), dp(4), dp(4))
                // Expanded controls follow the supplied reference: large pause and
                // tools circles around a larger channel avatar, with stop/brush below.
                // Reference proportions on the actual phone (not the zoomed screenshot):
                // compact side controls, slightly larger channel avatar, two tidy rows.
                // Three circular controls on the upper row, two on the lower row.
                // The central logo is only slightly larger; all buttons remain compact.
                val horizontalGap = dp(7)
                val actionSize = expandedSideSize
                val centerSize = expandedCenterSize
                quickPauseButton.textSize = 23f
                quickToolsButton.textSize = 23f
                quickStopButton.textSize = 22f
                quickBrushButton.textSize = 22f
                timerLabel.textSize = 14f
                timerLabel.background = null
                timerLabel.setPadding(dp(2), 0, dp(2), 0)
                timerLabel.layoutParams = FrameLayout.LayoutParams(-2, dp(24), Gravity.CENTER)
                val rowParams = LinearLayout.LayoutParams(-2, actionSize).apply {
                    marginStart = horizontalGap / 2
                    marginEnd = horizontalGap / 2
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
                expandedTopRow.gravity = Gravity.CENTER
                expandedBottomRow.gravity = Gravity.CENTER
                expandedTopRow.addView(quickPauseButton, LinearLayout.LayoutParams(actionSize, actionSize).apply {
                    marginEnd = horizontalGap
                })
                expandedTopRow.addView(profileBubble, LinearLayout.LayoutParams(centerSize, centerSize))
                expandedTopRow.addView(quickToolsButton, LinearLayout.LayoutParams(actionSize, actionSize).apply {
                    marginStart = horizontalGap
                })
                expandedBottomRow.addView(quickStopButton, rowParams)
                expandedBottomRow.addView(quickBrushButton, rowParams)
                toolbar.addView(expandedTopRow)
                toolbar.addView(expandedBottomRow)
                expandedBottomRow.visibility = View.VISIBLE
                // When opened from the right edge, keep the whole cluster on-screen.
                val screenWidth = context.resources.displayMetrics.widthPixels
                val clusterWidth = actionSize * 2 + centerSize + horizontalGap * 2 + dp(8)
                params.x = if (dockedToRight) (screenWidth - clusterWidth).coerceAtLeast(0) else 0
            } else {
                toolbar.background = null
                toolbar.setPadding(0, 0, 0, 0)
                expandedBottomRow.visibility = View.GONE
                toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
                settingsScroll.visibility = View.VISIBLE
                settingsPanel.visibility = View.VISIBLE
            }
            root.requestLayout()
            settingsScroll.requestLayout()
            if (attached) root.post {
                settingsScroll.bringToFront()
                keepWindowOnScreen()
            }
            com.example.diagnostics.StartupFailureRecorder.stage("floating_ui_page_open_success page=$next")
        } catch (error: RuntimeException) {
            com.example.diagnostics.StartupFailureRecorder.recordException(
                "FLOATING_UI_PAGE_CHANGE_FAILED",
                "Falha ao abrir a página $next; página anterior=$previousPage",
                error
            )
            page = Page.CLOSED
            runCatching {
                settingsScroll.visibility = View.GONE
                panel.visibility = View.GONE
                toolbar.removeAllViews()
                detachFromCurrentParent(profileBubble)
                toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
                if (attached) root.post { keepWindowOnScreen() }
            }.onFailure { recoveryError ->
                com.example.diagnostics.StartupFailureRecorder.recordException(
                    "FLOATING_UI_FALLBACK_FAILED",
                    "Falha ao restaurar o estado compacto da bolinha",
                    recoveryError
                )
            }
        }
    }

    private fun showAudioControls() {
        settingsScroll.post { settingsScroll.smoothScrollTo(0, settingsPanel.height) }
    }

    private fun toggleLocalRecordingPause() {
        val (recording, paused, _) = stateProvider()
        if (!recording) return
        if (paused) onResume() else onPause()
    }

    private fun refresh() {
        val (recording, paused, streaming) = stateProvider()
        val connecting = connectingProvider()
        val livePaused = livePausedProvider()
        val canPauseLive = canPauseLiveProvider()
        val now = SystemClock.elapsedRealtime()
        // On the transition into LIVE, place the channel logo/timer bubble at the
        // top center, matching the user's reference. Later manual dragging wins.
        if (previousStreamingState != true && streaming && page == Page.CLOSED) {
            root.post {
                if (!attached || page != Page.CLOSED || !root.isAttachedToWindow) return@post
                val screenWidth = context.resources.displayMetrics.widthPixels
                params.x = ((screenWidth - root.width) / 2).coerceAtLeast(0)
                params.y = -dp(14)
                runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
        previousStreamingState = streaming
        if (recording && recordingStartedAtElapsed == null) {
            recordingStartedAtElapsed = now
        } else if (!recording) {
            recordingStartedAtElapsed = null
        }
        if (streaming && liveStartedAtElapsed == null) {
            liveStartedAtElapsed = now
        } else if (!streaming) {
            liveStartedAtElapsed = null
        }

        val timerStartedAt = recordingStartedAtElapsed ?: liveStartedAtElapsed
        val elapsed = timerStartedAt?.let {
            val totalSeconds = ((now - it) / 1_000L).coerceAtLeast(0L)
            "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
        } ?: "00:00"
        timerLabel.text = elapsed
        elapsedLabel.text = elapsed

        livePauseButton.text = if (livePaused) "Retomar transmissão" else "Pausar transmissão"
        val screenArmed = screenRecordingArmedProvider()
        quickPauseButton.text = when {
            screenArmed -> "▶"
            recording && paused -> "▶"
            recording -> "Ⅱ"
            livePaused -> "▶"
            !recording && !streaming -> "●"
            else -> "Ⅱ"
        }
        quickPauseButton.contentDescription = when {
            screenArmed -> "Iniciar gravação de tela"
            recording && paused -> "Retomar gravação local"
            recording -> "Pausar gravação local"
            livePaused -> "Retomar transmissão"
            streaming -> "Pausar transmissão"
            else -> "Aguardando gravação ou transmissão"
        }
        quickPauseButton.setTextColor(if (screenArmed || paused || livePaused) 0xFF42D392.toInt() else 0xFFFF5964.toInt())
        quickPauseButton.isEnabled = screenArmed || recording || (streaming && canPauseLive)
        quickPauseButton.alpha = if (quickPauseButton.isEnabled) 1f else 0.45f
        quickStopButton.isEnabled = streaming || recording
        quickStopButton.alpha = if (quickStopButton.isEnabled) 1f else 0.45f
        settingsLivePauseButton.text = livePauseButton.text
        settingsLivePauseButton.isEnabled = streaming && canPauseLive
        settingsLivePauseButton.alpha = if (settingsLivePauseButton.isEnabled) 1f else 0.5f
        livePauseButton.isEnabled = streaming && canPauseLive
        livePauseButton.alpha = if (livePauseButton.isEnabled) 1f else 0.5f
        recordButton.text = if (recording) "Gravação local ativa" else "Iniciar gravação local"
        recordButton.isEnabled = !recording && streaming
        localPauseButton.text = if (paused) "Retomar gravação local" else "Pausar gravação local"
        localPauseButton.isEnabled = recording
        stopRecordingButton.text = "Encerrar gravação local"
        stopRecordingButton.isEnabled = recording

        settingsRecordButton.text = recordButton.text
        settingsRecordButton.isEnabled = recordButton.isEnabled
        settingsRecordButton.alpha = if (settingsRecordButton.isEnabled) 1f else 0.5f
        settingsLocalPauseButton.text = localPauseButton.text
        settingsLocalPauseButton.isEnabled = localPauseButton.isEnabled
        settingsLocalPauseButton.alpha = if (settingsLocalPauseButton.isEnabled) 1f else 0.5f
        settingsStopRecordingButton.text = stopRecordingButton.text
        settingsStopRecordingButton.isEnabled = stopRecordingButton.isEnabled
        settingsStopRecordingButton.alpha = if (settingsStopRecordingButton.isEnabled) 1f else 0.5f
        stopLiveButton.text = if (connecting && !streaming) "CANCELAR CONEXÃO" else "ENCERRAR TRANSMISSÃO"
        stopLiveButton.isEnabled = streaming || connecting
        settingsStopLiveButton.text = if (connecting && !streaming) "Cancelar conexão" else "Encerrar transmissão"
        settingsStopLiveButton.isEnabled = streaming || connecting
        settingsStopLiveButton.alpha = if (settingsStopLiveButton.isEnabled) 1f else 0.5f
        shareLiveButton.isEnabled = true
        shareLiveButton.alpha = 1f

        val currentStatus = when {
            connecting && !streaming -> "Conectando ao YouTube. Você pode cancelar esta tentativa."
            !streaming -> "Aguardando a captura de tela e a conexão RTMP."
            livePaused -> "Live conectada. Vídeo ocultado e áudio silenciado."
            paused -> "Live ativa. A gravação local está pausada."
            recording -> "Live ativa e gravação local em andamento."
            else -> "Captura de tela transmitindo ao YouTube."
        }
        statusText.text = currentStatus
        settingsStatus.text = currentStatus
        diagnosticsStatus.text = diagnosticsSummaryProvider()
        liveDot.text = if (streaming) "●" else if (connecting) "◌" else "○"
        liveLabel.text = if (streaming) "AO VIVO" else if (connecting) "CONECTANDO" else "N LIVE"
        liveDot.setTextColor(
            if (streaming) 0xFFFF4351.toInt()
            else if (connecting) 0xFFFFA726.toInt()
            else 0xFF9AA3AF.toInt()
        )
        viewersLabel.text = "  ◉ —"
        val (micVolume, musicVolume, internalAudioVolume) = audioVolumeProvider()
        micVolumeLabel.text = "${(micVolume * 100).toInt()}%"
        musicVolumeLabel.text = "${(musicVolume * 100).toInt()}%"
        internalAudioVolumeLabel.text = "${(internalAudioVolume * 100).toInt()}%"
        stopLiveButton.alpha = if (stopLiveButton.isEnabled) 1f else 0.5f
    }

    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragInitialX = 0
    private var dragInitialY = 0
    private var bubbleMoved = false

    private fun handleBubbleTouch(view: View, event: MotionEvent): Boolean {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownX = event.rawX
                dragDownY = event.rawY
                dragInitialX = params.x
                dragInitialY = params.y
                bubbleMoved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - dragDownX).toInt()
                val dy = (event.rawY - dragDownY).toInt()
                if (!bubbleMoved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                    bubbleMoved = true
                }
                if (bubbleMoved) {
                    params.x = dragInitialX + dx
                    params.y = dragInitialY + dy
                    keepWindowOnScreen()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (bubbleMoved) {
                    dockBubbleToNearestEdge()
                } else {
                    view.performClick()
                    when (page) {
                        Page.CLOSED -> showPage(Page.MAIN)
                        Page.MAIN -> showPage(Page.CLOSED)
                        // The bubble remains a navigation anchor on every page.
                        // From settings, one tap returns to the main controls instead
                        // of leaving the user trapped on the tools page.
                        Page.SETTINGS -> showPage(Page.MAIN)
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    private fun dockBubbleToNearestEdge() {
        if (!attached) return
        val metrics = context.resources.displayMetrics
        val currentWidth = root.width.takeIf { it > 0 } ?: if (page == Page.CLOSED) bubbleSize else {
            expandedSideSize * 2 + expandedCenterSize + dp(24)
        }
        dockedToRight = params.x + currentWidth / 2 >= metrics.widthPixels / 2
        params.x = if (dockedToRight) (metrics.widthPixels - currentWidth).coerceAtLeast(0) else 0
        keepWindowOnScreen()
    }

    private fun installDrag() {
        // Drag is handled directly by profileBubble so taps and movement share
        // one touch target instead of competing parent/child listeners.
    }

    private fun keepWindowOnScreen() {
        if (!attached) return
        val metrics = context.resources.displayMetrics
        val maxX = (metrics.widthPixels - root.width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - root.height).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        val minY = if (stateProvider().third && page == Page.CLOSED) -dp(14) else 0
        params.y = params.y.coerceIn(minY, maxY)
        runCatching { windowManager.updateViewLayout(root, params) }
            .onFailure {
                com.example.diagnostics.StartupFailureRecorder.recordException(
                    "FLOATING_UI_WINDOW_UPDATE_FAILED",
                    "Falha ao reposicionar/atualizar a janela flutuante",
                    it
                )
            }
    }

    private fun createPanel() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(14), dp(12), dp(14), dp(14))
        background = rounded(0xE612151B.toInt(), 20)
        elevation = dp(12).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            minOf((context.resources.displayMetrics.widthPixels - dp(28)).coerceAtLeast(dp(240)), dp(380)),
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(9) }
    }

    private fun titleText(value: String) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 16f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun bodyText() = TextView(context).apply {
        setTextColor(0xFFB8C0CC.toInt())
        textSize = 12f
        setPadding(dp(2), dp(4), dp(2), dp(8))
    }

    private fun actionText(value: String, size: Float) = TextView(context).apply {
        text = value
        setTextColor(0xFFE7EBF2.toInt())
        textSize = size
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
    }

    private fun panelActionLabel(label: String) = TextView(context).apply {
        text = label
        setTextColor(0xFF9BA5B3.toInt())
        textSize = 10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(10), 0, dp(5))
    }

    private fun quickCircleButton(glyph: String, description: String) = TextView(context).apply {
        text = glyph
        textSize = 25f
        gravity = Gravity.CENTER
        setTextColor(0xFFFF7417.toInt())
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF303641.toInt())
            setStroke(dp(1), 0xFF596273.toInt())
        }
        elevation = dp(4).toFloat()
        isClickable = true
        isFocusable = true
        contentDescription = description
    }

    private fun panelActionButton() = TextView(context).apply {
        setTextColor(0xFFF0F2F6.toInt())
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = rounded(0xFF242830.toInt(), 12)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        }
    }

    private fun toolTile(icon: String, label: String, enabled: Boolean, onClick: (() -> Unit)?) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.48f
        val glyph = TextView(context).apply {
            text = icon
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(if (enabled) 0xFFFF7A18.toInt() else 0xFF777D87.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF303641.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
        }
        addView(glyph)
        addView(TextView(context).apply {
            text = label
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFFD6DCE5.toInt())
            setPadding(0, dp(6), 0, 0)
        })
        if (enabled && onClick != null) setOnClickListener { onClick() }
    }

    private fun settingStatusRow(icon: String, label: String) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        addView(TextView(context).apply {
            text = icon
            textSize = 23f
            setTextColor(0xFF9BA4B0.toInt())
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(48))
        })
        addView(TextView(context).apply {
            text = label
            textSize = 16f
            setTextColor(0xFFE4E7EB.toInt())
            setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        addView(TextView(context).apply {
            text = "✓"
            textSize = 24f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFFFFA24D.toInt())
            background = rounded(0xFF3A2B20.toInt(), 14)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        })
    }

    private fun volumeStepper(label: String, valueView: TextView, onChange: (Float) -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(5), dp(10), dp(5))
        background = rounded(0xFF242830.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) }
        addView(TextView(context).apply {
            text = label
            setTextColor(0xFFF0F2F6.toInt())
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        addView(actionText("−", 22f).apply {
            background = rounded(0xFF343C49.toInt(), 10)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(6) }
            setOnClickListener { onChange(-0.05f) }
        })
        valueView.apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        addView(valueView, LinearLayout.LayoutParams(dp(48), dp(42)))
        addView(actionText("+", 22f).apply {
            background = rounded(0xFF343C49.toInt(), 10)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(6) }
            setOnClickListener { onChange(0.05f) }
        })
    }

    private fun infoCard(title: String, description: String) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = rounded(0xFF242830.toInt(), 12)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) }
        addView(TextView(context).apply {
            text = title
            setTextColor(0xFFF0F2F6.toInt())
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        addView(TextView(context).apply {
            text = description
            setTextColor(0xFFB8C0CC.toInt())
            textSize = 11f
            setPadding(0, dp(3), 0, 0)
        })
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
