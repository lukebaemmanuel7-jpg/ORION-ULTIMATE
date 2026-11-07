package com.assistant.jarvis

import android.app.Activity
import android.os.Bundle
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var detail: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(22, 24, 22, 18)
            setBackgroundColor(Color.rgb(3, 10, 20))
        }
        val header = TextView(this).apply {
            text = "J A R V I S   /   PERSONAL SYSTEM"
            setTextColor(Color.rgb(89, 220, 255))
            textSize = 12f
            gravity = Gravity.CENTER
            letterSpacing = .16f
        }
        root.addView(header, LinearLayout.LayoutParams(-1, 42))
        root.addView(ReactorView(this), LinearLayout.LayoutParams(260, 260).apply {
            gravity = Gravity.CENTER
            topMargin = 20
            bottomMargin = 16
        })
        status = TextView(this).apply {
            text = "SYSTEM STANDBY"
            setTextColor(Color.rgb(94, 231, 255))
            textSize = 17f
            gravity = Gravity.CENTER
        }
        root.addView(status, LinearLayout.LayoutParams(-1, 38))
        detail = TextView(this).apply {
            text = "Interface de démonstration\nMoteur IA : non connecté"
            setTextColor(Color.rgb(166, 190, 205))
            textSize = 13f
            gravity = Gravity.CENTER
        }
        root.addView(detail, LinearLayout.LayoutParams(-1, 70))
        val modules = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        addModuleButton(modules, "CONVERSATION") {
            status.text = "CONVERSATION"
            detail.text = "Le panneau de dialogue est préparé.\nLe moteur IA sera raccordé après validation."
        }
        addModuleButton(modules, "ÉTAT DU SYSTÈME") {
            status.text = "DIAGNOSTIC"
            detail.text = "Application active.\nAucune donnée système sensible n'est collectée."
        }
        addModuleButton(modules, "MODULES") {
            status.text = "MODULES"
            detail.text = "Voix • Mémoire • Recherche • Automatisation\nModules à intégrer et tester séparément."
        }
        root.addView(modules, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = TextView(this).apply {
            text = "JARVIS INSPIRED  •  PROTOTYPE 0.1.0"
            setTextColor(Color.rgb(80, 130, 155))
            textSize = 10f
            gravity = Gravity.CENTER
        }
        root.addView(footer, LinearLayout.LayoutParams(-1, 32))
        setContentView(root)
    }

    private fun addModuleButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.rgb(110, 225, 255))
            setBackgroundColor(Color.rgb(10, 31, 48))
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(-1, 54).apply {
            topMargin = 7
            bottomMargin = 7
        })
    }
}

private class ReactorView(context: android.content.Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * .43f
        canvas.drawColor(Color.TRANSPARENT)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = Color.rgb(28, 112, 151)
        for (i in 0..3) {
            val r = radius * (.42f + i * .18f)
            canvas.drawCircle(cx, cy, r, p)
        }
        p.color = Color.rgb(63, 213, 255)
        p.strokeWidth = 3f
        val sweep = 235f + (phase % 90f)
        canvas.drawArc(RectF(cx-radius*.95f, cy-radius*.95f, cx+radius*.95f, cy+radius*.95f),
            phase, sweep, false, p)
        p.style = Paint.Style.FILL
        p.color = Color.rgb(10, 72, 104)
        canvas.drawCircle(cx, cy, radius*.38f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = Color.rgb(111, 231, 255)
        canvas.drawCircle(cx, cy, radius*.38f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = Color.WHITE
        p.textSize = 27f
        canvas.drawText("J", cx, cy + 9f, p)
        p.textSize = 9f
        p.color = Color.rgb(106, 214, 241)
        canvas.drawText("CORE SYSTEM", cx, cy + radius*.58f, p)
        phase += 1.4f
        postInvalidateDelayed(40)
    }
}
