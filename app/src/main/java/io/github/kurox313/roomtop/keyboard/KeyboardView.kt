package io.github.kurox313.roomtop.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.LinearLayout
import android.widget.TextView

/** The floating keyboard's keys. Plain views keep it light and quick to draw. */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val controller: KeyboardController,
    private val accent: Int,
) : LinearLayout(context), io.github.kurox313.roomtop.panels.PanelManager.Closeable {

    override fun onPanelClosed() = controller.onPanelGone()

    private enum class Page { LETTERS, SYMBOLS }

    private var page = Page.LETTERS
    private var shift = false

    init {
        orientation = VERTICAL
        val pad = dp(14f)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = dp(30f).toFloat()
            setColor(Color.argb(235, 22, 24, 30))
            setStroke(dp(1f), Color.argb(60, 255, 255, 255))
        }
        rebuild()
    }

    private fun rebuild() {
        removeAllViews()
        val rows = when (page) {
            Page.LETTERS -> listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
            Page.SYMBOLS -> listOf("1234567890", "@#$%&*-+=/", "!?:;'\"()_", ".,~<>[]{}")
        }
        rows.forEachIndexed { index, chars ->
            val row = row()
            if (index == 3) row.addView(key(if (page == Page.LETTERS) (if (shift) "⇧" else "⇪") else "", 1.4f, special = true) {
                if (page == Page.LETTERS) {
                    shift = !shift
                    rebuild()
                }
            })
            chars.forEach { c ->
                val label = if (shift && page == Page.LETTERS) c.uppercaseChar().toString() else c.toString()
                row.addView(key(label) {
                    controller.type(label)
                    if (shift) {
                        shift = false
                        rebuild()
                    }
                })
            }
            if (index == 3) row.addView(key("⌫", 1.4f, special = true) { controller.backspace() })
            addView(row)
        }
        val bottom = row()
        bottom.addView(key(if (page == Page.LETTERS) "?123" else "ABC", 1.5f, special = true) {
            page = if (page == Page.LETTERS) Page.SYMBOLS else Page.LETTERS
            rebuild()
        })
        bottom.addView(key(".com", 1.3f, special = true) { controller.type(".com") })
        bottom.addView(key("space", 4.5f) { controller.type(" ") })
        bottom.addView(key(".", 1f) { controller.type(".") })
        bottom.addView(key("⏎", 1.5f, accentKey = true) { controller.enter() })
        bottom.addView(key("⌄", 1.1f, special = true) { controller.hide() })
        addView(bottom)
    }

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
    }

    private fun key(
        label: String,
        weight: Float = 1f,
        special: Boolean = false,
        accentKey: Boolean = false,
        action: () -> Unit,
    ) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = if (label.length > 1) 16f else 22f
        typeface = Typeface.DEFAULT_BOLD
        val base = when {
            accentKey -> accent
            special -> Color.argb(255, 58, 62, 74)
            else -> Color.argb(255, 44, 47, 57)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(Color.argb(255, 110, 118, 140)))
            addState(intArrayOf(), rounded(base))
        }
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            val m = dp(3f)
            setMargins(m, m, m, m)
        }
        isClickable = true
        isSoundEffectsEnabled = true
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            action()
        }
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(12f).toFloat()
        setColor(color)
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()
}
