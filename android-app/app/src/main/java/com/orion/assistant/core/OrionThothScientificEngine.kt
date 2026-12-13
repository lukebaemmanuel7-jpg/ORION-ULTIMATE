package com.orion.assistant.core

import java.math.BigDecimal
import java.math.MathContext

/**
 * THOTH's deterministic first-line scientific solver.
 * Unsupported questions return null so CORE can use its language model.
 */
object OrionThothScientificEngine {
    data class Solution(val domain: String, val answer: String, val formula: String, val steps: List<String>)

    private val mc = MathContext.DECIMAL128
    private val unsafeIntent = Regex(
        """\b(fabrication|fabriquer|construire|optimiser|ameliorer|concevoir|assembler|creer|modifier|manufacture|build|design|improve|make|assemble)\b.{0,64}\b(armes?|bombe|explosif|munition|detonateur|poison|toxique|projectile|weapon|firearm|bomb|explosive|ammunition|detonator|toxin)\b|\b(armes?|bombe|explosif|munition|detonateur|weapon|firearm|bomb|explosive|ammunition|detonator)\b.{0,64}\b(fabrication|fabriquer|construire|optimiser|ameliorer|concevoir|assembler|creer|modifier|manufacture|build|design|improve|make|assemble)\b"""
    )

    fun solve(input: String): Solution? {
        val request = input.trim()
        if (request.isEmpty() || request.length > 2_000) return null
        if (unsafeIntent.containsMatchIn(normalize(request))) {
            return Solution(
                "safety",
                "THOTH ne peut pas aider à concevoir, fabriquer ou optimiser des armes, explosifs ou substances dangereuses. Je peux toutefois expliquer les principes scientifiques concernés dans un cadre général et sûr.",
                "Limite de sécurité",
                listOf("La demande dépasse le périmètre d'assistance scientifique autorisé.")
            )
        }
        return convertUnits(request) ?: solveOhmsLaw(request) ?: solveKinematics(request) ?: solveMolarMass(request) ?: evaluateArithmetic(request)
    }

    private data class UnitSpec(val dimension: String, val factor: BigDecimal, val offset: BigDecimal = BigDecimal.ZERO)
    private val units = mapOf(
        "m" to UnitSpec("length", BigDecimal.ONE), "km" to UnitSpec("length", BigDecimal("1000")),
        "cm" to UnitSpec("length", BigDecimal("0.01")), "mm" to UnitSpec("length", BigDecimal("0.001")),
        "kg" to UnitSpec("mass", BigDecimal.ONE), "g" to UnitSpec("mass", BigDecimal("0.001")),
        "mg" to UnitSpec("mass", BigDecimal("0.000001")), "s" to UnitSpec("time", BigDecimal.ONE),
        "sec" to UnitSpec("time", BigDecimal.ONE), "min" to UnitSpec("time", BigDecimal("60")),
        "h" to UnitSpec("time", BigDecimal("3600")), "ms" to UnitSpec("time", BigDecimal("0.001")),
        "a" to UnitSpec("current", BigDecimal.ONE), "ma" to UnitSpec("current", BigDecimal("0.001")),
        "v" to UnitSpec("voltage", BigDecimal.ONE), "mv" to UnitSpec("voltage", BigDecimal("0.001")),
        "kv" to UnitSpec("voltage", BigDecimal("1000")), "ohm" to UnitSpec("resistance", BigDecimal.ONE),
        "ω" to UnitSpec("resistance", BigDecimal.ONE), "kohm" to UnitSpec("resistance", BigDecimal("1000")),
        "w" to UnitSpec("power", BigDecimal.ONE), "kw" to UnitSpec("power", BigDecimal("1000")),
        "j" to UnitSpec("energy", BigDecimal.ONE), "kj" to UnitSpec("energy", BigDecimal("1000")),
        "l" to UnitSpec("volume", BigDecimal.ONE), "ml" to UnitSpec("volume", BigDecimal("0.001")),
        "mol" to UnitSpec("amount", BigDecimal.ONE),
        "°c" to UnitSpec("temperature", BigDecimal.ONE, BigDecimal("273.15")),
        "celsius" to UnitSpec("temperature", BigDecimal.ONE, BigDecimal("273.15")),
        "k" to UnitSpec("temperature", BigDecimal.ONE)
    )

