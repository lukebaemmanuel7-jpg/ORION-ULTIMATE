package com.orion.assistant.ui.interfaces

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.FrameLayout
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionText

/**
 * Hôte des sept interfaces natives. Chaque écran réutilise les services
 * existants via OrionServiceLocator : aucun CORE ni dépôt parallèle n'est créé.
 */
class OrionInterfacesActivity : Activity() {
    private lateinit var screenHost: FrameLayout
    private lateinit var navigation: LinearLayout
    private var selectedScreen = Screen.HOME

    private enum class Screen(val label: String, val title: String) {
        HOME("⌂ ACCUEIL", "ACCUEIL"),
        MESSAGES("✉ MESSAGES", "MESSAGES"),
        WORKBENCH("▧ ATELIER", "WORKBENCH"),
        MEETING("◎ RÉUNION", "RÉUNION / THINK TANK"),
        MODULES("▦ MODULES", "MODULES"),
        PROFILE("◉ PROFIL", "PROFIL"),
        SETTINGS("⚙ RÉGLAGES", "RÉGLAGES"),
        AGENTS("◇ AGENTS", "AGENTS"),
        VAULT("▣ VAULT", "VAULT"),
        SYNC("⇄ SYNC", "SYNCHRONISATION")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderShell()
        selectedScreen = when (intent.getStringExtra("orion_open_tab")?.lowercase()) {
            "messages" -> Screen.MESSAGES
            "workbench", "atelier" -> Screen.WORKBENCH
            "meeting", "reunion" -> Screen.MEETING
            "modules" -> Screen.MODULES
            "profile" -> Screen.PROFILE
            "settings", "reglages" -> Screen.SETTINGS
            "agents" -> Screen.AGENTS
            "vault" -> Screen.VAULT
            "sync" -> Screen.SYNC
            else -> Screen.HOME
        }
        showScreen(selectedScreen)
    }

    private fun renderShell() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(OrionColors.Void)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }

        root.addView(orionText(this, "ORION  /  DESIGN SYSTEM", OrionTypography.Overline, OrionColors.Cyan))
        root.addView(orionText(this, "INTERFACES NATIVES", OrionTypography.H1, OrionColors.Text).apply {
            setPadding(0, dp(6f), 0, dp(12f))
        })

        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        Screen.values().forEach { screen ->
            val tab = TextView(this).apply {
                text = screen.label
                textSize = 11f
                letterSpacing = 0.06f
                gravity = Gravity.CENTER
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                isAllCaps = false
                isFocusable = true
                isClickable = true
                setOnClickListener { showScreen(screen) }
            }
            navigation.addView(tab, LinearLayout.LayoutParams(-2, dp(48f)).apply {
                marginEnd = dp(6f)
            })
        }
        navScroll.addView(navigation)
        root.addView(navScroll, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12f)
        })

        screenHost = FrameLayout(this)
        root.addView(screenHost, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    /** Internal navigation entry point for settings and module sub-pages. */
    fun navigateTo(destination: String) {
        val target = when (destination.trim().lowercase()) {
            "agents" -> Screen.AGENTS
            "vault" -> Screen.VAULT
            "sync" -> Screen.SYNC
            "modules" -> Screen.MODULES
            "settings", "reglages" -> Screen.SETTINGS
            "profile", "federation" -> Screen.PROFILE
            "messages" -> Screen.MESSAGES
            "workbench", "atelier" -> Screen.WORKBENCH
            "meeting", "reunion" -> Screen.MEETING
            "home", "accueil" -> Screen.HOME
            else -> null
        }
        target?.let(::showScreen)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("orion_open_tab")?.let(::navigateTo)
    }

    /** Rebuilds the currently selected interface from the latest CORE-backed state. */
    fun reloadCurrentScreen() {
        if (!::screenHost.isInitialized || isFinishing) return
        showScreen(selectedScreen)
    }

    private fun showScreen(screen: Screen) {
        selectedScreen = screen
        val view: View = when (screen) {
            Screen.HOME -> OrionHomeInterface.build(this) { destination ->
                val target = when (destination.lowercase()) {
                    "messages" -> Screen.MESSAGES
                    "workbench", "atelier" -> Screen.WORKBENCH
                    "meeting", "reunion" -> Screen.MEETING
                    "modules" -> Screen.MODULES
                    "profile" -> Screen.PROFILE
                    "settings", "reglages" -> Screen.SETTINGS
                    "agents" -> Screen.AGENTS
                    "voice", "voix" -> {
                        startActivity(android.content.Intent(this, com.orion.assistant.MainActivity::class.java)
                            .putExtra("orion_open_section", "voice"))
                        null
                    }
                    "web" -> {
                        startActivity(android.content.Intent(this, com.orion.assistant.OrionWebViewActivity::class.java))
                        null
                    }
                    else -> null
                }
                target?.let(::showScreen)
            }
            Screen.MESSAGES -> OrionMessagesInterface.build(this)
            Screen.WORKBENCH -> OrionWorkbenchInterface.build(this)
            Screen.MEETING -> OrionMeetingInterface.build(this)
            Screen.MODULES -> OrionModulesInterface.build(this)
            Screen.PROFILE -> OrionProfileInterface.build(this)
            Screen.SETTINGS -> OrionSettingsInterface.build(this)
            Screen.AGENTS -> OrionAgentsInterface.build(this)
            Screen.VAULT -> OrionVaultInterface.build(this)
            Screen.SYNC -> OrionSyncInterface.build(this)
        }

        screenHost.removeAllViews()
        screenHost.addView(view, FrameLayout.LayoutParams(-1, -1))

        for (index in 0 until navigation.childCount) {
            val tab = navigation.getChildAt(index) as? TextView ?: continue
            val active = Screen.values()[index] == screen
            tab.setTextColor(if (active) OrionColors.AccentBright else OrionColors.TextMuted)
            tab.background = com.orion.assistant.ui.design.OrionDrawables.card(
                fill = if (active) OrionColors.Panel else OrionColors.Elevated,
                stroke = if (active) OrionColors.Accent else OrionColors.Border,
                radius = OrionSpacing.Radius.MD
            )
        }
    }
}
