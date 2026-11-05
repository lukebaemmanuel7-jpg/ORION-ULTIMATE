package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var conversation: TextView
    private lateinit var input: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(10, 15, 30)
        window.navigationBarColor = Color.rgb(10, 15, 30)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 30, 24, 20)
            setBackgroundColor(Color.rgb(10, 15, 30))
        }

        val title = TextView(this).apply {
            text = "ORION"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(70, 180, 255))
        }

        val subtitle = TextView(this).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        conversation = TextView(this).apply {
            text = """
                ORION ULTIMATE

                Système initialisé.

                Bienvenue. Mon moteur d'intelligence artificielle est encore en cours d'intégration.
            """.trimIndent()

            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(18, 20, 18, 20)
        }

        val scroll = ScrollView(this).apply {
            addView(conversation)
        }

        input = EditText(this).apply {
            hint = "Écris ton message..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
        }

        val sendButton = Button(this).apply {
            text = "ENVOYER"
            setOnClickListener {
                sendMessage()
            }
        }

        root.addView(title)
        root.addView(subtitle)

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
            sendButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(root)
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()

        if (message.isEmpty()) return

        conversation.append("\n\nTOI : $message")

        conversation.append(
            "\n\nORION : Message reçu. Mon moteur IA sera connecté lors de la prochaine étape."
        )

        input.text.clear()
    }
}
