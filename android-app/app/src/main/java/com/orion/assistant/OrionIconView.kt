package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.min

/**
 * Icônes vectorielles cohérentes, dessinées localement sans dépendance externe.
 * Chaque pictogramme reprend les codes visuels familiers des applications Android.
 */
class OrionIconView(
    context: Context,
    private val kind: String,
    private val tint: Int = 0xFF55DFFF.toInt()
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.3f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tint
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        val save = canvas.save()
        canvas.translate((width-side)/2f, (height-side)/2f)
        canvas.scale(side/32f, side/32f)
        paint.color = tint
        paint.style = Paint.Style.STROKE
        when (kind) {
            "home" -> {
                val roof = Path().apply { moveTo(4f,15f); lineTo(16f,5f); lineTo(28f,15f) }
                canvas.drawPath(roof, paint)
                canvas.drawRoundRect(7f,14f,25f,28f,2f,2f,paint)
                canvas.drawRoundRect(13f,19f,19f,28f,1f,1f,paint)
            }
            "messages" -> {
                canvas.drawRoundRect(4f,5f,28f,23f,6f,6f,paint)
                val tail = Path().apply { moveTo(10f,22f); lineTo(8f,28f); lineTo(16f,23f) }
                canvas.drawPath(tail,paint)
                for (x in listOf(11f,16f,21f)) canvas.drawCircle(x,14f,1.1f,paint)
            }
            "memory" -> {
                canvas.drawCircle(16f,16f,10f,paint)
                canvas.drawCircle(16f,16f,5f,paint)
                canvas.drawCircle(16f,16f,1.5f,paint)
                for (a in 0..3) {
                    val angle = a * Math.PI/2
                    val x = 16f + kotlin.math.cos(angle).toFloat()*13f
                    val y = 16f + kotlin.math.sin(angle).toFloat()*13f
                    canvas.drawCircle(x,y,1.4f,paint)
                }
            }
            "knowledge" -> {
                val left = Path().apply { moveTo(16f,9f); cubicTo(11f,5f,7f,7f,4f,8f); lineTo(4f,25f); cubicTo(9f,23f,13f,24f,16f,28f) }
                val right = Path().apply { moveTo(16f,9f); cubicTo(21f,5f,25f,7f,28f,8f); lineTo(28f,25f); cubicTo(23f,23f,19f,24f,16f,28f) }
                canvas.drawPath(left,paint); canvas.drawPath(right,paint); canvas.drawLine(16f,9f,16f,28f,paint)
            }
            "interface" -> {
                for (y in listOf(9f,16f,23f)) canvas.drawLine(5f,y,27f,y,paint)
                canvas.drawCircle(12f,9f,2.5f,paint); canvas.drawCircle(21f,16f,2.5f,paint); canvas.drawCircle(15f,23f,2.5f,paint)
            }
            "settings" -> {
                canvas.drawCircle(16f,16f,5f,paint)
                for (a in 0 until 8) {
                    val ang = a*Math.PI/4
                    val x1=16f+kotlin.math.cos(ang).toFloat()*8f
                    val y1=16f+kotlin.math.sin(ang).toFloat()*8f
                    val x2=16f+kotlin.math.cos(ang).toFloat()*12f
                    val y2=16f+kotlin.math.sin(ang).toFloat()*12f
                    canvas.drawLine(x1,y1,x2,y2,paint)
                }
                canvas.drawCircle(16f,16f,2f,paint)
            }
            "local", "cpu", "ram" -> {
                canvas.drawRoundRect(7f,7f,25f,25f,3f,3f,paint)
                for (i in 0..3) {
                    val v=10f+i*4f
                    canvas.drawLine(v,3f,v,7f,paint); canvas.drawLine(v,25f,v,29f,paint)
                    canvas.drawLine(3f,v,7f,v,paint); canvas.drawLine(25f,v,29f,v,paint)
                }
                if (kind=="ram") {
                    canvas.drawLine(11f,12f,21f,12f,paint); canvas.drawLine(11f,16f,21f,16f,paint); canvas.drawLine(11f,20f,18f,20f,paint)
                } else if (kind=="cpu") {
                    canvas.drawCircle(16f,16f,5f,paint); canvas.drawLine(16f,11f,16f,21f,paint)
                } else {
                    canvas.drawCircle(16f,16f,4f,paint); canvas.drawLine(12f,16f,20f,16f,paint)
                }
            }
            "storage" -> {
                canvas.drawRoundRect(RectF(5f,6f,27f,26f),4f,4f,paint)
                canvas.drawLine(5f,12f,27f,12f,paint)
                canvas.drawCircle(22f,20f,1.5f,paint)
                canvas.drawLine(9f,20f,16f,20f,paint)
            }
            "connections" -> {
                canvas.drawArc(RectF(4f,7f,28f,31f),225f,90f,false,paint)
                canvas.drawArc(RectF(9f,12f,23f,26f),225f,90f,false,paint)
                canvas.drawCircle(16f,25f,1.8f,paint)
                canvas.drawLine(16f,25f,16f,29f,paint)
            }
            "wifi" -> {
                canvas.drawArc(RectF(3f,4f,29f,30f),225f,90f,false,paint)
                canvas.drawArc(RectF(8f,10f,24f,26f),225f,90f,false,paint)
                canvas.drawArc(RectF(13f,16f,19f,22f),225f,90f,false,paint)
                canvas.drawCircle(16f,27f,1.8f,paint)
            }
            "engine" -> {
                canvas.drawCircle(16f,16f,9f,paint); canvas.drawCircle(16f,16f,3f,paint)
                canvas.drawOval(RectF(3f,12f,29f,20f),paint)
                canvas.drawOval(RectF(12f,3f,20f,29f),paint)
            }
            "gemini" -> {
                val sparkle = Path().apply {
                    moveTo(16f,3f); lineTo(19f,12f); lineTo(28f,16f)
                    lineTo(19f,19f); lineTo(16f,29f); lineTo(13f,19f)
                    lineTo(4f,16f); lineTo(13f,12f); close()
                }
                canvas.drawPath(sparkle, paint)
                canvas.drawCircle(26f,6f,1.5f,paint)
                canvas.drawCircle(6f,26f,1.5f,paint)
            }
            "phone" -> {
                val handset = Path().apply {
                    moveTo(9f,5f); cubicTo(6f,5f,5f,8f,6f,11f)
                    cubicTo(8f,20f,12f,24f,21f,26f); cubicTo(24f,27f,27f,25f,27f,22f)
                    lineTo(21f,18f); lineTo(18f,21f); cubicTo(14f,19f,12f,17f,11f,13f)
                    lineTo(14f,10f); close()
                }
                canvas.drawPath(handset, paint)
            }
            "tasks" -> {
                for (y in listOf(9f,16f,23f)) {
                    canvas.drawRoundRect(4f,y-3f,10f,y+3f,1f,1f,paint)
                    canvas.drawLine(14f,y,28f,y,paint)
                }
                canvas.drawLine(5f,9f,7f,11f,paint); canvas.drawLine(7f,11f,10f,7f,paint)
            }
            "info" -> {
                canvas.drawCircle(16f,16f,12f,paint)
                canvas.drawCircle(16f,9f,1f,paint)
                canvas.drawLine(16f,14f,16f,23f,paint)
            }
            "exit" -> {
                canvas.drawRoundRect(4f,5f,19f,27f,2f,2f,paint)
                canvas.drawLine(13f,16f,29f,16f,paint)
                canvas.drawLine(23f,10f,29f,16f,paint)
                canvas.drawLine(23f,22f,29f,16f,paint)
            }
            "mic" -> {
                canvas.drawRoundRect(12f,4f,20f,20f,4f,4f,paint)
                canvas.drawArc(RectF(7f,10f,25f,27f),0f,180f,false,paint)
                canvas.drawLine(16f,27f,16f,30f,paint); canvas.drawLine(11f,30f,21f,30f,paint)
            }
            "stop" -> {
                canvas.drawRoundRect(7f,7f,25f,25f,3f,3f,paint)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(11f,11f,21f,21f,1.5f,1.5f,paint)
                paint.style = Paint.Style.STROKE
            }
            "send" -> {
                val arrow=Path().apply { moveTo(4f,15f); lineTo(28f,4f); lineTo(20f,28f); lineTo(15f,18f); close() }
                canvas.drawPath(arrow,paint); canvas.drawLine(15f,18f,28f,4f,paint)
            }
            else -> canvas.drawCircle(16f,16f,10f,paint)
        }
        canvas.restoreToCount(save)
    }
}
