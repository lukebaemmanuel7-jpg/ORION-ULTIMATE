package com.orion.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.sin

/**
 * Écran d'accueil cosmique ORION 3.1.
 * Réutilise le moteur graphique de la planète de la version 0.9.44
 * sans remplacer le client API, l'authentification ou la conversation 3.0.
 */
class OrionCosmicHomeScreen(
    context: Context,
    connected: Boolean,
    private val onChat: () -> Unit,
    private val onVoice: () -> Unit,
    private val onIntelligence: () -> Unit,
    private val onMemory: () -> Unit,
    private val onModules: () -> Unit,
    private val onSettings: () -> Unit,
    private val onStopVoice: () -> Unit
) : FrameLayout(context) {

    private val cyan = Color.rgb(76, 207, 255)
    private val white = Color.rgb(235, 246, 255)
    private val muted = Color.rgb(151, 190, 220)
    private val cardColor = Color.argb(218, 7, 22, 43)

    init {
        setBackgroundColor(Color.rgb(2, 7, 19))
        addView(CosmicStarsView(context), LayoutParams(-1, -1))

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(10), dp(8), dp(10), dp(14))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        scroll.addView(page, FrameLayout.LayoutParams(-1, -2))
        addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(3), dp(4), dp(7))
        }
        header.addView(BlackHoleLogoView(context), LinearLayout.LayoutParams(dp(48), dp(48)))
        val brand = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        brand.addView(label("ORION", 19f, white, true))
        brand.addView(label("ULTIMATE  •  COSMIC CORE", 8f, muted, true))
        brand.addView(label("ASSISTANT INTELLIGENT", 7f, cyan))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val gear = label("⚙", 23f, cyan, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(10), dp(5))
            contentDescription = "Paramètres"
            isClickable = true
            setOnClickListener { onSettings() }
        }
        header.addView(gear, LinearLayout.LayoutParams(dp(46), dp(46)))
        page.addView(header, LinearLayout.LayoutParams(-1, -2))

        val status = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = panelDrawable()
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val state = if (connected) "● SESSION AUTHENTIFIÉE" else "● EN ATTENTE DE CONNEXION"
        status.addView(label(state, 9f, if (connected) Color.rgb(90, 239, 166) else Color.rgb(255, 190, 115), true))
        page.addView(status, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(3), dp(3), dp(3), dp(2))
        })

        val planetFrame = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        val planet = OrionDashboardView(
            context,
            "JARVIS",
            0.78f,
            0.72f,
            true,
            "OCEAN",
            1.0f,
            0.78f
        ).apply {
            contentDescription = "Planète bleue ORION en rotation. Toucher pour ouvrir la conversation."
            isClickable = true
            var tracking = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        tracking = isReactorTouch(event.x, event.y)
                        if (tracking) view.parent.requestDisallowInterceptTouchEvent(true)
                        tracking
                    }
                    MotionEvent.ACTION_MOVE -> tracking && isReactorTouch(event.x, event.y)
                    MotionEvent.ACTION_UP -> {
                        val activate = tracking && isReactorTouch(event.x, event.y)
                        tracking = false
                        if (activate) onChat()
                        activate
                    }
                    MotionEvent.ACTION_CANCEL -> { tracking = false; false }
                    else -> false
                }
            }
        }
        planetFrame.addView(planet, FrameLayout.LayoutParams(-1, -1))
        val tapHint = label("TOUCHER LE NOYAU POUR PARLER À ORION", 8f, cyan, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
        }
        planetFrame.addView(tapHint, FrameLayout.LayoutParams(-1, dp(24), Gravity.BOTTOM))
        page.addView(planetFrame, LinearLayout.LayoutParams(-1, dp(300)).apply {
            topMargin = dp(1)
            bottomMargin = dp(3)
        })

        val welcome = panel("SYSTÈME ORION", "Interface cosmique active  •  Moteur conversationnel 3.0")
        page.addView(welcome, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(3), dp(2), dp(3), dp(7))
        })

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(action("MESSAGERIE", "Dialoguer avec ORION", "◉", onChat), weighted())
        row1.addView(action("ASSISTANT VOCAL", "Reconnaissance vocale", "♫", onVoice), weighted())
        page.addView(row1, LinearLayout.LayoutParams(-1, dp(82)).apply {
            setMargins(0, dp(2), 0, dp(4))
        })

        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(action("INTELLIGENCE", "État du moteur Qwen", "✧", onIntelligence), weighted())
        row2.addView(action("MÉMOIRE", "Historique central", "◎", onMemory), weighted())
        page.addView(row2, LinearLayout.LayoutParams(-1, dp(82)).apply {
            setMargins(0, dp(2), 0, dp(4))
        })

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        footer.addView(smallAction("MODULES", onModules), weighted())
        footer.addView(smallAction("ARRÊT VOCAL", onStopVoice), weighted())
        footer.addView(smallAction("PARAMÈTRES", onSettings), weighted())
        page.addView(footer, LinearLayout.LayoutParams(-1, dp(44)).apply {
            setMargins(0, dp(3), 0, dp(4))
        })
        page.addView(label("ORION ULTIMATE 3.1  •  COSMIC CORE", 7f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(2))
        })
    }

    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply {
        setMargins(dp(3), 0, dp(3), 0)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 2
        }

    private fun panel(title: String, detail: String): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelDrawable()
            setPadding(dp(13), dp(10), dp(13), dp(10))
            addView(label(title, 9f, cyan, true))
            addView(label(detail, 8f, white).apply { setPadding(0, dp(3), 0, 0) })
        }

    private fun action(title: String, subtitle: String, glyph: String, callback: () -> Unit) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelDrawable()
            isClickable = true
            isFocusable = true
            contentDescription = "$title — $subtitle"
            setPadding(dp(4), dp(5), dp(4), dp(5))
            addView(label(glyph, 20f, cyan, true).apply { gravity = Gravity.CENTER })
            addView(label(title, 8f, white, true).apply { gravity = Gravity.CENTER })
            addView(label(subtitle, 7f, muted).apply { gravity = Gravity.CENTER })
            setOnClickListener { callback() }
        }

    private fun smallAction(title: String, callback: () -> Unit) =
        TextView(context).apply {
            text = title
            textSize = 7.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            background = panelDrawable()
            isClickable = true
            isFocusable = true
            setOnClickListener { callback() }
        }

    private fun panelDrawable() = android.graphics.drawable.GradientDrawable().apply {
        setColor(cardColor)
        cornerRadius = dp(14).toFloat()
        setStroke(dp(1), Color.argb(120, 62, 177, 235))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private class CosmicStarsView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tick = Runnable { invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            paint.shader = RadialGradient(
                w * .5f, h * .42f, maxOf(w, h) * .85f,
                intArrayOf(Color.rgb(10, 34, 70), Color.rgb(4, 12, 31), Color.rgb(1, 4, 13)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
            val time = System.nanoTime() / 1_000_000_000.0
            for (i in 0 until 105) {
                val x = ((i * 83 + 29) % 997) / 997f * w
                val y = ((i * 149 + 61) % 991) / 991f * h
                val pulse = (sin(time * (.35 + (i % 5) * .08) + i * 1.7) + 1.0) * .5
                paint.color = Color.argb((45 + pulse * 190).toInt(), 185, 222, 255)
                canvas.drawCircle(x, y, .5f + (i % 3) * .35f + pulse.toFloat() * .3f, paint)
            }
            postInvalidateDelayed(90L)
        }
        override fun onDetachedFromWindow() {
            removeCallbacks(tick)
            super.onDetachedFromWindow()
        }
    }
}
