package io.github.kurox313.roomtop.panels

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The frame every movable window gets: your content on top and a slim bar underneath with the
 * title and buttons. It is plain Android views so plugin content of any kind gets it too.
 */
@SuppressLint("ViewConstructor")
class ChromeFrame(
    context: Context,
    content: View,
    title: String,
    glassAlpha: Float,
    onClose: () -> Unit,
    onRecenter: () -> Unit,
    onCinema: (() -> Unit)?,
) : LinearLayout(context) {

    private val titleView: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)

        val body = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(28f)
                setColor(glassColor(glassAlpha))
                setStroke(dp(1.5f).toInt(), Color.argb(70, 255, 255, 255))
            }
            clipToOutline = true
            addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10f).toInt(), 0, 0)
        }
        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f).toInt(), dp(6f).toInt(), dp(10f).toInt(), dp(6f).toInt())
            background = GradientDrawable().apply {
                cornerRadius = dp(24f)
                setColor(glassColor(glassAlpha.coerceAtLeast(0.6f)))
            }
        }
        pill.addView(barButton("✕", "Close window", onClose))
        titleView = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12f).toInt(), 0, dp(12f).toInt(), 0)
            maxWidth = dp(360f).toInt()
        }
        pill.addView(titleView)
        pill.addView(barButton("⌖", "Bring in front of me", onRecenter))
        if (onCinema != null) pill.addView(barButton("▣", "Cinema mode", onCinema))
        bar.addView(pill)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun setTitle(title: String) {
        titleView.text = title
    }

    private fun barButton(label: String, description: String, action: () -> Unit) = TextView(context).apply {
        text = label
        contentDescription = description
        setTextColor(Color.WHITE)
        textSize = 18f
        gravity = Gravity.CENTER
        val size = dp(44f).toInt()
        layoutParams = LayoutParams(size, size)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(60, 255, 255, 255))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    companion object {
        fun glassColor(alpha: Float): Int = Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), 28, 30, 38)
    }
}
