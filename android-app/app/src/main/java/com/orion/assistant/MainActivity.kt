package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.content.Context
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

    private val backgroundColor = Color.rgb(5, 10, 23)
    private val panelColor = Color.rgb(13, 23, 42)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(
            "orion_settings",
            MODE_PRIVATE
        )

        mode = prefs.getString("interface", "JARVIS") ?: "JARVIS"
        if (mode !in listOf("JARVIS", "FUTURISTE", "MINIMALISTE", "PERSONNALISE")) {
            mode = "JARVIS"
        }

        colorIndex = prefs.getInt("color", 0).coerceIn(0, colors.lastIndex)

        history.append(
            "ORION ULTIMATE\n\n" +
            "Système initialisé.\n" +
            "Bienvenue dans votre assistant personnel.\n\n" +
            "Moteur IA : en cours d'intégration."
        )

        construireInterface()
    }

    // =====================================================
    // CONSTRUCTION GENERALE
    // =====================================================

    private fun construireInterface() {

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(12))
            setBackgroundColor(backgroundColor)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val title = TextView(this).apply {
            text = "ORION"
            textSize = 32f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
        }

        val subtitle = TextView(this).apply {
            text = "ULTIMATE INTELLIGENCE SYSTEM"
            textSize = 9f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            letterSpacing = 0.15f
        }

        header.addView(title)
        header.addView(subtitle)

        root.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(58)
            )
        )

        ajouterSeparateur()
        ajouterNavigation()

        val content = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(contentLayout)

        when (mode) {
            "JARVIS" -> construireJarvis(contentLayout)
            "FUTURISTE" -> construireFuturiste(contentLayout)
            "MINIMALISTE" -> construireMinimaliste(contentLayout)
            "PERSONNALISE" -> construirePersonnalise(contentLayout)
        }

        root.addView(
            content,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        ajouterZoneConversation()

        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor

        setContentView(root)
    }

    // =====================================================
    // NAVIGATION
    // =====================================================

    private fun ajouterNavigation() {

        val navigation = LinearLayout(this).apply {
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
                textSize = 9f
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(12), dp(9), dp(12))

                setTextColor(
                    if (mode == selected) accent else Color.LTGRAY
                )

                background = roundedBackground(
                    if (mode == selected) panelColor else backgroundColor,
                    if (mode == selected) accent else Color.TRANSPARENT
                )

                setOnClickListener {
                    mode = selected
                    sauvegarder()
                    construireInterface()
                }
            }

            navigation.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    dp(45),
                    1f
                ).apply {
                    setMargins(dp(2), dp(5), dp(2), dp(5))
                }
            )
        }

        root.addView(navigation)
    }

    // =====================================================
    // INTERFACE JARVIS
    // =====================================================

    private fun construireJarvis(parent: LinearLayout) {

        ajouterTitreSection(
            parent,
            "J.A.R.V.I.S. INTERFACE",
            "HOLOGRAPHIC COMMAND CENTER"
        )

        val status = creerTexte(
            "● INTERFACE ACTIVE     ● IA NON CONNECTÉE",
            10f,
            accent
        )

        status.gravity = Gravity.CENTER
        parent.addView(status)

        val orb = HolographicOrb(this).apply {
            accentColor = accent
            style = "JARVIS"
        }

        parent.addView(
            orb,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(280)
            )
        )

        ajouterSeparateurDans(parent)

        ajouterTitreSection(
            parent,
            "SYSTEM MONITOR",
            "ETAT DES MODULES"
        )

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        ajouterCarte(grid, "CORE", "INTERFACE", "AFFICHAGE")
        ajouterCarte(grid, "NETWORK", "NON TESTÉ", "CONNEXION")

        parent.addView(grid)

        val grid2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        ajouterCarte(grid2, "ENGINE", "EN ATTENTE", "MOTEUR IA")
        ajouterCarte(grid2, "VOICE", "EN ATTENTE", "MODULE VOCAL")

        parent.addView(grid2)

        ajouterPanneau(
            parent,
            "COMMAND CENTER",
            "ORION ULTIMATE\n\n" +
            "Interface holographique activée.\n" +
            "Moteur IA : non connecté."
        )
    }

    // =====================================================
    // INTERFACE FUTURISTE
    // =====================================================

    private fun construireFuturiste(parent: LinearLayout) {

        ajouterTitreSection(
            parent,
            "FUTURISTIC CONTROL",
            "ADVANCED SYSTEM DASHBOARD"
        )

        val orb = HolographicOrb(this).apply {
            accentColor = accent
            style = "FUTURISTE"
        }

        parent.addView(
            orb,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(175)
            )
        )

        ajouterPanneau(
            parent,
            "SYSTEM OVERVIEW",
            "ORION CONTROL SYSTEM\n" +
            "Interface : active\n" +
            "Moteur local : non connecté\n" +
            "Réseau : non testé"
        )

        ajouterSeparateurDans(parent)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        ajouterCarte(row1, "PROCESSOR", "NON TESTÉ", "SYSTEM")
        ajouterCarte(row1, "MEMORY", "NON TESTÉ", "STORAGE")

        parent.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        ajouterCarte(row2, "SECURITY", "EN ATTENTE", "PROTECTION")
        ajouterCarte(row2, "NETWORK", "NON TESTÉ", "CONNECTION")

        parent.addView(row2)

        ajouterPanneau(
            parent,
            "TECHNICAL INFORMATION",
            "ORION ULTIMATE\n" +
            "Application Android\n" +
            "Interface version 1.0\n" +
            "Intégration IA à réaliser."
        )
    }

    // =====================================================
    // INTERFACE MINIMALISTE
    // =====================================================

    private fun construireMinimaliste(parent: LinearLayout) {

        parent.addView(
            creerTexte(
                "Bonjour.",
                29f,
                Color.WHITE
            ).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(35), 0, dp(5))
            }
        )

        parent.addView(
            creerTexte(
                "Je suis ORION, votre assistant personnel.",
                14f,
                Color.LTGRAY
            )
        )

        val orb = HolographicOrb(this).apply {
            accentColor = accent
            style = "MINIMALISTE"
        }

        parent.addView(
            orb,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(175)
            )
        )

        ajouterPanneau(
            parent,
            "ÉTAT DU SYSTÈME",
            "Interface opérationnelle.\n" +
            "Moteur IA : en cours d'intégration."
        )

        ajouterPanneau(
            parent,
            "ORION",
            "Un assistant personnel conçu pour fonctionner " +
            "avec des modules locaux et des services connectés."
        )
    }

    // =====================================================
    // INTERFACE PERSONNALISEE
    // =====================================================

    private fun construirePersonnalise(parent: LinearLayout) {

        ajouterTitreSection(
            parent,
            "PERSONNALISATION",
            "CONFIGURE YOUR ORION"
        )

        ajouterPanneau(
            parent,
            "COULEUR PRINCIPALE",
            "Choisis la couleur de ton interface."
        )

        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        colors.forEachIndexed { index, color ->

            val colorButton = View(this).apply {
                background = roundedBackground(color, Color.WHITE)

                setOnClickListener {
                    colorIndex = index
                    sauvegarder()
                    construireInterface()
                }
            }

            colorRow.addView(
                colorButton,
                LinearLayout.LayoutParams(
                    dp(42),
                    dp(42)
                ).apply {
                    setMargins(dp(5), dp(12), dp(5), dp(12))
                }
            )
        }

        parent.addView(colorRow)

        ajouterSeparateurDans(parent)

        ajouterPanneau(
            parent,
            "INTERFACE ACTIVE",
            "Mode actuel : PERSONNALISÉ\n" +
            "Couleur sauvegardée automatiquement."
        )

        val reset = creerBouton("REVENIR À JARVIS") {
            mode = "JARVIS"
            sauvegarder()
            construireInterface()
        }

        parent.addView(reset)
    }

    // =====================================================
    // ZONE DE CONVERSATION
    // =====================================================

    private fun ajouterZoneConversation() {

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(5))
            background = roundedBackground(panelColor, accent)
        }

        conversation = TextView(this).apply {
            text = history.toString()
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(5), dp(5), dp(5), dp(10))
        }

        val scroll = ScrollView(this).apply {
            addView(conversation)
            isVerticalScrollBarEnabled = true
        }

        panel.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(85)
            )
        )

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        input = EditText(this).apply {
            hint = "Écrire à ORION..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundedBackground(
                backgroundColor,
                Color.DKGRAY
            )
        }

        val send = TextView(this).apply {
            text = "➤"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(dp(15), dp(8), dp(10), dp(8))

            setOnClickListener {
                envoyerMessage()
            }
        }

        inputRow.addView(
            input,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        inputRow.addView(send)
        panel.addView(inputRow)

        root.addView(
            panel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(8), 0, 0)
            }
        )
    }

    private fun envoyerMessage() {

        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        history.append("\n\nVOUS : ")
        history.append(message)

        history.append(
            "\n\nORION : Votre message a été reçu. " +
            "Le moteur IA n'est pas encore connecté."
        )

        conversation.text = history.toString()
        input.text.clear()
    }

    // =====================================================
    // COMPOSANTS GRAPHIQUES
    // =====================================================

    private fun ajouterTitreSection(
        parent: LinearLayout,
        title: String,
        subtitle: String
    ) {

        val titleView = creerTexte(
            title,
            17f,
            accent
        )

        titleView.typeface = Typeface.DEFAULT_BOLD
        titleView.setPadding(0, dp(12), 0, dp(3))

        parent.addView(titleView)

        parent.addView(
            creerTexte(
                subtitle,
                9f,
                Color.LTGRAY
            )
        )
    }

    private fun ajouterCarte(
        parent: LinearLayout,
        title: String,
        value: String,
        subtitle: String
    ) {

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(12), dp(8), dp(12))
            background = roundedBackground(
                panelColor,
                Color.rgb(30, 55, 85)
            )
        }

        card.addView(creerTexte(title, 10f, Color.LTGRAY))

        val valueView = creerTexte(value, 16f, accent)
        valueView.typeface = Typeface.DEFAULT_BOLD

        card.addView(valueView)

        card.addView(
            creerTexte(
                subtitle,
                8f,
                Color.GRAY
            )
        )

        parent.addView(
            card,
            LinearLayout.LayoutParams(
                0,
                dp(85),
                1f
            ).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            }
        )
    }

    private fun ajouterPanneau(
        parent: LinearLayout,
        title: String,
        message: String
    ) {

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = roundedBackground(
                panelColor,
                Color.rgb(30, 55, 85)
            )
        }

        val heading = creerTexte(
            title,
            12f,
            accent
        )

        heading.typeface = Typeface.DEFAULT_BOLD
        panel.addView(heading)

        val body = creerTexte(
            message,
            11f,
            Color.LTGRAY
        )

        body.setPadding(0, dp(8), 0, 0)
        panel.addView(body)

        parent.addView(
            panel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(7), 0, dp(7))
            }
        )
    }

    private fun ajouterSeparateur() {

        val line = View(this).apply {
            setBackgroundColor(Color.rgb(25, 55, 85))
        }

        root.addView(
            line,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        )
    }

    private fun ajouterSeparateurDans(parent: LinearLayout) {

        val line = View(this).apply {
            setBackgroundColor(Color.rgb(25, 55, 85))
        }

        parent.addView(
            line,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                setMargins(0, dp(12), 0, dp(12))
            }
        )
    }

    private fun creerTexte(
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

    private fun creerBouton(
        label: String,
        action: () -> Unit
    ): TextView {

        return TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = roundedBackground(panelColor, accent)
            setOnClickListener { action() }
        }
    }

    private fun roundedBackground(
        color: Int,
        strokeColor: Int
    ): GradientDrawable {

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), strokeColor)
        }
    }

    // =====================================================
    // SAUVEGARDE DES PREFERENCES
    // =====================================================

    private fun sauvegarder() {

        getSharedPreferences(
            "orion_settings",
            MODE_PR
