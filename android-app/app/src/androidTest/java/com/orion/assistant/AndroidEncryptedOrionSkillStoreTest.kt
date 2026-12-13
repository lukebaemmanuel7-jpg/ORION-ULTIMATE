package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orion.assistant.core.OrionCapabilityDescriptor
import com.orion.assistant.core.OrionSkillFactory
import com.orion.assistant.core.OrionSkillStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidEncryptedOrionSkillStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun versionedSkillDefinitionsSurviveStoreRecreationEncrypted() {
        val file = File(context.cacheDir, "orion-skills-test/settings.enc")
        file.parentFile?.deleteRecursively()
        try {
            val first = AndroidEncryptedOrionSkillStore(AndroidEncryptedOrionPreferences(file))
            // Construct through the production factory so the test exercises
            // the app's compiled skill model rather than a duplicate constructor call.
            val draft = OrionSkillFactory().propose(
                id = "daily-diagnostics",
                version = 1,
                title = "Diagnostic quotidien",
                description = "Consulter les indicateurs non destructifs.",
                steps = listOf(OrionSkillStep("models.router.health")),
                availableCapabilities = listOf(
                    OrionCapabilityDescriptor("models.router.health", "État du routeur")
                )
            )
            first.save(draft)

            val reloaded = AndroidEncryptedOrionSkillStore(AndroidEncryptedOrionPreferences(file))
            assertEquals(draft, reloaded.find("daily-diagnostics", 1))
            assertEquals(1, reloaded.list().size)
            assertTrue(!String(file.readBytes(), Charsets.UTF_8).contains("daily-diagnostics"))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}
