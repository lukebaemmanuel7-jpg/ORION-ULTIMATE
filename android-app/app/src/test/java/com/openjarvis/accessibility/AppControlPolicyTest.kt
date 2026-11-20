package com.openjarvis.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppControlPolicyTest {
    @Test fun passwordFieldsAreNeverTypedInto() {
        assertFalse(AppControlPolicy.mayTypeInto(true, "example", "com.example.app"))
    }

    @Test fun messagingAppsAreNotAutoFilled() {
        assertFalse(AppControlPolicy.mayTypeInto(false, "Hello", "com.whatsapp"))
    }

    @Test fun ordinaryVisibleFieldsRemainAvailable() {
        assertTrue(AppControlPolicy.mayTypeInto(false, "Search", "com.example.notes"))
    }

    @Test fun externalEffectButtonsAreBlocked() {
        assertFalse(AppControlPolicy.mayTapLabel("Envoyer un message"))
        assertFalse(AppControlPolicy.mayTapLabel("Supprimer le compte"))
        assertTrue(AppControlPolicy.mayTapLabel("Ouvrir les paramètres"))
    }
}
