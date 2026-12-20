package com.example.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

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
    private val bubbleSize = dp(52)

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
    private val sideMiddleRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val sideCenterRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val sideBottomRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val sideStopRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val sidePrintRow = LinearLayout(context).apply {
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
        // Compact N LIVE bubble with the orange/red channel ring.
        // Padding keeps the logo/fallback content inside the ring instead of covering it.
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                0xFFFF861F.toInt(),
                0xFFFF3D68.toInt(),
                0xFFB34CFF.toInt()
            )
        ).apply {
            shape = GradientDrawable.OVAL
        }
        clipToOutline = true
        contentDescription = "Abrir controles do N LIVE"
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(bubbleSize, bubbleSize)
    }

    private val fallbackLabel = TextView(context).apply {
        text = "N"
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF252B35.toInt())
        }
        clipToOutline = true
        setTextColor(Color.WHITE)
        textSize = 21f
        gravity = Gravity.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        layoutParams = FrameLayout.LayoutParams(-1, -1)
    }

    private val logoView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF252B35.toInt())
        }
        clipToOutline = true
        visibility = View.GONE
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

    private val bubbleStopButton = TextView(context).apply {
        text = "■"
        textSize = 8f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFFF4351.toInt())
        }
        contentDescription = "Encerrar transmissão"
        visibility = View.GONE
        layoutParams = FrameLayout.LayoutParams(dp(17), dp(17), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(1)
            marginEnd = dp(1)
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
    private val quickPrintButton = quickCircleButton("▣", "Captura de tela")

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
    private enum class DockEdge { LEFT, RIGHT, TOP, BOTTOM }
    private var dockEdge = DockEdge.LEFT
    private var liveStartedAtElapsed: Long? = null
    private var recordingStartedAtElapsed: Long? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (!attached) return
            refresh()
            handler.postDelayed(this, 1_000L)
        }
    }

    init {
        profileBubble.addView(fallbackLabel)
        profileBubble.addView(logoView)
        profileBubble.addView(timerLabel)
        profileBubble.addView(bubbleStopButton)

        // The closed state is only the circular channel avatar. The elapsed timer
        // is rendered inside that circle; no label or timer sits beside it.
        toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
        root.addView(toolbar)
        root.addView(panel)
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
        // Escova removida: substituída pela ação de captura de tela.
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
        controlsCard.addView(settingToggleRow("♧", "Público", true))
        controlsCard.addView(settingToggleRow("▢", "Comentários", true))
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
        toolbar.setOnClickListener {
            if (page == Page.CLOSED) showPage(Page.MAIN) else showPage(Page.CLOSED)
        }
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
        quickStopButton.setOnClickListener { onStopLive() }
        quickPrintButton.setOnClickListener { Toast.makeText(context, "Captura de tela ainda não está conectada ao serviço de captura.", Toast.LENGTH_LONG).show() }
        // A chave/ferramentas é o único atalho de configurações no conjunto flutuante.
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
        loadSavedLogo()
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

    private fun showPage(next: Page) {
        val previousPage = page
        com.example.diagnostics.StartupFailureRecorder.stage("floating_ui_page_open_requested page=$next")
        try {
            page = next
            panel.visibility = View.GONE
            settingsScroll.visibility = if (page == Page.SETTINGS) View.VISIBLE else View.GONE
            toolbar.removeAllViews()
            expandedTopRow.removeAllViews()
            expandedBottomRow.removeAllViews()
            sideMiddleRow.removeAllViews()
            sideCenterRow.removeAllViews()
            sideBottomRow.removeAllViews()
            sideStopRow.removeAllViews()
            sidePrintRow.removeAllViews()
            if (page == Page.CLOSED) {
                toolbar.orientation = LinearLayout.VERTICAL
                toolbar.background = null
                toolbar.setPadding(0, 0, 0, 0)
                expandedBottomRow.visibility = View.GONE
                sideMiddleRow.visibility = View.GONE
                sideCenterRow.visibility = View.GONE
                sideBottomRow.visibility = View.GONE
                sideStopRow.visibility = View.GONE
                sidePrintRow.visibility = View.GONE
                toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
            } else if (page == Page.MAIN) {
                toolbar.background = null
                toolbar.setPadding(dp(3), dp(3), dp(3), dp(3))
                val actionSize = dp(42)
                fun addAction(row: LinearLayout, button: View) {
                    row.addView(button, LinearLayout.LayoutParams(actionSize, actionSize).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
                fun addSpacer(row: LinearLayout) {
                    row.addView(View(context), LinearLayout.LayoutParams(actionSize, actionSize).apply {
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
                toolbar.orientation = LinearLayout.VERTICAL
                if (dockEdge == DockEdge.LEFT || dockEdge == DockEdge.RIGHT) {
                    // Nas laterais e nos cantos, reproduz o arranjo em cruz da
                    // referência: pausa acima à esquerda, ferramentas acima à
                    // direita, avatar no centro e parar/print na linha inferior.
                    expandedTopRow.visibility = View.GONE
                    expandedBottomRow.visibility = View.GONE
                    sideMiddleRow.visibility = View.VISIBLE
                    sideCenterRow.visibility = View.VISIBLE
                    sideBottomRow.visibility = View.VISIBLE
                    sideStopRow.visibility = View.VISIBLE
                    sidePrintRow.visibility = View.VISIBLE

                    // Reproduz a posição escalonada da referência: pausa à esquerda,
                    // ferramentas à direita, avatar à esquerda, parar à direita e
                    // captura à esquerda. Mantém os mesmos botões, tamanho e ações.
                    addAction(sideMiddleRow, quickPauseButton)
                    addSpacer(sideMiddleRow)

                    addSpacer(sideCenterRow)
                    addAction(sideCenterRow, quickToolsButton)

                    addAction(sideBottomRow, profileBubble)
                    addSpacer(sideBottomRow)

                    addSpacer(sideStopRow)
                    addAction(sideStopRow, quickStopButton)

                    addAction(sidePrintRow, quickPrintButton)
                    addSpacer(sidePrintRow)

                    toolbar.addView(sideMiddleRow)
                    toolbar.addView(sideCenterRow)
                    toolbar.addView(sideBottomRow)
                    toolbar.addView(sideStopRow)
                    toolbar.addView(sidePrintRow)
                } else {
                    // Na borda superior/inferior, mantém a composição horizontal
                    // aprovada: pausa, avatar e ferramentas; parar e print abaixo.
                    expandedTopRow.visibility = View.VISIBLE
                    expandedBottomRow.visibility = View.VISIBLE
                    sideMiddleRow.visibility = View.GONE
                    sideCenterRow.visibility = View.GONE
                    sideBottomRow.visibility = View.GONE
                    sideStopRow.visibility = View.GONE
                    sidePrintRow.visibility = View.GONE
                    addAction(expandedTopRow, quickPauseButton)
                    addAction(expandedTopRow, profileBubble)
                    addAction(expandedTopRow, quickToolsButton)
                    addAction(expandedBottomRow, quickStopButton)
                    addAction(expandedBottomRow, quickPrintButton)
                    toolbar.addView(expandedTopRow)
                    toolbar.addView(expandedBottomRow)
                }
            } else {
                toolbar.orientation = LinearLayout.VERTICAL
                toolbar.background = null
                toolbar.setPadding(0, 0, 0, 0)
                expandedTopRow.visibility = View.GONE
                expandedBottomRow.visibility = View.GONE
                sideMiddleRow.visibility = View.GONE
                sideCenterRow.visibility = View.GONE
                sideBottomRow.visibility = View.GONE
                sideStopRow.visibility = View.GONE
                sidePrintRow.visibility = View.GONE
                toolbar.addView(profileBubble, LinearLayout.LayoutParams(bubbleSize, bubbleSize))
            }
            if (attached) root.post { keepWindowOnScreen() }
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
                sideStopRow.visibility = View.GONE
                sidePrintRow.visibility = View.GONE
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

    private fun settingToggleRow(icon: String, label: String, initiallyEnabled: Boolean) =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
            addView(TextView(context).apply {
                text = icon
                textSize = 19f
                setTextColor(0xFF9BA4B0.toInt())
            })
            addView(TextView(context).apply {
                text = label
                textSize = 14f
                setTextColor(0xFFE4E7EB.toInt())
                setPadding(dp(10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, dp(36), 1f))
            val toggle = TextView(context).apply {
                text = if (initiallyEnabled) "✓" else "○"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFA04A.toInt())
                background = rounded(0xFF3B3028.toInt(), 8)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(30))
            }
            toggle.setOnClickListener {
                val enabled = toggle.text != "✓"
                toggle.text = if (enabled) "✓" else "○"
            }
            addView(toggle)
        }

    private fun toggleLocalRecordingPause() {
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
        val connecting = connectingProvider()
        val livePaused = livePausedProvider()
        val canPauseLive = canPauseLiveProvider()
        val now = SystemClock.elapsedRealtime()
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
        // Encerrar fica como botão próprio no conjunto expandido, nunca sobre a logo.
        bubbleStopButton.visibility = View.GONE
        quickStopButton.isEnabled = streaming || connecting
        quickStopButton.alpha = if (quickStopButton.isEnabled) 1f else 0.45f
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
    private var bubbleStopTap = false
    private var bubbleDragging = false

    private fun handleBubbleTouch(view: View, event: MotionEvent): Boolean {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownX = event.rawX
                dragDownY = event.rawY
                dragInitialX = params.x
                dragInitialY = params.y
                bubbleMoved = false
                bubbleDragging = false
                bubbleStopTap = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - dragDownX).toInt()
                val dy = (event.rawY - dragDownY).toInt()
                if (!bubbleMoved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                    bubbleMoved = true
                }
                if (bubbleMoved) {
                    bubbleDragging = true
                    bubbleStopTap = false
                    params.x = dragInitialX + dx
                    params.y = dragInitialY + dy
                    keepWindowOnScreen()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (bubbleMoved) {
                    bubbleDragging = false
                    dockBubbleToNearestEdge()
                } else if (bubbleStopTap) {
                    onStopLive()
                    refresh()
                } else {
                    view.performClick()
                    // Tap on the avatar toggles the quick controls only.
                    // It never invokes pause/stop or changes the live session.
                    when (page) {
                        Page.CLOSED -> showPage(Page.MAIN)
                        Page.MAIN -> showPage(Page.CLOSED)
                        Page.SETTINGS -> showPage(Page.CLOSED)
                    }
                }
                bubbleDragging = false
                bubbleStopTap = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                bubbleDragging = false
                if (bubbleMoved) dockBubbleToNearestEdge()
                return true
            }
        }
        return true
    }

    private fun dockBubbleToNearestEdge() {
        if (!attached || page != Page.CLOSED) return
        val metrics = context.resources.displayMetrics
        val maxX = (metrics.widthPixels - bubbleSize).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - bubbleSize).coerceAtLeast(0)
        val centerX = params.x + bubbleSize / 2
        val centerY = params.y + bubbleSize / 2
        val distances = mapOf(
            DockEdge.LEFT to centerX,
            DockEdge.RIGHT to metrics.widthPixels - centerX,
            DockEdge.TOP to centerY,
            DockEdge.BOTTOM to metrics.heightPixels - centerY
        )
        dockEdge = distances.minByOrNull { it.value }?.key ?: DockEdge.LEFT
        when (dockEdge) {
            DockEdge.LEFT -> params.x = 0
            DockEdge.RIGHT -> params.x = maxX
            DockEdge.TOP -> params.y = 0
            DockEdge.BOTTOM -> params.y = maxY
        }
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
        // While the finger is moving, clamp only to the screen. Applying the
        // previous dock edge here snaps the bubble back and makes dragging impossible.
        if (!bubbleDragging) {
            when (dockEdge) {
                DockEdge.LEFT -> params.x = 0
                DockEdge.RIGHT -> params.x = maxX
                DockEdge.TOP -> {
                    params.x = if (page == Page.MAIN) ((metrics.widthPixels - root.width) / 2).coerceAtLeast(0) else params.x.coerceIn(0, maxX)
                    params.y = 0
                }
                DockEdge.BOTTOM -> {
                    params.x = if (page == Page.MAIN) ((metrics.widthPixels - root.width) / 2).coerceAtLeast(0) else params.x.coerceIn(0, maxX)
                    params.y = maxY
                }
            }
        }
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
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
