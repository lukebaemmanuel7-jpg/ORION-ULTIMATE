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
        val radius = min(w * .22f, h * .31f) * .78f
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
        drawConstellations(canvas, w, h, t)
        val cx = w * .5f
        val cy = h * .50f
        val radius = min(w * .22f, h * .31f)
        // Angles continus : le modulo n'est appliqué qu'aux coordonnées trigonométriques,
        // ce qui évite tout saut ou redémarrage perceptible de la séquence.
        drawAccretionDisk(canvas, cx, cy, radius, t)
        postInvalidateDelayed(28L)
    }

    private fun drawSpaceStars(canvas: Canvas, w: Float, h: Float, t: Float) {
        p.style = Paint.Style.FILL
        for (i in 0 until 128) {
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

    /**
     * Constellations décalées dans le temps : apparition douce, maintien lumineux,
     * puis effacement progressif. Les phases sont continues et chaque groupe possède
     * son propre décalage pour éviter un clignotement synchronisé de tout le ciel.
     */
    private fun drawConstellations(canvas: Canvas, w: Float, h: Float, t: Float) {
        val patterns = arrayOf(
            floatArrayOf(.08f,.17f, .15f,.12f, .23f,.16f, .29f,.08f, .35f,.13f, .41f,.07f),
            floatArrayOf(.58f,.14f, .65f,.20f, .72f,.13f, .78f,.22f, .85f,.17f, .92f,.24f),
            floatArrayOf(.12f,.58f, .19f,.51f, .27f,.55f, .31f,.65f, .39f,.61f, .45f,.69f),
            floatArrayOf(.56f,.55f, .63f,.48f, .70f,.54f, .77f,.47f, .83f,.56f, .91f,.50f),
            floatArrayOf(.04f,.83f, .11f,.76f, .18f,.82f, .25f,.74f, .32f,.80f, .39f,.75f),
            floatArrayOf(.60f,.82f, .67f,.75f, .74f,.82f, .81f,.74f, .88f,.81f, .96f,.75f)
        )
        val colors = intArrayOf(0xFF65DFFF.toInt(), 0xFFB9A2FF.toInt(), 0xFF75F0CF.toInt(),
            0xFFFFA5DF.toInt(), 0xFF91BFFF.toInt(), 0xFFC8F58A.toInt())
        for (group in patterns.indices) {
            val phase = ((t.toDouble() * .027 + group * .163) % 1.0).toFloat()
            val fadeIn = ((phase - .035f) / .15f).coerceIn(0f, 1f)
            val fadeOut = ((.79f - phase) / .18f).coerceIn(0f, 1f)
            val envelope = (fadeIn * fadeOut).let { it * it * (3f - 2f * it) }
            if (envelope <= .015f) continue
            val color = colors[group]
            val count = patterns[group].size / 2
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = 1.05f
            p.color = color
            p.alpha = (envelope * 142f).toInt()
            for (i in 0 until count - 1) {
                val x1 = patterns[group][i * 2] * w
                val y1 = patterns[group][i * 2 + 1] * h
                val x2 = patterns[group][(i + 1) * 2] * w
                val y2 = patterns[group][(i + 1) * 2 + 1] * h
                canvas.drawLine(x1, y1, x2, y2, p)
            }
            p.style = Paint.Style.FILL
            for (i in 0 until count) {
                val twinkle = .65f + .35f * sin((t.toDouble() * (1.15 + group * .07) + i * 1.31 + group)).toFloat()
                val x = patterns[group][i * 2] * w
                val y = patterns[group][i * 2 + 1] * h
                p.color = color
                p.alpha = (envelope * twinkle * 245f).toInt().coerceIn(0, 255)
                canvas.drawCircle(x, y, 1.65f + twinkle * .7f, p)
                p.alpha = (envelope * twinkle * 65f).toInt()
                canvas.drawCircle(x, y, 5.2f, p)
            }
        }
        p.alpha = 255
    }

    private fun drawAccretionDisk(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // Halo volumétrique multicolore et ondulation de type aurore boréale.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r * 3.0f,
            intArrayOf(
                0x00000000,
                android.graphics.Color.argb(112, 50, 218, 255),
                android.graphics.Color.argb(178, 89, 105, 255),
                android.graphics.Color.argb(168, 185, 126, 255),
                android.graphics.Color.argb(172, 50, 235, 194),
                android.graphics.Color.argb(132, 255, 104, 210),
                0x00000000
            ),
            floatArrayOf(0f, .29f, .44f, .58f, .70f, .86f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 3.0f, p)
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

        // Rubans de plasma auroral : plusieurs courants elliptiques se croisent
        // à des vitesses différentes pour évoquer la matière accélérée par la gravité.
        for (ribbon in 0 until 6) {
            val pulse = .58f + .42f * sin((t * (.82f + ribbon * .11f) + ribbon * 1.7f).toDouble()).toFloat()
            val oval = RectF(
                cx - r * (1.78f + ribbon * .105f),
                cy - r * (.49f + ribbon * .045f),
                cx + r * (1.78f + ribbon * .105f),
                cy + r * (.49f + ribbon * .045f)
            )
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = r * (.075f - ribbon * .006f)
            p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
            p.alpha = (42f + pulse * 72f).toInt()
            canvas.drawArc(oval, t * (12f + ribbon * 2.6f) + ribbon * 61f,
                72f + pulse * 48f, false, p)
            p.shader = null
            p.strokeWidth = r * .018f
            p.color = aurora[(ribbon + 1) % aurora.size]
            p.alpha = (100f + pulse * 130f).toInt()
            canvas.drawArc(oval, -t * (8f + ribbon * 1.8f) + ribbon * 83f,
                42f + pulse * 28f, false, p)
        }

        // Couronnes fines et lumineuses, avec modulation continue de leur intensité.
        for (ring in 0 until 10) {
            val pulse = .5f + .5f * sin((t * (.75f + ring * .13f) + ring).toDouble()).toFloat()
            p.strokeWidth = r * (.015f + ring * .0045f)
            p.color = ( (105 + pulse * 140).toInt() shl 24) or (aurora[ring % aurora.size] and 0x00FFFFFF)
            val oval = RectF(cx - r * (1.72f + ring * .13f), cy - r * (.54f + ring * .055f),
                cx + r * (1.72f + ring * .13f), cy + r * (.54f + ring * .055f))
            canvas.drawArc(oval, t * (9f + ring * 2f) + ring * 73f, 205f, false, p)
        }

        // Courants de plasma : points orbitaux et traînées lumineuses.
        for (i in 0 until 112) {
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
        for (i in 0 until 42) {
            val a = i * 2.399f + t * (.035f + (i % 5) * .008f)
            val orbit = r * (.12f + (i % 9) * .075f) * (0.94f + .06f * sin((t * .31f + i).toDouble()).toFloat())
            val sx = cx + cos(a.toDouble()).toFloat() * orbit * 1.12f
            val sy = cy + sin(a.toDouble()).toFloat() * orbit * .82f
            val glow = .35f + .65f * (.5f + .5f * sin((t * (1f + i % 3 * .27f) + i * 2f).toDouble()).toFloat())
            p.style = Paint.Style.FILL
            p.color = when (i % 5) {
                0 -> white
                1 -> aurora[0]
                2 -> aurora[2]
                3 -> aurora[4]
                else -> aurora[3]
            }
            p.alpha = (78 + glow * 177).toInt()
            canvas.drawCircle(sx, sy, r * (.009f + (i % 3) * .004f), p)
            p.alpha = (45 + glow * 105).toInt()
            canvas.drawCircle(sx, sy, r * .035f, p)
            if (i % 9 == 0) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = r * .006f
                p.alpha = (45 + glow * 100).toInt()
                canvas.drawLine(sx - r * .035f, sy, sx + r * .035f, sy, p)
                canvas.drawLine(sx, sy - r * .035f, sx, sy + r * .035f, p)
                p.style = Paint.Style.FILL
            }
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
