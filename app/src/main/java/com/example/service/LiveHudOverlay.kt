package com.example.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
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
        setPadding(dp(7), dp(4), dp(7), dp(4))
        background = panelBackground(0xD9171B22.toInt(), 0x9959616D.toInt(), 18)
    }
    private val chatRoot = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(5), dp(6), dp(5))
        background = panelBackground(0xF2181D27.toInt(), 0xFF535B68.toInt(), 16)
    }

    private val alertRoot = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = panelBackground(0xF2292028.toInt(), 0xFFFF8A36.toInt(), 16)
        visibility = View.GONE
        elevation = dp(8).toFloat()
    }
    private val alertTitle = TextView(context).apply {
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFFFB36B.toInt())
        maxLines = 1
    }
    private val alertBody = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.WHITE)
        maxLines = 3
    }
    private val alertHandler = Handler(Looper.getMainLooper())
    private val hideAlertRunnable = Runnable {
        alertRoot.visibility = View.GONE
    }
    private val liveDot = TextView(context).apply {
        text = "●"; textSize = 9f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD45B62.toInt()); gravity = Gravity.CENTER
    }
    private val liveText = TextView(context).apply {
        text = "AO VIVO"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFE7EAF0.toInt()); setPadding(dp(2), 0, dp(4), 0)
    }
    private val viewerIcon = ImageView(context).apply {
        setImageResource(android.R.drawable.ic_menu_myplaces); setColorFilter(0xFFB9C0CA.toInt())
        contentDescription = "Espectadores simultâneos"
        layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(4); marginEnd = dp(2) }
    }
    private val viewerText = TextView(context).apply {
        text = "—"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
    }
    private val chatToggle = TextView(context).apply {
        text = "FECHAR CHAT"; textSize = 9f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFE5E9EF.toInt()); gravity = Gravity.CENTER
        setPadding(dp(6), dp(4), dp(6), dp(4))
        background = panelBackground(0xFF303743.toInt(), 0xFF59616D.toInt(), 18)
        contentDescription = "Abrir ou fechar chat"
    }
    private val chatTitle = TextView(context).apply {
        text = "CHAT AO VIVO  ·  MOVER"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFD0D6DF.toInt()); setPadding(0, 0, 0, dp(5))
    }
    private val closeChat = TextView(context).apply {
        // Explicit close action, with a readable label instead of an easy-to-miss glyph.
        text = "FECHAR"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setTextColor(0xFFFFFFFF.toInt())
        setPadding(dp(8), 0, dp(8), 0)
        background = panelBackground(0xFF3A424E.toInt(), 0xFF7A8493.toInt(), 18)
        contentDescription = "Fechar painel do chat"
        isClickable = true
        isFocusable = true
        visibility = View.VISIBLE
    }
    private val messagesBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val emptyChatText = TextView(context).apply {
        text = "Aguardando mensagens do chat..."; textSize = 13f
        setTextColor(0xFFD9DEE7.toInt()); setPadding(0, dp(3), 0, dp(3))
    }
    private val composer = EditText(context).apply {
        hint = "Comentar…"; textSize = 12f; maxLines = 1; setSingleLine(true); setTextColor(Color.WHITE)
        setHintTextColor(0xFFADB5C2.toInt()); setPadding(dp(8), dp(6), dp(8), dp(6))
        background = panelBackground(0xFF252C38.toInt(), 0xFF626C7B.toInt(), 10)
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
    }
    private val sendButton = TextView(context).apply {
        text = "ENVIAR"; textSize = 10f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(dp(8), dp(7), dp(8), dp(7))
        background = panelBackground(0xFF394352.toInt(), 0xFF657080.toInt(), 18)
    }
    private val hudParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        // START gravity makes x an absolute left offset, matching handleDrag()'s
        // bounds calculation. The HUD is centered after its first visible layout.
        gravity = Gravity.TOP or Gravity.START; x = 0; y = dp(12); title = "N LIVE status HUD"
    }
    // XRecorder-inspired compact footprint: keep chat narrow so it does not cover gameplay.
    private val chatWidth = minOf((context.resources.displayMetrics.widthPixels * 0.54f).toInt(), dp(220)).coerceAtLeast(dp(176))
    private val chatParams = overlayParams(chatWidth, WindowManager.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(180); title = "N LIVE live chat"
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    }
    private val alertParams = overlayParams(
        minOf(context.resources.displayMetrics.widthPixels - dp(24), dp(320)),
        WindowManager.LayoutParams.WRAP_CONTENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = ((context.resources.displayMetrics.widthPixels -
            minOf(context.resources.displayMetrics.widthPixels - dp(24), dp(320))) / 2).coerceAtLeast(0)
        y = dp(72); title = "N LIVE live event alert"
    }
    private var attached = false
    private var chatVisible = true
    private var live = false
    private var hudPositionInitialized = false
    private var hudPositionPending = false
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
        hudRoot.addView(chatToggle, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) })
        alertRoot.addView(alertTitle)
        alertRoot.addView(alertBody)
        alertRoot.setOnTouchListener { _, event -> handleDrag(event, alertParams, alertRoot) }
        chatRoot.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(chatTitle, LinearLayout.LayoutParams(0, -2, 1f))
            addView(closeChat, LinearLayout.LayoutParams(dp(56), dp(28)).apply {
                marginStart = dp(8)
            })
        })
        val messagesScroll = android.widget.ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(messagesBox, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        chatRoot.addView(messagesScroll, LinearLayout.LayoutParams(-1, dp(72)))
        chatRoot.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(composer, LinearLayout.LayoutParams(0, -2, 1f))
            addView(sendButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(7) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        chatToggle.setOnClickListener { setChatVisible(!chatVisible) }
        closeChat.setOnClickListener { setChatVisible(false) }
        closeChat.visibility = View.VISIBLE
        sendButton.setOnClickListener { sendCurrentMessage() }
        composer.setOnClickListener { setComposerFocus(true) }
        composer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { sendCurrentMessage(); true } else false
        }
        chatTitle.setOnTouchListener { _, event -> handleDrag(event, chatParams, chatRoot) }
        // Keep the HUD independently draggable. Child labels are also drag handles,
        // because touches on child views do not always reach the parent listener.
        val hudDragTouch = View.OnTouchListener { _, event ->
            handleDrag(event, hudParams, hudRoot)
        }
        hudRoot.setOnTouchListener(hudDragTouch)
        listOf(liveDot, liveText, viewerIcon, viewerText).forEach {
            it.setOnTouchListener(hudDragTouch)
        }
    }

    private fun ensureWindowAttached(view: View, params: WindowManager.LayoutParams, failureCode: String, description: String): Boolean {
        if (view.isAttachedToWindow) return true
        return runCatching {
            if (view.parent != null) windowManager.removeViewImmediate(view)
            windowManager.addView(view, params)
            view.isAttachedToWindow
        }.onFailure {
            com.example.diagnostics.StartupFailureRecorder.recordException(failureCode, description, it)
        }.getOrDefault(false)
    }

    fun show() {
        // Keep the status HUD independent: a chat-window failure must never
        // remove the live indicator or affect the active stream.
        val hudAttached = ensureWindowAttached(
            hudRoot, hudParams, "LIVE_HUD_ATTACH_FAILED",
            "Falha ao anexar a faixa de status AO VIVO"
        )
        val chatAttached = ensureWindowAttached(
            chatRoot, chatParams, "LIVE_CHAT_ATTACH_FAILED",
            "Falha ao anexar o painel de chat"
        )
        attached = hudAttached
        if (!hudAttached) {
            throw IllegalStateException("Não foi possível anexar a faixa de status da live")
        }
        if (!chatAttached) {
            com.example.diagnostics.StartupFailureRecorder.stage("LIVE_CHAT_WINDOW_NOT_ATTACHED hud_preserved=true")
        }
        hudRoot.visibility = if (live) View.VISIBLE else View.GONE
        chatRoot.visibility = if (live && chatVisible && chatRoot.isAttachedToWindow) View.VISIBLE else View.GONE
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
        // The service can start before the RTMP session becomes live. Re-attach
        // both independent windows on the first live update instead of relying
        // only on the earlier service-start attempt.
        if (isLive) {
            if (!hudRoot.isAttachedToWindow) {
                ensureWindowAttached(
                    hudRoot, hudParams, "LIVE_HUD_LATE_ATTACH_FAILED",
                    "Falha ao anexar a faixa de espectadores quando a live iniciou"
                )
            }
            if (!chatRoot.isAttachedToWindow) {
                ensureWindowAttached(
                    chatRoot, chatParams, "LIVE_CHAT_LATE_ATTACH_FAILED",
                    "Falha ao anexar o chat quando a live iniciou"
                )
            }
        }
        hudRoot.visibility = if (isLive && hudRoot.isAttachedToWindow) View.VISIBLE else View.GONE
        if (isLive && !hudPositionInitialized && !hudPositionPending && hudRoot.isAttachedToWindow) {
            // Wait for a real measurement before centering. Do not queue repeated
            // layout jobs on every update, and retry if WindowManager rejects one.
            hudPositionPending = true
            hudRoot.post {
                if (!hudRoot.isAttachedToWindow || hudRoot.visibility != View.VISIBLE || hudRoot.width <= 0) {
                    hudPositionPending = false
                    return@post
                }
                val screenWidth = appContext.resources.displayMetrics.widthPixels
                hudParams.x = ((screenWidth - hudRoot.width) / 2).coerceAtLeast(0)
                hudParams.y = dp(12)
                hudPositionInitialized = runCatching {
                    windowManager.updateViewLayout(hudRoot, hudParams)
                }.isSuccess
                hudPositionPending = false
            }
        }
        viewerText.text = viewers?.toString() ?: "—"
        chatRoot.visibility = if (isLive && chatVisible && chatRoot.isAttachedToWindow) View.VISIBLE else View.GONE
        if (isLive && chatVisible && chatRoot.isAttachedToWindow) {
            chatRoot.bringToFront()
        }
        messagesBox.removeAllViews()
        val recent = messages.take(2).asReversed()
        if (recent.isEmpty()) messagesBox.addView(emptyChatText)
        recent.forEach { message ->
            val line = TextView(appContext).apply {
                text = android.text.SpannableStringBuilder().apply {
                    append(message.authorName, android.text.style.StyleSpan(Typeface.BOLD), 0)
                    append(": "); append(message.text)
                }
                textSize = 9.5f; setTextColor(0xFFF1F4F8.toInt())
                maxLines = 2; setPadding(0, 0, 0, 0)
            }
            messagesBox.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    fun showAlert(title: String, body: String) {
        if (!live) return
        alertTitle.text = title
        alertBody.text = body
        if (!alertRoot.isAttachedToWindow) {
            ensureWindowAttached(
                alertRoot, alertParams, "LIVE_EVENT_ALERT_ATTACH_FAILED",
                "Falha ao exibir alerta de evento durante a transmissão"
            )
        }
        if (alertRoot.isAttachedToWindow) {
            alertRoot.visibility = View.VISIBLE
            alertHandler.removeCallbacks(hideAlertRunnable)
            alertHandler.postDelayed(hideAlertRunnable, 6_000L)
        }
    }

    fun hide() {
        hideKeyboard()
        alertHandler.removeCallbacks(hideAlertRunnable)
        runCatching { if (alertRoot.parent != null) windowManager.removeViewImmediate(alertRoot) }
        runCatching { if (chatRoot.parent != null) windowManager.removeViewImmediate(chatRoot) }
        runCatching { if (hudRoot.parent != null) windowManager.removeViewImmediate(hudRoot) }
        attached = false
    }

    private fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        chatToggle.text = if (visible) "FECHAR CHAT" else "ABRIR CHAT"
        // Closing only collapses the chat window. The always-visible HUD toggle remains
        // attached, so the user can reopen the same chat instead of losing it.
        if (!visible) {
            composer.clearFocus()
            setComposerFocus(false)
        }
        if (visible && !chatRoot.isAttachedToWindow) {
            ensureWindowAttached(
                chatRoot, chatParams, "LIVE_CHAT_REATTACH_FAILED",
                "Falha ao reabrir a janela única do chat"
            )
        }
        if (chatRoot.isAttachedToWindow) chatRoot.visibility = if (live && visible) View.VISIBLE else View.GONE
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
