package com.roa.tablethome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.sin

/**
 * Carita animada de Remy dibujada con Canvas, sin librerias externas.
 * Estados: reposo (parpadea y respira), escuchando (ojos abiertos, anillo
 * dorado pulsante), pensando (ojos mirando arriba, puntos suspensivos) y
 * hablando (boca que se abre y cierra).
 */
class RemyFaceView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(value) {
            field = value
            invalidate()
        }

    private val gold = Color.parseColor("#D4AF37")
    private val goldSoft = Color.parseColor("#8A7422")
    private val faceFill = Color.parseColor("#141414")
    private val eyeColor = Color.parseColor("#F5D67B")

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handler = Handler(Looper.getMainLooper())
    private var tick = 0L
    private var running = false

    private val ticker = object : Runnable {
        override fun run() {
            tick++
            invalidate()
            if (running) handler.postDelayed(this, 50L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        running = false
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f - 8f
        val t = tick * 0.05f // segundos aprox.

        // Anillo pulsante cuando escucha.
        if (state == State.LISTENING) {
            val pulse = 0.5f + 0.5f * sin(t * 6.0).toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f + 6f * pulse
            paint.color = gold
            paint.alpha = (90 + 140 * pulse).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r + 4f, paint)
            paint.alpha = 255
        }

        // Cara: circulo negro con borde dorado.
        paint.style = Paint.Style.FILL
        paint.color = faceFill
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = gold
        canvas.drawCircle(cx, cy, r, paint)

        // Corona sencilla arriba, como los plugins de Roa.
        drawCrown(canvas, cx, cy - r * 0.98f, r * 0.42f)

        // Ojos: parpadeo en reposo (cada ~3.4 s), abiertos al escuchar,
        // mirando arriba al pensar.
        val blinkPhase = (t % 3.4f)
        val blinking = state == State.IDLE && blinkPhase > 3.25f
        val eyeDx = r * 0.36f
        val eyeY = cy - r * 0.12f + if (state == State.THINKING) -r * 0.08f else 0f
        val eyeR = r * 0.11f
        paint.style = Paint.Style.FILL
        paint.color = eyeColor
        if (blinking) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx - eyeDx - eyeR, eyeY, cx - eyeDx + eyeR, eyeY, paint)
            canvas.drawLine(cx + eyeDx - eyeR, eyeY, cx + eyeDx + eyeR, eyeY, paint)
        } else {
            val openScale = if (state == State.LISTENING) 1.25f else 1f
            canvas.drawCircle(cx - eyeDx, eyeY, eyeR * openScale, paint)
            canvas.drawCircle(cx + eyeDx, eyeY, eyeR * openScale, paint)
            // Brillo en los ojos.
            paint.color = Color.WHITE
            canvas.drawCircle(cx - eyeDx + eyeR * 0.35f, eyeY - eyeR * 0.35f, eyeR * 0.32f, paint)
            canvas.drawCircle(cx + eyeDx + eyeR * 0.35f, eyeY - eyeR * 0.35f, eyeR * 0.32f, paint)
        }

        // Boca segun estado.
        val mouthY = cy + r * 0.34f
        paint.color = gold
        when (state) {
            State.SPEAKING -> {
                val open = 0.25f + 0.75f * kotlin.math.abs(sin(t * 11.0)).toFloat()
                paint.style = Paint.Style.FILL
                val mw = r * 0.30f
                val mh = r * 0.20f * open + 4f
                canvas.drawOval(RectF(cx - mw, mouthY - mh / 2f, cx + mw, mouthY + mh / 2f), paint)
            }
            State.THINKING -> {
                // Puntos suspensivos animados.
                paint.style = Paint.Style.FILL
                for (i in 0..2) {
                    val phase = ((t * 2f) + i * 0.33f) % 1f
                    paint.alpha = (70 + 185 * phase).toInt().coerceIn(0, 255)
                    canvas.drawCircle(cx + (i - 1) * r * 0.22f, mouthY, r * 0.055f, paint)
                }
                paint.alpha = 255
            }
            State.LISTENING -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 6f
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawCircle(cx, mouthY, r * 0.09f, paint)
            }
            State.IDLE -> {
                // Sonrisa suave que "respira".
                val smile = r * 0.06f + r * 0.02f * sin(t * 1.6).toFloat()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 7f
                paint.strokeCap = Paint.Cap.ROUND
                val rect = RectF(cx - r * 0.34f, mouthY - r * 0.22f, cx + r * 0.34f, mouthY + r * 0.22f + smile)
                canvas.drawArc(rect, 20f, 140f, false, paint)
            }
        }

        // Mejillas doradas suaves.
        paint.style = Paint.Style.FILL
        paint.color = goldSoft
        paint.alpha = 70
        canvas.drawCircle(cx - r * 0.58f, cy + r * 0.22f, r * 0.13f, paint)
        canvas.drawCircle(cx + r * 0.58f, cy + r * 0.22f, r * 0.13f, paint)
        paint.alpha = 255
    }

    private fun drawCrown(canvas: Canvas, cx: Float, topY: Float, w: Float) {
        val h = w * 0.55f
        val path = android.graphics.Path()
        path.moveTo(cx - w / 2f, topY + h)
        path.lineTo(cx - w / 2f, topY + h * 0.25f)
        path.lineTo(cx - w * 0.22f, topY + h * 0.62f)
        path.lineTo(cx, topY)
        path.lineTo(cx + w * 0.22f, topY + h * 0.62f)
        path.lineTo(cx + w / 2f, topY + h * 0.25f)
        path.lineTo(cx + w / 2f, topY + h)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = gold
        canvas.drawPath(path, paint)
    }
}
