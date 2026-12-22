package com.orion.assistant.ui.design

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.orion.assistant.ui.design.OrionSpacing.Radius

/** Helpers de construction de drawables conformes au Design System ORION. */
object OrionDrawables {
    fun card(
        fill: Int = OrionColors.Panel,
        stroke: Int = OrionColors.Border,
        radius: Float = Radius.LG,
        strokeWidth: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fill)
        cornerRadius = radius
        setStroke(strokeWidth, stroke)
    }

    fun circle(
        fill: Int = OrionColors.Panel,
        stroke: Int = OrionColors.BorderStrong,
        strokeWidth: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke(strokeWidth, stroke)
    }

    fun pill(fill: Int, stroke: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = Radius.FULL
            if (stroke != Color.TRANSPARENT) setStroke(1, stroke)
        }
}

/** Convertit une valeur dp en pixels. */
fun Context.dp(v: Float): Int =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    ).toInt()

/** Construit un TextView configuré selon un style ORION. */
fun orionText(
    context: Context,
    text: String,
    style: OrionTypography.Style,
    color: Int = OrionColors.Text
): TextView = TextView(context).apply {
    this.text = text
    OrionTypography.apply(this, style)
    setTextColor(color)
}

/** Construit un conteneur LinearLayout vertical. */
fun orionColumn(
    context: Context,
    padH: Float = 0f,
    padV: Float = 0f
): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(
        context.dp(padH),
        context.dp(padV),
        context.dp(padH),
        context.dp(padV)
    )
}

/** Construit un conteneur LinearLayout horizontal. */
fun orionRow(
    context: Context,
    padH: Float = 0f,
    padV: Float = 0f,
    gravity: Int = Gravity.CENTER_VERTICAL
): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    this.gravity = gravity
    setPadding(
        context.dp(padH),
        context.dp(padV),
        context.dp(padH),
        context.dp(padV)
    )
}
