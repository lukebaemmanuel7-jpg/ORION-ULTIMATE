package com.orion.assistant

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.text.InputType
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
        val gate = OrionServiceCallGate()
        val task = Runnable {
            if (!gate.tryStart()) {
                completed.countDown()
                return@Runnable
            }
            try {
                result.set(block())
            } catch (_: Exception) {
                result.set(null)
            } finally {
                gate.finish()
                completed.countDown()
            }
        }
        if (!mainHandler.post(task)) {
            gate.cancelIfQueued()
            return null
        }
        if (!completed.await(SERVICE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            // Only a task that has not started can be cancelled safely.
            gate.cancelIfQueued()
            mainHandler.removeCallbacks(task)
            return null
        }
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
        val truncated = stack.isNotEmpty() || text.length >= MAX_TEXT_CHARS
        recycleRemaining(stack)
        mapOf(
            "status" to "SUCCESS",
            "message" to "Lecture ponctuelle de la fenêtre active terminée.",
            "package" to packageName.orEmpty(),
            "text" to text.toString().take(MAX_TEXT_CHARS),
            "nodes_visited" to visited.toString(),
            "truncated" to truncated.toString()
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
                val clickable = if (labelMatches) clickableAncestor(node) else null
                val retained = clickable != null && matches.size < 2 &&
                    matches.none { existing -> existing == clickable }
                if (retained) matches.add(clickable!!)
                else clickable?.recycle()
                if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                    for (index in 0 until node.childCount) {
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        stack.add(child to depth + 1)
                    }
                }
                node.recycle()
            }
            val searchTruncated = stack.isNotEmpty()
            recycleRemaining(stack)
            if (searchTruncated) {
                matches.forEach { it.recycle() }
                return@onServiceThread failure("ACCESSIBILITY_TREE_LIMIT_REACHED")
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

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var candidate = runCatching { AccessibilityNodeInfo.obtain(node) }.getOrNull() ?: return null
        repeat(MAX_CLICK_ANCESTOR_DEPTH + 1) {
            if (candidate.isClickable && candidate.isEnabled) return candidate
            val parent = runCatching { candidate.parent }.getOrNull()
            candidate.recycle()
            candidate = parent ?: return null
        }
        candidate.recycle()
        return null
    }

    private fun typeIntoFocusedField(
        expectedPackage: String,
        content: String
    ): Map<String, String> {
        if (!validPackage(expectedPackage) || content.isBlank() ||
            content.length > MAX_TYPED_CHARS || content.contains('\u0000')) {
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
                val editable = !sensitive && node.isVisibleToUser && node.isEditable &&
                    node.isEnabled && node.isFocused
                var retainOriginal = false
                if (editable && matches.size < 2) {
                    val copy = runCatching { AccessibilityNodeInfo.obtain(node) }.getOrNull()
                    if (copy != null) matches.add(copy)
                    else {
                        matches.add(node)
                        retainOriginal = true
                    }
                }
                if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                    for (index in 0 until node.childCount) {
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        stack.add(child to depth + 1)
                    }
                }
                if (!retainOriginal) node.recycle()
            }
            val searchTruncated = stack.isNotEmpty()
            recycleRemaining(stack)
            if (searchTruncated) {
                matches.forEach { it.recycle() }
                return@onServiceThread failure("ACCESSIBILITY_TREE_LIMIT_REACHED")
            }
            if (matches.size != 1) {
                matches.forEach { it.recycle() }
                return@onServiceThread failure(
                    if (matches.isEmpty()) "FOCUSED_TEXT_FIELD_NOT_FOUND" else "FOCUSED_TEXT_FIELD_AMBIGUOUS"
                )
            }
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, content)
            }
            val changed = runCatching {
                matches.single().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            }.getOrDefault(false)
            matches.single().recycle()
            if (changed) mapOf(
                "status" to "SUCCESS",
                "message" to "Texte placé dans le champ actif; aucun envoi n'a été effectué.",
                "package" to packageName.orEmpty(),
                "characters" to content.length.toString()
            ) else failure("TEXT_ENTRY_REJECTED")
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
                val retained = !sensitive && node.isVisibleToUser && node.isScrollable &&
                    node.isEnabled && scrollable.size < 2
                if (retained) scrollable.add(node)
                if (!sensitive && node.isVisibleToUser && depth < MAX_DEPTH) {
                    for (index in 0 until node.childCount) {
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        stack.add(child to depth + 1)
                    }
                }
                if (!retained) node.recycle()
            }
            val searchTruncated = stack.isNotEmpty()
            recycleRemaining(stack)
            if (searchTruncated) {
                scrollable.forEach { it.recycle() }
                return@onServiceThread failure("ACCESSIBILITY_TREE_LIMIT_REACHED")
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

    private fun recycleRemaining(stack: ArrayDeque<Pair<AccessibilityNodeInfo, Int>>) {
        while (stack.isNotEmpty()) {
            runCatching { stack.removeLast().first.recycle() }
        }
    }

    private fun appendUnique(builder: StringBuilder, seen: MutableSet<String>, raw: String?) {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TEXT_CHARS) ?: return
        if (!seen.add(value)) return
        if (builder.isNotEmpty()) builder.append('\n')
        val remaining = MAX_TEXT_CHARS - builder.length
        if (remaining > 0) builder.append(value.take(remaining))
    }

    private fun isSensitiveNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        val inputClass = node.inputType and InputType.TYPE_MASK_CLASS
        val inputVariation = node.inputType and InputType.TYPE_MASK_VARIATION
        if (inputClass == InputType.TYPE_CLASS_TEXT && inputVariation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )) return true
        if (inputClass == InputType.TYPE_CLASS_NUMBER &&
            inputVariation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return true
        val resource = node.viewIdResourceName.orEmpty().lowercase(Locale.ROOT)
        val label = node.contentDescription?.toString().orEmpty().lowercase(Locale.ROOT)
        val hint = (node.hintText?.toString().orEmpty() + " " + node.text?.toString().orEmpty())
            .lowercase(Locale.ROOT)
        val sensitiveTerms = listOf(
            "password", "passwd", "passcode", "mot_de_passe", "mot de passe",
            "otp", "verification_code", "verification code", "one_time_code", "authenticator", "recovery code", "two-factor", "two factor", "2fa", "verification",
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
        const val MAX_TYPED_CHARS = 500
        private const val MAX_CLICK_ANCESTOR_DEPTH = 3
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

        fun typeText(expectedPackage: String, content: String): Map<String, String> =
            connectedService?.typeIntoFocusedField(expectedPackage, content) ?: mapOf(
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
