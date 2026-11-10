package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/**
 * Tableau de bord holographique ORION, dessiné nativement pour rester fluide
 * et léger sur les téléphones Android modestes.
 */
class OrionDashboardView(context: Context, private val interfaceMode: String) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reactorMode = interfaceMode == "REACTOR"
    private val cyan = when (interfaceMode) {
        "REACTOR" -> 0xFF38E8D0.toInt()
        "STEALTH" -> 0xFFFFB84D.toInt()
        "MATRIX" -> 0xFF5BFF8F.toInt()
        else -> 0xFF55DFFF.toInt()
    }
    private val blue = when (interfaceMode) {
        "REACTOR" -> 0xFF168F9B.toInt()
        "STEALTH" -> 0xFF9B5B22.toInt()
        "MATRIX" -> 0xFF168A43.toInt()
        else -> 0xFF2878D8.toInt()
    }
    private val white = 0xFFEAFBFF.toInt()
    private val panel = when (interfaceMode) {
        "STEALTH" -> 0xFF21170D.toInt()
        "MATRIX" -> 0xFF071C10.toInt()
        "REACTOR" -> 0xFF071F25.toInt()
        else -> 0xFF07182B.toInt()
    }
    private val bounds = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        p.style = Paint.Style.FILL
        p.color = panel
        canvas.drawRoundRect(0f, 0f, w, h, 26f, 26f, p)

        p.color = 0x3037BCEB
        p.strokeWidth = 1.6f
        p.style = Paint.Style.STROKE
        var x = 0f
        while (x < w) { canvas.drawLine(x, 0f, x, h, p); x += 28f }
        var y = 0f
        while (y < h) { canvas.drawLine(0f, y, w, y, p); y += 28f }

        p.color = cyan
        p.strokeWidth = 2.4f
        bounds.set(10f, 10f, w - 10f, h - 10f)
        canvas.drawRoundRect(bounds, 22f, 22f, p)

        val cx = w * .5f
        val cy = h * .48f
        val radius = min(w * .205f, h * .34f)
        val tick = (System.currentTimeMillis() % 12000L) / 12000f * 360f

        p.style = Paint.Style.STROKE
        p.strokeWidth = 3.2f
        p.color = 0xAA38BFEA.toInt()
        canvas.drawCircle(cx, cy, radius * 1.62f, p)
        p.color = cyan
        p.strokeWidth = 3.6f
        bounds.set(cx - radius * 1.48f, cy - radius * 1.48f, cx + radius * 1.48f, cy + radius * 1.48f)
        canvas.drawArc(bounds, tick, if (reactorMode) 265f else 205f, false, p)
        p.strokeWidth = 2.4f
        bounds.set(cx - radius * 1.27f, cy - radius * 1.27f, cx + radius * 1.27f, cy + radius * 1.27f)
        canvas.drawArc(bounds, 180f - tick * .65f, if (reactorMode) 245f else 285f, false, p)

        if (reactorMode) {
            p.color = 0xAA38E8D0.toInt()
            p.strokeWidth = 3.2f
            canvas.drawCircle(cx, cy, radius * 1.08f, p)
            canvas.drawCircle(cx, cy, radius * .91f, p)
        } else {
            p.color = 0x884ABFEA.toInt()
            p.strokeWidth = 2.2f
            for (i in 0..7) {
                val a = Math.toRadians((i * 45f + tick).toDouble())
                val r1 = radius * 1.35f
                val r2 = radius * 1.52f
                canvas.drawLine(cx + kotlin.math.cos(a).toFloat() * r1, cy + kotlin.math.sin(a).toFloat() * r1,
                    cx + kotlin.math.cos(a).toFloat() * r2, cy + kotlin.math.sin(a).toFloat() * r2, p)
            }
        }

        // Silhouette d'une armure autonome avancée : casque facetté, épaules,
        // plastron segmenté et réacteur ORION. Illustration vectorielle légère.
        drawArmoredCore(canvas, cx, cy, radius)

        drawLabel(canvas, "ORION CORE", cx, 22f * resources.displayMetrics.density, 15f, cyan, true)
        drawLabel(canvas, if (reactorMode) "REACTEUR HOLOGRAPHIQUE" else "CENTRE DE COMMANDE", cx, h - 34f * resources.displayMetrics.density, 10f, white, true)
        drawLabel(canvas, "ORION  •  CORE", 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, true)
        drawLabel(canvas, "LOCAL / CLOUD", w - 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, false, true)
        drawLabel(canvas, "ANALYSE", 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, true)
        drawLabel(canvas, "SYSTÈME", w - 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, false, true)
    }

    private fun drawArmoredCore(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        fun path(points: FloatArray, color: Int, stroke: Boolean = false, width: Float = 1.8f) {
            val shape = Path().apply {
                moveTo(cx + points[0] * r, cy + points[1] * r)
                var i = 2
                while (i + 1 < points.size) { lineTo(cx + points[i] * r, cy + points[i + 1] * r); i += 2 }
                close()
            }
            p.shader = null
            p.color = color
            p.style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL
            p.strokeWidth = width
            canvas.drawPath(shape, p)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
            p.shader = null; p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width
            p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx + x1 * r, cy + y1 * r, cx + x2 * r, cy + y2 * r, p)
        }

        val dark = 0xFF031126.toInt()
        val armor = 0xFF092C50.toInt()
        val edge = 0xFF4CCEFF.toInt()
        val highlight = 0xFFBCEFFF.toInt()

        // Bras et épaules blindés.
        path(floatArrayOf(-1.12f,.66f, -.92f,.24f, -.63f,.15f, -.48f,.43f, -.62f,1.20f, -1.02f,1.12f), dark, true, 3.6f)
        path(floatArrayOf(1.12f,.66f, .92f,.24f, .63f,.15f, .48f,.43f, .62f,1.20f, 1.02f,1.12f), dark, true, 3.6f)
        path(floatArrayOf(-1.02f,.58f, -.88f,.29f, -.63f,.25f, -.52f,.52f, -.76f,.77f), armor)
        path(floatArrayOf(1.02f,.58f, .88f,.29f, .63f,.25f, .52f,.52f, .76f,.77f), armor)
        line(-.94f,.48f,-.69f,.37f,edge,3.6f)
        line(.94f,.48f,.69f,.37f,edge,3.6f)

        // Plastron principal et plaques pectorales.
        path(floatArrayOf(-.72f,.54f, -.48f,.34f, 0f,.27f, .48f,.34f, .72f,.54f, .57f,1.34f, 0f,1.48f, -.57f,1.34f), dark, true, 3.8f)
        path(floatArrayOf(-.62f,.59f, -.37f,.43f, -.13f,.53f, -.22f,.94f, -.53f,1.13f), armor, true, 2.2f)
        path(floatArrayOf(.62f,.59f, .37f,.43f, .13f,.53f, .22f,.94f, .53f,1.13f), armor, true, 2.2f)
        line(-.46f,.62f,-.29f,.78f,edge,2.8f)
        line(.46f,.62f,.29f,.78f,edge,2.8f)
        line(-.42f,1.13f,-.18f,1.25f,edge,2.4f)
        line(.42f,1.13f,.18f,1.25f,edge,2.4f)

        // Cou et casque angulaire.
        path(floatArrayOf(-.27f,.10f, -.24f,-.18f, .24f,-.18f, .27f,.10f, .16f,.31f, -.16f,.31f), dark, true, 3.2f)
        path(floatArrayOf(-.48f,-.83f, -.28f,-1.02f, .28f,-1.02f, .48f,-.83f, .43f,-.26f, .25f,.02f, 0f,.12f, -.25f,.02f, -.43f,-.26f), dark, true, 4.2f)
        path(floatArrayOf(-.37f,-.78f, -.23f,-.91f, .23f,-.91f, .37f,-.78f, .33f,-.34f, .18f,-.10f, 0f,-.02f, -.18f,-.10f, -.33f,-.34f), armor, true, 2.2f)
        path(floatArrayOf(-.31f,-.47f, -.14f,-.42f, -.04f,-.35f, -.20f,-.29f, -.35f,-.34f), highlight)
        path(floatArrayOf(.31f,-.47f, .14f,-.42f, .04f,-.35f, .20f,-.29f, .35f,-.34f), highlight)
        path(floatArrayOf(-.18f,-.17f, 0f,-.10f, .18f,-.17f, .13f,.00f, 0f,.07f, -.13f,.00f), dark, true, 1.2f)
        line(-.14f,.03f,.14f,.03f,edge,2.2f)

        // Noyau énergétique ORION : halo, lignes de flux et points orbitaux.
        val coreY = cy + .78f*r
        p.shader = RadialGradient(cx, coreY, .78f*r,
            intArrayOf(0x6638DFFF, 0x3338DFFF, 0x003078D8),
            null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, coreY, .78f*r, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = 0xAA8CEEFF.toInt()
        p.strokeWidth = 2.2f
        canvas.drawCircle(cx, coreY, .66f*r, p)
        p.color = cyan
        p.strokeWidth = 3.2f
        canvas.drawArc(RectF(cx - .58f*r, coreY - .58f*r, cx + .58f*r, coreY + .58f*r), 205f, 135f, false, p)
        canvas.drawArc(RectF(cx - .58f*r, coreY - .58f*r, cx + .58f*r, coreY + .58f*r), 25f, 135f, false, p)
        // Huit nervures lumineuses convergent vers le réacteur.
        p.strokeWidth = 2.4f
        p.color = 0xCC62DFFF.toInt()
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val sx = cx + kotlin.math.cos(a).toFloat() * .68f*r
            val sy = coreY + kotlin.math.sin(a).toFloat() * .68f*r
            val ex = cx + kotlin.math.cos(a).toFloat() * .42f*r
            val ey = coreY + kotlin.math.sin(a).toFloat() * .42f*r
            canvas.drawLine(sx, sy, ex, ey, p)
            p.style = Paint.Style.FILL
            canvas.drawCircle(sx, sy, .035f*r, p)
            p.style = Paint.Style.STROKE
        }
        p.shader = RadialGradient(cx, coreY, .34f*r,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFB7F7FF.toInt(), cyan, 0x003078D8),
            null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy + .78f*r, .31f*r, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = highlight; p.strokeWidth = 3.4f
        canvas.drawCircle(cx, cy + .78f*r, .28f*r, p)
        p.color = cyan; p.strokeWidth = 4.4f
        canvas.drawCircle(cx, cy + .78f*r, .36f*r, p)
        p.color = 0xAAFFFFFF.toInt(); p.strokeWidth = 2.2f
        bounds.set(cx - .43f*r, cy + .35f*r, cx + .43f*r, cy + 1.21f*r)
        canvas.drawArc(bounds, 205f, 250f, false, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF031126.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        p.textSize = .115f*r
        canvas.drawText("ORION", cx, cy + .82f*r, p)
        p.textSize = .075f*r
        canvas.drawText("CORE", cx, cy + .96f*r, p)
        p.shader = null
        p.style = Paint.Style.FILL
    }

    private fun drawLabel(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, left: Boolean = false, alignRight: Boolean = false) {
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = color
        p.textSize = size * resources.displayMetrics.density
        p.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.DEFAULT
        p.textAlign = if (left) Paint.Align.LEFT else if (alignRight) Paint.Align.RIGHT else Paint.Align.CENTER
        canvas.drawText(value, x, y, p)
    }
}
