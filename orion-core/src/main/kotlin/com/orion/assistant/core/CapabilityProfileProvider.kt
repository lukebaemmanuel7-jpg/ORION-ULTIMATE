package com.orion.assistant.core

/** Contrat pour les adaptateurs qui collectent les capacités d'un hôte. */
fun interface CapabilityProfileProvider {
    fun collect(): RuntimeCapabilityProfile
}
