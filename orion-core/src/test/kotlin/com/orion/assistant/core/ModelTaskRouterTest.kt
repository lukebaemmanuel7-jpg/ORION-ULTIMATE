package com.orion.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelTaskRouterTest {
    @Test fun translationRequestsAreRouted() {
        assertEquals(ModelTask.TRANSLATION, ModelTaskRouter.route("Traduis ce texte en anglais"))
    }

    @Test fun summarizationRequestsAreRouted() {
        assertEquals(ModelTask.SUMMARIZATION, ModelTaskRouter.route("Fais un résumé des points clés"))
    }

    @Test fun explicitCodeRequestsAreRouted() {
        assertEquals(ModelTask.CODING, ModelTaskRouter.route("Écris une fonction Kotlin"))
    }

    @Test fun reasoningRequestsAreRouted() {
        assertEquals(ModelTask.REASONING, ModelTaskRouter.route("Explique ton raisonnement étape par étape"))
    }

    @Test fun ambiguousAndEmptyRequestsStayGeneral() {
        assertEquals(ModelTask.GENERAL_CHAT, ModelTaskRouter.route(""))
        assertEquals(ModelTask.GENERAL_CHAT, ModelTaskRouter.route("Bonjour ORION"))
    }
}
