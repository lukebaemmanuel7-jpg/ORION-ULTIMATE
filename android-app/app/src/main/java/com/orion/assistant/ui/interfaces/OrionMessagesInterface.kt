package com.orion.assistant.ui.interfaces

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionDrawables
import com.orion.assistant.ui.design.OrionServiceLocator
import com.orion.assistant.ui.design.OrionSpacing.Radius
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionRow
import com.orion.assistant.ui.design.orionText

/**
 * Interface 2 — Messages.
 * Displays the encrypted conversation history and delegates sends to MainActivity's
 * existing CORE conversation pipeline; it does not create a second chat engine.
 */
object OrionMessagesInterface {
    fun build(context: Context): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(OrionColors.Void)
        }

        root.addView(
            orionText(context, "MESSAGES", OrionTypography.H1, OrionColors.Text).apply {
                setPadding(
                    context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4),
                    context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S2)
                )
            }
        )

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isFillViewport = true
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S2),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4)
            )
        }

        val services = OrionServiceLocator.snapshot()
        renderHistory(context, list, services?.conversationHistory.orEmpty(), services != null)
        scroll.addView(list)

        var historySubscription: AutoCloseable? = null
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                if (historySubscription == null) {
                    historySubscription = OrionServiceLocator.observeHistory { updated ->
                        view.post {
                            renderHistory(
                                context,
                                list,
                                updated,
                                OrionServiceLocator.snapshot() != null
                            )
                            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                        }
                    }
                }
            }

            override fun onViewDetachedFromWindow(view: View) {
                historySubscription?.close()
                historySubscription = null
            }
        })
        root.addView(scroll)

        root.addView(
            OrionComponents.inputGroup(
                context,
                hint = "Écrire à ORION…",
                sendLabel = "➤",
                onSend = { message ->
                    // MainActivity owns the actual conversation pipeline and persistence.
                    OrionServiceLocator.snapshot()?.sendMessage?.invoke(message)
                }
            ).apply {
                setPadding(
                    context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S2),
                    context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4)
                )
            }
        )
        return root
    }

    private fun renderHistory(
        context: Context,
        list: LinearLayout,
        history: List<String>,
        servicesAvailable: Boolean
    ) {
        list.removeAllViews()
        if (history.isEmpty()) {
            list.addView(
                buildMessage(
                    context,
                    isUser = false,
                    text = if (servicesAvailable) {
                        "Aucune conversation dans cette session. Envoyez un message pour commencer."
                    } else {
                        "Les services ORION ne sont pas disponibles pour le moment."
                    },
                    speaker = if (servicesAvailable) "ORION" else "ÉTAT DU SERVICE"
                )
            )
            return
        }

        history.takeLast(100).forEach { raw ->
            val separator = raw.indexOf(':')
            if (separator > 0) {
                val speaker = raw.substring(0, separator).trim()
                val body = raw.substring(separator + 1).trim()
                val isUser = speaker.equals("MOI", ignoreCase = true) ||
                    speaker.equals("USER", ignoreCase = true)
                if (body.isNotEmpty()) {
                    list.addView(
                        buildMessage(
                            context,
                            isUser = isUser,
                            text = body,
                            speaker = if (isUser) null else speaker.ifBlank { "ORION" }
                        )
                    )
                }
            } else if (raw.isNotBlank()) {
                list.addView(buildMessage(context, false, raw, "ORION"))
            }
        }
    }

    private fun buildMessage(
        context: Context,
        isUser: Boolean,
        text: String,
        speaker: String?
    ): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, 0, 0, context.dp(OrionSpacing.S3))
        }

        val bubble = TextView(context).apply {
            this.text = text
            OrionTypography.apply(this, OrionTypography.Body)
            setTextColor(if (isUser) OrionColors.Void else OrionColors.Text)
            setPadding(
                context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S2),
                context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S2)
            )
            background = if (isUser) {
                OrionDrawables.card(
                    fill = OrionColors.Accent,
                    stroke = OrionColors.Accent,
                    radius = Radius.LG
                )
            } else {
                OrionDrawables.card(
                    fill = OrionColors.Panel,
                    stroke = OrionColors.Border,
                    radius = Radius.LG
                )
            }
            maxWidth = (context.resources.displayMetrics.widthPixels * 0.82f).toInt()
            textIsSelectable = true
        }
        wrapper.addView(bubble)

        // Seul le nom réellement enregistré dans l'historique est affiché.
        // Modèle, latence, tokens, provider et sources restent absents tant que
        // le pipeline ne fournit pas ces mesures de manière vérifiable.
        if (!isUser && !speaker.isNullOrBlank()) {
            wrapper.addView(
                orionRow(context).apply {
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                        topMargin = context.dp(OrionSpacing.S1)
                    }
                    addView(
                        orionText(
                            context,
                            speaker.uppercase(),
                            OrionTypography.Overline,
                            OrionColors.Cyan
                        )
                    )
                }
            )
        }
        return wrapper
    }
}
