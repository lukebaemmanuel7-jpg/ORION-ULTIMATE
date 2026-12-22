package com.orion.assistant.core

/** Registers local descriptive statistics in the single ORION CORE capability registry. */
object OrionStatisticsCapability {
    const val ID = "statistics.describe"

    fun register(registry: OrionCapabilityRegistry, engine: OrionStatisticsEngine): Boolean =
        registry.register(
            OrionCapabilityDescriptor(id = ID, title = "Analyse statistique descriptive")
        ) { arguments ->
            val raw = arguments["values"]
                ?: throw IllegalArgumentException("Le paramètre 'values' est requis.")
            val values = engine.parseValues(raw)
                ?: throw IllegalArgumentException("La liste numérique est invalide ou dépasse les limites.")
            val result = engine.compute(values)
                ?: throw IllegalArgumentException("La liste numérique est vide.")
            mapOf(
                "count" to result.count.toString(),
                "sum" to result.sum.toPlainString(),
                "mean" to result.mean.toPlainString(),
                "median" to result.median.toPlainString(),
                "min" to result.min.toPlainString(),
                "max" to result.max.toPlainString(),
                "range" to result.range.toPlainString(),
                "variance" to result.variance.toPlainString(),
                "standardDeviation" to result.standardDeviation.toPlainString(),
                "q1" to result.q1.toPlainString(),
                "q3" to result.q3.toPlainString()
            )
        }
}
