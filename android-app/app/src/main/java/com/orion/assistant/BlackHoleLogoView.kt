package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.min

/** Logo ORION : singularité noire entourée d'un disque d'accrétion bleu, cyan et violet pâle. */
class BlackHoleLogoView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size * .43f

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, r * 1.35f,
            intArrayOf(0x004A9CFF, 0x664A8FFF, 0x3323D5F4, 0x0023D5F4),
            floatArrayOf(0f, .62f, .82f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 1.35f, paint)
        paint.shader = null

        // Disque incliné : plusieurs arcs lumineux donnent l'effet d'accrétion.
        canvas.save()
        canvas.rotate(-24f, cx, cy)
        ring.set(cx - r * 1.02f, cy - r * .42f, cx + r * 1.02f, cy + r * .42f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = size * .075f
        paint.color = 0xFF287BDB.toInt()
        canvas.drawArc(ring, 190f, 155f, false, paint)
        paint.strokeWidth = size * .045f
        paint.color = 0xFF70C8FF.toInt()
        canvas.drawArc(ring, 18f, 148f, false, paint)
        paint.strokeWidth = size * .025f
        paint.color = 0xFFC5C6FF.toInt()
        canvas.drawArc(ring, 205f, 115f, false, paint)
        paint.strokeWidth = size * .018f
        paint.color = 0xFF59D7B0.toInt()
        canvas.drawArc(ring, 32f, 58f, false, paint)
        canvas.restore()

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx - r * .12f, cy - r * .12f, r * .72f,
            intArrayOf(0xFF050B19.toInt(), 0xFF00030A.toInt(), 0xFF000000.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * .60f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * .018f
        paint.color = 0xFF8ACBFF.toInt()
        canvas.drawCircle(cx, cy, r * .60f, paint)
        paint.style = Paint.Style.FILL
    }
}
