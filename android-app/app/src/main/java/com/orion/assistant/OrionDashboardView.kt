package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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

        p.color = 0x1837BCEB
        p.strokeWidth = 1f
        p.style = Paint.Style.STROKE
        val step = 28f
        var x = 0f
        while (x < w) { canvas.drawLine(x, 0f, x, h, p); x += step }
        var y = 0f
        while (y < h) { canvas.drawLine(0f, y, w, y, p); y += step }

        p.color = cyan
        p.strokeWidth = 1.4f
        bounds.set(10f, 10f, w - 10f, h - 10f)
        canvas.drawRoundRect(bounds, 22f, 22f, p)

        val cx = w * .5f
        val cy = h * .48f
        val radius = min(w * .205f, h * .34f)
        val tick = (System.currentTimeMillis() % 12000L) / 12000f * 360f

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = 0x6638BFEA
        canvas.drawCircle(cx, cy, radius * 1.62f, p)
        p.color = cyan
        p.strokeWidth = 2.4f
        bounds.set(cx - radius * 1.48f, cy - radius * 1.48f, cx + radius * 1.48f, cy + radius * 1.48f)
        canvas.drawArc(bounds, tick, if (reactorMode) 265f else 205f, false, p)
        p.strokeWidth = 1.4f
        bounds.set(cx - radius * 1.27f, cy - radius * 1.27f, cx + radius * 1.27f, cy + radius * 1.27f)
        canvas.drawArc(bounds, 180f - tick * .65f, if (reactorMode) 245f else 285f, false, p)

        if (reactorMode) {
            p.color = 0xAA38E8D0.toInt()
            p.strokeWidth = 2f
            canvas.drawCircle(cx, cy, radius * 1.08f, p)
            canvas.drawCircle(cx, cy, radius * .91f, p)
        } else {
            p.color = 0x884ABFEA.toInt()
            p.strokeWidth = 1.2f
            for (i in 0..7) {
                val a = Math.toRadians((i * 45f + tick).toDouble())
                val r1 = radius * 1.35f
                val r2 = radius * 1.52f
                canvas.drawLine(cx + kotlin.math.cos(a).toFloat() * r1, cy + kotlin.math.sin(a).toFloat() * r1,
                    cx + kotlin.math.cos(a).toFloat() * r2, cy + kotlin.math.sin(a).toFloat() * r2, p)
            }
        }

        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, radius, intArrayOf(0xFFE8FFFF.toInt(), cyan, blue, 0x003078D8), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, p)
        p.shader = null
        p.color = 0xAAFFFFFF.toInt()
        canvas.drawCircle(cx - radius * .22f, cy - radius * .24f, radius * .12f, p)

        // Stylised ORION android bust: vector-only so the dashboard needs no remote image
        // and remains crisp on different phone densities.
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = 0xFF031126.toInt()
        val head = RectF(cx - radius * .48f, cy - radius * .76f, cx + radius * .48f, cy + radius * .22f)
        canvas.drawRoundRect(head, radius * .28f, radius * .28f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f
        p.color = cyan
        canvas.drawRoundRect(head, radius * .28f, radius * .28f, p)
        p.style = Paint.Style.FILL
        p.color = 0xFFBFEFFF.toInt()
        canvas.drawRoundRect(cx - radius * .31f, cy - radius * .22f, cx - radius * .09f, cy - radius * .13f, 5f, 5f, p)
        canvas.drawRoundRect(cx + radius * .09f, cy - radius * .22f, cx + radius * .31f, cy - radius * .13f, 5f, 5f, p)
        p.color = 0xFF031126.toInt()
        val torso = android.graphics.Path().apply {
            moveTo(cx - radius * .78f, cy + radius * 1.15f)
            lineTo(cx - radius * .60f, cy + radius * .48f)
            quadTo(cx, cy + radius * .12f, cx + radius * .60f, cy + radius * .48f)
            lineTo(cx + radius * .78f, cy + radius * 1.15f)
            close()
        }
        canvas.drawPath(torso, p)
        p.style = Paint.Style.STROKE
        p.color = cyan
        p.strokeWidth = 2f
        canvas.drawPath(torso, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF0B4C87.toInt()
        canvas.drawCircle(cx, cy + radius * .72f, radius * .20f, p)
        p.style = Paint.Style.STROKE
        p.color = 0xFF8CEBFF.toInt()
        p.strokeWidth = 2f
        canvas.drawCircle(cx, cy + radius * .72f, radius * .20f, p)

        drawLabel(canvas, "ORION CORE", cx, 22f * resources.displayMetrics.density, 15f, cyan, true)
        drawLabel(canvas, if (reactorMode) "REACTEUR HOLOGRAPHIQUE" else "CENTRE DE COMMANDE", cx, h - 34f * resources.displayMetrics.density, 10f, white, true)
        drawLabel(canvas, "ORION  •  CORE", 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, true)
        drawLabel(canvas, "LOCAL / CLOUD", w - 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, false, true)
        drawLabel(canvas, "ANALYSE", 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, true)
        drawLabel(canvas, "SYSTÈME", w - 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, false, true)

        // Keep the dashboard static between UI events. A perpetual 80 ms redraw loop
        // repeatedly rasterized the grid, arcs and radial gradient, wasting CPU on
        // low-memory phones and making message scrolling/typing feel choppy.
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
