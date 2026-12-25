package com.orion.assistant

import android.content.Context
import android.content.Intent
import com.orion.assistant.core.OrionCapabilityDescriptor
import com.orion.assistant.core.OrionCapabilityHandler
import com.orion.assistant.core.OrionCapabilityPermission
import com.orion.assistant.core.OrionCapabilityRegistry

/** Explicit, bounded Android UI capabilities exposed only through the canonical CORE registry. */
object OrionAndroidAutomationCapabilities {
    const val READ_SCREEN_ID = "android.screen.read"
    const val CLICK_ID = "android.ui.click"
    const val TYPE_TEXT_ID = "android.ui.type_text"
    const val SCROLL_ID = "android.ui.scroll"
    const val BACK_ID = "android.ui.back"
    const val LAUNCH_APP_ID = "android.app.launch"

    fun register(registry: OrionCapabilityRegistry, context: Context): Boolean {
        val appContext = context.applicationContext
        val descriptors = listOf(
            OrionCapabilityDescriptor(
                READ_SCREEN_ID, "Lire la fenêtre Android active",
                setOf(OrionCapabilityPermission.ACCESSIBILITY_CONTROL)
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.isNotEmpty()) return@OrionCapabilityHandler failure("INVALID_REQUEST")
                OrionAccessibilityService.readScreen()
            },
            OrionCapabilityDescriptor(
                CLICK_ID, "Cliquer sur un élément Android visible",
                setOf(OrionCapabilityPermission.ACCESSIBILITY_CONTROL), destructive = true
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.keys != setOf("expected_package", "target_text")) {
                    return@OrionCapabilityHandler failure("INVALID_REQUEST")
                }
                OrionAccessibilityService.click(
                    arguments["expected_package"].orEmpty(),
                    arguments["target_text"].orEmpty()
                )
            },
            OrionCapabilityDescriptor(
                TYPE_TEXT_ID, "Saisir du texte dans le champ Android actif",
                setOf(OrionCapabilityPermission.ACCESSIBILITY_CONTROL), destructive = true
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.keys != setOf("expected_package", "content") ||
                    arguments["content"].isNullOrBlank() ||
                    arguments["content"]!!.length > OrionAccessibilityService.MAX_TYPED_CHARS) {
                    return@OrionCapabilityHandler failure("INVALID_REQUEST")
                }
                OrionAccessibilityService.typeText(
                    arguments["expected_package"].orEmpty(),
                    arguments["content"].orEmpty()
                )
            },
            OrionCapabilityDescriptor(
                SCROLL_ID, "Faire défiler la fenêtre Android active",
                setOf(OrionCapabilityPermission.ACCESSIBILITY_CONTROL), destructive = true
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.keys != setOf("expected_package", "direction")) {
                    return@OrionCapabilityHandler failure("INVALID_REQUEST")
                }
                OrionAccessibilityService.scroll(
                    arguments["expected_package"].orEmpty(),
                    arguments["direction"].orEmpty()
                )
            },
            OrionCapabilityDescriptor(
                BACK_ID, "Naviguer en arrière dans l'application active",
                setOf(OrionCapabilityPermission.ACCESSIBILITY_CONTROL), destructive = true
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.keys != setOf("expected_package")) {
                    return@OrionCapabilityHandler failure("INVALID_REQUEST")
                }
                OrionAccessibilityService.back(arguments["expected_package"].orEmpty())
            },
            OrionCapabilityDescriptor(
                LAUNCH_APP_ID, "Ouvrir une application installée",
                setOf(OrionCapabilityPermission.APP_LAUNCH), destructive = true
            ) to OrionCapabilityHandler { arguments ->
                if (arguments.keys != setOf("package_name")) {
                    return@OrionCapabilityHandler failure("INVALID_REQUEST")
                }
                val packageName = arguments["package_name"].orEmpty()
                if (packageName.length !in 3..200 ||
                    !packageName.matches(Regex("[A-Za-z0-9_.]+"))) {
                    return@OrionCapabilityHandler failure("INVALID_PACKAGE")
                }
                val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName)
                    ?: return@OrionCapabilityHandler failure("APP_NOT_INSTALLED_OR_NOT_LAUNCHABLE")
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(launchIntent)
                mapOf(
                    "status" to "SUCCESS",
                    "message" to "Application ouverte.",
                    "package" to packageName
                )
            }
        )
        return descriptors.all { (descriptor, handler) -> registry.register(descriptor, handler) }
    }

    private fun failure(code: String): Map<String, String> =
        mapOf("status" to code, "message" to "Action Android non exécutée : $code.")
}
