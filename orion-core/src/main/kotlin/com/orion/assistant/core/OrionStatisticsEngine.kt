package com.orion.assistant.core

import java.math.BigDecimal
import java.math.MathContext

data class OrionDescriptiveStatistics(
    val count: Int, val sum: BigDecimal, val mean: BigDecimal, val median: BigDecimal,
    val min: BigDecimal, val max: BigDecimal, val range: BigDecimal,
    val variance: BigDecimal, val standardDeviation: BigDecimal,
    val q1: BigDecimal, val q3: BigDecimal
)

/** Bounded descriptive statistics; variance is population variance (division by N). */
class OrionStatisticsEngine(
    private val mathContext: MathContext = MathContext.DECIMAL128,
    private val maxValues: Int = 10_000
) {
    init { require(maxValues in 1..100_000) }

    fun parseValues(raw: String): List<BigDecimal>? {
        val source = raw.trim()
        if (source.isEmpty() || source.length > 1_000_000) return null
        val tokens = source.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.size > maxValues) return null
        val pattern = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
        val values = ArrayList<BigDecimal>(tokens.size)
        for (token in tokens) {
            if (token.length > 64 || !pattern.matches(token)) return null
            val value = runCatching { BigDecimal(token) }.getOrNull() ?: return null
            if (value.precision() > 64 || kotlin.math.abs(value.scale()) > 100) return null
            values += value
        }
        return values
    }

    fun compute(values: List<BigDecimal>): OrionDescriptiveStatistics? {
        if (values.isEmpty() || values.size > maxValues ||
            values.any { it.precision() > 64 || kotlin.math.abs(it.scale()) > 100 }) return null
        val sorted = values.sorted()
        val count = BigDecimal.valueOf(sorted.size.toLong())
        val sum = sorted.fold(BigDecimal.ZERO) { acc, value -> acc.add(value, mathContext) }
        val mean = sum.divide(count, mathContext)
        val median = median(sorted)
        // Tukey's hinges: for odd samples the median belongs to both halves;
        // for even samples the two halves meet between the middle observations.
        val lower = if (sorted.size == 1) sorted else sorted.subList(0, (sorted.size + 1) / 2)
        val upper = if (sorted.size == 1) sorted else sorted.subList(sorted.size / 2, sorted.size)
        val variance = sorted.fold(BigDecimal.ZERO) { acc, value ->
            val delta = value.subtract(mean, mathContext)
            acc.add(delta.multiply(delta, mathContext), mathContext)
        }.divide(count, mathContext)
        val min = sorted.first()
        val max = sorted.last()
        return OrionDescriptiveStatistics(
            sorted.size, sum.stripTrailingZeros(), mean.stripTrailingZeros(),
            median.stripTrailingZeros(), min.stripTrailingZeros(), max.stripTrailingZeros(),
            max.subtract(min, mathContext).stripTrailingZeros(), variance.stripTrailingZeros(),
            squareRoot(variance).stripTrailingZeros(), median(lower).stripTrailingZeros(),
            median(upper).stripTrailingZeros()
        )
    }

    // Newton iteration avoids relying on BigDecimal.sqrt(), which is unavailable
    // on some Android API levels supported by this application.
    private fun squareRoot(value: BigDecimal): BigDecimal {
        if (value.signum() == 0) return BigDecimal.ZERO
        val adjustedExponent = value.precision() - value.scale() - 1
        var estimate = BigDecimal.ONE.scaleByPowerOfTen(Math.floorDiv(adjustedExponent, 2))
        val two = BigDecimal.valueOf(2L)
        repeat(100) {
            val next = estimate.add(value.divide(estimate, mathContext), mathContext)
                .divide(two, mathContext)
            if (next.compareTo(estimate) == 0) return next
            estimate = next
        }
        return estimate
    }

    private fun median(sorted: List<BigDecimal>): BigDecimal {
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else sorted[middle - 1].add(sorted[middle], mathContext)
            .divide(BigDecimal.valueOf(2), mathContext)
    }
}
