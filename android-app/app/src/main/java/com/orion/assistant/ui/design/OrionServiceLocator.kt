package com.orion.assistant.ui.design

import com.orion.assistant.AndroidEncryptedOrionDataRepository
import com.orion.assistant.AndroidEncryptedOrionMemoryRepository
import com.orion.assistant.AndroidEncryptedOrionPreferences
import com.orion.assistant.AndroidOrionRuntimeProbe
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import com.orion.assistant.core.OrionCapabilityRegistry
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.OrionMemoryRepository
import com.orion.assistant.core.OrionTaskManager
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArraySet

/** Exposes the one set of services and conversation actions owned by MainActivity. */
object OrionServiceLocator {
    data class Services internal constructor(
        val core: OrionCore,
        val capabilityRegistry: OrionCapabilityRegistry,
        val taskManager: OrionTaskManager,
        val memoryRepository: OrionMemoryRepository,
        val dataRepository: AndroidEncryptedOrionDataRepository,
        val identityService: AndroidOrionFederationIdentityService,
        val runtimeProbe: AndroidOrionRuntimeProbe,
        val securePrefs: AndroidEncryptedOrionPreferences,
        val conversationHistory: List<String>,
        val activeConversationId: String,
        val sendMessage: (String) -> Unit,
        val triggerSyncForPeer: (String, String, (Boolean) -> Unit) -> Unit
    )

    @Volatile private var services: Services? = null
    @Volatile private var owner: WeakReference<Any>? = null
    private val historyObservers = CopyOnWriteArraySet<(List<String>) -> Unit>()

    @Synchronized
    fun register(
        owner: Any,
        core: OrionCore,
        registry: OrionCapabilityRegistry,
        taskManager: OrionTaskManager,
        memoryRepo: OrionMemoryRepository,
        dataRepo: AndroidEncryptedOrionDataRepository,
        identity: AndroidOrionFederationIdentityService,
        probe: AndroidOrionRuntimeProbe,
        prefs: AndroidEncryptedOrionPreferences,
        history: List<String>,
        conversationId: String,
        sendMessage: (String) -> Unit,
        triggerSyncForPeer: (String, String, (Boolean) -> Unit) -> Unit
    ) {
        services = Services(
            core, registry, taskManager, memoryRepo, dataRepo, identity, probe, prefs,
            history.toList(), conversationId, sendMessage, triggerSyncForPeer
        )
        this.owner = WeakReference(owner)
    }

    @Synchronized
    fun updateHistory(owner: Any, history: List<String>, conversationId: String) {
        if (this.owner?.get() !== owner) return
        val current = services ?: return
        val snapshot = history.toList()
        services = current.copy(
            conversationHistory = snapshot,
            activeConversationId = conversationId
        )
        historyObservers.forEach { observer -> runCatching { observer(snapshot) } }
    }

    /** Observe history changes; the returned handle must be closed with the view lifecycle. */
    fun observeHistory(observer: (List<String>) -> Unit): AutoCloseable {
        historyObservers.add(observer)
        services?.let { runCatching { observer(it.conversationHistory) } }
        return AutoCloseable { historyObservers.remove(observer) }
    }

    @Synchronized
    fun clear(owner: Any) {
        if (this.owner?.get() === owner) {
            services = null
            this.owner = null
            historyObservers.clear()
        }
    }

    fun snapshot(): Services? = services
    val isReady: Boolean get() = services != null
}
