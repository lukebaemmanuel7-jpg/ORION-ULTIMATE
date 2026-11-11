package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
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
        else -> 0xFF79BFFF.toInt()
    }
    private val blue = when (interfaceMode) {
        "REACTOR" -> 0xFF168F9B.toInt()
        "STEALTH" -> 0xFF9B5B22.toInt()
        "MATRIX" -> 0xFF168A43.toInt()
        else -> 0xFF245FAF.toInt()
    }
    private val white = 0xFFEAFBFF.toInt()
    private val panel = when (interfaceMode) {
        "STEALTH" -> 0xFF21170D.toInt()
        "MATRIX" -> 0xFF071C10.toInt()
        "REACTOR" -> 0xFF071F25.toInt()
        else -> 0xFF09172D.toInt()
    }
    private val bounds = RectF()

    /** Seule la zone circulaire du réacteur central répond au toucher. */
    fun isReactorTouch(x: Float, y: Float): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val cx = w * .5f
        val cy = h * .49f
        val r = min(w * .40f, h * .31f)
        val reactorY = cy + .78f * r
        val touchRadius = .43f * r
        val dx = x - cx
        val dy = y - reactorY
        return dx * dx + dy * dy <= touchRadius * touchRadius
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        p.style = Paint.Style.FILL
        p.color = panel
        canvas.drawRoundRect(0f, 0f, w, h, 26f, 26f, p)

        // Aurores boréales discrètes : rubans flous, couleurs changeant lentement.
        drawAurora(canvas, w, h)

        // Fond épuré : aucune grille ni petits carreaux autour du robot.
        p.shader = RadialGradient(w * .5f, h * .48f, min(w, h) * .62f,
            intArrayOf(0x302A8FCB, 0x181A5E9A, 0x101B2548, 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // Cadre rectangulaire extérieur retiré : le robot reste libre sur le HUD.

        val cx = w * .5f
        val cy = h * .49f
        // Silhouette agrandie : davantage de place est accordée à l'armure.
        val radius = min(w * .40f, h * .31f)
        val tick = (System.currentTimeMillis() % 12000L) / 12000f * 360f

        // Aucun cercle ni anneau ne doit entourer le robot.
        // Les effets orbitaux sont réservés au réacteur du plastron.

        // Armure Iron Man uniquement : silhouette plus grande, sans étiquettes
        // ni petits noms autour du personnage.
        p.shader = RadialGradient(cx, cy + radius * .12f, radius * 2.05f,
            intArrayOf(0x5532BFFF, 0x302B76C8, 0x201B4A86, 0x00000000), null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, radius * 2.05f, p)
        p.shader = null
        drawArmoredCore(canvas, cx, cy, radius, tick)
    }

    private fun drawAurora(canvas: Canvas, w: Float, h: Float) {
        val phase = (System.currentTimeMillis() % 26000L) / 26000f
        val drift = kotlin.math.sin(phase * Math.PI * 2.0).toFloat()
        val palette = intArrayOf(
            0x183E9FFF, 0x1835D6B1, 0x1A9A78E8.toInt(),
            0x163B9FE8, 0x1539C6B0
        )
        fun ribbon(offset: Float, amplitude: Float, colorShift: Int, thickness: Float) {
            val path = Path()
            val y = h * offset + drift * h * .035f
            path.moveTo(-w * .08f, y)
            path.cubicTo(w * .24f, y - h * amplitude, w * .42f, y + h * amplitude * .8f,
                w * .62f, y - h * amplitude * .15f)
            path.cubicTo(w * .82f, y - h * amplitude, w * 1.02f, y + h * amplitude * .55f,
                w * 1.10f, y - h * .025f)
            path.lineTo(w * 1.10f, y + thickness)
            path.cubicTo(w * .78f, y + h * amplitude + thickness,
                w * .45f, y - h * amplitude + thickness, -w * .08f, y + thickness)
            path.close()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, y - h * .12f, w, y + h * .12f,
                intArrayOf(palette[colorShift % palette.size], palette[(colorShift + 1) % palette.size],
                    palette[(colorShift + 2) % palette.size]), null, Shader.TileMode.CLAMP)
            canvas.drawPath(path, p)
            p.shader = null
        }
        ribbon(.20f, .11f, (phase * 5).toInt(), h * .10f)
        ribbon(.78f, .13f, (phase * 5 + 2).toInt(), h * .12f)
        p.shader = RadialGradient(w * (.25f + .12f * drift), h * .24f, w * .62f,
            intArrayOf(0x1A3D9CFF, 0x0C8A62D6, 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null
        postInvalidateDelayed(110L)
    }

    /**
     * Exosquelette de combat ORION original : casque blindé, épaulières
     * renforcées, plastron segmenté, articulations mécaniques et singularité
     * bleue au centre de la poitrine.
     */
    private fun drawArmoredCore(canvas: Canvas, cx: Float, cy: Float, r: Float, tick: Float) {
        fun shape(points: FloatArray, color: Int, stroke: Boolean = false, width: Float = 1.8f) {
            val path = Path().apply {
                moveTo(cx + points[0] * r, cy + points[1] * r)
                var i = 2
                while (i + 1 < points.size) {
                    lineTo(cx + points[i] * r, cy + points[i + 1] * r)
                    i += 2
                }
                close()
            }
            p.shader = null
            p.color = color
            p.style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL
            p.strokeWidth = width
            canvas.drawPath(path, p)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
            p.shader = null
            p.style = Paint.Style.STROKE
            p.color = color
            p.strokeWidth = width
            p.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(cx + x1*r, cy + y1*r, cx + x2*r, cy + y2*r, p)
        }

        val shadow = 0xFF020817.toInt()
        val deepBlue = 0xFF08285C.toInt()
        val armor = 0xFF0759C8.toInt()
        val armorLight = 0xFF168BFF.toInt()
        val silver = 0xFFB8E6FF.toInt()
        val highlight = 0xFFEAF8FF.toInt()
        val cyanGlow = 0xFF28D7FF.toInt()
        val paleViolet = 0xFFB9B5FF.toInt()
        val softGreen = 0xFF55E3B4.toInt()

        // Épaules et bras : grandes coques lisses, avec arêtes lumineuses.
        shape(floatArrayOf(-1.18f,.38f,-1.08f,.05f,-.82f,-.04f,-.56f,.12f,-.48f,.48f,-.68f,1.18f,-1.04f,1.10f), shadow, true, 4f)
        shape(floatArrayOf(1.18f,.38f,1.08f,.05f,.82f,-.04f,.56f,.12f,.48f,.48f,.68f,1.18f,1.04f,1.10f), shadow, true, 4f)
        shape(floatArrayOf(-1.10f,.34f,-1.00f,.10f,-.80f,.02f,-.60f,.18f,-.57f,.48f,-.77f,.86f), armor)
        shape(floatArrayOf(1.10f,.34f,1.00f,.10f,.80f,.02f,.60f,.18f,.57f,.48f,.77f,.86f), armor)
        shape(floatArrayOf(-1.01f,.20f,-.82f,.08f,-.66f,.22f,-.72f,.47f,-.90f,.60f), armorLight)
        shape(floatArrayOf(1.01f,.20f,.82f,.08f,.66f,.22f,.72f,.47f,.90f,.60f), armorLight)
        line(-.96f,.18f,-.76f,.24f,highlight,3f)
        line(.96f,.18f,.76f,.24f,highlight,3f)
        line(-.78f,.31f,-.68f,.42f,paleViolet,1.4f)
        line(.78f,.31f,.68f,.42f,paleViolet,1.4f)
        // Plaques externes et rainures des épaulières blindées.
        shape(floatArrayOf(-1.08f,.30f,-.98f,.14f,-.82f,.10f,-.69f,.24f,-.77f,.42f,-.98f,.48f), armorLight)
        shape(floatArrayOf(1.08f,.30f,.98f,.14f,.82f,.10f,.69f,.24f,.77f,.42f,.98f,.48f), armorLight)
        line(-1.02f,.35f,-.84f,.31f,highlight,2f)
        line(1.02f,.35f,.84f,.31f,highlight,2f)
        line(-.77f,.58f,-.67f,.84f,deepBlue,5f)
        line(.77f,.58f,.67f,.84f,deepBlue,5f)
        line(-.73f,.67f,-.66f,.86f,cyanGlow,1.8f)
        line(.73f,.67f,.66f,.86f,cyanGlow,1.8f)

        // Plastron : plaques pectorales bombées et plaques abdominales imbriquées.
        shape(floatArrayOf(-.72f,.43f,-.49f,.20f,-.24f,.17f,0f,.27f,.24f,.17f,.49f,.20f,.72f,.43f,.60f,1.40f,0f,1.55f,-.60f,1.40f), shadow, true, 4f)
        shape(floatArrayOf(-.64f,.43f,-.45f,.27f,-.12f,.34f,-.20f,.77f,-.50f,1.08f,-.63f,.78f), armor)
        shape(floatArrayOf(.64f,.43f,.45f,.27f,.12f,.34f,.20f,.77f,.50f,1.08f,.63f,.78f), armor)
        shape(floatArrayOf(-.43f,.31f,-.20f,.25f,0f,.35f,-.10f,.72f,-.38f,.83f), armorLight)
        shape(floatArrayOf(.43f,.31f,.20f,.25f,0f,.35f,.10f,.72f,.38f,.83f), armorLight)
        line(-.55f,.48f,-.35f,.72f,highlight,3f)
        line(.55f,.48f,.35f,.72f,highlight,3f)
        line(-.48f,.91f,-.28f,1.13f,deepBlue,4f)
        line(.48f,.91f,.28f,1.13f,deepBlue,4f)
        // Segments abdominaux superposés et nervures structurelles.
        shape(floatArrayOf(-.28f,.91f,0f,.82f,.28f,.91f,.22f,1.28f,0f,1.39f,-.22f,1.28f), deepBlue)
        shape(floatArrayOf(-.19f,1.04f,0f,.98f,.19f,1.04f,.15f,1.24f,0f,1.30f,-.15f,1.24f), armorLight)
        line(-.43f,1.10f,-.20f,1.18f,cyanGlow,1.8f)
        line(.43f,1.10f,.20f,1.18f,cyanGlow,1.8f)
        line(-.34f,1.29f,-.12f,1.36f,deepBlue,3f)
        line(.34f,1.29f,.12f,1.36f,deepBlue,3f)

        // Cou et épaulières de liaison.
        shape(floatArrayOf(-.28f,.04f,-.22f,-.22f,.22f,-.22f,.28f,.04f,.16f,.30f,-.16f,.30f), deepBlue)
        line(-.20f,.03f,0f,.20f,silver,2.5f)
        line(.20f,.03f,0f,.20f,silver,2.5f)

        // Casque : dôme aérodynamique, front lisse, tempes et plaques latérales.
        // Le masque est volontairement symétrique et sans mâchoire robotique Ultron.
        shape(floatArrayOf(-.50f,-.82f,-.46f,-1.10f,-.28f,-1.27f,0f,-1.32f,.28f,-1.27f,.46f,-1.10f,.50f,-.82f,.43f,-.37f,.30f,-.10f,0f,.04f,-.30f,-.10f,-.43f,-.37f), shadow, true, 4.5f)
        shape(floatArrayOf(-.43f,-.84f,-.39f,-1.08f,-.24f,-1.22f,0f,-1.26f,.24f,-1.22f,.39f,-1.08f,.43f,-.84f,.37f,-.42f,.26f,-.17f,0f,-.04f,-.26f,-.17f,-.37f,-.42f), armor, true, 2.2f)
        shape(floatArrayOf(-.30f,-1.18f,-.16f,-1.25f,0f,-1.27f,.16f,-1.25f,.30f,-1.18f,.22f,-.98f,0f,-.94f,-.22f,-.98f), armorLight)
        shape(floatArrayOf(-.38f,-.90f,-.28f,-.76f,-.18f,-.68f,-.35f,-.54f,-.43f,-.66f), deepBlue)
        shape(floatArrayOf(.38f,-.90f,.28f,-.76f,.18f,-.68f,.35f,-.54f,.43f,-.66f), deepBlue)
        line(0f,-1.22f,0f,-.99f,highlight,2.2f)

        // Visière lumineuse horizontale, intégrée au masque.
        shape(floatArrayOf(-.37f,-.76f,-.13f,-.69f,-.04f,-.65f,-.10f,-.58f,-.34f,-.62f), cyanGlow)
        shape(floatArrayOf(.37f,-.76f,.13f,-.69f,.04f,-.65f,.10f,-.58f,.34f,-.62f), cyanGlow)
        p.shader = RadialGradient(cx, cy-.68f*r, .31f*r,
            intArrayOf(0x6638DFFF, 0x2220C8FF, 0x00168DFF), null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawOval(cx-.42f*r, cy-.82f*r, cx+.42f*r, cy-.52f*r, p)
        p.shader = null
        shape(floatArrayOf(-.37f,-.76f,-.13f,-.69f,-.04f,-.65f,-.10f,-.58f,-.34f,-.62f), cyanGlow)
        shape(floatArrayOf(.37f,-.76f,.13f,-.69f,.04f,-.65f,.10f,-.58f,.34f,-.62f), cyanGlow)

        // Masque facial en V et mentonnière lisse, avec fentes de ventilation discrètes.
        shape(floatArrayOf(-.30f,-.55f,-.12f,-.51f,0f,-.47f,.12f,-.51f,.30f,-.55f,.22f,-.24f,0f,-.12f,-.22f,-.24f), armorLight, true, 1.8f)
        shape(floatArrayOf(-.20f,-.35f,0f,-.29f,.20f,-.35f,.15f,-.17f,0f,-.08f,-.15f,-.17f), armor)
        line(-.10f,-.23f,-.035f,-.20f,deepBlue,2.2f)
        line(.10f,-.23f,.035f,-.20f,deepBlue,2.2f)
        line(-.12f,-.14f,.12f,-.14f,highlight,1.8f)
        line(-.34f,-.78f,-.27f,-.67f,highlight,2f)
        line(.34f,-.78f,.27f,-.67f,highlight,2f)

        // Réacteur ORION : une singularité noire entourée d'un disque
        // d'accrétion aplati. La matière tourne autour de l'horizon, accélère
        // visuellement près du centre et se courbe par effet de lentille gravitationnelle.
        val coreY = cy + .78f*r
        val coreRadius = .27f*r
        val phase = tick * (Math.PI.toFloat() / 180f)

        // Halo volumétrique diffus, plus intense sur le plan du disque.
        p.shader = RadialGradient(cx, coreY, coreRadius*2.55f,
            intArrayOf(0x00000000, 0x223A9CFF, 0x6640CFFF, 0x2236E8FF, 0x00000000),
            floatArrayOf(0f, .42f, .68f, .84f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, coreY, coreRadius*2.55f, p)
        p.shader = null

        // Anneau d'accrétion incliné : plusieurs rubans elliptiques décalés
        // donnent une impression de profondeur plutôt qu'un simple cercle lumineux.
        canvas.save()
        canvas.rotate(-11f, cx, coreY)
        val diskOuter = RectF(cx-coreRadius*2.05f, coreY-coreRadius*.70f,
            cx+coreRadius*2.05f, coreY+coreRadius*.70f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 8f
        p.color = 0x553A7DFF
        canvas.drawOval(diskOuter, p)
        p.strokeWidth = 5.5f
        p.color = cyanGlow
        canvas.drawArc(diskOuter, tick*1.55f, 118f, false, p)
        p.strokeWidth = 4f
        p.color = paleViolet
        canvas.drawArc(diskOuter, 175f-tick*1.10f, 82f, false, p)
        p.strokeWidth = 2.8f
        p.color = softGreen
        canvas.drawArc(diskOuter, 285f+tick*.72f, 48f, false, p)

        val diskInner = RectF(cx-coreRadius*1.48f, coreY-coreRadius*.43f,
            cx+coreRadius*1.48f, coreY+coreRadius*.43f)
        p.strokeWidth = 3.8f
        p.color = 0xFF8BEAFF.toInt()
        canvas.drawArc(diskInner, 195f-tick*1.9f, 105f, false, p)
        p.strokeWidth = 2.4f
        p.color = 0xFF438BFF.toInt()
        canvas.drawArc(diskInner, 15f+tick*1.35f, 92f, false, p)

        // Filets de plasma en mouvement : petits fragments lumineux qui
        // parcourent des orbites à des vitesses et rayons différents.
        for (i in 0 until 18) {
            val a = phase * (1.15f + (i % 4) * .19f) + i * .91f
            val orbit = coreRadius * (1.12f + (i % 5) * .17f)
            val px = cx + kotlin.math.cos(a.toDouble()).toFloat() * orbit * 1.55f
            val py = coreY + kotlin.math.sin(a.toDouble()).toFloat() * orbit * .43f
            p.style = Paint.Style.FILL
            p.color = when (i % 5) {
                0 -> highlight
                1, 2 -> cyanGlow
                3 -> paleViolet
                else -> softGreen
            }
            canvas.drawCircle(px, py, if (i % 3 == 0) 2.8f else 1.7f, p)
        }
        canvas.restore()

        // Lentille gravitationnelle : arcs de lumière courbés au-dessus et
        // au-dessous de l'horizon, comme si la lumière contournait la masse.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 3.8f
        p.color = 0xCC8EDFFF.toInt()
        val lensTop = RectF(cx-coreRadius*1.10f, coreY-coreRadius*.98f,
            cx+coreRadius*1.10f, coreY+coreRadius*.98f)
        canvas.drawArc(lensTop, 205f, 130f, false, p)
        p.strokeWidth = 2.2f
        p.color = 0x887C8CFF.toInt()
        canvas.drawArc(lensTop, 25f, 130f, false, p)

        // Horizon des événements : disque parfaitement sombre, sans noyau
        // lumineux. Son bord absorbe visuellement la lumière environnante.
        p.shader = RadialGradient(cx-coreRadius*.10f, coreY-coreRadius*.12f, coreRadius*1.02f,
            intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF01030A.toInt()),
            floatArrayOf(0f, .78f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        canvas.drawCircle(cx, coreY, coreRadius*.86f, p)
        p.shader = null

        // Fin liseré de l'horizon : presque noir, pour détacher la singularité
        // du plasma sans transformer le trou noir en réacteur lumineux classique.
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.1f
        p.color = 0xFF172B48.toInt()
        canvas.drawCircle(cx, coreY, coreRadius*.88f, p)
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