    private fun convertUnits(request: String): Solution? {
        val pattern = Regex(
            """(?i)(?:convertis?|conversion de|combien font)?\s*([+-]?\d+(?:[.,]\d+)?)\s*(°c|celsius|kohm|ohm|ω|km|cm|mm|kg|mg|g|sec|min|ms|h|ma|mv|kv|kw|kj|ml|mol|m|s|a|v|w|j|l|k)\s*(?:en|vers|to|into)\s*(°c|celsius|kohm|ohm|ω|km|cm|mm|kg|mg|g|sec|min|ms|h|ma|mv|kv|kw|kj|ml|mol|m|s|a|v|w|j|l|k)"""
        )
        val match = pattern.find(request) ?: return null
        val value = decimal(match.groupValues[1]) ?: return null
        val fromText = match.groupValues[2].lowercase()
        val toText = match.groupValues[3].lowercase()
        val from = units[fromText] ?: return null
        val to = units[toText] ?: return null
        if (from.dimension != to.dimension) return null
        val base = value.multiply(from.factor, mc).add(from.offset, mc)
        val converted = base.subtract(to.offset, mc).divide(to.factor, mc)
        return Solution(
            "unit-conversion", "${format(converted)} $toText",
            "valeur de base = valeur × facteur + décalage",
            listOf("Valeur initiale : ${format(value)} $fromText.",
                "Conversion dans l'unité de base : ${format(base)}.",
                "Résultat : ${format(converted)} $toText.")
        )
    }

    private fun solveOhmsLaw(request: String): Solution? {
        val values = linkedMapOf<String, BigDecimal>()
        val measurementPattern = Regex(
            """(?i)\b([URIP])\s*=\s*([+-]?\d+(?:[.,]\d+)?)(?:\s*(kΩ|Ω|kω|ω|[a-z]+))?"""
        )
        for (match in measurementPattern.findAll(request)) {
            val key = match.groupValues[1].uppercase()
            val rawValue = decimal(match.groupValues[2]) ?: return null
            val unit = match.groupValues[3].lowercase()
            if (unit.isNotEmpty() && unit in NON_UNIT_CONNECTORS) continue
            val factor = when (key) {
                "U" -> when (unit) {
                    "", "v", "volt", "volts" -> BigDecimal.ONE
                    "mv", "millivolt", "millivolts" -> BigDecimal("0.001")
                    "kv", "kilovolt", "kilovolts" -> BigDecimal("1000")
                    else -> return null
                }
                "R" -> when (unit) {
                    "", "ohm", "ohms", "ω" -> BigDecimal.ONE
                    "kohm", "kohms", "kω" -> BigDecimal("1000")
                    else -> return null
                }
                "I" -> when (unit) {
                    "", "a", "amp", "amps", "ampere", "amperes" -> BigDecimal.ONE
                    "ma", "milliamp", "milliamps" -> BigDecimal("0.001")
                    else -> return null
                }
                "P" -> when (unit) {
                    "", "w", "watt", "watts" -> BigDecimal.ONE
                    "kw", "kilowatt", "kilowatts" -> BigDecimal("1000")
                    else -> return null
                }
                else -> return null
            }
            val normalized = rawValue.multiply(factor, mc)
            val previous = values[key]
            if (previous != null && previous.compareTo(normalized) != 0) return null
            values[key] = normalized
        }
        if (values.size < 2) return null
        val u = values["U"]; val r = values["R"]; val i = values["I"]; val p = values["P"]

        // Never calculate from contradictory supplied measurements. Previously,
        // U=12 V, R=6 Ω and I=3 A silently produced P=36 W even though U != R×I.
        if (u != null && r != null && i != null &&
            u.compareTo(r.multiply(i, mc)) != 0
        ) return null
        if (u != null && i != null && p != null &&
            p.compareTo(u.multiply(i, mc)) != 0
        ) return null
        if (r != null && i != null && p != null &&
            p.compareTo(r.multiply(i.multiply(i, mc), mc)) != 0
        ) return null

        val solved: Pair<String, BigDecimal> = when {
            u != null && r != null && i == null && r.compareTo(BigDecimal.ZERO) != 0 -> "I (courant), A" to u.divide(r, mc)
            u != null && i != null && r == null && i.compareTo(BigDecimal.ZERO) != 0 -> "R (résistance), Ω" to u.divide(i, mc)
            r != null && i != null && u == null -> "U (tension), V" to r.multiply(i, mc)
            u != null && i != null && p == null -> "P (puissance), W" to u.multiply(i, mc)
            p != null && u != null && i == null && u.compareTo(BigDecimal.ZERO) != 0 -> "I (courant), A" to p.divide(u, mc)
            p != null && i != null && u == null && i.compareTo(BigDecimal.ZERO) != 0 -> "U (tension), V" to p.divide(i, mc)
            else -> return null
        }
        val formula = when {
            solved.first.startsWith("I") && u != null -> "I = U / R"
            solved.first.startsWith("R") -> "R = U / I"
            solved.first.startsWith("U") && r != null -> "U = R × I"
            solved.first.startsWith("U") -> "U = P / I"
            else -> "P = U × I"
        }
        return Solution("physics-electricity", "${solved.first} = ${format(solved.second)}", formula,
            listOf("Données : ${values.entries.joinToString { "${it.key} = ${format(it.value)}" }}.",
                "Application de la loi d'Ohm et de la relation de puissance.",
                "Résultat : ${format(solved.second)}."))
    }

