package com.orion.assistant.ui.design

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Noyau ORION animé : trois orbites, arcs cyan/violet et coeur pulsant.
 * Animation strictement visuelle ; elle ne représente aucun état de connexion.
 */
class OrionOrbView(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var rotation = 0f
    private var pulse = 0.5f
    private var animator: ValueAnimator? = null

    init {
        contentDescription = "Noyau visuel ORION"
        minimumWidth = context.dp(112f)
        minimumHeight = context.dp(112f)
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 16000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    rotation = it.animatedValue as Float
                    pulse = 0.5f + 0.5f * kotlin.math.sin(Math.toRadians(rotation.toDouble())).toFloat()
                    invalidate()
                }
            }
        }
        animator?.start()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.25f
        val density = resources.displayMetrics.density
        fun dp(value: Float) = value * density

        // Anneau externe et arcs cyan/violet.
        stroke.strokeWidth = dp(1f)
        stroke.color = android.graphics.Color.argb(45, 180, 220, 235)
        canvas.drawCircle(cx, cy, r * 1.55f, stroke)

        val orbitBounds = RectF(cx - r * 1.55f, cy - r * 1.55f, cx + r * 1.55f, cy + r * 1.55f)
        stroke.strokeWidth = dp(2f)
        stroke.color = OrionColors.Cyan
        canvas.drawArc(orbitBounds, 205f, 72f, false, stroke)
        stroke.color = OrionColors.Purple
        canvas.drawArc(orbitBounds, 35f, 54f, false, stroke)

        // Lueur centrale pulsante.
        val glowRadius = r * (1.18f + pulse * 0.12f)
        fill.shader = RadialGradient(
            cx, cy, glowRadius,
            intArrayOf(
                android.graphics.Color.argb(85, 70, 205, 235),
                android.graphics.Color.argb(18, 50, 150, 190),
                android.graphics.Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowRadius, fill)
        fill.shader = null

        // Trois orbites elliptiques en rotation.
        stroke.strokeWidth = dp(2.2f)
        stroke.color = android.graphics.Color.argb(210, 205, 230, 245)
        val orbit = RectF(cx - r * 0.9f, cy - r * 0.62f, cx + r * 0.9f, cy + r * 0.62f)

        canvas.save()
        canvas.rotate(-32f + rotation, cx, cy)
        canvas.drawOval(orbit, stroke)
        canvas.restore()

        canvas.save()
        canvas.rotate(54f - rotation * 0.72f, cx, cy)
        canvas.drawOval(orbit, stroke)
        canvas.restore()

        canvas.save()
        canvas.rotate(105f + rotation * 0.42f, cx, cy)
        canvas.drawOval(orbit, stroke)
        canvas.restore()

        // Coeur sombre lumineux.
        fill.shader = RadialGradient(
            cx, cy, r * 0.72f,
            intArrayOf(
                android.graphics.Color.rgb(22, 58, 72),
                android.graphics.Color.rgb(5, 14, 22),
                OrionColors.Void
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 0.62f, fill)
        fill.shader = null

        stroke.strokeWidth = dp(2f)
        stroke.color = android.graphics.Color.argb(180, 105, 225, 245)
        canvas.drawCircle(cx, cy, r * 0.62f, stroke)
    }
}
