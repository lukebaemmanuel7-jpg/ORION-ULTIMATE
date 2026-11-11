package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.min

/**
 * Singularité ORION : un trou noir animé, sans robot ni armure.
 * Le rendu reste natif, léger et adapté aux écrans Android modestes.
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
    private val white = 0xFFEAFBFF.toInt()

    /** La zone tactile suit désormais le trou noir agrandi, placé au centre. */
    fun isReactorTouch(x: Float, y: Float): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val cx = w * .5f
        val cy = h * .50f
        val radius = min(w * .22f, h * .31f)
        val dx = x - cx
        val dy = y - cy
        return dx * dx + dy * dy <= (radius * 1.18f) * (radius * 1.18f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        p.style = Paint.Style.FILL
        p.shader = RadialGradient(w * .5f, h * .5f, min(w, h) * .72f,
            intArrayOf(0x302A8FCB, 0x181A5E9A, 0x101B2548, 0x00000000),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        val cx = w * .5f
        val cy = h * .50f
        val radius = min(w * .22f, h * .31f)
        val tick = (System.currentTimeMillis() % 18000L) / 18000f * 360f
        drawAccretionDisk(canvas, cx, cy, radius, tick)
        postInvalidateDelayed(45L)
    }

    private fun drawAccretionDisk(canvas: Canvas, cx: Float, cy: Float, r: Float, tick: Float) {
        // Lueur volumétrique autour de l'horizon des événements.
        p.shader = RadialGradient(cx, cy, r * 2.55f,
            intArrayOf(0x00000000, 0x223A9CFF, 0x6640CFFF, 0x2236E8FF, 0x00000000),
            floatArrayOf(0f, .40f, .65f, .84f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r * 2.55f, p)
        p.shader = null

        // Couronne diffuse bleue et violet pâle.
        p.shader = RadialGradient(cx, cy, r * 1.9f,
            intArrayOf(0x00000000, 0x223B8EFF, 0x663B8EFF, 0x00000000),
            floatArrayOf(0f, .48f, .72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 1.9f, p)
        p.shader = null

        canvas.save()
        canvas.rotate(-13f, cx, cy)
        val outer = RectF(cx - r * 2.15f, cy - r * .72f,
            cx + r * 2.15f, cy + r * .72f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .17f
        p.color = 0x553A7DFF
        canvas.drawOval(outer, p)

        p.strokeWidth = r * .105f
        p.color = blue
        canvas.drawArc(outer, tick * 1.45f, 128f, false, p)
        p.strokeWidth = r * .075f
        p.color = cyan
        canvas.drawArc(outer, 170f - tick * 1.08f, 92f, false, p)
        p.strokeWidth = r * .052f
        p.color = violet
        canvas.drawArc(outer, 286f + tick * .72f, 56f, false, p)
        p.strokeWidth = r * .032f
        p.color = green
        canvas.drawArc(outer, 35f - tick * .83f, 42f, false, p)

        // Anneau intérieur : plasma plus rapide près de la singularité.
        val inner = RectF(cx - r * 1.48f, cy - r * .43f,
            cx + r * 1.48f, cy + r * .43f)
        p.strokeWidth = r * .052f
        p.color = 0xFF8BEAFF.toInt()
        canvas.drawArc(inner, 195f - tick * 1.9f, 105f, false, p)
        p.strokeWidth = r * .034f
        p.color = 0xFF438BFF.toInt()
        canvas.drawArc(inner, 15f + tick * 1.35f, 92f, false, p)

        // Fragments de plasma sur des orbites elliptiques à vitesses variées.
        for (i in 0 until 30) {
            val angle = Math.toRadians((tick * (1.1f + (i % 5) * .17f) + i * 31f).toDouble())
            val orbit = r * (1.15f + (i % 6) * .145f)
            val px = cx + kotlin.math.cos(angle).toFloat() * orbit * 1.55f
            val py = cy + kotlin.math.sin(angle).toFloat() * orbit * .43f
            p.style = Paint.Style.FILL
            p.color = when (i % 5) {
                0 -> white
                1, 2 -> cyan
                3 -> violet
                else -> green
            }
            canvas.drawCircle(px, py, if (i % 4 == 0) r * .035f else r * .021f, p)
        }
        canvas.restore()

        // Lentille gravitationnelle : la lumière semble contourner le centre.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .052f
        p.color = 0xCC8EDFFF.toInt()
        val lens = RectF(cx - r * 1.13f, cy - r * 1.02f,
            cx + r * 1.13f, cy + r * 1.02f)
        canvas.drawArc(lens, 202f, 136f, false, p)
        p.strokeWidth = r * .028f
        p.color = 0x887C8CFF.toInt()
        canvas.drawArc(lens, 22f, 136f, false, p)

        // Horizon parfaitement noir, sans noyau lumineux.
        p.shader = RadialGradient(cx - r * .10f, cy - r * .12f, r * 1.03f,
            intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF01030A.toInt()),
            floatArrayOf(0f, .78f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r * .88f, p)
        p.shader = null

        // Bord très discret pour détacher l'horizon du disque d'accrétion.
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .025f
        p.color = 0xFF172B48.toInt()
        canvas.drawCircle(cx, cy, r * .90f, p)
        p.style = Paint.Style.FILL
    }
}
