package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.min

/** Emblème ORION : planète bleue lumineuse entourée d'un anneau orbital. */
class BlackHoleLogoView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size * .39f
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx, cy, r * 1.65f,
            intArrayOf(0x004A9CFF,0x554A8FFF,0x3323D5F4,0x0023D5F4),
            floatArrayOf(0f,.62f,.82f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r*1.65f,paint)
        paint.shader = null
        canvas.save()
        canvas.rotate(-24f,cx,cy)
        ring.set(cx-r*1.65f,cy-r*.58f,cx+r*1.65f,cy+r*.58f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = size*.075f
        paint.color = 0xFF287BDB.toInt()
        canvas.drawArc(ring,190f,155f,false,paint)
        paint.strokeWidth = size*.045f
        paint.color = 0xFF70C8FF.toInt()
        canvas.drawArc(ring,18f,148f,false,paint)
        paint.strokeWidth = size*.025f
        paint.color = 0xFFC5E8FF.toInt()
        canvas.drawArc(ring,205f,115f,false,paint)
        canvas.restore()
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx-r*.28f,cy-r*.32f,r*1.12f,
            intArrayOf(0xFFBDEEFF.toInt(),0xFF3B9BE8.toInt(),0xFF15569E.toInt(),0xFF061A43.toInt()),
            floatArrayOf(0f,.42f,.82f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(cx,cy,r,paint)
        paint.shader = null
        canvas.save()
        val clip = Path().apply { addCircle(cx,cy,r,Path.Direction.CW) }
        canvas.clipPath(clip)
        paint.style = Paint.Style.FILL
        paint.color = 0xAA4FBA7C.toInt()
        val land = Path().apply {
            moveTo(cx-r*.85f,cy-r*.18f); cubicTo(cx-r*.60f,cy-r*.75f,cx-r*.18f,cy-r*.54f,cx-r*.12f,cy-r*.25f)
            cubicTo(cx+r*.02f,cy-r*.02f,cx-r*.24f,cy+r*.22f,cx-r*.40f,cy+r*.48f)
            cubicTo(cx-r*.65f,cy+r*.40f,cx-r*.78f,cy+r*.15f,cx-r*.85f,cy-r*.18f); close()
        }
        canvas.drawPath(land,paint)
        val land2 = Path().apply {
            moveTo(cx+r*.18f,cy-r*.58f); cubicTo(cx+r*.65f,cy-r*.48f,cx+r*.82f,cy-r*.12f,cx+r*.53f,cy+r*.02f)
            cubicTo(cx+r*.42f,cy+r*.22f,cx+r*.58f,cy+r*.42f,cx+r*.28f,cy+r*.60f)
            cubicTo(cx+r*.08f,cy+r*.38f,cx+r*.05f,cy+r*.02f,cx+r*.18f,cy-r*.58f); close()
        }
        canvas.drawPath(land2,paint)
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size*.018f
        paint.color = 0xFFB9E9FF.toInt()
        canvas.drawCircle(cx,cy,r,paint)
        paint.style = Paint.Style.FILL
    }
}
