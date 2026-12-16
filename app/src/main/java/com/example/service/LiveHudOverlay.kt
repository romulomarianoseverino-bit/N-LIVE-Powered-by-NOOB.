package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
import android.widget.ScrollView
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
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2), dp(2), dp(2), dp(2))
        // Reference layout: transparent status row, not a large dark capsule.
        background = null
    }
    private val chatRoot = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, 0)
        // Painel compacto, ancorado diretamente acima do controle flutuante.
        background = panelBackground(0xE51B2029.toInt(), 0xFF596273.toInt(), 12)
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }
    private val liveDot = TextView(context).apply {
        text = "●"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD45B62.toInt()); gravity = Gravity.CENTER
    }
    private val liveText = TextView(context).apply {
        text = "AO VIVO"; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFE7EAF0.toInt()); setPadding(dp(3), 0, dp(8), 0)
    }
    private val viewerIcon = object : View(context) {
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * resources.displayMetrics.density
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = resources.displayMetrics.density
            canvas.drawCircle(12f * d, 7f * d, 4.2f * d, iconPaint)
            canvas.drawCircle(19f * d, 9f * d, 3.2f * d, iconPaint)
            canvas.drawRoundRect(RectF(3f * d, 14f * d, 21f * d, 25f * d), 7f * d, 7f * d, iconPaint)
            canvas.drawArc(RectF(15f * d, 15f * d, 26f * d, 25f * d), 185f, 170f, false, iconPaint)
        }
        init {
            contentDescription = "Pessoas assistindo simultaneamente"
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                marginStart = dp(8)
                marginEnd = dp(3)
            }
        }
    }
    private val viewerText = TextView(context).apply {
        text = "0"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
    }
    private val chatToggle = object : View(context) {
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE
            strokeWidth = 1.8f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = resources.displayMetrics.density
            // Controle compacto como na captura: balão à esquerda e seta à direita.
            val bubble = RectF(5f*d, 7f*d, 25f*d, 24f*d)
            canvas.drawRoundRect(bubble, 3f*d, 3f*d, iconPaint)
            val tail = android.graphics.Path().apply {
                moveTo(10f*d, 24f*d); lineTo(8f*d, 29f*d); lineTo(16f*d, 24f*d)
            }
            canvas.drawPath(tail, iconPaint)
            if (chatVisible) {
                canvas.drawLine(43f*d, 8f*d, 35f*d, 16f*d, iconPaint)
                canvas.drawLine(35f*d, 16f*d, 43f*d, 24f*d, iconPaint)
            } else {
                canvas.drawLine(35f*d, 8f*d, 43f*d, 16f*d, iconPaint)
                canvas.drawLine(43f*d, 16f*d, 35f*d, 24f*d, iconPaint)
            }
        }
        init {
            background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(0xB8202530.toInt())
            }
            contentDescription = "Abrir ou fechar chat"
            layoutParams = FrameLayout.LayoutParams(dp(48), dp(32))
        }
    }
    private val chatTitle = TextView(context).apply {
        text = "CHAT"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD0D6DF.toInt()); setPadding(0, 0, 0, dp(3))
    }
    private val messagesBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val messagesScroll = ScrollView(context).apply {
        isFillViewport = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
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
        text = "➤"; textSize = 21f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF394352.toInt())
        }
        contentDescription = "Enviar mensagem"
        isClickable = true
        isFocusable = true
    }
    private val composerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(7), 0, 0)
    }
    private val chatHeader = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val hudParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(12); title = "N LIVE status HUD"
    }
    private val chatButtonParams = overlayParams(dp(48), dp(32)).apply {
        gravity = Gravity.BOTTOM or Gravity.START; x = dp(12); y = dp(72); title = "N LIVE chat button"
    }
    private val chatParams = overlayParams(minOf((context.resources.displayMetrics.widthPixels * 0.68f).toInt(), dp(280)).coerceAtLeast(dp(180)), WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.BOTTOM or Gravity.START; x = dp(12); y = dp(112); title = "N LIVE live chat"
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    }
    private var attached = false
    private var chatVisible = false
    private var live = false
    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var lastRenderedMessagesKey: String? = null

    init {
        hudRoot.addView(liveDot)
        hudRoot.addView(liveText)
        hudRoot.addView(viewerIcon)
        hudRoot.addView(viewerText)
        messagesScroll.addView(messagesBox, FrameLayout.LayoutParams(-1, -2))
        chatHeader.addView(chatTitle, LinearLayout.LayoutParams(-1, dp(26)))
        composerRow.addView(composer, LinearLayout.LayoutParams(0, dp(40), 1f))
        composerRow.addView(sendButton, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            marginStart = dp(7)
        })
        chatRoot.addView(chatHeader, LinearLayout.LayoutParams(-1, dp(28)))
        chatRoot.addView(messagesScroll, LinearLayout.LayoutParams(-1, dp(72)))
        chatRoot.addView(composerRow, LinearLayout.LayoutParams(-1, -2))
        chatRoot.visibility = View.GONE
        chatToggle.setOnTouchListener { view, event -> handleChatButtonTouch(view, event) }
        sendButton.setOnClickListener { sendCurrentMessage() }
        composer.setOnClickListener { setComposerFocus(true) }
        composer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { sendCurrentMessage(); true } else false
        }
        chatTitle.setOnTouchListener { _, event -> handleDrag(event, chatParams, chatRoot) }
        listOf(liveDot, liveText, viewerIcon, viewerText).forEach { dragHandle ->
            dragHandle.setOnTouchListener { _, event -> handleDrag(event, hudParams, hudRoot) }
        }
    }

    fun show() {
        try {
            if (hudRoot.parent == null) windowManager.addView(hudRoot, hudParams)
            if (chatToggle.parent == null) windowManager.addView(chatToggle, chatButtonParams)
            if (chatRoot.parent == null) windowManager.addView(chatRoot, chatParams)
            attached = hudRoot.isAttachedToWindow && chatToggle.isAttachedToWindow && chatRoot.isAttachedToWindow
        } catch (error: RuntimeException) {
            com.example.diagnostics.StartupFailureRecorder.recordException(
                "LIVE_HUD_ATTACH_FAILED",
                "Falha ao anexar a faixa AO VIVO ou o painel de chat",
                error
            )
            runCatching { if (chatRoot.parent != null) windowManager.removeViewImmediate(chatRoot) }
            runCatching { if (chatToggle.parent != null) windowManager.removeViewImmediate(chatToggle) }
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
        viewerText.text = (viewers ?: 0).toString()
        chatToggle.visibility = if (isLive) View.VISIBLE else View.GONE
        chatRoot.visibility = if (isLive && chatVisible) View.VISIBLE else View.GONE
        val recent = messages.take(3).asReversed()
        val renderKey = recent.joinToString("|") { "${it.id}:${it.authorName}:${it.text}" }
        if (renderKey == lastRenderedMessagesKey) return
        lastRenderedMessagesKey = renderKey
        messagesBox.removeAllViews()
        if (recent.isEmpty()) {
            // Keep the chat visibly present while waiting for approved YouTube messages.
            emptyChatText.visibility = View.VISIBLE
            messagesBox.addView(emptyChatText, LinearLayout.LayoutParams(-1, -2))
        } else {
            emptyChatText.visibility = View.GONE
            recent.forEach { message ->
                val line = TextView(appContext).apply {
                    text = android.text.SpannableStringBuilder().apply {
                        append(message.authorName, android.text.style.StyleSpan(Typeface.BOLD), 0)
                        append(": "); append(message.text)
                    }
                    textSize = 11f; setTextColor(0xFFF1F4F8.toInt())
                    maxLines = 2; setPadding(0, dp(1), 0, dp(1))
                    background = null
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
                }
                messagesBox.addView(line)
            }
            messagesScroll.post { messagesScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    fun hide() {
        hideKeyboard()
        runCatching { if (chatRoot.parent != null) windowManager.removeViewImmediate(chatRoot) }
        runCatching { if (chatToggle.parent != null) windowManager.removeViewImmediate(chatToggle) }
        runCatching { if (hudRoot.parent != null) windowManager.removeViewImmediate(hudRoot) }
        attached = false
    }

    private fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        if (!visible) {
            composer.clearFocus()
            setComposerFocus(false)
        }
        syncChatPanelPosition()
        if (attached) {
            chatRoot.visibility = if (live && visible) View.VISIBLE else View.GONE
            runCatching { windowManager.updateViewLayout(chatRoot, chatParams) }
        }
        chatToggle.contentDescription = if (visible) "Fechar chat" else "Abrir chat"
        chatToggle.invalidate()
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
        if (chatRoot.parent != null) runCatching { windowManager.updateViewLayout(chatRoot, chatParams) }
        if (focus) {
            composer.requestFocus()
            composer.post { (appContext.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(composer, InputMethodManager.SHOW_IMPLICIT) }
        } else hideKeyboard()
    }

    private fun hideKeyboard() {
        runCatching { (appContext.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(composer.windowToken, 0) }
    }

    // O botão do chat pode ser arrastado como a bolinha, sem confundir arraste com toque.
    private var chatButtonDragging = false
    private var chatButtonDownX = 0f
    private var chatButtonDownY = 0f
    private var chatButtonStartX = 0
    private var chatButtonStartY = 0

    private fun handleChatButtonTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                chatButtonDragging = false
                chatButtonDownX = event.rawX
                chatButtonDownY = event.rawY
                chatButtonStartX = chatButtonParams.x
                chatButtonStartY = chatButtonParams.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - chatButtonDownX).toInt()
                val dy = (event.rawY - chatButtonDownY).toInt()
                if (!chatButtonDragging && (abs(dx) > dp(5) || abs(dy) > dp(5))) {
                    chatButtonDragging = true
                }
                if (chatButtonDragging) {
                    val metrics = appContext.resources.displayMetrics
                    val maxX = (metrics.widthPixels - view.width).coerceAtLeast(0)
                    val maxY = (metrics.heightPixels - view.height).coerceAtLeast(0)
                    chatButtonParams.x = (chatButtonStartX + dx).coerceIn(0, maxX)
                    chatButtonParams.y = (chatButtonStartY - dy).coerceIn(0, maxY)
                    syncChatPanelPosition()
                    runCatching { windowManager.updateViewLayout(view, chatButtonParams) }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (chatButtonDragging) {
                    val metrics = appContext.resources.displayMetrics
                    val maxX = (metrics.widthPixels - view.width).coerceAtLeast(0)
                    val maxY = (metrics.heightPixels - view.height).coerceAtLeast(0)
                    chatButtonParams.x = chatButtonParams.x.coerceIn(0, maxX)
                    chatButtonParams.y = chatButtonParams.y.coerceIn(0, maxY)
                    val distances = listOf(
                        chatButtonParams.x,
                        maxX - chatButtonParams.x,
                        chatButtonParams.y,
                        maxY - chatButtonParams.y
                    )
                    when (distances.indices.minByOrNull { distances[it] } ?: 0) {
                        0 -> chatButtonParams.x = 0
                        1 -> chatButtonParams.x = maxX
                        2 -> chatButtonParams.y = 0
                        else -> chatButtonParams.y = maxY
                    }
                    syncChatPanelPosition()
                    runCatching { windowManager.updateViewLayout(view, chatButtonParams) }
                    chatButtonDragging = false
                } else {
                    view.performClick()
                    setChatVisible(!chatVisible)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                chatButtonDragging = false
                return true
            }
        }
        return true
    }

    private fun syncChatPanelPosition() {
        // WindowManager usa deslocamento a partir da borda inferior neste overlay.
        chatParams.x = chatButtonParams.x
        // Keep the panel directly above the button at every screen edge.
        chatParams.y = chatButtonParams.y + chatButtonParams.height + dp(8)
        if (chatRoot.parent != null) {
            runCatching { windowManager.updateViewLayout(chatRoot, chatParams) }
        }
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
                if (event.actionMasked == MotionEvent.ACTION_UP && dragging) {
                    val distances = listOf(params.x, maxX - params.x, params.y, maxY - params.y)
                    when (distances.indices.minByOrNull { distances[it] } ?: 0) {
                        0 -> params.x = 0
                        1 -> params.x = maxX
                        2 -> params.y = 0
                        else -> params.y = maxY
                    }
                }
                dragging = false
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
