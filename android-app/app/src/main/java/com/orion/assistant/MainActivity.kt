package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var conversation: TextView
    private lateinit var input: EditText

    private var mode = "JARVIS"
    private var colorIndex = 0

    private val history = StringBuilder()

    private val colors = intArrayOf(
        Color.rgb(35, 175, 255),
        Color.rgb(130, 75, 255),
        Color.rgb(0, 220, 180),
        Color.rgb(255, 155, 45),
        Color.rgb(255, 75, 120)
    )

    private val accent: Int
        get() = colors[colorIndex]

    private val bg = Color.rgb(5, 10, 23)
    private val panelColor = Color.rgb(13, 23, 42)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(
            "orion_settings",
            MODE_PRIVATE
        )

        mode = prefs.getString("interface", "JARVIS") ?: "JARVIS"

        if (mode !in listOf(
                "JARVIS",
                "FUTURISTE",
                "MINIMALISTE",
                "PERSONNALISE"
            )
        ) {
            mode = "JARVIS"
        }

        colorIndex = prefs.getInt("color", 0)
            .coerceIn(0, colors.lastIndex)

        history.append(
            "ORION ULTIMATE\n\n" +
            "Bienvenue dans votre assistant personnel.\n\n" +
            "Moteur IA : non connecté."
        )

        construireInterface()
    }

    // =================================================
    // INTERFACE PRINCIPALE
    // =================================================

    private fun construireInterface() {

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val title = texte("ORION", 30f, accent).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
        }

        val subtitle = texte(
            "ULTIMATE INTELLIGENCE SYSTEM",
            9f,
            Color.LTGRAY
        ).apply {
            gravity = Gravity.CENTER
        }

        header.addView(title)
        header.addView(subtitle)

        root.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(55)
            )
        )

        separator(root)
        navigation()

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(content)

        when (mode) {
            "JARVIS" -> jarvis(content)
            "FUTURISTE" -> futuriste(content)
            "MINIMALISTE" -> minimaliste(content)
            "PERSONNALISE" -> personnalise(content)
        }

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        zoneConversation()

        window.statusBarColor = bg
        window.navigationBarColor = bg

        setContentView(root)
    }

    // =================================================
    // NAVIGATION
    // =================================================

    private fun navigation() {

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val modes = listOf(
            "JARVIS",
            "FUTURISTE",
            "MINIMALISTE",
            "PERSONNALISE"
        )

        modes.forEach { selected ->

            val label = when (selected) {
                "PERSONNALISE" -> "PERSO"
                "MINIMALISTE" -> "MINIMAL"
                else -> selected
            }

            val button = TextView(this).apply {
                text = label
                textSize = 8f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(12), dp(4), dp(12))

                setTextColor(
                    if (mode == selected) accent else Color.LTGRAY
                )

                background = fond(
                    if (mode == selected) panelColor else bg,
                    if (mode == selected) accent else Color.TRANSPARENT
                )

                setOnClickListener {
                    mode = selected
                    sauvegarder()
                    construireInterface()
                }
            }

            row.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    dp(43),
                    1f
                ).apply {
                    setMargins(dp(2), dp(4), dp(2), dp(4))
                }
            )
        }

        root.addView(row)
    }

    // =================================================
    // MODE JARVIS
    // =================================================

    private fun jarvis(parent: LinearLayout) {

        titreSection(
            parent,
            "J.A.R.V.I.S",
            "HOLOGRAPHIC COMMAND CENTER"
        )

        parent.addView(
            texte("● INTERFACE ACTIVE", 10f, accent).apply {
                gravity = Gravity.CENTER
            }
        )

        parent.addView(
            HolographicOrb(this),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(245)
            )
        )

        titreSection(parent, "SYSTEM MONITOR", "MODULES")

        cartes(
            parent,
            "INTERFACE" to "ACTIVE",
            "MOTEUR IA" to "NON CONNECTÉ",
            "VOIX" to "NON CONNECTÉ",
            "RÉSEAU" to "NON TESTÉ"
        )

        panneau(
            parent,
            "COMMAND CENTER",
            "Centre de commande ORION.\n" +
            "Le moteur d'intelligence artificielle reste à intégrer."
        )
    }

    // =================================================
    // MODE FUTURISTE
    // =================================================

    private fun futuriste(parent: LinearLayout) {

        titreSection(
            parent,
            "FUTURISTIC CONTROL",
            "ADVANCED DASHBOARD"
        )

        parent.addView(
            HolographicOrb(this),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(170)
            )
        )

        cartes(
            parent,
            "PROCESSOR" to "NON TESTÉ",
            "MEMORY" to "NON TESTÉ",
            "SECURITY" to "EN ATTENTE",
            "NETWORK" to "NON TESTÉ"
        )

        panneau(
            parent,
            "SYSTEM OVERVIEW",
            "ORION ULTIMATE\nApplication Android\nInterface futuriste."
        )

        panneau(
            parent,
            "AI ENGINE",
            "Le moteur IA local et les services en ligne ne sont pas encore connectés."
        )
    }

    // =================================================
    // MODE MINIMALISTE
    // =================================================

    private fun minimaliste(parent: LinearLayout) {

        parent.addView(
            texte("Bonjour.", 30f, Color.WHITE).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(30), 0, dp(8))
            }
        )

        parent.addView(
            texte(
                "Je suis ORION, votre assistant personnel.",
                14f,
                Color.LTGRAY
            )
        )

        parent.addView(
            HolographicOrb(this),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(155)
            )
        )

        panneau(
            parent,
            "ORION",
            "Une interface simple, claire et rapide."
        )

        panneau(
            parent,
            "ÉTAT",
            "Interface active.\nMoteur IA non connecté."
        )
    }

    // =================================================
    // MODE PERSONNALISÉ
    // =================================================

    private fun personnalise(parent: LinearLayout) {

        titreSection(
            parent,
            "PERSONNALISATION",
            "CONFIGURATION DE ORION"
        )

        panneau(
            parent,
            "COULEUR",
            "Sélectionne la couleur principale."
        )

        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER
        }

        colors.forEachIndexed { index, color ->

            val view = View(this).apply {
                background = fond(color, Color.WHITE)

                setOnClickListener {
                    colorIndex = index
                    sauvegarder()
                    construireInterface()
                }
            }

            row.addView(
                view,
                LinearLayout.LayoutParams(
                    dp(40),
                    dp(40)
                ).apply {
                    setMargins(dp(5), dp(12), dp(5), dp(12))
                }
            )
        }

        parent.addView(row)

        val reset = bouton("REVENIR À JARVIS") {
            mode = "JARVIS"
            sauvegarder()
            construireInterface()
        }

        parent.addView(reset)
    }

    // =================================================
    // CONVERSATION
    // =================================================

    private fun zoneConversation() {

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = fond(panelColor, accent)
        }

        conversation = texte(
            history.toString(),
            12f,
            Color.WHITE
        )

        val scroll = ScrollView(this).apply {
            addView(conversation)
        }

        box.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(75)
            )
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        input = EditText(this).apply {
            hint = "Écrire à ORION..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
            background = fond(bg, Color.DKGRAY)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }

        val send = TextView(this).apply {
            text = "➤"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(dp(13), dp(8), dp(8), dp(8))
            setOnClickListener {
                envoyerMessage()
            }
        }

        row.addView(
            input,
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        row.addView(send)
        box.addView(row)

        root.addView(
            box,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(7), 0, 0)
            }
        )
    }

    private fun envoyerMessage() {

        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        history.append("\n\nVOUS : $message")

        history.append(
            "\n\nORION : Message reçu. " +
            "Le moteur IA n'est pas encore connecté."
        )

        conversation.text = history.toString()
        input.text.clear()
    }

    // =================================================
    // COMPOSANTS
    // =================================================

    private fun titreSection(
        parent: LinearLayout,
        title: String,
        subtitle: String
    ) {

        parent.addView(
            texte(title, 17f, accent).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(13), 0, dp(3))
            }
        )

        parent.addView(
            texte(subtitle, 9f, Color.LTGRAY)
        )
    }

    private fun cartes(
        parent: LinearLayout,
        vararg items: Pair<String, String>
    ) {

        items.toList().chunked(2).forEach { group ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            group.forEach { item ->

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(9), dp(10), dp(7), dp(10))
                    background = fond(
                        panelColor,
                        Color.rgb(30, 55, 85)
                    )
                }

                card.addView(
                    texte(item.first, 10f, Color.LTGRAY)
                )

                card.addView(
                    texte(item.second, 14f, accent).apply {
                        typeface = Typeface.DEFAULT_BOLD
                    }
                )

                row.addView(
                    card,
                    LinearLayout.LayoutParams(
                        0,
                        dp(72),
                        1f
                    ).apply {
                        setMargins(dp(3), dp(4), dp(3), dp(4))
                    }
                )
            }

            if (group.size == 1) {
                row.addView(
                    View(this),
                    LinearLayout.LayoutParams(0, dp(72), 1f)
                )
            }

            parent.addView(row)
        }
    }

    private fun panneau(
        parent: LinearLayout,
        title: String,
        message: String
    ) {

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = fond(
                panelColor,
                Color.rgb(30, 55, 85)
            )
        }

        box.addView(
            texte(title, 12f, accent).apply {
                typeface = Typeface.DEFAULT_BOLD
            }
        )

        box.addView(
            texte(message, 11f, Color.LTGRAY).apply {
                setPadding(0, dp(7), 0, 0)
            }
        )

        parent.addView(
            box,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(6), 0, dp(6))
            }
        )
    }

    private fun bouton(
        label: String,
        action: () -> Unit
    ): TextView {

        return texte(label, 12f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = fond(panelColor, accent)
            setOnClickListener {
                action()
            }
        }
    }

    private fun separator(parent: LinearLayout) {

        parent.addView(
            View(this).apply {
                setBackgroundColor(Color.rgb(25, 55, 85))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        )
    }

    private fun texte(
        value: String,
        size: Float,
        color: Int
    ): TextView {

        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
        }
    }

    private fun fond(
        color: Int,
        border: Int
    ): GradientDrawable {

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), border)
        }
    }

    // =================================================
    // SAUVEGARDE
    // =================================================

    private fun sauvegarder() {

        getSharedPreferences(
            "orion_settings",
            MODE_PRIVATE
        ).edit()
            .putString("interface", mode)
            .putInt("color", colorIndex)
            .apply()
    }

    // =================================================
    // DIMENSIONS
    // =================================================

    private fun dp(value: Int): Int {

        return (
            value * resources.displayMetrics.density
        ).toInt()
    }

    // =================================================
    // ORBE HOLOGRAPHIQUE
    // =================================================

    inner class HolographicOrb(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {

            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.29f

            val time = SystemClock.uptimeMillis() / 1000f

            canvas.save()

            // Halo extérieur

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.color = Color.argb(60, 0, 180, 255)

            canvas.drawCircle(
                cx,
                cy,
                radius * 1.55f,
                paint
            )

            // Anneaux animés

            for (i in 0..3) {

                val ring = radius * (0.85f + i * 0.20f)

                paint.color = Color.argb(
                    100 + i * 30,
                    Color.red(accent),
                    Color.green(accent),
                    Color.blue(accent)
                )

                paint.strokeWidth =
                    if (i == 0) dp(3).toFloat()
                    else dp(1).toFloat()

                canvas.save()

                canvas.rotate(
                    time * (18f + i * 9f),
                    cx,
                    cy
                )

                canvas.drawArc(
                    RectF(
                        cx - ring,
                        cy - ring * 0.42f,
                        cx + ring,
                        cy + ring * 0.42f
                    ),
                    15f,
                    245f,
                    false,
                    paint
                )

                canvas.restore()
            }

            // Noyau lumineux

            paint.style = Paint.Style.FILL

            paint.shader = LinearGradient(
                cx - radius,
                cy - radius,
                cx + radius,
                cy + radius,
                intArrayOf(
                    Color.rgb(5, 35, 80),
                    accent,
                    Color.rgb(5, 15, 35)
                ),
                null,
                Shader.TileMode.CLAMP
            )

            canvas.drawCircle(
                cx,
                cy,
                radius * 0.65f,
                paint
            )

            paint.shader = null

            // Contour

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
paint.color = accent
canvas.drawCircle(cx, cy, radius, paint)

// Centre lumineux
paint.style = Paint.Style.FILL
paint.color = Color.WHITE
canvas.drawCircle(cx, cy, radius * 0.12f, paint)

// Texte ORION
paint.color = accent
paint.textSize = dp(12).toFloat()
paint.typeface = Typeface.DEFAULT_BOLD
paint.textAlign = Paint.Align.CENTER

canvas.drawText(
    "ORION",
    cx,
    cy + radius * 1.35f,
    paint
)

canvas.restore()
postInvalidateDelayed(40)
        }
    }
}
