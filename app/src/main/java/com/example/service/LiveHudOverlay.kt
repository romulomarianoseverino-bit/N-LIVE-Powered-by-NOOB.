package com.example.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.content.Context.INPUT_METHOD_SERVICE
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.local.ChatMessageEntity
import kotlin.math.abs

/**
 * Compact live HUD. The status chip and chat use independent overlay windows,
 * so only visible controls receive touches and the game remains touchable elsewhere.
 */
class LiveHudOverlay(
    context: Context,
    private val onSendMessage: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val hudRoot = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = panelBackground(0xE8171B22.toInt(), 0xFF59616D.toInt(), 22)
    }
    // Chat compacto: mantém o padrão antigo, sem cartão grande nem cabeçalho.
    // A lista continua rolável para permitir consultar todo o histórico recebido.
    private val chatRoot = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, 0)
        background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        isClickable = false
    }
    private val chatHeader = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val liveDot = TextView(context).apply {
        text = "●"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD45B62.toInt()); gravity = Gravity.CENTER
    }
    private val liveText = TextView(context).apply {
        text = "AO VIVO"; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFE7EAF0.toInt()); setPadding(dp(3), 0, dp(8), 0)
    }
    private val viewerIcon = ImageView(context).apply {
        setImageResource(android.R.drawable.ic_menu_myplaces); setColorFilter(0xFFB9C0CA.toInt())
        contentDescription = "Espectadores simultâneos"
        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8); marginEnd = dp(4) }
    }
    private val viewerText = TextView(context).apply {
        text = "—"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
    }
    private val chatToggle = TextView(context).apply {
        text = "CHAT"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFE5E9EF.toInt()); gravity = Gravity.CENTER
        setPadding(dp(9), dp(6), dp(9), dp(6))
        background = panelBackground(0xFF303743.toInt(), 0xFF59616D.toInt(), 18)
        contentDescription = "Abrir ou fechar chat"
    }
    private val chatTitle = TextView(context).apply {
        text = "CHAT AO VIVO  ·  MOVER"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD0D6DF.toInt()); setPadding(0, 0, 0, dp(7))
    }
    private val closeChat = TextView(context).apply {
        text = "⌄"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        contentDescription = "Recolher chat"
    }
    private val messagesBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isFocusable = false
    }
    private val messagesScroll = android.widget.ScrollView(context).apply {
        isFillViewport = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isVerticalScrollBarEnabled = true
        layoutParams = LinearLayout.LayoutParams(-2, dp(108))
        addView(messagesBox, FrameLayout.LayoutParams(-1, -2))
    }
    private val emptyChatText = TextView(context).apply {
        text = "Aguardando mensagens do chat..."; textSize = 13f
        setTextColor(0xFFD9DEE7.toInt()); setPadding(0, dp(3), 0, dp(3))
    }
    private val composer = EditText(context).apply {
        hint = "Comentar na live…"; textSize = 14f; maxLines = 3; setTextColor(Color.WHITE)
        setHintTextColor(0xFFADB5C2.toInt()); setPadding(dp(9), dp(7), dp(9), dp(7))
        background = panelBackground(0xFF252C38.toInt(), 0xFF626C7B.toInt(), 10)
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
    }
    private val sendButton = TextView(context).apply {
        text = "ENVIAR"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(dp(10), dp(8), dp(10), dp(8))
        background = panelBackground(0xFF394352.toInt(), 0xFF657080.toInt(), 18)
    }
    private val hudParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START; x = dp(40); y = dp(12); title = "N LIVE status HUD"
    }
    private val chatParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        // Mensagens aparecem na parte inferior da tela, separadas da faixa AO VIVO.
        // A margem inferior mantém o chat acima da área dos ícones do launcher.
        gravity = Gravity.BOTTOM or Gravity.START; x = dp(8); y = dp(150); title = "N LIVE live chat"
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    }
    private var attached = false
    private var chatVisible = true
    private val composerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }
    private var live = false
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0

    init {
        hudRoot.addView(liveDot)
        hudRoot.addView(liveText)
        hudRoot.addView(viewerIcon)
        hudRoot.addView(viewerText)
        hudRoot.addView(chatToggle, LinearLayout.LayoutParams(-2, dp(30)).apply { marginStart = dp(10) })
        chatHeader.addView(chatTitle, LinearLayout.LayoutParams(0, -2, 1f))
        chatHeader.addView(closeChat, LinearLayout.LayoutParams(dp(34), dp(30)))
        // Apenas as mensagens ficam visíveis; sem título/cartão que aumente o HUD.
        chatRoot.addView(messagesScroll, LinearLayout.LayoutParams(-2, dp(108)))
        composerRow.addView(composer, LinearLayout.LayoutParams(0, -2, 1f))
        composerRow.addView(sendButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(7) })
        chatRoot.addView(composerRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        chatToggle.setOnClickListener {
            setChatVisible(!chatVisible)
        }
        // A lista agora rola livremente; o cabeçalho CHAT AO VIVO continua sendo
        // a alça para mover a janela, sem bloquear a rolagem das mensagens.
        closeChat.setOnClickListener { setChatVisible(false) }
        sendButton.setOnClickListener { sendCurrentMessage() }
        composer.setOnClickListener { setComposerFocus(true) }
        composer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { sendCurrentMessage(); true } else false
        }
        listOf(liveDot, liveText, viewerIcon, viewerText).forEach { dragHandle ->
            dragHandle.setOnTouchListener { _, event -> handleDrag(event, hudParams, hudRoot) }
        }
    }

    fun show() {
        try {
            if (hudRoot.parent == null) windowManager.addView(hudRoot, hudParams)
            if (chatRoot.parent == null) windowManager.addView(chatRoot, chatParams)
            attached = hudRoot.isAttachedToWindow && chatRoot.isAttachedToWindow
        } catch (error: RuntimeException) {
            com.example.diagnostics.StartupFailureRecorder.recordException(
                "LIVE_HUD_ATTACH_FAILED",
                "Falha ao anexar a faixa AO VIVO ou o painel de chat",
                error
            )
            runCatching { if (chatRoot.parent != null) windowManager.removeViewImmediate(chatRoot) }
            runCatching { if (hudRoot.parent != null) windowManager.removeViewImmediate(hudRoot) }
            attached = false
            throw error
        }
    }

    /** Repairs partial HUD attachment without changing the live stream. */
    fun repairSafely(): Boolean = runCatching {
        show()
        attached
    }.onFailure {
        com.example.diagnostics.StartupFailureRecorder.recordException(
            "LIVE_HUD_AUTO_REPAIR_FAILED",
            "Falha ao recuperar a faixa AO VIVO e o painel de chat",
            it
        )
    }.getOrDefault(false)

    fun update(viewers: Int?, messages: List<ChatMessageEntity>, isLive: Boolean) {
        live = isLive
        hudRoot.visibility = if (isLive) View.VISIBLE else View.GONE
        viewerText.text = viewers?.toString() ?: "—"
        chatRoot.visibility = if (isLive && chatVisible) View.VISIBLE else View.GONE
        messagesBox.removeAllViews()
        // A consulta local já fornece até 300 mensagens; exibe a lista completa
        // em ordem cronológica dentro da área rolável do HUD.
        val recent = messages.asReversed()
        if (recent.isEmpty()) messagesBox.addView(emptyChatText)
        recent.forEach { message ->
            val line = TextView(appContext).apply {
                text = android.text.SpannableStringBuilder().apply {
                    val authorStart = length
                    append("@")
                    append(message.authorName.trim().trimStart('@'))
                    setSpan(android.text.style.ForegroundColorSpan(0xFFFFB45C.toInt()), authorStart, length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), authorStart, length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(": "); append(message.text)
                }
                textSize = 13f; setTextColor(0xFFF1F4F8.toInt())
                maxLines = 2; setPadding(dp(4), dp(2), dp(4), dp(2))
                background = panelBackground(0xA8171B22.toInt(), 0x0059616D, 8)
            }
            messagesBox.addView(line, LinearLayout.LayoutParams(-2, -2))
        }
        messagesScroll.post { messagesScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun hide() {
        hideKeyboard()
        runCatching { if (chatRoot.parent != null) windowManager.removeViewImmediate(chatRoot) }
        runCatching { if (hudRoot.parent != null) windowManager.removeViewImmediate(hudRoot) }
        attached = false
    }

    private fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        composerRow.visibility = if (visible) View.VISIBLE else View.GONE
        chatToggle.text = if (visible) "FECHAR CHAT" else "CHAT"
        if (!visible) {
            composerRow.visibility = View.GONE
            composer.clearFocus()
            setComposerFocus(false)
        }
        if (attached) chatRoot.visibility = if (live && visible) View.VISIBLE else View.GONE
    }

    private fun openComposer() {
        composerRow.visibility = View.VISIBLE
        setComposerFocus(true)
    }

    private fun sendCurrentMessage() {
        val message = composer.text?.toString()?.trim().orEmpty()
        if (message.isBlank()) return
        onSendMessage(message)
        composer.text?.clear()
        composer.clearFocus()
        setComposerFocus(false)
    }

    private fun setComposerFocus(focus: Boolean) {
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        chatParams.flags = if (focus) flags else flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { windowManager.updateViewLayout(chatRoot, chatParams) }
        if (focus) {
            composer.requestFocus()
            composer.post { (appContext.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(composer, InputMethodManager.SHOW_IMPLICIT) }
        } else hideKeyboard()
    }

    private fun hideKeyboard() {
        runCatching { (appContext.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(composer.windowToken, 0) }
    }

    private fun handleDrag(event: MotionEvent, params: WindowManager.LayoutParams, view: View): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                downRawX = event.rawX
                downRawY = event.rawY
                startX = params.x
                startY = params.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - downRawX).toInt()
                val dy = (event.rawY - downRawY).toInt()
                if (abs(dx) + abs(dy) > dp(5)) dragging = true
                if (dragging) {
                    val metrics = appContext.resources.displayMetrics
                    val maxX = (metrics.widthPixels - view.width).coerceAtLeast(0)
                    val maxY = (metrics.heightPixels - view.height).coerceAtLeast(0)
                    params.x = (startX + dx).coerceIn(0, maxX)
                    params.y = (startY + dy).coerceIn(0, maxY)
                    runCatching { windowManager.updateViewLayout(view, params) }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val metrics = appContext.resources.displayMetrics
                val maxX = (metrics.widthPixels - view.width).coerceAtLeast(0)
                val maxY = (metrics.heightPixels - view.height).coerceAtLeast(0)
                params.x = params.x.coerceIn(0, maxX)
                params.y = params.y.coerceIn(0, maxY)
                runCatching { windowManager.updateViewLayout(view, params) }
                return true
            }
        }
        return true
    }

    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    private fun panelBackground(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }
    private fun pillBackground(color: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(20).toFloat()
    }
    private fun dp(value: Int): Int = (value * appContext.resources.displayMetrics.density).toInt()
}