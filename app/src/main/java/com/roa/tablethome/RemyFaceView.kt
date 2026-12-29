package com.roa.tablethome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Nucleo / visor de IA futurista de Remy (v2), Canvas puro, sin librerias
 * ni bitmaps. Nada de emoji redondo ni corona: formas angulares, visor
 * tecnologico, lineas de energia, HUD con segmentos girando, nucleo
 * hexagonal pulsante y ecualizador de voz. Negro y dorado, premium.
 *
 * Estados: IDLE (escaneo suave, nucleo respirando), LISTENING (anillos de
 * energia expandiendose, visor encendido), THINKING (segmentos HUD girando,
 * puntos de proceso) y SPEAKING (ecualizador animado + ondas).
 *
 * Pensado para tablet vieja (3 GB RAM): ~30 fps, paints reutilizados,
 * degradados cacheados por tamano, cero bitmaps.
 */
class RemyFaceView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(value) {
            field = value
            invalidate()
        }

    // Paleta del tema (v3): la cambia MainActivity segun tema y claro/oscuro.
    private var gold = Color.parseColor("#D4AF37")
    private var goldLight = Color.parseColor("#F7E08A")
    private var goldDeep = Color.parseColor("#8A6D1F")
    private var cream = Color.parseColor("#FFF6D8")
    private var panelDark = Color.parseColor("#0B0B0D")
    private var visorA = Color.parseColor("#241C08")
    private var visorB = Color.parseColor("#0E0E10")
    private var visorC = Color.parseColor("#1D1607")

    fun setPalette(accent: Int, accentLight: Int, accentDeep: Int,
                   creamColor: Int, panel: Int, vA: Int, vB: Int, vC: Int) {
        gold = accent; goldLight = accentLight; goldDeep = accentDeep
        cream = creamColor; panelDark = panel
        visorA = vA; visorB = vB; visorC = vC
        cachedW = 0; cachedH = 0; coreShader = null; visorShader = null
        invalidate()
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handler = Handler(Looper.getMainLooper())
    private var tick = 0L
    private var running = false

    private var cachedW = 0
    private var cachedH = 0
    private var coreShader: Shader? = null
    private var visorShader: Shader? = null

    // Mirada del visor suavizada (el punto de luz se mueve dentro del visor).
    private var gazeX = 0f
    private var gazeY = 0f

    // Particulas de energia orbitando el nucleo.
    private val particleCount = 30
    private val pAngle = FloatArray(particleCount)
    private val pDist = FloatArray(particleCount)
    private val pSpeed = FloatArray(particleCount)
    private val pSize = FloatArray(particleCount)
    private val pPhase = FloatArray(particleCount)

    init {
        var seed = 987654321L
        fun rnd(): Float {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            return seed / 2147483647f
        }
        for (i in 0 until particleCount) {
            pAngle[i] = rnd() * (2f * PI.toFloat())
            pDist[i] = 1.02f + rnd() * 0.34f
            pSpeed[i] = (0.08f + rnd() * 0.22f) * if (i % 3 == 0) -1f else 1f
            pSize[i] = 0.006f + rnd() * 0.014f
            pPhase[i] = rnd() * (2f * PI.toFloat())
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick++
            invalidate()
            if (running) handler.postDelayed(this, 33L) // ~30 fps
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

    private fun ensureShaders(cx: Float, cy: Float, r: Float) {
        if (cachedW == width && cachedH == height && coreShader != null) return
        cachedW = width
        cachedH = height
        coreShader = RadialGradient(
            cx, cy, r * 0.55f,
            intArrayOf(cream, goldLight, gold, goldDeep),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        visorShader = LinearGradient(
            cx - r, cy - r * 0.4f, cx + r, cy + r * 0.4f,
            intArrayOf(
                visorA,
                visorB,
                visorC
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = tick * 0.033f
        val cx = w / 2f
        val cy = h / 2f + sin(t * 1.4).toFloat() * h * 0.006f
        val r = minOf(w, h) / 2f - 16f
        ensureShaders(cx, cy, r)
        updateGaze(t)

        drawParticles(canvas, cx, cy, r, t)
        drawEnergyRings(canvas, cx, cy, r, t)
        drawHudArcs(canvas, cx, cy, r, t)
        drawCornerBrackets(canvas, cx, cy, r, t)
        drawArmorShell(canvas, cx, cy, r, t)
        drawVisor(canvas, cx, cy, r, t)
        drawCore(canvas, cx, cy, r, t)
        drawEqualizer(canvas, cx, cy, r, t)
        drawCircuitLines(canvas, cx, cy, r, t)
    }

    // ------------------------------------------------------------- Ambiente

    private fun energyLevel(): Float = when (state) {
        State.LISTENING, State.SPEAKING -> 1f
        State.THINKING -> 0.8f
        State.IDLE -> 0.45f
    }

    private fun drawParticles(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        val energy = energyLevel()
        for (i in 0 until particleCount) {
            val ang = pAngle[i] + t * pSpeed[i] * (0.5f + energy * 1.4f)
            val dist = r * pDist[i] + sin(t * 1.6f + pPhase[i]).toFloat() * r * 0.015f
            val x = cx + cos(ang.toDouble()).toFloat() * dist
            val y = cy + sin(ang.toDouble()).toFloat() * dist * 0.94f
            val twinkle = 0.5f + 0.5f * sin(t * 2.8f + pPhase[i] * 3f).toFloat()
            paint.color = if (i % 4 == 0) goldLight else gold
            paint.alpha = (35 + 185 * twinkle * energy).toInt().coerceIn(0, 255)
            // Particulas angulares: rombos pequenos, no circulos tiernos.
            val s = r * pSize[i] * (0.7f + 0.7f * twinkle)
            val path = Path()
            path.moveTo(x, y - s)
            path.lineTo(x + s, y)
            path.lineTo(x, y + s)
            path.lineTo(x - s, y)
            path.close()
            canvas.drawPath(path, paint)
        }
        paint.alpha = 255
    }

    private fun drawEnergyRings(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        when (state) {
            State.LISTENING -> {
                for (i in 0..2) {
                    val phase = ((t * 0.6f) + i * 0.333f) % 1f
                    paint.color = gold
                    paint.alpha = ((1f - phase) * 210f).toInt().coerceIn(0, 255)
                    paint.strokeWidth = r * 0.014f + r * 0.026f * (1f - phase)
                    // Anillo hexagonal expandiendose: energia angular.
                    canvas.drawPath(hexPath(cx, cy, r * (0.98f + phase * 0.34f), 0f), paint)
                }
            }
            State.SPEAKING -> {
                val pulse = 0.5f + 0.5f * sin(t * 7.0).toFloat()
                paint.color = goldLight
                paint.alpha = (80 + 120 * pulse).toInt().coerceIn(0, 255)
                paint.strokeWidth = r * 0.02f + r * 0.018f * pulse
                canvas.drawPath(hexPath(cx, cy, r * 1.02f, 0f), paint)
            }
            State.THINKING -> {
                paint.color = goldDeep
                paint.alpha = 160
                paint.strokeWidth = r * 0.016f
                canvas.drawPath(hexPath(cx, cy, r * 1.02f, t * 0.25f), paint)
            }
            State.IDLE -> {
                val pulse = 0.5f + 0.5f * sin(t * 1.4).toFloat()
                paint.color = goldDeep
                paint.alpha = (50 + 50 * pulse).toInt().coerceIn(0, 255)
                paint.strokeWidth = r * 0.014f
                canvas.drawPath(hexPath(cx, cy, r * 1.02f, 0f), paint)
            }
        }
        paint.alpha = 255
    }

    /** Hexagono con rotacion opcional (radianes). */
    private fun hexPath(cx: Float, cy: Float, radius: Float, rotation: Float): Path {
        val path = Path()
        for (i in 0..5) {
            val ang = rotation + i * (PI.toFloat() / 3f) - PI.toFloat() / 2f
            val x = cx + cos(ang.toDouble()).toFloat() * radius
            val y = cy + sin(ang.toDouble()).toFloat() * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    private fun drawHudArcs(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Segmentos HUD girando en sentidos opuestos, como interfaz de nave.
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.strokeCap = Paint.Cap.BUTT
        val speed = when (state) {
            State.THINKING -> 160f
            State.LISTENING -> 70f
            State.SPEAKING -> 90f
            State.IDLE -> 26f
        }
        // Anillo exterior segmentado.
        paint.color = gold
        paint.alpha = 210
        paint.strokeWidth = r * 0.030f
        val outer = RectF(cx - r * 0.94f, cy - r * 0.94f, cx + r * 0.94f, cy + r * 0.94f)
        var start = (t * speed) % 360f
        for (i in 0..5) {
            canvas.drawArc(outer, start + i * 60f, 34f, false, paint)
        }
        // Anillo interior fino, contra-rotando.
        paint.color = goldLight
        paint.alpha = 130
        paint.strokeWidth = r * 0.012f
        val inner = RectF(cx - r * 0.86f, cy - r * 0.86f, cx + r * 0.86f, cy + r * 0.86f)
        start = -(t * speed * 0.7f) % 360f
        for (i in 0..3) {
            canvas.drawArc(inner, start + i * 90f, 52f, false, paint)
        }
        // Marcas de calibracion tipo HUD.
        paint.color = goldDeep
        paint.alpha = 200
        paint.strokeWidth = r * 0.016f
        for (i in 0..11) {
            val ang = i * (PI.toFloat() / 6f) + t * 0.05f
            val long = i % 3 == 0
            val r1 = r * if (long) 0.965f else 0.985f
            val r2 = r * 1.015f
            canvas.drawLine(
                cx + cos(ang.toDouble()).toFloat() * r1,
                cy + sin(ang.toDouble()).toFloat() * r1,
                cx + cos(ang.toDouble()).toFloat() * r2,
                cy + sin(ang.toDouble()).toFloat() * r2,
                paint
            )
        }
        paint.alpha = 255
    }

    private fun drawCornerBrackets(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Esquinas de mira tecnologica alrededor del nucleo.
        val pulse = 0.6f + 0.4f * sin(t * 2.2).toFloat()
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.color = goldLight
        paint.alpha = (120 + 100 * pulse * energyLevel()).toInt().coerceIn(0, 255)
        paint.strokeWidth = r * 0.028f
        paint.strokeCap = Paint.Cap.SQUARE
        val d = r * 1.10f
        val len = r * 0.22f
        for (sx in intArrayOf(-1, 1)) {
            for (sy in intArrayOf(-1, 1)) {
                val x = cx + sx * d
                val y = cy + sy * d * 0.92f
                canvas.drawLine(x, y, x - sx * len, y, paint)
                canvas.drawLine(x, y, x, y - sy * len, paint)
            }
        }
        paint.alpha = 255
        paint.strokeCap = Paint.Cap.BUTT
    }

    // ------------------------------------------------------------ Estructura

    private fun drawArmorShell(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Halo por capas (barato, sin blur).
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = gold
        val strength = energyLevel()
        for (i in 3 downTo 1) {
            paint.alpha = (13f * strength * (4 - i)).toInt().coerceIn(0, 255)
            canvas.drawPath(hexPath(cx, cy, r * (0.80f + i * 0.045f), 0f), paint)
        }
        paint.alpha = 255

        // Carcasa angular principal: hexagono oscuro con borde dorado.
        paint.shader = visorShader
        canvas.drawPath(hexPath(cx, cy, r * 0.80f, 0f), paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = gold
        paint.strokeWidth = r * 0.028f
        paint.strokeJoin = Paint.Join.MITER
        canvas.drawPath(hexPath(cx, cy, r * 0.80f, 0f), paint)
        paint.color = goldLight
        paint.alpha = 140
        paint.strokeWidth = r * 0.010f
        canvas.drawPath(hexPath(cx, cy, r * 0.755f, 0f), paint)
        paint.alpha = 255

        // Placas laterales angulares (hombreras tecnologicas).
        paint.style = Paint.Style.FILL
        for (side in intArrayOf(-1, 1)) {
            val plate = Path()
            val x0 = cx + side * r * 0.62f
            plate.moveTo(x0, cy - r * 0.52f)
            plate.lineTo(cx + side * r * 0.86f, cy - r * 0.30f)
            plate.lineTo(cx + side * r * 0.86f, cy + r * 0.34f)
            plate.lineTo(x0, cy + r * 0.58f)
            plate.lineTo(cx + side * r * 0.52f, cy + r * 0.10f)
            plate.lineTo(cx + side * r * 0.52f, cy - r * 0.18f)
            plate.close()
            paint.color = panelDark
            canvas.drawPath(plate, paint)
            paint.style = Paint.Style.STROKE
            paint.color = goldDeep
            paint.strokeWidth = r * 0.016f
            canvas.drawPath(plate, paint)
            paint.style = Paint.Style.FILL
            // Luces de estado en la placa.
            for (i in 0..2) {
                val lit = when (state) {
                    State.LISTENING -> i <= ((t * 3f).toInt() % 3)
                    State.SPEAKING -> true
                    State.THINKING -> i == ((t * 4f).toInt() % 3)
                    State.IDLE -> i == 0
                }
                paint.color = if (lit) goldLight else goldDeep
                paint.alpha = if (lit) 255 else 110
                val lx = cx + side * r * 0.74f
                val ly = cy - r * 0.14f + i * r * 0.16f
                val s = r * 0.030f
                val diamond = Path()
                diamond.moveTo(lx, ly - s)
                diamond.lineTo(lx + s, ly)
                diamond.lineTo(lx, ly + s)
                diamond.lineTo(lx - s, ly)
                diamond.close()
                canvas.drawPath(diamond, paint)
            }
            paint.alpha = 255
        }
    }

    private fun updateGaze(t: Float) {
        var targetX = 0f
        var targetY = 0f
        when (state) {
            State.IDLE -> {
                // El punto de luz patrulla el visor.
                targetX = sin(t * 0.55).toFloat() * 0.8f
                targetY = sin(t * 0.9 + 1.2).toFloat() * 0.35f
            }
            State.LISTENING -> {
                targetX = sin(t * 1.1).toFloat() * 0.15f
                targetY = 0f
            }
            State.THINKING -> {
                targetX = 0.6f
                targetY = -0.7f
            }
            State.SPEAKING -> {
                targetX = sin(t * 1.9).toFloat() * 0.3f
                targetY = sin(t * 2.6).toFloat() * 0.2f
            }
        }
        gazeX += (targetX - gazeX) * 0.08f
        gazeY += (targetY - gazeY) * 0.08f
    }

    private fun drawVisor(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Visor angular: banda oscura con puntas, como ojo de maquina.
        val vy = cy - r * 0.34f
        val vw = r * 0.58f
        val vh = r * 0.20f
        val visor = Path()
        visor.moveTo(cx - vw, vy)
        visor.lineTo(cx - vw * 0.72f, vy - vh)
        visor.lineTo(cx + vw * 0.72f, vy - vh)
        visor.lineTo(cx + vw, vy)
        visor.lineTo(cx + vw * 0.72f, vy + vh)
        visor.lineTo(cx - vw * 0.72f, vy + vh)
        visor.close()

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.parseColor("#050505")
        canvas.drawPath(visor, paint)
        paint.style = Paint.Style.STROKE
        paint.color = gold
        paint.strokeWidth = r * 0.022f
        paint.strokeJoin = Paint.Join.MITER
        canvas.drawPath(visor, paint)

        canvas.save()
        canvas.clipPath(visor)

        // Rejilla fina dentro del visor.
        paint.style = Paint.Style.STROKE
        paint.color = goldDeep
        paint.alpha = 70
        paint.strokeWidth = 1.5f
        var gx = cx - vw
        while (gx <= cx + vw) {
            canvas.drawLine(gx, vy - vh, gx, vy + vh, paint)
            gx += r * 0.09f
        }
        paint.alpha = 255

        // Linea de escaneo que barre el visor.
        val scanPhase = (t * 0.45f) % 1f
        val scanX = cx - vw + scanPhase * vw * 2f
        paint.color = goldLight
        paint.alpha = 90
        paint.strokeWidth = r * 0.05f
        canvas.drawLine(scanX, vy - vh, scanX - r * 0.06f, vy + vh, paint)
        paint.alpha = 255

        // Ojos de energia: dos nucleos angulares que siguen la mirada.
        val blinkCycle = t % 3.4f
        val blink = if (state != State.LISTENING && blinkCycle > 3.24f) 0.12f else 1f
        val eyeBoost = if (state == State.LISTENING) 1.25f else 1f
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * r * 0.30f + gazeX * r * 0.07f
            val ey = vy + gazeY * r * 0.05f
            val ew = r * 0.16f * eyeBoost
            val eh = r * 0.085f * eyeBoost * blink
            // Resplandor del ojo.
            paint.style = Paint.Style.FILL
            paint.color = gold
            paint.alpha = 70
            canvas.drawOval(RectF(ex - ew * 1.5f, ey - eh * 2.2f, ex + ew * 1.5f, ey + eh * 2.2f), paint)
            paint.alpha = 255
            // Ojo angular (rombo estirado).
            val eye = Path()
            eye.moveTo(ex - ew, ey)
            eye.lineTo(ex - ew * 0.35f, ey - eh)
            eye.lineTo(ex + ew * 0.35f, ey - eh)
            eye.lineTo(ex + ew, ey)
            eye.lineTo(ex + ew * 0.35f, ey + eh)
            eye.lineTo(ex - ew * 0.35f, ey + eh)
            eye.close()
            paint.shader = coreShader
            canvas.drawPath(eye, paint)
            paint.shader = null
            if (blink > 0.5f) {
                // Pupila-nucleo brillante.
                paint.color = cream
                val ps = r * 0.035f * eyeBoost
                val pupil = Path()
                pupil.moveTo(ex, ey - ps)
                pupil.lineTo(ex + ps * 0.7f, ey)
                pupil.lineTo(ex, ey + ps)
                pupil.lineTo(ex - ps * 0.7f, ey)
                pupil.close()
                canvas.drawPath(pupil, paint)
            }
        }
        canvas.restore()

        // Cejas-placa angulares sobre el visor.
        paint.style = Paint.Style.STROKE
        paint.color = goldLight
        paint.strokeWidth = r * 0.030f
        paint.strokeCap = Paint.Cap.SQUARE
        val browLift = when (state) {
            State.LISTENING -> r * 0.035f
            State.THINKING -> r * 0.02f
            else -> 0f
        }
        for (side in intArrayOf(-1, 1)) {
            val bx = cx + side * r * 0.30f
            val by = vy - vh - r * 0.075f - browLift
            val tilt = if (state == State.THINKING && side > 0) -r * 0.03f else 0f
            canvas.drawLine(bx - side * r * 0.20f, by + r * 0.03f, bx + side * r * 0.16f, by + tilt, paint)
        }
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawCore(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Nucleo central hexagonal pulsante: el corazon de la IA.
        val pulseSpeed = when (state) {
            State.LISTENING -> 6.0
            State.SPEAKING -> 8.0
            State.THINKING -> 4.0
            State.IDLE -> 2.0
        }
        val pulse = 0.5f + 0.5f * sin(t * pulseSpeed).toFloat()
        val coreR = r * (0.20f + 0.035f * pulse * energyLevel())

        // Anillos del nucleo.
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.color = gold
        paint.alpha = 200
        paint.strokeWidth = r * 0.018f
        canvas.drawPath(hexPath(cx, cy + r * 0.10f, r * 0.30f, t * 0.35f), paint)
        paint.color = goldLight
        paint.alpha = 120
        paint.strokeWidth = r * 0.010f
        canvas.drawPath(hexPath(cx, cy + r * 0.10f, r * 0.35f, -t * 0.22f), paint)
        paint.alpha = 255

        // Resplandor.
        paint.style = Paint.Style.FILL
        paint.color = gold
        paint.alpha = (60 + 70 * pulse * energyLevel()).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy + r * 0.10f, coreR * 1.7f, paint)
        paint.alpha = 255

        // Nucleo con degradado + borde.
        paint.shader = coreShader
        canvas.save()
        canvas.translate(cx, cy + r * 0.10f)
        canvas.drawPath(hexPath(0f, 0f, coreR, 0f), paint)
        canvas.restore()
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = cream
        paint.alpha = 220
        paint.strokeWidth = r * 0.014f
        canvas.drawPath(hexPath(cx, cy + r * 0.10f, coreR, 0f), paint)
        paint.alpha = 255

        // Punto blanco central.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy + r * 0.10f, coreR * 0.28f, paint)

        // Puntos de proceso al pensar, orbitando el nucleo.
        if (state == State.THINKING) {
            for (i in 0..2) {
                val ang = t * 3.2f + i * (2f * PI.toFloat() / 3f)
                val x = cx + cos(ang.toDouble()).toFloat() * r * 0.42f
                val y = cy + r * 0.10f + sin(ang.toDouble()).toFloat() * r * 0.42f
                paint.color = goldLight
                canvas.drawCircle(x, y, r * 0.035f, paint)
            }
        }
    }

    private fun drawEqualizer(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Ecualizador de voz: barras angulares bajo el nucleo.
        val bars = 9
        val baseY = cy + r * 0.62f
        val totalW = r * 0.96f
        val barW = totalW / bars
        paint.style = Paint.Style.FILL
        paint.shader = null
        for (i in 0 until bars) {
            val centerDist = abs(i - (bars - 1) / 2f) / ((bars - 1) / 2f)
            val level = when (state) {
                State.SPEAKING -> {
                    val a = abs(sin(t * 10.0 + i * 1.15)).toFloat()
                    val b = abs(sin(t * 15.3 + i * 0.6)).toFloat()
                    (0.25f + 0.75f * (a * 0.6f + b * 0.4f)) * (1f - centerDist * 0.45f)
                }
                State.LISTENING -> {
                    val a = abs(sin(t * 5.0 + i * 0.9)).toFloat()
                    (0.30f + 0.55f * a) * (1f - centerDist * 0.5f)
                }
                State.THINKING -> 0.22f + 0.18f * abs(sin(t * 3.0 + i * 0.8)).toFloat()
                State.IDLE -> 0.16f + 0.10f * abs(sin(t * 1.8 + i * 0.7)).toFloat()
            }
            val bh = r * 0.30f * level.coerceIn(0.08f, 1f)
            val x = cx - totalW / 2f + i * barW + barW * 0.18f
            val wBar = barW * 0.64f
            // Barra con punta angular.
            val bar = Path()
            bar.moveTo(x, baseY)
            bar.lineTo(x, baseY - bh + wBar * 0.5f)
            bar.lineTo(x + wBar / 2f, baseY - bh)
            bar.lineTo(x + wBar, baseY - bh + wBar * 0.5f)
            bar.lineTo(x + wBar, baseY)
            bar.close()
            paint.color = if (level > 0.72f) goldLight else gold
            paint.alpha = (120 + 135 * level).toInt().coerceIn(0, 255)
            canvas.drawPath(bar, paint)
            // Reflejo bajo la base.
            paint.alpha = 45
            canvas.drawRect(x, baseY + r * 0.015f, x + wBar, baseY + bh * 0.35f, paint)
        }
        paint.alpha = 255
        // Linea base del ecualizador.
        paint.color = goldDeep
        canvas.drawRect(cx - totalW / 2f, baseY, cx + totalW / 2f, baseY + r * 0.014f, paint)
    }

    private fun drawCircuitLines(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Lineas de circuito con pulsos de energia viajando.
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.strokeWidth = r * 0.012f
        paint.color = goldDeep
        paint.alpha = 170
        val routes = arrayOf(
            floatArrayOf(-0.30f, 0.10f, -0.52f, 0.10f, -0.52f, 0.42f),
            floatArrayOf(0.30f, 0.10f, 0.52f, 0.10f, 0.52f, 0.42f),
            floatArrayOf(-0.24f, -0.12f, -0.48f, -0.12f, -0.48f, -0.44f),
            floatArrayOf(0.24f, -0.12f, 0.48f, -0.12f, 0.48f, -0.44f)
        )
        for ((index, route) in routes.withIndex()) {
            val path = Path()
            path.moveTo(cx + route[0] * r, cy + route[1] * r)
            path.lineTo(cx + route[2] * r, cy + route[3] * r)
            path.lineTo(cx + route[4] * r, cy + route[5] * r)
            canvas.drawPath(path, paint)
            // Nodo al final.
            paint.style = Paint.Style.FILL
            paint.color = gold
            canvas.drawCircle(cx + route[4] * r, cy + route[5] * r, r * 0.022f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = goldDeep
            // Pulso viajando por la ruta (aprox. sobre el tramo horizontal).
            val phase = ((t * 0.7f) + index * 0.25f) % 1f
            val px = cx + (route[0] + (route[2] - route[0]) * phase) * r
            val py = cy + route[1] * r
            paint.style = Paint.Style.FILL
            paint.color = goldLight
            paint.alpha = (200 * energyLevel()).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r * 0.026f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = goldDeep
            paint.alpha = 170
        }
        paint.alpha = 255
    }
}
