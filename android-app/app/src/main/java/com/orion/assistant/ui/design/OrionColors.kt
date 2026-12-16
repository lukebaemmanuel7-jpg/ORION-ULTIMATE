package com.orion.assistant.ui.design

import android.graphics.Color

/**
 * Palette officielle ORION.
 *
 * Source de vérité des couleurs Android du Design System.
 * Les composants UI doivent réutiliser ces tokens plutôt que redéfinir
 * leurs propres couleurs.
 */
object OrionColors {
    // Fonds
    val Void: Int = Color.parseColor("#050505")
    val Elevated: Int = Color.parseColor("#0a0f18")
    val Panel: Int = Color.parseColor("#0c1b30")
    val PanelDeep: Int = Color.parseColor("#071019")
    val PanelTrans: Int = Color.argb(115, 12, 27, 48)

    // Accents
    val Accent: Int = Color.parseColor("#00beff")
    val AccentBright: Int = Color.parseColor("#00e5ff")
    val Cyan: Int = Color.parseColor("#70dcee")
    val CyanBright: Int = Color.parseColor("#7ee0f1")
    val Purple: Int = Color.parseColor("#be96f0")

    // Couleurs sémantiques
    val Success: Int = Color.parseColor("#64f5be")
    val Warning: Int = Color.parseColor("#ffaa00")
    val Danger: Int = Color.parseColor("#ff3b30")
    val Muted: Int = Color.parseColor("#708090")

    // Texte
    val Text: Int = Color.parseColor("#ffffff")
    val TextDim: Int = Color.parseColor("#d4e0e8")
    val TextMuted: Int = Color.parseColor("#708090")

    // Bordures
    val Border: Int = Color.argb(38, 0, 190, 255)         // Accent à ~15 %
    val BorderStrong: Int = Color.argb(102, 0, 190, 255)  // Accent à ~40 %
    val BorderDim: Int = Color.argb(28, 28, 83, 105)     // Bordure discrète
}
