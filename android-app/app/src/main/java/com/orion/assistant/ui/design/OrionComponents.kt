package com.orion.assistant.ui.design

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.orion.assistant.ui.design.OrionSpacing.Radius

/**
 * Fabrique de composants UI ORION.
 * Les écrans réutilisent ces composants et les tokens du Design System.
 */
object OrionComponents {

    fun card(
        context: Context,
        title: String,
        description: String,
        onClick: (() -> Unit)? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S4)
        )
        background = OrionDrawables.card()
        if (onClick != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        addView(orionText(context, title, OrionTypography.H3, OrionColors.CyanBright))
        addView(orionText(context, description, OrionTypography.BodySmall, OrionColors.TextDim).apply {
            setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
            setLineSpacing(context.dp(2f).toFloat(), 1f)
        })
    }

    fun cardInfo(context: Context, title: String, description: String): LinearLayout =
        card(context, title, description)

    fun button(context: Context, label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            OrionTypography.apply(this, OrionTypography.Overline)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(OrionColors.Void)
            gravity = Gravity.CENTER
            minHeight = context.dp(OrionSpacing.TouchMin)
            setPadding(
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3)
            )
            background = OrionDrawables.card(
                fill = OrionColors.Accent,
                stroke = OrionColors.Accent,
                radius = Radius.MD
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun ghostButton(context: Context, label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            OrionTypography.apply(this, OrionTypography.Overline)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(OrionColors.AccentBright)
            gravity = Gravity.CENTER
            minHeight = context.dp(OrionSpacing.TouchMin)
            setPadding(
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3)
            )
            background = OrionDrawables.card(
                fill = Color.TRANSPARENT,
                stroke = OrionColors.BorderStrong,
                radius = Radius.MD
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun dangerButton(context: Context, label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            OrionTypography.apply(this, OrionTypography.Overline)
            setTextColor(OrionColors.Danger)
            gravity = Gravity.CENTER
            minHeight = context.dp(OrionSpacing.TouchMin)
            setPadding(
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S3)
            )
            background = OrionDrawables.card(
                fill = Color.argb(38, 255, 59, 48),
                stroke = Color.argb(102, 255, 59, 48),
                radius = Radius.MD
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun iconButton(
        context: Context,
        symbol: String,
        contentDescription: String = "",
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = symbol
        this.contentDescription = contentDescription
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(OrionColors.AccentBright)
        background = OrionDrawables.circle(
            fill = Color.argb(30, 0, 190, 255),
            stroke = OrionColors.BorderStrong
        )
        layoutParams = LinearLayout.LayoutParams(
            context.dp(OrionSpacing.IconButton),
            context.dp(OrionSpacing.IconButton)
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun statusBadge(
        context: Context,
        label: String,
        color: Int = OrionColors.Muted
    ): TextView = TextView(context).apply {
        text = "● $label"
        OrionTypography.apply(this, OrionTypography.Overline)
        setTextColor(color)
        setPadding(
            context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S1),
            context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S1)
        )
        background = OrionDrawables.pill(
            fill = Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)),
            stroke = Color.argb(102, Color.red(color), Color.green(color), Color.blue(color))
        )
    }

    fun statCard(
        context: Context,
        value: String,
        label: String,
        valueColor: Int = OrionColors.AccentBright
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4)
        )
        background = OrionDrawables.card()
        addView(orionText(context, value, OrionTypography.H1, valueColor))
        addView(orionText(context, label.uppercase(), OrionTypography.Overline, OrionColors.TextMuted).apply {
            setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
        })
    }

    fun sectionTitle(context: Context, title: String): TextView =
        orionText(context, title.uppercase(), OrionTypography.H2, OrionColors.Cyan).apply {
            setPadding(0, context.dp(OrionSpacing.S5), 0, context.dp(OrionSpacing.S3))
        }

    fun moduleCard(
        context: Context,
        icon: String,
        name: String,
        description: String,
        online: Boolean = false,
        onClick: (() -> Unit)? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S4)
        )
        background = OrionDrawables.card()
        if (onClick != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val header = orionRow(context)
        header.addView(orionText(context, icon, OrionTypography.H1).apply {
            textSize = 28f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val dot = View(context).apply {
            background = OrionDrawables.circle(
                fill = if (online) OrionColors.Success else OrionColors.Muted,
                stroke = Color.TRANSPARENT
            )
            contentDescription = if (online) "En ligne" else "État non vérifié"
        }
        header.addView(dot, LinearLayout.LayoutParams(context.dp(8f), context.dp(8f)))
        addView(header)
        addView(orionText(context, name.uppercase(), OrionTypography.H2, OrionColors.CyanBright).apply {
            setPadding(0, context.dp(OrionSpacing.S2), 0, 0)
        })
        addView(orionText(context, description, OrionTypography.Caption, OrionColors.TextMuted).apply {
            setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
        })
    }

    fun agentMessage(
        context: Context,
        agentIcon: String,
        agentName: String,
        content: String,
        accentColor: Int = OrionColors.Accent
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
            context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3)
        )
        background = OrionDrawables.card(
            fill = Color.argb(179, 12, 27, 48),
            stroke = accentColor,
            radius = Radius.MD
        )
        addView(orionText(context, "$agentIcon $agentName".uppercase(), OrionTypography.Overline, accentColor))
        addView(orionText(context, content, OrionTypography.BodySmall, OrionColors.TextDim).apply {
            setPadding(0, context.dp(OrionSpacing.S2), 0, 0)
            setLineSpacing(context.dp(2f).toFloat(), 1f)
        })
    }

    fun participantChip(
        context: Context,
        agentIcon: String,
        agentName: String,
        speaking: Boolean = false
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(
            context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S2),
            context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S2)
        )
        background = OrionDrawables.card(
            fill = OrionColors.Panel,
            stroke = if (speaking) OrionColors.AccentBright else OrionColors.Border,
            radius = Radius.MD,
            strokeWidth = if (speaking) 2 else 1
        )
        addView(orionText(context, agentIcon, OrionTypography.H1).apply {
            textSize = 20f
            gravity = Gravity.CENTER
        })
        addView(orionText(context, agentName.uppercase(), OrionTypography.Overline, OrionColors.Cyan).apply {
            setPadding(0, context.dp(OrionSpacing.S1), 0, 0)
            gravity = Gravity.CENTER
        })
    }

    fun inputGroup(
        context: Context,
        hint: String,
        sendLabel: String,
        multiline: Boolean = true,
        onSend: (String) -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            context.dp(OrionSpacing.S2), context.dp(OrionSpacing.S2),
            context.dp(OrionSpacing.S2), context.dp(OrionSpacing.S2)
        )
        background = OrionDrawables.card(
            fill = Color.argb(230, 20, 36, 54),
            stroke = OrionColors.Border,
            radius = Radius.LG
        )
        val input = EditText(context).apply {
            this.hint = hint
            setHintTextColor(OrionColors.TextMuted)
            setTextColor(OrionColors.Text)
            OrionTypography.apply(this, OrionTypography.Body)
            background = null
            setPadding(
                context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S3), context.dp(OrionSpacing.S3)
            )
            if (multiline) {
                setSingleLine(false)
                minLines = 1
                maxLines = 5
            } else {
                setSingleLine(true)
            }
        }
        addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(button(context, sendLabel) {
            val value = input.text.toString().trim()
            if (value.isNotEmpty()) {
                onSend(value)
                input.text.clear()
            }
        })
    }

    fun orb(context: Context): View = OrionOrbView(context)

    fun topBar(
        context: Context,
        timeText: String,
        dateText: String,
        badgeText: String = "ÉTAT À VÉRIFIER",
        badgeColor: Int = OrionColors.Muted
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4),
            context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4)
        )
        setBackgroundColor(OrionColors.PanelDeep)
        addView(orionText(context, timeText, OrionTypography.Body, OrionColors.Text))
        addView(orionText(context, "  $dateText", OrionTypography.Caption, OrionColors.TextMuted))
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(statusBadge(context, badgeText, badgeColor))
    }
}
