package com.orion.assistant.ui.design

import com.orion.assistant.AndroidEncryptedOrionDataRepository
import com.orion.assistant.AndroidEncryptedOrionMemoryRepository
import com.orion.assistant.AndroidEncryptedOrionPreferences
import com.orion.assistant.AndroidOrionRuntimeProbe
import com.orion.assistant.core.OrionCapabilityRegistry
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.OrionMemoryRepository
import com.orion.assistant.core.OrionTaskManager
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import java.lang.ref.WeakReference

/**
 * Exposes the single set of services already owned by MainActivity.
 * This locator never constructs services or creates a second CORE.
 *
 * Registration is tied to the owning Activity and cleared on destruction so
 * the static locator cannot retain an obsolete Activity through CORE callbacks.
 */
object OrionServiceLocator {
    data class Services internal constructor(
        val core: OrionCore,
        val capabilityRegistry: OrionCapabilityRegistry,
        val taskManager: OrionTaskManager,
        val memoryRepository: OrionMemoryRepository,
        val dataRepository: AndroidEncryptedOrionDataRepository,
        val identityService: AndroidOrionFederationIdentityService,
        val runtimeProbe: AndroidOrionRuntimeProbe,
        val securePrefs: AndroidEncryptedOrionPreferences
    )

    @Volatile
    private var services: Services? = null

    @Volatile
    private var owner: WeakReference<Any>? = null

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
        prefs: AndroidEncryptedOrionPreferences
    ) {
        this.services = Services(
            core = core,
            capabilityRegistry = registry,
            taskManager = taskManager,
            memoryRepository = memoryRepo,
            dataRepository = dataRepo,
            identityService = identity,
            runtimeProbe = probe,
            securePrefs = prefs
        )
        this.owner = WeakReference(owner)
    }

    /** Clears only the registration belonging to the Activity being destroyed. */
    @Synchronized
    fun clear(owner: Any) {
        if (this.owner?.get() === owner) {
            services = null
            this.owner = null
        }
    }

    fun snapshot(): Services? = services

    val isReady: Boolean
        get() = services != null
}
