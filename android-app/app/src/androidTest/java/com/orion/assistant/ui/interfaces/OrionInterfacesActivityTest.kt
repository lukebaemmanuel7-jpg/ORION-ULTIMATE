package com.orion.assistant.ui.interfaces

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Test
import org.junit.runner.RunWith

/** Instrumentation coverage for all ten native ORION interface destinations. */
@RunWith(AndroidJUnit4::class)
@LargeTest
class OrionInterfacesActivityTest {

    @Test
    fun homeScreenDisplays() {
        ActivityScenario.launch(OrionInterfacesActivity::class.java).use {
            onView(withText("ORION")).check(matches(isDisplayed()))
        }
    }

    @Test
    fun navigateToMessages() = assertScreen("messages", "MESSAGES")

    @Test
    fun navigateToWorkbench() = assertScreen("workbench", "ATELIER")

    @Test
    fun navigateToSettings() = assertScreen("settings", "PARAMÈTRES")

    @Test
    fun navigateToProfile() = assertScreen("profile", "PROFIL")

    @Test
    fun navigateToModules() = assertScreen("modules", "MODULES")

    @Test
    fun navigateToMeeting() = assertScreen("meeting", "THINK TANK")

    @Test
    fun navigateToVault() = assertScreen("vault", "VAULT")

    @Test
    fun navigateToAgents() = assertScreen("agents", "AGENTS")

    @Test
    fun navigateToSync() = assertScreen("sync", "SYNCHRONISATION")

    @Test
    fun newIntentNavigatesToRequestedTab() {
        ActivityScenario.launch(OrionInterfacesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.onNewIntent(
                    Intent(activity, OrionInterfacesActivity::class.java)
                        .putExtra("orion_open_tab", "vault")
                )
            }
            onView(withText("VAULT")).check(matches(isDisplayed()))
        }
    }

    @Test
    fun allScreensReachableWithoutCrash() {
        ActivityScenario.launch(OrionInterfacesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                listOf(
                    "home", "messages", "workbench", "meeting",
                    "modules", "profile", "settings", "vault", "agents", "sync"
                ).forEach(activity::navigateTo)
            }
            onView(withText("SYNCHRONISATION")).check(matches(isDisplayed()))
        }
    }

    private fun assertScreen(destination: String, title: String) {
        ActivityScenario.launch(OrionInterfacesActivity::class.java).use { scenario ->
            scenario.onActivity { it.navigateTo(destination) }
            onView(withText(title)).check(matches(isDisplayed()))
        }
    }
}