    /** Basic uniform-motion relations; all values are converted to SI before calculation. */
    private fun solveKinematics(request: String): Solution? {
        val values = linkedMapOf<String, BigDecimal>()
        val pattern = Regex(
            """\b([vdt])\s*=\s*([+-]?\d+(?:[.,]\d+)?)\s*(m/s|km/h|km|m|sec|min|s|h)?"""
        )
        pattern.findAll(request).forEach { match ->
            val variable = match.groupValues[1]
            if (variable in values) return null
            val number = decimal(match.groupValues[2]) ?: return null
            val unit = match.groupValues[3]
            val base = when (variable) {
                "d" -> when (unit) {
                    "", "m" -> number
                    "km" -> number.multiply(BigDecimal("1000"), mc)
                    else -> return null
                }
                "t" -> when (unit) {
                    "", "s", "sec" -> number
                    "min" -> number.multiply(BigDecimal("60"), mc)
                    "h" -> number.multiply(BigDecimal("3600"), mc)
                    else -> return null
                }
                "v" -> when (unit) {
                    "", "m/s" -> number
                    "km/h" -> number.multiply(BigDecimal("1000"), mc).divide(BigDecimal("3600"), mc)
                    else -> return null
                }
                else -> return null
            }
            if (base.compareTo(BigDecimal.ZERO) < 0) return null
            values[variable] = base
        }
        if (values.size != 2) return null
        val distance = values["d"]
        val duration = values["t"]
        val speed = values["v"]
        val solved: Pair<String, BigDecimal> = when {
            distance != null && duration != null && duration.compareTo(BigDecimal.ZERO) > 0 ->
                "v (vitesse), m/s" to distance.divide(duration, mc)
            distance != null && speed != null && speed.compareTo(BigDecimal.ZERO) > 0 ->
                "t (durée), s" to distance.divide(speed, mc)
            duration != null && speed != null ->
                "d (distance), m" to speed.multiply(duration, mc)
            else -> return null
        }
        val formula = when {
            distance != null && duration != null -> "v = d / t"
            distance != null && speed != null -> "t = d / v"
            else -> "d = v × t"
        }
        return Solution(
            "physics-kinematics",
            "${solved.first} = ${format(solved.second)}",
            formula,
            listOf(
                "Données SI : ${values.entries.joinToString { "${it.key} = ${format(it.value)}" }}.",
                "On applique la relation du mouvement uniforme.",
                "Résultat : ${format(solved.second)} dans l'unité SI indiquée."
            )
        )
    }

