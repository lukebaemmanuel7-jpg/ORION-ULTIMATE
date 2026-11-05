package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.content.Context

class MainActivity : Activity() {

    private lateinit var conversation: TextView
    private lateinit var input: EditText
    private lateinit var orb: OrbView
    private lateinit var status: TextView

    private var mode = "JARVIS"
    private var colorIndex = 0

    private val colors = intArrayOf(
        Color.rgb(35, 175, 255),
        Color.rgb(130, 75, 255),
        Color.rgb(0, 220, 180),
        Color.rgb(255, 155, 45),
        Color.rgb(255, 75, 120)
    )

    private val accent: Int
        get() = colors[colorIndex]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)

        mode = prefs.getString("interface", "JARVIS") ?: "JARVIS"
        colorIndex = prefs.getInt("color", 0)

        construireInterface()
    }

    private fun construireInterface() {

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 25, 20, 15)
            setBackgroundColor(Color.rgb(5, 10, 23))
        }

        val header = TextView(this).apply {
            text = "ORION"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(accent)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "ULTIMATE INTELLIGENCE SYSTEM"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        status = TextView(this).apply {
            text = "● SYSTEME INITIALISE"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(0, 15, 0, 5)
        }

        orb = OrbView(this)
        orb.mode = mode
        orb.accent = accent

        val modeTitle = TextView(this).apply {
            text = "CHOISIR UNE INTERFACE"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 8)
        }

        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        ajouterMode(modes, "JARVIS")
        ajouterMode(modes, "FUTURISTE")
        ajouterMode(modes, "MINIMALISTE")
        ajouterMode(modes, "PERSONNALISE")

        conversation = TextView(this).apply {
            text = """
                ORION ULTIMATE

                Bonjour. Je suis ORION.

                Mon interface est opérationnelle.
                Mon moteur d'intelligence artificielle est encore en cours d'intégration.
            """.trimIndent()

            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(15, 20, 15, 20)
        }

        val scroll = ScrollView(this).apply {
            addView(conversation)
        }

        input = EditText(this).apply {
            hint = "Communiquer avec ORION..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
        }

        val send = Button(this).apply {
            text = "ENVOYER"
            setOnClickListener { envoyerMessage() }
        }

        val customize = Button(this).apply {
            text = "CHANGER LA COULEUR"
            setOnClickListener {
                colorIndex = (colorIndex + 1) % colors.size
                sauvegarder()
                actualiserInterface()
            }
        }

        root.addView(header)
        root.addView(subtitle)
        root.addView(status)

        root.addView(
            orb,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(205)
            )
        )

        root.addView(modeTitle)

        val modeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(modes)
        }

        root.addView(modeScroll)

        root.addView(
            customize,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(input)

        root.addView(
            send,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        window.statusBarColor = Color.rgb(5, 10, 23)
        window.navigationBarColor = Color.rgb(5, 10, 23)

        setContentView(root)
    }

    private fun ajouterMode(parent: LinearLayout, nom: String) {

        val button = Button(this).apply {
            text = when (nom) {
                "JARVIS" -> "JARVIS"
                "FUTURISTE" -> "FUTURISTE"
                "MINIMALISTE" -> "MINIMAL"
                else -> "PERSONNALISE"
            }

            textSize = 9f

            setOnClickListener {
                mode = nom
                sauvegarder()
                actualiserInterface()
            }
        }

        parent.addView(
            button,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48)
            )
        )
    }

    private fun actualiserInterface() {
        orb.mode = mode
        orb.accent = accent
        orb.invalidate()

        status.text = "● INTERFACE ACTIVE : $mode"
        status.setTextColor(accent)
    }

    private fun sauvegarder() {
        getSharedPreferences(
            "orion_settings",
            MODE_PRIVATE
        ).edit()
            .putString("interface", mode)
            .putInt("color", colorIndex)
            .apply()
    }

    private fun envoyerMessage() {

        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        conversation.append("\n\nTOI : $message")

        conversation.append(
            "\n\nORION : Message reçu. Mon moteur IA sera connecté lors d'une prochaine étape."
        )

        input.text.clear()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    inner class OrbView(context: Context) : View(context) {

        var mode = "JARVIS"
        var accent = Color.CYAN

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f

            val time = SystemClock.uptimeMillis() / 1000f
            val pulse = 1f + 0.045f * kotlin.math.sin(time * 2f)

            val radius = 65f * pulse

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = accent

            if (mode == "MINIMALISTE") {

                paint.strokeWidth = 3f
                canvas.drawCircle(cx, cy, radius, paint)

                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, 7f, paint)

            } else {

                paint.strokeWidth = 2f
                canvas.drawCircle(cx, cy, radius, paint)

                paint.strokeWidth = 1f
                canvas.drawCircle(cx, cy, radius + 12f, paint)

                canvas.drawCircle(cx, cy, radius + 25f, paint)

                rect.set(
                    cx - radius - 20f,
                    cy - radius - 20f,
                    cx + radius + 20f,
                    cy + radius + 20f
                )

                canvas.drawArc(
                    rect,
                    time * 45f,
                    100f,
                    false,
                    paint
                )

                rect.set(
                    cx - radius - 32f,
                    cy - radius - 32f,
                    cx + radius + 32f,
                    cy + radius + 32f
                )

                canvas.drawArc(
                    rect,
                    -time * 30f,
                    75f,
                    false,
                    paint
                )

                paint.style = Paint.Style.FILL

                canvas.drawCircle(cx, cy, 8f, paint)

                if (mode == "JARVIS") {
                    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent
                        textSize = 11f
                        textAlign = Paint.Align.CENTER
                    }

                    canvas.drawText(
                        "ORION ONLINE",
                        cx,
                        cy + radius + 48f,
                        textPaint
                    )
                }
            }

            postInvalidateDelayed(40)
        }
    }
}
