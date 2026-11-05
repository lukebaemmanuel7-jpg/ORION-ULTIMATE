package com.orion.assistant

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var conversation: LinearLayout
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 28, 24, 18); setBackgroundColor(0xFF101827.toInt()) }
        val title = TextView(this).apply { text = "ORION"; textSize = 28f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, 8, 0, 18) }
        val scroll = ScrollView(this)
        conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(conversation)
        val input = EditText(this).apply { hint = "Écris à ORION…"; setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF9AA7BD.toInt()) }
        val send = Button(this).apply { text = "Envoyer"; setOnClickListener { val q = input.text.toString().trim(); if (q.isNotEmpty()) { addLine("Vous : $q"); addLine("ORION : ${answer(q)}"); input.text.clear() } } }
        root.addView(title)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(input)
        root.addView(send)
        setContentView(root)
        addLine("ORION : Bonjour ! Je suis prêt. Je fonctionne actuellement avec un moteur local de base.")
    }
    private fun addLine(text: String) { conversation.addView(TextView(this).apply { this.text = text; textSize = 16f; setTextColor(0xFFE8EDF7.toInt()); setPadding(8, 12, 8, 12) }) }
    private fun answer(q: String): String {
        val s = q.lowercase(Locale.ROOT)
        return when {
            "bonjour" in s || "salut" in s -> "Bonjour ! Comment puis-je t'aider ?"
            "heure" in s || "date" in s -> SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRENCH).format(Date())
            "ton nom" in s || "qui es-tu" in s -> "Je suis ORION, ton assistant personnel Android."
            "aide" in s -> "Je peux répondre à quelques commandes locales. Les fonctions avancées seront ajoutées progressivement."
            else -> "J'ai bien reçu ton message. Mon moteur conversationnel avancé n'est pas encore intégré."
        }
    }
}
