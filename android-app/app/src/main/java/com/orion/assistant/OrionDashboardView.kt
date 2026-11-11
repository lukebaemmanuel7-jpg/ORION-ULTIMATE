package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Singularité ORION : horizon noir, lentille gravitationnelle et plasma auroral.
 * Les phases reposent sur le temps écoulé, sans remise à zéro visible des animations.
 */
class OrionDashboardView(context: Context, private val interfaceMode: String) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cyan = when (interfaceMode) {
        "REACTOR" -> 0xFF38E8D0.toInt()
        "STEALTH" -> 0xFFFFB84D.toInt()
        "MATRIX" -> 0xFF5BFF8F.toInt()
        else -> 0xFF79BFFF.toInt()
    }
    private val blue = when (interfaceMode) {
        "REACTOR" -> 0xFF168F9B.toInt()
        "STEALTH" -> 0xFF9B5B22.toInt()
        "MATRIX" -> 0xFF168A43.toInt()
        else -> 0xFF245FAF.toInt()
    }
    private val violet = 0xFFB9B5FF.toInt()
    private val green = 0xFF55E3B4.toInt()
    private val pink = 0xFFFF83D5.toInt()
    private val white = 0xFFEAFBFF.toInt()
    private val aurora = intArrayOf(
        0xFF42DFFF.toInt(), 0xFF6E8CFF.toInt(), 0xFFB78CFF.toInt(),
        0xFFFF83D5.toInt(), 0xFF54F0C0.toInt(), 0xFFB9F66A.toInt()
    )
    private val startNanos = System.nanoTime()

    /** Seule la surface noire centrale déclenche la conversation vocale. */
    fun isReactorTouch(x: Float, y: Float): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val radius = min(w * .22f, h * .31f) * .88f
        val dx = x - w * .5f
        val dy = y - h * .5f
        return dx * dx + dy * dy <= radius * radius
    }

    private fun elapsedSeconds(): Float = (System.nanoTime() - startNanos) / 1_000_000_000f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = elapsedSeconds()

        p.style = Paint.Style.FILL
        p.shader = RadialGradient(w * .5f, h * .5f, min(w, h) * .76f,
            intArrayOf(0x352A8FCB, 0x201A5E9A, 0x111B2548, 0x00000000),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        drawSpaceStars(canvas, w, h, t)
        val cx = w * .5f
        val cy = h * .50f
        val radius = min(w * .22f, h * .31f)
        // Angles continus : le modulo n'est appliqué qu'aux coordonnées trigonométriques,
        // ce qui évite tout saut ou redémarrage perceptible de la séquence.
        drawAccretionDisk(canvas, cx, cy, radius, t)
        postInvalidateDelayed(32L)
    }

    private fun drawSpaceStars(canvas: Canvas, w: Float, h: Float, t: Float) {
        p.style = Paint.Style.FILL
        for (i in 0 until 92) {
            val x = ((i * 73 + 19) % 997) / 997f * w
            val y = ((i * 137 + 43) % 991) / 991f * h
            val phase = t * (0.42f + (i % 7) * .11f) + i * 1.73f
            val pulse = (sin(phase.toDouble()).toFloat() + 1f) * .5f
            val alpha = (55 + pulse * 175).toInt().coerceIn(0, 230)
            p.color = (alpha shl 24) or (0xDDEEFF)
            val radius = .45f + (i % 4) * .32f + pulse * .38f
            canvas.drawCircle(x, y, radius, p)
            if (i % 13 == 0) {
                p.color = (alpha / 3 shl 24) or 0x55BFFF
                canvas.drawCircle(x, y, radius * 3.2f, p)
            }
        }
    }

    private fun drawAccretionDisk(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Halo volumétrique multicolore et ondulation de type aurore boréale.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r * 2.8f,
            intArrayOf(0x00000000, 0x3342DFFF, 0x775D7CFF, 0x6646EBCB, 0x22FF83D5, 0x00000000),
            floatArrayOf(0f, .36f, .53f, .69f, .84f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 2.8f, p)
        p.shader = null

        // Plusieurs nappes aurorales tournent à des vitesses distinctes.
        canvas.save()
        canvas.rotate(-12f + sin((t * .18f).toDouble()).toFloat() * 2.2f, cx, cy)
        val outer = RectF(cx - r * 2.2f, cy - r * .78f, cx + r * 2.2f, cy + r * .78f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .21f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        canvas.drawOval(outer, p)
        p.shader = null
        p.strokeWidth = r * .12f
        p.color = 0x8845AFFF.toInt()
        canvas.drawArc(outer, t * 16f, 106f, false, p)
        p.strokeWidth = r * .075f
        p.color = cyan
        canvas.drawArc(outer, 160f - t * 13f, 84f, false, p)
        p.strokeWidth = r * .052f
        p.color = violet
        canvas.drawArc(outer, 278f + t * 8f, 62f, false, p)
        p.strokeWidth = r * .035f
        p.color = green
        canvas.drawArc(outer, 34f - t * 10f, 48f, false, p)

        // Couronnes fines et lumineuses, avec modulation continue de leur intensité.
        for (ring in 0 until 4) {
            val pulse = .5f + .5f * sin((t * (.75f + ring * .13f) + ring).toDouble()).toFloat()
            p.strokeWidth = r * (.018f + ring * .006f)
            p.color = ( (105 + pulse * 140).toInt() shl 24) or (aurora[ring] and 0x00FFFFFF)
            val oval = RectF(cx - r * (1.72f + ring * .13f), cy - r * (.54f + ring * .055f),
                cx + r * (1.72f + ring * .13f), cy + r * (.54f + ring * .055f))
            canvas.drawArc(oval, t * (9f + ring * 2f) + ring * 73f, 205f, false, p)
        }

        // Courants de plasma : points orbitaux et traînées lumineuses.
        for (i in 0 until 54) {
            val speed = .48f + (i % 9) * .115f
            val angle = t * speed + i * .91f
            val orbit = r * (1.05f + (i % 8) * .145f)
            val px = cx + cos(angle.toDouble()).toFloat() * orbit * 1.62f
            val py = cy + sin(angle.toDouble()).toFloat() * orbit * .42f
            val pulse = .5f + .5f * sin((t * (1.4f + i % 4 * .2f) + i).toDouble()).toFloat()
            p.color = when (i % 6) {
                0 -> aurora[0]
                1 -> aurora[1]
                2 -> aurora[2]
                3 -> aurora[3]
                4 -> aurora[4]
                else -> aurora[5]
            }
            p.alpha = (100 + pulse * 155).toInt()
            p.style = Paint.Style.FILL
            canvas.drawCircle(px, py, r * (.014f + (i % 3) * .006f), p)
            p.alpha = 95
            p.strokeWidth = r * .012f
            p.style = Paint.Style.STROKE
            canvas.drawLine(px, py, px - cos(angle.toDouble()).toFloat() * r * .11f,
                py - sin(angle.toDouble()).toFloat() * r * .035f, p)
        }
        p.alpha = 255
        canvas.restore()

        // Lentille gravitationnelle : deux arcs lumineux suggèrent la lumière déviée autour du centre.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .075f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        val lens = RectF(cx - r * 1.13f, cy - r * 1.02f, cx + r * 1.13f, cy + r * 1.02f)
        canvas.drawArc(lens, t * 7f + 195f, 138f, false, p)
        canvas.drawArc(lens, -t * 5f + 18f, 112f, false, p)
        p.shader = null

        // Ombre centrale parfaitement noire.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx - r * .12f, cy - r * .14f, r * 1.04f,
            intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF01030A.toInt()),
            floatArrayOf(0f, .78f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * .88f, p)
        p.shader = null

        // Petites étoiles dans l'horizon noir : visibles mais discrètes, avec scintillement doux.
        val horizon = Path().apply { addCircle(cx, cy, r * .875f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(horizon)
        for (i in 0 until 24) {
            val a = i * 2.399f + t * (.035f + (i % 5) * .008f)
            val orbit = r * (.12f + (i % 8) * .09f)
            val sx = cx + cos(a.toDouble()).toFloat() * orbit * 1.12f
            val sy = cy + sin(a.toDouble()).toFloat() * orbit * .82f
            val glow = .35f + .65f * (.5f + .5f * sin((t * (1f + i % 3 * .27f) + i * 2f).toDouble()).toFloat())
            p.style = Paint.Style.FILL
            p.color = white
            p.alpha = (70 + glow * 185).toInt()
            canvas.drawCircle(sx, sy, r * (.009f + (i % 3) * .004f), p)
            p.alpha = (35 + glow * 95).toInt()
            canvas.drawCircle(sx, sy, r * .035f, p)
        }
        p.alpha = 255
        canvas.restore()

        // Anneau d'horizon lumineux, qui conserve le bord noir comme seule zone tactile.
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .024f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        canvas.drawCircle(cx, cy, r * .89f, p)
        p.shader = null
        p.style = Paint.Style.FILL
    }
}
