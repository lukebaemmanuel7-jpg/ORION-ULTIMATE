package com.orion.assistant.ui.design

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/** Styles typographiques officiels ORION. */
object OrionTypography {
    data class Style(
        val sizeSp: Float,
        val typeface: Int,
        val letterSpacing: Float,
        val fontFamily: String = if (typeface == Typeface.BOLD) {
            "sans-serif-medium"
        } else {
            "sans-serif"
        }
    )

    val H1 = Style(24f, Typeface.NORMAL, 0.14f, "sans-serif-light")
    val H2 = Style(13f, Typeface.BOLD, 0.16f)
    val H3 = Style(15f, Typeface.BOLD, 0f, "sans-serif")
    val Body = Style(15f, Typeface.NORMAL, 0f)
    val BodySmall = Style(13f, Typeface.NORMAL, 0f)
    val Caption = Style(12f, Typeface.NORMAL, 0f)
    val Overline = Style(11f, Typeface.BOLD, 0.12f)
    val Display = Style(43f, Typeface.NORMAL, 0f, "sans-serif-thin")
    val Mono = Style(12f, Typeface.NORMAL, 0f, "monospace")

    fun apply(textView: TextView, style: Style) {
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sizeSp)
        textView.typeface = Typeface.create(style.fontFamily, style.typeface)
        textView.letterSpacing = style.letterSpacing
    }
}
