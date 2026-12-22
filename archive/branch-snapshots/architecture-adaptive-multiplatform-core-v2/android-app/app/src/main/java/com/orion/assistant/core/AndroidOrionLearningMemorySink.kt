package com.orion.assistant.core

/** Persists approved learned knowledge in the shared encrypted KNOWLEDGE domain. */
class AndroidOrionLearningMemorySink(private val core: OrionCore) : OrionLearningSink {
    override fun save(record: OrionLearningRecord): Boolean {
        val content = buildString {
            append(record.summary)
            append("\n\nSource : ").append(record.canonicalSourceUrl)
            append("\nFournisseur : ").append(record.providerId)
            append("\nEmpreinte : ").append(record.contentFingerprint)
            append("\nCorroboration : ").append(record.confidence.name)
            append("\nCollecté le : ").append(record.collectedAtEpochMillis)
            record.publishedAtEpochMillis?.let { append("\nPublié le : ").append(it) }
        }.take(6_500)
        val result = core.rememberUniversal(
            MemoryWriteRequest(
                domain = MemoryDomain.KNOWLEDGE,
                category = "controlled_learning",
                subject = record.title.take(300),
                content = content,
                source = record.canonicalSourceUrl.take(1_000),
                tags = setOf("web", "learning", record.providerId.take(40), record.confidence.name.lowercase()),
                importance = 55,
                explicitlyRequested = false,
                nowEpochMillis = record.collectedAtEpochMillis
            )
        )
        return result is MemoryWriteResult.Stored
    }
}
