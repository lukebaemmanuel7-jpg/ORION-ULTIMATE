package com.orion.assistant

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * User-enabled Android UI bridge. It observes no screen content in event callbacks;
 * the active window is inspected only after an explicit CORE capability request.
 */
class OrionAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        connectedService = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately do not collect text, screenshots, or event history here.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (connectedService === this) connectedService = null
        super.onDestroy()
    }

    private fun <T> onServiceThread(block: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching(block).getOrNull()
        }
        val result = AtomicReference<T?>()
        val completed = CountDownLatch(1)
        mainHandler.post {
            try {
                result.set(block())
            } catch (_: Exception) {
                result.set(null)
            } finally {
                completed.countDown()
            }
        }
        if (!completed.await(SERVICE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return null
        return result.get()
    }

    private fun activeRoot(expectedPackage: String? = null): Pair<AccessibilityNodeInfo?, String?> {
        val root = rootInActiveWindow ?: return null to "Aucune fenêtre active accessible."
        val packageName = root.packageName?.toString().orEmpty()
        if (packageName.isBlank() || isBlockedPackage(packageName)) {
            root.recycle()
            return null to "Cette fenêtre système est protégée contre l'automatisation."
        }
        if (expectedPackage != null && packageName != expectedPackage) {
            root.recycle()
            return null to "L'application active a changé; l'action est annulée."
        }
        return root to packageName
    }

    private fun readVisibleScreen(): Map<String, String> = onServiceThread {
        val (root, packageName) = activeRoot()
        if (root == null) return@onServiceThread failure("ACCESSIBILITY_WINDOW_UNAVAILABLE")
        val text = StringBuilder()
        val seen = HashSet<String>()
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.add(root to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES && text.length < MAX_TEXT_CHARS) {
            val (node, depth) = stack.removeLast()
            visited++
            val sensitive = isSensitiveNode(node)
            if (!sensitive && node.isVisibleToUser) {
                appendUnique(text, seen, node.text?.toString())
                appendUnique(text, seen, node.contentDescription?.toString())
            }
            if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                for (index in 0 until node.childCount) {
                    val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                    stack.add(child to depth + 1)
                }
            }
            node.recycle()
        }
        mapOf(
            "status" to "SUCCESS",
            "message" to "Lecture ponctuelle de la fenêtre active terminée.",
            "package" to packageName.orEmpty(),
            "text" to text.toString().take(MAX_TEXT_CHARS),
            "nodes_visited" to visited.toString(),
            "truncated" to (stack.isNotEmpty() || text.length >= MAX_TEXT_CHARS).toString()
        )
    } ?: failure("ACCESSIBILITY_SERVICE_TIMEOUT")

    private fun clickByText(expectedPackage: String, targetText: String): Map<String, String> {
        if (!validPackage(expectedPackage) || targetText.isBlank() || targetText.length > MAX_TARGET_CHARS) {
            return failure("INVALID_REQUEST")
        }
        return onServiceThread {
            val (root, packageName) = activeRoot(expectedPackage)
            if (root == null) return@onServiceThread failure("ACTIVE_APP_CHANGED")
            val matches = ArrayList<AccessibilityNodeInfo>()
            val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
            stack.add(root to 0)
            var visited = 0
            while (stack.isNotEmpty() && visited < MAX_NODES) {
                val (node, depth) = stack.removeLast()
                visited++
                val sensitive = isSensitiveNode(node)
                val labelMatches = !sensitive && node.isVisibleToUser &&
                    (node.text?.toString()?.trim()?.equals(targetText.trim(), ignoreCase = true) == true ||
                     node.contentDescription?.toString()?.trim()?.equals(targetText.trim(), ignoreCase = true) == true)
                val retained = labelMatches && node.isClickable && node.isEnabled
                if (retained && matches.size < 2) matches.add(node)
                if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                    for (index in 0 until node.childCount) {
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        stack.add(child to depth + 1)
                    }
                }
                if (!retained) node.recycle()
            }
            if (matches.size != 1) {
                matches.forEach { it.recycle() }
                return@onServiceThread failure(if (matches.isEmpty()) "TARGET_NOT_FOUND" else "TARGET_AMBIGUOUS")
            }
            val clicked = runCatching { matches.single().performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
            matches.single().recycle()
            if (clicked) mapOf(
                "status" to "SUCCESS",
                "message" to "Clic effectué sur l'élément demandé.",
                "package" to packageName.orEmpty(),
                "target" to targetText
            ) else failure("CLICK_REJECTED")
        } ?: failure("ACCESSIBILITY_SERVICE_TIMEOUT")
    }

    private fun scroll(expectedPackage: String, direction: String): Map<String, String> {
        if (!validPackage(expectedPackage) || direction !in setOf("forward", "backward")) {
            return failure("INVALID_REQUEST")
        }
        return onServiceThread {
            val (root, packageName) = activeRoot(expectedPackage)
            if (root == null) return@onServiceThread failure("ACTIVE_APP_CHANGED")
            val scrollable = ArrayList<AccessibilityNodeInfo>()
            val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
            stack.add(root to 0)
            var visited = 0
            while (stack.isNotEmpty() && visited < MAX_NODES) {
                val (node, depth) = stack.removeLast()
                visited++
                val sensitive = isSensitiveNode(node)
                val retained = !sensitive && node.isVisibleToUser && node.isScrollable && node.isEnabled
                if (retained && scrollable.size < 2) scrollable.add(node)
                if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                    for (index in 0 until node.childCount) {
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        stack.add(child to depth + 1)
                    }
                }
                if (!retained) node.recycle()
            }
            if (scrollable.size != 1) {
                scrollable.forEach { it.recycle() }
                return@onServiceThread failure(if (scrollable.isEmpty()) "SCROLL_TARGET_NOT_FOUND" else "SCROLL_TARGET_AMBIGUOUS")
            }
            val action = if (direction == "forward") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            val moved = runCatching { scrollable.single().performAction(action) }.getOrDefault(false)
            scrollable.single().recycle()
            if (moved) mapOf(
                "status" to "SUCCESS",
                "message" to "Défilement effectué.",
                "package" to packageName.orEmpty(),
                "direction" to direction
            ) else failure("SCROLL_REJECTED")
        } ?: failure("ACCESSIBILITY_SERVICE_TIMEOUT")
    }

    private fun goBack(expectedPackage: String): Map<String, String> {
        if (!validPackage(expectedPackage)) return failure("INVALID_REQUEST")
        return onServiceThread {
            val (root, packageName) = activeRoot(expectedPackage)
            if (root == null) return@onServiceThread failure("ACTIVE_APP_CHANGED")
            root.recycle()
            val performed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
            if (performed) mapOf(
                "status" to "SUCCESS",
                "message" to "Navigation retour effectuée.",
                "package" to packageName.orEmpty()
            ) else failure("BACK_ACTION_REJECTED")
        } ?: failure("ACCESSIBILITY_SERVICE_TIMEOUT")
    }

    private fun appendUnique(builder: StringBuilder, seen: MutableSet<String>, raw: String?) {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!seen.add(value)) return
        if (builder.isNotEmpty()) builder.append('\n')
        val remaining = MAX_TEXT_CHARS - builder.length
        if (remaining > 0) builder.append(value.take(remaining))
    }

    private fun isSensitiveNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        val resource = node.viewIdResourceName.orEmpty().lowercase(Locale.ROOT)
        val label = node.contentDescription?.toString().orEmpty().lowercase(Locale.ROOT)
        val hint = node.text?.toString().orEmpty().lowercase(Locale.ROOT)
        val sensitiveTerms = listOf(
            "password", "passwd", "passcode", "mot_de_passe", "mot de passe",
            "otp", "verification_code", "verification code", "one_time_code",
            "pin", "cvv", "cvc", "card_number", "card number", "security_code"
        )
        return sensitiveTerms.any { term ->
            resource.contains(term) || label.contains(term) || hint.contains(term)
        }
    }

    private fun isBlockedPackage(packageName: String): Boolean =
        packageName in BLOCKED_PACKAGES

    private fun validPackage(value: String): Boolean =
        value.length in 3..200 && value.matches(Regex("[A-Za-z0-9_.]+"))

    private fun failure(code: String): Map<String, String> =
        mapOf("status" to code, "message" to "Action Android non exécutée : $code.")

    companion object {
        const val SERVICE_CALL_TIMEOUT_MS = 3_000L
        const val MAX_NODES = 400
        const val MAX_DEPTH = 20
        const val MAX_TEXT_CHARS = 8_000
        const val MAX_TARGET_CHARS = 120
        private val mainHandler = Handler(Looper.getMainLooper())
        private val BLOCKED_PACKAGES = setOf(
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller"
        )

        @Volatile private var connectedService: OrionAccessibilityService? = null

        fun isConnected(): Boolean = connectedService != null

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val component = ComponentName(context, OrionAccessibilityService::class.java).flattenToString()
            return enabled.split(':').any { it.equals(component, ignoreCase = true) }
        }

        fun readScreen(): Map<String, String> =
            connectedService?.readVisibleScreen() ?: mapOf(
                "status" to "ACCESSIBILITY_DISABLED",
                "message" to "Active le service d'accessibilité ORION dans les paramètres Android."
            )

        fun click(expectedPackage: String, targetText: String): Map<String, String> =
            connectedService?.clickByText(expectedPackage, targetText) ?: mapOf(
                "status" to "ACCESSIBILITY_DISABLED",
                "message" to "Active le service d'accessibilité ORION dans les paramètres Android."
            )

        fun scroll(expectedPackage: String, direction: String): Map<String, String> =
            connectedService?.scroll(expectedPackage, direction) ?: mapOf(
                "status" to "ACCESSIBILITY_DISABLED",
                "message" to "Active le service d'accessibilité ORION dans les paramètres Android."
            )

        fun back(expectedPackage: String): Map<String, String> =
            connectedService?.goBack(expectedPackage) ?: mapOf(
                "status" to "ACCESSIBILITY_DISABLED",
                "message" to "Active le service d'accessibilité ORION dans les paramètres Android."
            )
    }
}