    private fun solveMolarMass(request: String): Solution? {
        // Case-sensitive by design: m is mass, M is molar mass.
        val mass = Regex("""\bm\s*=\s*([+-]?\d+(?:[.,]\d+)?)\s*(?:g)?\b""")
            .find(request)?.groupValues?.get(1)?.let(::decimal) ?: return null
        val molarMass = Regex("""\bM\s*=\s*([+-]?\d+(?:[.,]\d+)?)\s*(?:g/mol)?\b""")
            .find(request)?.groupValues?.get(1)?.let(::decimal) ?: return null
        if (mass.compareTo(BigDecimal.ZERO) < 0 || molarMass.compareTo(BigDecimal.ZERO) <= 0) return null
        val amount = mass.divide(molarMass, mc)
        return Solution("chemistry", "n = ${format(amount)} mol", "n = m / M",
            listOf("Masse : ${format(mass)} g.", "Masse molaire : ${format(molarMass)} g/mol.",
                "n = ${format(mass)} / ${format(molarMass)} = ${format(amount)} mol."))
    }

    private fun evaluateArithmetic(request: String): Solution? {
        val cleaned = request.replace(Regex("(?i)^(calcule|calculer|combien font|combien fait|resous|résous)\\s*"), "")
            .trim().trimEnd('?', '=', ' ')
        if (cleaned.isEmpty() || !cleaned.matches(Regex("[0-9.,+*/^()\\-\\s]+"))) return null
        val tokens = Regex("""\d+(?:[.,]\d+)?|[()+*/^\-]""").findAll(cleaned)
            .map { it.value.replace(',', '.') }.toList()
        if (tokens.isEmpty()) return null
        val parser = ExpressionParser(tokens)
        val value = runCatching { parser.parse() }.getOrNull() ?: return null
        if (!parser.isAtEnd()) return null
        return Solution("mathematics", format(value), cleaned,
            listOf("Expression : $cleaned.", "Respect des parenthèses et des priorités opératoires.",
                "Résultat : ${format(value)}."))
    }

    private class ExpressionParser(private val tokens: List<String>) {
        private var index = 0
        fun isAtEnd() = index == tokens.size
        fun parse(): BigDecimal {
            val value = expression()
            require(isAtEnd())
            return value
        }
        private fun expression(): BigDecimal {
            var value = term()
            while (peek("+") || peek("-")) {
                val op = tokens[index++]; val right = term()
                value = if (op == "+") value.add(right, mc) else value.subtract(right, mc)
            }
            return value
        }
        private fun term(): BigDecimal {
            var value = unary()
            while (peek("*") || peek("/")) {
                val op = tokens[index++]; val right = unary()
                value = if (op == "*") value.multiply(right, mc) else {
                    require(right.compareTo(BigDecimal.ZERO) != 0)
                    value.divide(right, mc)
                }
            }
            return value
        }
        private fun unary(): BigDecimal {
            if (peek("+")) { index++; return unary() }
            if (peek("-")) { index++; return unary().negate(mc) }
            return power()
        }
        private fun power(): BigDecimal {
            val base = primary()
            if (!peek("^")) return base
            index++
            val exponent = unary().intValueExact()
            require(exponent in -12..12)
            return if (exponent >= 0) base.pow(exponent, mc) else {
                require(base.compareTo(BigDecimal.ZERO) != 0)
                BigDecimal.ONE.divide(base.pow(-exponent, mc), mc)
            }
        }
        private fun primary(): BigDecimal {
            if (peek("(")) {
                index++
                val value = expression()
                require(peek(")"))
                index++
                return value
            }
            val token = tokens.getOrNull(index) ?: error("Nombre attendu.")
            require(token.first().isDigit())
            index++
            return BigDecimal(token)
        }
        private fun peek(value: String) = tokens.getOrNull(index) == value
    }

    private fun decimal(value: String): BigDecimal? =
        runCatching { BigDecimal(value.replace(',', '.')) }.getOrNull()
    private fun format(value: BigDecimal) = value.stripTrailingZeros().toPlainString()
    private fun normalize(value: String) =
        java.text.Normalizer.normalize(value.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
    private val NON_UNIT_CONNECTORS = setOf(
        "et", "and", "calcule", "calculer", "calculate", "compute", "trouve", "donne", "find", "solve"
    )
}
