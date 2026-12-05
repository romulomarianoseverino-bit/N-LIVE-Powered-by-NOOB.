package com.example.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.data.local.ChatMessageEntity

/**
 * Read-only HUD over the captured game screen.
 * Touches pass through to the game; the floating controls remain independently interactive.
 */
class LiveHudOverlay(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val root = FrameLayout(context)
    private val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = GradientDrawable().apply {
            setColor(0xE8171A20.toInt())
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), 0xFFFF6A24.toInt())
        }
    }
    private val channelMark = TextView(context).apply {
        text = "N"
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFE95B20.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(7) }
    }
    private val liveDot = TextView(context).apply {
        text = "●"
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFFF3D45.toInt())
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(16), dp(24))
    }
    private val liveText = TextView(context).apply {
        text = "AO VIVO"
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        setPadding(dp(3), 0, dp(8), 0)
    }
    private val viewerIcon = ImageView(context).apply {
        setImageResource(android.R.drawable.ic_menu_myplaces)
        setColorFilter(Color.WHITE)
        contentDescription = "Espectadores simultâneos"
        layoutParams = LinearLayout.LayoutParams(dp(29), dp(29)).apply {
            marginStart = dp(12)
            marginEnd = dp(5)
        }
    }
    private val viewerText = TextView(context).apply {
        text = "—"
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
    }
    private val chatTitle = TextView(context).apply {
        text = "CHAT AO VIVO"
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFFF8A32.toInt())
        setPadding(0, 0, 0, dp(5))
    }
    private val emptyChatText = TextView(context).apply {
        text = "Aguardando mensagens do chat..."
        textSize = 13f
        setTextColor(0xFFD9DEE7.toInt())
        setPadding(0, dp(3), 0, dp(3))
    }
    private val chatContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.BOTTOM or Gravity.START
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = pillBackground(0xD911151D.toInt())
    }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "N LIVE YouTube HUD"
    }
    private var attached = false

    init {
        header.addView(channelMark)
        header.addView(liveDot)
        header.addView(liveText)
        header.addView(viewerIcon)
        header.addView(viewerText)
        root.addView(header, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(12)
        })
        chatContainer.addView(chatTitle, LinearLayout.LayoutParams(-1, -2))
        chatContainer.addView(emptyChatText, LinearLayout.LayoutParams(-1, -2))
        root.addView(chatContainer, FrameLayout.LayoutParams(
            (context.resources.displayMetrics.widthPixels * 0.84f).toInt(),
            -2,
            Gravity.BOTTOM or Gravity.START
        ).apply {
            leftMargin = dp(12)
            bottomMargin = dp(82)
        })
    }

    fun show() {
        if (attached) return
        windowManager.addView(root, params)
        attached = true
    }

    fun update(viewers: Int?, messages: List<ChatMessageEntity>, isLive: Boolean) {
        root.visibility = if (isLive) View.VISIBLE else View.GONE
        viewerText.text = viewers?.toString() ?: "—"
        chatContainer.visibility = if (isLive) View.VISIBLE else View.GONE
        chatContainer.removeAllViews()
        chatContainer.addView(chatTitle, LinearLayout.LayoutParams(-1, -2))
        val recent = messages.take(3).asReversed()
        if (recent.isEmpty()) {
            chatContainer.addView(emptyChatText, LinearLayout.LayoutParams(-1, -2))
        }
        recent.forEach { message ->
            val line = TextView(appContext).apply {
                text = android.text.SpannableStringBuilder().apply {
                    append(message.authorName, android.text.style.StyleSpan(Typeface.BOLD), 0)
                    append(": ")
                    append(message.text)
                }
                textSize = 14f
                setTextColor(0xFFF1F4F8.toInt())
                setShadowLayer(2f, 1f, 1f, Color.BLACK)
                maxLines = 2
                setPadding(0, dp(2), 0, dp(2))
            }
            chatContainer.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    fun hide() {
        if (!attached) return
        runCatching { windowManager.removeView(root) }
        attached = false
    }

    private fun pillBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun dp(value: Int): Int = (value * appContext.resources.displayMetrics.density).toInt()
}
