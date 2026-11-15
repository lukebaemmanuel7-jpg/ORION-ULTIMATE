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
 * Planète bleue ORION : sphère océanique, continents lumineux et anneaux orbitaux.
 * Les phases reposent sur le temps écoulé, sans remise à zéro visible des animations.
 */
class OrionDashboardView(
    context: Context,
    private val interfaceMode: String,
    private val haloIntensity: Float = 0.72f,
    private val orbitSpeed: Float = 0.65f,
    private val constellationsEnabled: Boolean = true,
    private val planetStyle: String = "OCEAN",
    private val planetScale: Float = 1.0f,
    private val atmosphereIntensity: Float = 0.72f
) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // Palette de la planète : la sélection change réellement la surface et ses halos.
    private val palette = when (planetStyle) {
        "CYAN" -> intArrayOf(0xFFBDF8FF.toInt(), 0xFF31B9D8.toInt(), 0xFF08749D.toInt(), 0xFF062B4A.toInt())
        "VIOLET" -> intArrayOf(0xFFE0D0FF.toInt(), 0xFF9876D8.toInt(), 0xFF563D9B.toInt(), 0xFF20133F.toInt())
        "EMERALD" -> intArrayOf(0xFFC0FFE8.toInt(), 0xFF35B99A.toInt(), 0xFF08765F.toInt(), 0xFF062E35.toInt())
        else -> intArrayOf(0xFFB8E8FF.toInt(), 0xFF398FD8.toInt(), 0xFF14529B.toInt(), 0xFF061B45.toInt())
    }
    private val cyan = palette[0]
    private val blue = palette[1]
    private val violet = 0xFF8580C8.toInt()
    private val green = 0xFF55A88F.toInt()
    private val aurora = when (interfaceMode) {
        "NEO_DARK" -> intArrayOf(0xFF55D69B.toInt(), 0xFF9DE8C4.toInt(), 0xFF4B8F79.toInt(),
            0xFF9A7AE0.toInt(), 0xFF58C7B1.toInt(), 0xFF246B59.toInt())
        "SATELLITE" -> intArrayOf(0xFFFFC66E.toInt(), 0xFFFFE0A3.toInt(), 0xFF8BAFCB.toInt(),
            0xFFD18B45.toInt(), 0xFF67C9D8.toInt(), 0xFF6F819D.toInt())
        "LIGHT_STARK" -> intArrayOf(0xFF2A69BE.toInt(), 0xFF70A7E8.toInt(), 0xFFB7D4F4.toInt(),
            0xFF426DA6.toInt(), 0xFF8AB8E8.toInt(), 0xFF315A91.toInt())
        "AURORA" -> intArrayOf(0xFF7AF0D8.toInt(), 0xFF38B8A8.toInt(), 0xFF146C82.toInt(),
            0xFF83A9E8.toInt(), 0xFF51C7C0.toInt(), 0xFF17475F.toInt())
        "CRIMSON" -> intArrayOf(0xFFFFB6CB.toInt(), 0xFFE05A83.toInt(), 0xFF8C254D.toInt(),
            0xFFFF8C9F.toInt(), 0xFFC34D75.toInt(), 0xFF501D3A.toInt())
        else -> intArrayOf(palette[1], palette[0], 0xFF7778C2.toInt(),
            0xFF8580C8.toInt(), 0xFF55A88F.toInt(), 0xFF367E83.toInt())
    }
    private val startNanos = System.nanoTime()

    /** La surface de la planète centrale déclenche la conversation vocale. */
    fun isReactorTouch(x: Float, y: Float): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val radius = min(w * .22f, h * .31f) * planetScale.coerceIn(.80f, 1.20f) * .78f
        val dx = x - w * .5f
        val dy = y - h * .43f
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
            intArrayOf(0x182A8FCB, 0x101A5E9A, 0x081B2548, 0x00000000),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        drawSpaceStars(canvas, w, h, t)
        if (constellationsEnabled) drawConstellations(canvas, w, h, t)
        val cx = w * .5f
        val cy = h * .43f
        val radius = min(w * .22f, h * .31f) * planetScale.coerceIn(.80f, 1.20f)
        // Angles continus : le modulo n'est appliqué qu'aux coordonnées trigonométriques,
        // ce qui évite tout saut ou redémarrage perceptible de la séquence.
        drawAccretionDisk(canvas, cx, cy, radius, t)
        postInvalidateDelayed(42L)
    }

    private fun drawSpaceStars(canvas: Canvas, w: Float, h: Float, t: Float) {
        p.style = Paint.Style.FILL
        for (i in 0 until 128) {
            val x = ((i * 73 + 19) % 997) / 997f * w
            val y = ((i * 137 + 43) % 991) / 991f * h
            val phase = t * (0.16f + (i % 7) * .035f) + i * 1.73f
            val pulse = (sin(phase.toDouble()).toFloat() + 1f) * .5f
            val alpha = (24 + pulse * 72).toInt().coerceIn(0, 110)
            p.color = (alpha shl 24) or (0xDDEEFF)
            val radius = .40f + (i % 4) * .22f + pulse * .16f
            canvas.drawCircle(x, y, radius, p)
            if (i % 13 == 0) {
                p.color = (alpha / 4 shl 24) or 0x55BFFF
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
        // Positions schématiques inspirées des tracés astronomiques reconnus.
        // Les figures sont nommées et leurs étoiles restent fixes dans le ciel.
        val patterns = arrayOf(
            // Orion : épaules, ceinture alignée et deux pieds.
            floatArrayOf(.13f,.13f, .23f,.15f, .17f,.25f, .20f,.25f, .23f,.25f, .12f,.35f, .27f,.34f),
            // Grande Ourse : bol de la Grande Casserole et manche.
            floatArrayOf(.63f,.11f, .70f,.13f, .72f,.20f, .65f,.19f, .59f,.21f, .53f,.24f, .47f,.27f),
            // Cassiopée : son célèbre W.
            floatArrayOf(.08f,.55f, .14f,.48f, .20f,.56f, .26f,.48f, .33f,.54f),
            // Cygne : croix du Nord.
            floatArrayOf(.60f,.43f, .65f,.53f, .70f,.62f, .63f,.52f, .56f,.57f, .65f,.53f),
            // Lyre : Vega et le petit parallélogramme.
            floatArrayOf(.09f,.75f, .16f,.79f, .22f,.75f, .20f,.69f, .14f,.68f, .16f,.79f),
            // Scorpion : courbe descendante jusqu'au dard.
            floatArrayOf(.61f,.72f, .68f,.69f, .74f,.72f, .79f,.78f, .83f,.84f, .89f,.82f, .93f,.75f)
        )
        val colors = intArrayOf(0xFF65BFFF.toInt(), 0xFF8580C8.toInt(), 0xFF55A88F.toInt(),
            0xFF397DBB.toInt(), 0xFF7778C2.toInt(), 0xFF367E83.toInt())
        for (group in patterns.indices) {
            val phase = ((t.toDouble() * .006 + group * .163) % 1.0).toFloat()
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
                val twinkle = .78f + .22f * sin((t.toDouble() * (.34 + group * .025) + i * 1.31 + group)).toFloat()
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
        // Halo volumétrique très discret, limité aux bleus, verts et violets.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r * 3.0f,
            intArrayOf(
                0x00000000,
                android.graphics.Color.argb(28, 50, 145, 205),
                android.graphics.Color.argb(42, 89, 105, 190),
                android.graphics.Color.argb(34, 115, 108, 190),
                android.graphics.Color.argb(38, 50, 145, 125),
                android.graphics.Color.argb(22, 50, 125, 145),
                0x00000000
            ),
            floatArrayOf(0f, .29f, .44f, .58f, .70f, .86f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 3.0f, p)
        p.shader = null

        // Une ceinture principale tourne lentement ; toutes les nappes restent solidaires.
        canvas.save()
        val beltAngle = -12f + t * (1.05f * orbitSpeed) + sin((t * .035f).toDouble()).toFloat() * .45f
        canvas.rotate(beltAngle, cx, cy)
        val outer = RectF(cx - r * 2.2f, cy - r * .78f, cx + r * 2.2f, cy + r * .78f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .16f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        p.alpha = (72f * haloIntensity).toInt()
        canvas.drawOval(outer, p)
        p.alpha = 255
        p.shader = null
        p.strokeWidth = r * .085f
        p.color = 0x553F91C8
        canvas.drawArc(outer, 0f, 106f, false, p)
        p.strokeWidth = r * .052f
        p.color = cyan
        p.alpha = 92
        canvas.drawArc(outer, 160f, 84f, false, p)
        p.strokeWidth = r * .038f
        p.color = violet
        p.alpha = 76
        canvas.drawArc(outer, 278f, 62f, false, p)
        p.strokeWidth = r * .028f
        p.color = green
        p.alpha = 82
        canvas.drawArc(outer, 34f, 48f, false, p)
        p.alpha = 255

        // Rubans de plasma auroral : plusieurs courants elliptiques se croisent
        // à des vitesses différentes pour évoquer la matière accélérée par la gravité.
        for (ribbon in 0 until 6) {
            val pulse = .72f + .28f * sin((t * (.22f + ribbon * .025f) + ribbon * 1.7f).toDouble()).toFloat()
            val oval = RectF(
                cx - r * (1.78f + ribbon * .105f),
                cy - r * (.49f + ribbon * .045f),
                cx + r * (1.78f + ribbon * .105f),
                cy + r * (.49f + ribbon * .045f)
            )
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = r * (.045f - ribbon * .003f)
            p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
            p.alpha = (18f + pulse * 34f).toInt()
            canvas.drawArc(oval, ribbon * 61f,
                66f + pulse * 24f, false, p)
            p.shader = null
            p.strokeWidth = r * .010f
            p.color = aurora[(ribbon + 1) % aurora.size]
            p.alpha = (38f + pulse * 48f).toInt()
            canvas.drawArc(oval, ribbon * 83f,
                42f + pulse * 28f, false, p)
        }

        // Couronnes fines et lumineuses, avec modulation continue de leur intensité.
        for (ring in 0 until 10) {
            val pulse = .72f + .28f * sin((t * (.18f + ring * .018f) + ring).toDouble()).toFloat()
            p.strokeWidth = r * (.015f + ring * .0045f)
            p.color = ( (24 + pulse * 36).toInt() shl 24) or (aurora[ring % aurora.size] and 0x00FFFFFF)
            val oval = RectF(cx - r * (1.72f + ring * .13f), cy - r * (.54f + ring * .055f),
                cx + r * (1.72f + ring * .13f), cy + r * (.54f + ring * .055f))
            canvas.drawArc(oval, ring * 73f, 205f, false, p)
        }

        // Particules orbitaires synchronisées avec la ceinture et le noyau.
        for (i in 0 until 112) {
            val angle = t * (0.0663f * orbitSpeed) + i * .91f
            val orbit = r * (1.05f + (i % 8) * .145f)
            val px = cx + cos(angle.toDouble()).toFloat() * orbit * 1.62f
            val py = cy + sin(angle.toDouble()).toFloat() * orbit * .42f
            val pulse = .72f + .28f * sin((t * (.34f + i % 4 * .035f) + i).toDouble()).toFloat()
            p.color = when (i % 6) {
                0 -> aurora[0]
                1 -> aurora[1]
                2 -> aurora[2]
                3 -> aurora[3]
                4 -> aurora[4]
                else -> aurora[5]
            }
            p.alpha = (32 + pulse * 58).toInt()
            p.style = Paint.Style.FILL
            canvas.drawCircle(px, py, r * (.010f + (i % 3) * .003f), p)
            p.alpha = 24
            p.strokeWidth = r * .006f
            p.style = Paint.Style.STROKE
            canvas.drawLine(px, py, px - cos(angle.toDouble()).toFloat() * r * .11f,
                py - sin(angle.toDouble()).toFloat() * r * .035f, p)
        }
        p.alpha = 255
        canvas.restore()

        // Lentille gravitationnelle : deux arcs lumineux suggèrent la lumière déviée autour du centre.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * .038f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        val lens = RectF(cx - r * 1.13f, cy - r * 1.02f, cx + r * 1.13f, cy + r * 1.02f)
        p.alpha = 48
        canvas.drawArc(lens, t * 3.8f + 195f, 138f, false, p)
        canvas.drawArc(lens, -t * 3.8f + 18f, 112f, false, p)
        p.alpha = 255
        p.shader = null

        // Sphère bleue : dégradé volumétrique, continents stylisés et atmosphère cyan.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx - r * .28f, cy - r * .34f, r * 1.18f,
            palette,
            floatArrayOf(0f, .38f, .78f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * .88f, p)
        p.shader = null
        val planetClip = Path().apply { addCircle(cx, cy, r * .88f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(planetClip)
        p.style = Paint.Style.FILL
        p.color = 0x8849B978.toInt()
        val continentOne = Path().apply {
            moveTo(cx-r*.70f, cy-r*.15f); cubicTo(cx-r*.56f,cy-r*.48f,cx-r*.22f,cy-r*.48f,cx-r*.12f,cy-r*.25f)
            cubicTo(cx+r*.04f,cy-r*.10f,cx-r*.02f,cy+r*.04f,cx-r*.24f,cy+r*.10f)
            cubicTo(cx-r*.36f,cy+r*.31f,cx-r*.60f,cy+r*.22f,cx-r*.70f,cy-r*.15f); close()
        }
        val continentTwo = Path().apply {
            moveTo(cx+r*.12f,cy-r*.52f); cubicTo(cx+r*.40f,cy-r*.55f,cx+r*.68f,cy-r*.30f,cx+r*.60f,cy-r*.08f)
            cubicTo(cx+r*.46f,cy+r*.04f,cx+r*.56f,cy+r*.27f,cx+r*.30f,cy+r*.44f)
            cubicTo(cx+r*.08f,cy+r*.30f,cx+r*.04f,cy+r*.02f,cx+r*.12f,cy-r*.52f); close()
        }
        // Rotation longitudinale continue : les continents défilent et se raccordent sur la face opposée.
        val rotationOffset = ((t * .12f * orbitSpeed * r) % (r * 3f)) - r * 1.5f
        for (offset in listOf(rotationOffset - r * 3f, rotationOffset, rotationOffset + r * 3f)) {
            canvas.save()
            canvas.translate(offset, 0f)
            canvas.drawPath(continentOne, p)
            canvas.drawPath(continentTwo, p)
            canvas.restore()
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .025f
        p.color = 0x6658D7FF
        for (i in 0..4) {
            val yy = cy - r*.58f + i*r*.29f
            canvas.drawArc(RectF(cx-r*.82f, yy-r*.15f, cx+r*.82f, yy+r*.15f), 195f, 150f, false, p)
        }
        canvas.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .035f
        p.color = 0xFF8BDFFF.toInt()
        p.alpha = 180
        canvas.drawCircle(cx, cy, r * .88f, p)
        p.alpha = 255
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx-r*.34f,cy-r*.42f,r*.72f,
            intArrayOf(
                android.graphics.Color.argb((102f * atmosphereIntensity.coerceIn(.2f, 1f)).toInt(),
                    android.graphics.Color.red(cyan), android.graphics.Color.green(cyan), android.graphics.Color.blue(cyan)),
                android.graphics.Color.TRANSPARENT
            ),null,Shader.TileMode.CLAMP)
        p.alpha = (255f * atmosphereIntensity.coerceIn(.2f, 1f)).toInt()
        canvas.drawCircle(cx,cy,r*.88f,p)
        p.alpha = 255
        p.shader = null

        // Anneau d'horizon lumineux, qui conserve le bord noir comme seule zone tactile.
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * .024f
        p.shader = android.graphics.SweepGradient(cx, cy, aurora, null)
        canvas.drawCircle(cx, cy, r * .89f, p)
        p.shader = null
        p.style = Paint.Style.FILL
        drawCosmicCore(canvas, cx, cy, r, t)
    }

    /** Réacteur central ORION : cœur lumineux, couronnes et satellites animés. */
    private fun drawCosmicCore(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        val pulse = .88f + .12f * sin((t * 1.35f).toDouble()).toFloat()
        val coreR = r * .145f * pulse
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r * .34f,
            intArrayOf(0xA8DDFBFF.toInt(), 0x6653C9FF, 0x283E9DFF, 0x00000000),
            floatArrayOf(0f, .24f, .62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * .34f, p)
        p.shader = null
        for (i in 0..2) {
            canvas.save()
            canvas.rotate((t * (if (i % 2 == 0) 17f else -13f) + i * 58f) % 360f, cx, cy)
            val oval = RectF(cx - r * (.205f + i * .035f), cy - r * (.085f + i * .012f),
                cx + r * (.205f + i * .035f), cy + r * (.085f + i * .012f))
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = r * (.010f + i * .002f)
            p.color = when (i) { 0 -> 0xCCBDF6FF.toInt(); 1 -> 0xAA54D9FF.toInt(); else -> 0x887C9BFF.toInt() }
            p.alpha = 170 - i * 28
            canvas.drawArc(oval, 18f + i * 71f, 248f - i * 22f, false, p)
            canvas.restore()
        }
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx - coreR * .32f, cy - coreR * .38f, coreR * 1.45f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFDDF8FF.toInt(), 0xFF62D5FF.toInt(), 0xFF176DAF.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, coreR, p)
        p.shader = null
        for (i in 0 until 4) {
            val a = t * (.72f + i * .09f) + i * (Math.PI / 2.0)
            val orbit = r * (.245f + (i % 2) * .035f)
            val sx = cx + cos(a).toFloat() * orbit
            val sy = cy + sin(a).toFloat() * orbit * .43f
            p.color = if (i % 2 == 0) 0xFFE5FAFF.toInt() else 0xFF68D9FF.toInt()
            p.alpha = (190 + 55 * sin((t * 1.7f + i).toDouble()).toFloat()).toInt().coerceIn(120, 255)
            canvas.drawCircle(sx, sy, r * .012f, p)
            p.alpha = 75
            canvas.drawCircle(sx, sy, r * .035f, p)
        }
        p.alpha = 255
        p.style = Paint.Style.FILL
    }
}
