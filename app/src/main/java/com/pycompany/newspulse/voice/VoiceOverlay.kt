package com.pycompany.newspulse.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.pycompany.newspulse.network.LiveVoice
import com.pycompany.newspulse.network.VoiceAssistant
import kotlin.math.min
import kotlin.math.sin

// Full screen voice mode: Listening, Thinking, Speaking
class VoiceOverlay(context: Context) : LinearLayout(context) {

    enum class Mode { LISTENING, THINKING, SPEAKING }

    var mode = Mode.LISTENING
        private set
    var onClose: () -> Unit = {}
    var onOrbClick: () -> Unit = {}

    private val title = TextView(context)
    private val caption = TextView(context)
    private val hint = TextView(context)
    private val orb = OrbView(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        setBackgroundColor(Color.parseColor("#F7050816"))
        setPadding(dp(28), dp(48), dp(28), dp(48))

        orb.setOnClickListener { onOrbClick() }
        addView(orb, LayoutParams(dp(280), dp(280)))

        title.textSize = 24f
        title.gravity = Gravity.CENTER
        title.setTextColor(Color.WHITE)
        title.setTypeface(null, Typeface.BOLD)
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        caption.textSize = 16f
        caption.gravity = Gravity.CENTER
        caption.maxLines = 6
        caption.ellipsize = TextUtils.TruncateAt.END
        caption.setTextColor(Color.parseColor("#B8C4E0"))
        caption.setPadding(0, dp(14), 0, 0)
        addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, dp(160)))

        hint.textSize = 13f
        hint.gravity = Gravity.CENTER
        hint.setTextColor(Color.parseColor("#7F8BB0"))
        addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val close = TextView(context)
        close.text = "\u2715"
        close.textSize = 24f
        close.gravity = Gravity.CENTER
        close.contentDescription = "Close voice mode"
        close.setTextColor(Color.WHITE)
        close.setOnClickListener { onClose() }
        addView(close, LayoutParams(dp(72), dp(72)))
    }

    fun show(newMode: Mode, text: CharSequence) {
        mode = newMode
        caption.text = text
        title.text = when (newMode) {
            Mode.LISTENING -> "Listening..."
            Mode.THINKING -> "Thinking..."
            Mode.SPEAKING -> "Speaking..."
        }
        hint.text = when (newMode) {
            Mode.LISTENING -> "Tap the circle to send now"
            Mode.THINKING -> ""
            Mode.SPEAKING -> "Tap the circle to interrupt"
        }
        orb.invalidate()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class OrbView(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cyan = Color.parseColor("#00D9FF")
        private val purple = Color.parseColor("#7655FF")
        private var smooth = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val time = SystemClock.uptimeMillis() / 1000f
            val wave = (sin(time * 3f) + 1f) / 2f
            val target = when (mode) {
                Mode.LISTENING -> 0.12f * wave + maxOf(VoiceAssistant.level, LiveVoice.level)
                Mode.THINKING -> 0.15f * wave
                Mode.SPEAKING ->
                    0.25f + 0.25f * sin(time * 9f) + 0.2f * sin(time * 14f)
            }
            smooth += (target.coerceIn(0f, 1f) - smooth) * 0.25f

            val cx = width / 2f
            val cy = height / 2f
            val size = min(width, height) / 2f
            val radius = size * (0.45f + 0.15f * smooth)
            val outer = if (mode == Mode.LISTENING) cyan else purple
            val inner = if (mode == Mode.LISTENING) purple else cyan

            // Voice-kku yetha maadhiri perusa aagura rings
            paint.shader = null
            for (ring in 3 downTo 1) {
                paint.color = outer
                paint.alpha = 70 - ring * 16
                val extra = size * ring * (0.04f + 0.08f * smooth)
                canvas.drawCircle(cx, cy, min(radius + extra, size), paint)
            }

            val shift = radius * 0.35f * sin(time * 2f)
            paint.alpha = 255
            paint.shader = RadialGradient(
                cx + shift, cy - radius * 0.3f, radius * 1.5f,
                outer, inner, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)

            if (isShown) postInvalidateOnAnimation()
        }
    }
}