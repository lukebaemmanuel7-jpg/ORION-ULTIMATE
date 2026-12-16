package com.orion.assistant.ui.design

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/** Noyau ORION animé, purement visuel : aucun état de connexion n'est simulé. */
class OrionOrbView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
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
            animator = ValueAnimator.ofFloat(0.35f, 0.85f).apply {
                duration = 2000L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    pulse = it.animatedValue as Float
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
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) * 0.30f).coerceAtLeast(context.dp(1f).toFloat())
        val glowRadius = radius * (2.0f + pulse * 0.35f)

        paint.clear()
        paint.shader = RadialGradient(
            cx, cy, glowRadius,
            intArrayOf(
                OrionColors.AccentBright,
                OrionColors.Accent,
                android.graphics.Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowRadius, paint)

        paint.shader = null
        paint.color = OrionColors.Accent
        paint.alpha = 210
        canvas.drawCircle(cx, cy, radius, paint)

        paint.color = OrionColors.AccentBright
        paint.alpha = 235
        canvas.drawCircle(cx, cy, radius * 0.66f, paint)

        paint.color = OrionColors.Text
        paint.alpha = 245
        canvas.drawCircle(cx, cy, radius * 0.27f, paint)

        paint.alpha = 255
    }
}
