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

        // Fond épuré : aucune grille ni petits carreaux autour du robot.
        p.shader = RadialGradient(w * .5f, h * .48f, min(w, h) * .62f,
            intArrayOf(0x242A8FCB, 0x100A4778, 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // Cadre rectangulaire extérieur retiré : le robot reste libre sur le HUD.

        val cx = w * .5f
        val cy = h * .49f
        // Silhouette agrandie : davantage de place est accordée à l'armure.
        val radius = min(w * .31f, h * .355f)
        val tick = (System.currentTimeMillis() % 12000L) / 12000f * 360f

        // Aucun cercle ni anneau ne doit entourer le robot.
        // Les effets orbitaux sont réservés au réacteur du plastron.

        // Silhouette d'Ultron : crâne allongé, casque facetté, épaules,
        // plastron segmenté et réacteur ORION. Illustration vectorielle légère.
        drawArmoredCore(canvas, cx, cy, radius, tick)

        drawLabel(canvas, "ORION CORE", cx, 22f * resources.displayMetrics.density, 15f, cyan, true)
        drawLabel(canvas, if (reactorMode) "REACTEUR HOLOGRAPHIQUE" else "CENTRE DE COMMANDE", cx, h - 34f * resources.displayMetrics.density, 10f, white, true)
        drawLabel(canvas, "ORION  •  CORE", 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, true)
        drawLabel(canvas, "LOCAL / CLOUD", w - 22f * resources.displayMetrics.density, 45f * resources.displayMetrics.density, 9f, cyan, true, false, true)
        drawLabel(canvas, "ANALYSE", 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, true)
        drawLabel(canvas, "SYSTÈME", w - 22f * resources.displayMetrics.density, h - 55f * resources.displayMetrics.density, 9f, white, true, false, true)
    }

    /**
     * Représentation stylisée d'Ultron (univers Avengers / Iron Man) :
     * fusion Ultron × Iron Man : casque angulaire, plaques faciales blindées et énergie bleue ORION.
     */
    private fun drawArmoredCore(canvas: Canvas, cx: Float, cy: Float, r: Float, tick: Float) {
        fun shape(points: FloatArray, color: Int, stroke: Boolean = false, width: Float = 1.8f) {
            val path = Path().apply {
                moveTo(cx + points[0] * r, cy + points[1] * r)
                var i = 2
                while (i + 1 < points.size) { lineTo(cx + points[i] * r, cy + points[i + 1] * r); i += 2 }
                close()
            }
            p.shader = null
            p.color = color
            p.style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL
            p.strokeWidth = width
            canvas.drawPath(path, p)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
            p.shader = null; p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width
            p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx + x1*r, cy + y1*r, cx + x2*r, cy + y2*r, p)
        }
        val shadow = 0xFF071426.toInt()
        val steel = 0xFF2763A5.toInt()
        val silver = 0xFF78BFFF.toInt()
        val light = 0xFFDDF4FF.toInt()
        val darkMetal = 0xFF12345A.toInt()
        val red = 0xFF20C8FF.toInt()
        val redGlow = 0xAA168DFF.toInt()

        // Épaules blindées et bras mécaniques.
        shape(floatArrayOf(-1.16f,.40f,-.94f,.12f,-.65f,.18f,-.51f,.48f,-.67f,1.18f,-1.04f,1.12f), shadow, true, 3.4f)
        shape(floatArrayOf(1.16f,.40f,.94f,.12f,.65f,.18f,.51f,.48f,.67f,1.18f,1.04f,1.12f), shadow, true, 3.4f)
        shape(floatArrayOf(-1.06f,.42f,-.91f,.22f,-.69f,.25f,-.57f,.53f,-.77f,.82f), steel)
        shape(floatArrayOf(1.06f,.42f,.91f,.22f,.69f,.25f,.57f,.53f,.77f,.82f), steel)
        shape(floatArrayOf(-.99f,.48f,-.84f,.34f,-.72f,.38f,-.80f,.64f), silver)
        shape(floatArrayOf(.99f,.48f,.84f,.34f,.72f,.38f,.80f,.64f), silver)
        line(-.92f,.25f,-.72f,.33f,light,3.2f)
        line(.92f,.25f,.72f,.33f,light,3.2f)
        line(-.78f,.70f,-.68f,.91f,darkMetal,4f)
        line(.78f,.70f,.68f,.91f,darkMetal,4f)

        // Torse massif en plaques métalliques superposées.
        shape(floatArrayOf(-.72f,.48f,-.48f,.30f,0f,.23f,.48f,.30f,.72f,.48f,.58f,1.38f,0f,1.52f,-.58f,1.38f), shadow, true, 3.8f)
        shape(floatArrayOf(-.64f,.53f,-.39f,.39f,-.12f,.48f,-.22f,.92f,-.52f,1.18f), steel, true, 2f)
        shape(floatArrayOf(.64f,.53f,.39f,.39f,.12f,.48f,.22f,.92f,.52f,1.18f), steel, true, 2f)
        shape(floatArrayOf(-.34f,.46f,0f,.34f,.34f,.46f,.27f,.83f,0f,1.02f,-.27f,.83f), silver)
        line(-.48f,.56f,-.29f,.78f,light,3.2f)
        line(.48f,.56f,.29f,.78f,light,3.2f)
        line(-.53f,1.02f,-.28f,1.23f,darkMetal,4f)
        line(.53f,1.02f,.28f,1.23f,darkMetal,4f)
        line(-.57f,.76f,-.43f,.91f,light,2.4f)
        line(.57f,.76f,.43f,.91f,light,2.4f)
        shape(floatArrayOf(-.22f,.95f,0f,1.08f,.22f,.95f,.16f,1.27f,0f,1.34f,-.16f,1.27f), darkMetal)

        // Cou articulé.
        shape(floatArrayOf(-.25f,.04f,-.20f,-.20f,.20f,-.20f,.25f,.04f,.15f,.30f,-.15f,.30f), darkMetal)
        line(-.19f,.06f,0f,.25f,light,2.2f)
        line(-.42f,-.69f,-.12f,-.66f,light,2.2f)
        line(.42f,-.69f,.12f,-.66f,light,2.2f)
        line(.19f,.06f,0f,.25f,light,2.2f)

        // Tête inspirée d'Ultron : crâne haut et étroit, tempes saillantes, mâchoire segmentée.
        shape(floatArrayOf(-.48f,-.83f,-.37f,-1.08f,-.20f,-1.16f,.20f,-1.16f,.37f,-1.08f,.48f,-.83f,.45f,-.35f,.31f,-.08f,0f,.12f,-.31f,-.08f,-.45f,-.35f), shadow, true, 4.2f)
        shape(floatArrayOf(-.39f,-.82f,-.29f,-1.02f,-.16f,-1.09f,.16f,-1.09f,.29f,-1.02f,.39f,-.82f,.36f,-.39f,.25f,-.15f,0f,.02f,-.25f,-.15f,-.36f,-.39f), silver, true, 2.1f)
        shape(floatArrayOf(-.24f,-1.02f,0f,-1.12f,.24f,-1.02f,.17f,-.83f,0f,-.78f,-.17f,-.83f), light)
        line(0f,-1.06f,0f,-.82f,darkMetal,2.4f)
        shape(floatArrayOf(-.39f,-.72f,-.18f,-.62f,-.04f,-.58f,-.23f,-.47f,-.38f,-.51f), steel)
        shape(floatArrayOf(.39f,-.72f,.18f,-.62f,.04f,-.58f,.23f,-.47f,.38f,-.51f), steel)

        // Yeux bleu électrique brillants, fentes obliques façon Ultron.
        p.shader = RadialGradient(cx - .205f*r, cy - .57f*r, .16f*r,
            intArrayOf(0xFFE8FAFF.toInt(), red, 0x0017AFFF), null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawOval(cx - .37f*r, cy - .625f*r, cx - .04f*r, cy - .49f*r, p)
        p.shader = RadialGradient(cx + .205f*r, cy - .57f*r, .16f*r,
            intArrayOf(0xFFFFE4E8.toInt(), red, 0x00FF1738), null, Shader.TileMode.CLAMP)
        canvas.drawOval(cx + .04f*r, cy - .625f*r, cx + .37f*r, cy - .49f*r, p)
        p.shader = null
        shape(floatArrayOf(-.39f,-.64f,-.12f,-.59f,-.16f,-.53f,-.37f,-.57f), red)
        shape(floatArrayOf(.39f,-.64f,.12f,-.59f,.16f,-.53f,.37f,-.57f), red)

        // Arête nasale, bouche mécanique et plaques de mâchoire.
        shape(floatArrayOf(-.10f,-.54f,0f,-.61f,.10f,-.54f,.07f,-.35f,0f,-.29f,-.07f,-.35f), light)
        line(-.19f,-.36f,0f,-.32f,darkMetal,3f)
        line(0f,-.32f,.19f,-.36f,darkMetal,3f)
        shape(floatArrayOf(-.27f,-.34f,-.08f,-.28f,0f,-.25f,.08f,-.28f,.27f,-.34f,.20f,-.12f,0f,-.03f,-.20f,-.12f), steel, true, 2f)
        line(-.15f,-.18f,.15f,-.18f,shadow,3.5f)
        line(-.11f,-.12f,0f,-.08f,light,1.8f)
        line(.11f,-.12f,0f,-.08f,light,1.8f)
        line(-.43f,-.79f,-.34f,-.68f,light,2.4f)
        line(.43f,-.79f,.34f,-.68f,light,2.4f)
        line(-.29f,-.88f,-.19f,-.91f,light,2f)
        line(.29f,-.88f,.19f,-.91f,light,2f)

        // Réacteur ORION bleu au centre du plastron, cerclé d’arcs énergétiques cyan.
        val coreY = cy + .78f*r
        val coreRadius = .27f*r
        p.shader = RadialGradient(cx, coreY, coreRadius*1.65f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFF9DEBFF.toInt(), redGlow, 0x0017AFFF), null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, coreY, coreRadius*1.65f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = light
        p.strokeWidth = 3.4f
        canvas.drawCircle(cx, coreY, coreRadius, p)
        p.color = cyan
        p.strokeWidth = 2.2f
        canvas.drawCircle(cx, coreY, coreRadius*.78f, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF35CFFF.toInt()
        canvas.drawCircle(cx, coreY, coreRadius*.40f, p)

        // Quelques segments lumineux orbitent autour du réacteur uniquement.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 2.8f
        val orbitRadius = coreRadius*1.72f
        val orbitBounds = RectF(cx-orbitRadius, coreY-orbitRadius, cx+orbitRadius, coreY+orbitRadius)
        for (i in 0 until 4) {
            val angleDeg = tick + i*90f
            val angle = Math.toRadians(angleDeg.toDouble())
            p.color = 0xEE62DFFF.toInt()
            canvas.drawArc(orbitBounds, angleDeg-12f, 24f, false, p)
            p.style = Paint.Style.FILL
            p.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(cx+kotlin.math.cos(angle).toFloat()*orbitRadius,
                coreY+kotlin.math.sin(angle).toFloat()*orbitRadius, .03f*r, p)
            p.style = Paint.Style.STROKE
        }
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
