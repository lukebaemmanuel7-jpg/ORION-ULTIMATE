package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var conversation: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun background(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(10, 16, 30)
        window.navigationBarColor = Color.rgb(10, 16, 30)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(10, 16, 30))
        }

        // EN-TÊTE

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(18))
        }

        val logo = TextView(this).apply {
            text = "◉"
            textSize = 34f
            setTextColor(Color.rgb(40, 180, 255))
            setPadding(0, 0, dp(12), 0)
        }

        val identity = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(this).apply {
            text = "ORION"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        val status = TextView(this).apply {
            text = "● ASSISTANT EN LIGNE"
            textSize = 10f
            setTextColor(Color.rgb(40, 220, 150))
        }

        identity.addView(title)
        identity.addView(status)

        header.addView(logo)
        header.addView(identity)

        // SÉPARATEUR

        val separator = View(this).apply {
            setBackgroundColor(Color.rgb(35, 53, 78))
        }

        // CONVERSATION

        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }

        conversation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(16), dp(4), dp(16))
        }

        scroll.addView(conversation)

        // ZONE DE SAISIE

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(5), dp(5))
            background = background(
                Color.rgb(25, 37, 57), 24
            )
        }

        input = EditText(this).apply {
            hint = "Écris à ORION..."
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(145, 160, 185))
            setSingleLine(true)
            background = null
            setPadding(dp(12), dp(10), dp(8), dp(10))
        }

        val send = TextView(this).apply {
            text = "➤"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = background(
                Color.rgb(0, 130, 230), 50
            )
            setPadding(dp(14), dp(8), dp(14), dp(8))

            setOnClickListener {
                sendMessage()
            }
        }

        composer.addView(
            input,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        composer.addView(
            send,
            LinearLayout.LayoutParams(-2, -2)
        )

        root.addView(header)

        root.addView(
            separator,
            LinearLayout.LayoutParams(-1, dp(1))
        )

        root.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        root.addView(composer)

        setContentView(root)

        addMessage(
            "Bonjour ! Je suis ORION, ton assistant personnel. Comment puis-je t'aider ?",
            false
        )
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        addMessage(message, true)

        input.text.clear()

        addMessage(answer(message), false)
    }

    private fun addMessage(
        message: String,
        isUser: Boolean
    ) {

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser)
                Gravity.END else Gravity.START

            setPadding(0, dp(5), 0, dp(5))
        }

        val bubble = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(15), dp(12), dp(15), dp(12))

            background = background(
                if (isUser)
                    Color.rgb(0, 105, 190)
                else
                    Color.rgb(29, 44, 66),
                18
            )
        }

        container.addView(
            bubble,
            LinearLayout.LayoutParams(
                dp(290), -2
            )
        )

        conversation.addView(container)

        scroll.post {
            scroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun answer(q: String): String {

        val s = q.lowercase(Locale.ROOT)

        return when {

            "bonjour" in s || "salut" in s ->
                "Bonjour ! Je suis ORION. Heureux de pouvoir t'aider."

            "heure" in s || "date" in s ->
                SimpleDateFormat(
                    "EEEE d MMMM yyyy, HH:mm",
                    Locale.FRENCH
                ).format(Date())

            "ton nom" in s || "qui es-tu" in s ->
                "Je suis ORION, ton assistant personnel Android."

            "aide" in s ->
                "Je suis prêt à t'aider. Mon moteur conversationnel avancé est encore en développement."

            else ->
                "J'ai bien reçu ton message : \"$q\". Mon moteur conversationnel avancé doit encore être intégré."
        }
    }
}
