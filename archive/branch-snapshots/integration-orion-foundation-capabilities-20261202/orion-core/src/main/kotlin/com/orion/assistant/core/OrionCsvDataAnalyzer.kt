package com.orion.assistant.core

import java.util.Locale

data class OrionCsvColumnSummary(
    val name: String, val nonEmptyCount: Int, val numericCount: Int,
    val minimum: Double?, val maximum: Double?, val average: Double?
)

data class OrionCsvAnalysis(
    val rowCount: Int, val columnCount: Int, val delimiter: Char,
    val columns: List<OrionCsvColumnSummary>, val preview: List<List<String>>
) {
    fun render(): String = buildString {
        append("Analyse locale du tableau CSV\nLignes : ").append(rowCount)
        append("\nColonnes : ").append(columnCount)
        append("\nSéparateur : ").append(if (delimiter == '\t') "TAB" else delimiter)
        columns.forEach { column ->
            append("\n\n").append(column.name).append(" — valeurs : ").append(column.nonEmptyCount)
            if (column.numericCount > 0) {
                append(" ; numériques : ").append(column.numericCount)
                column.minimum?.let { append(" ; min : ").append(format(it)) }
                column.maximum?.let { append(" ; max : ").append(format(it)) }
                column.average?.let { append(" ; moyenne : ").append(format(it)) }
            } else append(" ; pas de série numérique exploitable")
        }
        if (preview.isNotEmpty()) {
            append("\n\nAperçu des premières lignes :")
            preview.forEach { row -> append("\n• ").append(row.joinToString(" | ") { it.take(80) }) }
        }
        append("\n\nLes statistiques décrivent uniquement les valeurs lisibles ; elles ne prouvent pas la qualité ni la représentativité des données.")
    }
    private fun format(value: Double): String = String.format(Locale.ROOT, "%.4f", value)
}

/** Bounded, dependency-free CSV parser and descriptive numeric analysis for offline use. */
object OrionCsvDataAnalyzer {
    private const val MAX_ROWS = 5_000
    private const val MAX_COLUMNS = 100
    private const val MAX_FIELD_CHARS = 10_000
    private const val MAX_PREVIEW_ROWS = 6

    fun analyze(csv: String): OrionCsvAnalysis {
        require(csv.isNotBlank()) { "Le CSV est vide." }
        require(csv.length <= 2_000_000) { "Le CSV dépasse la limite de 2 Mio de texte." }
        val delimiter = detectDelimiter(csv)
        val rows = parse(csv, delimiter)
        require(rows.size >= 2) { "Le CSV doit contenir un en-tête et au moins une ligne." }
        val header = rows.first().mapIndexed { index, value -> value.trim().ifBlank { "Colonne ${index + 1}" }.take(120) }
        val width = header.size
        require(width in 1..MAX_COLUMNS) { "Le CSV contient trop de colonnes." }
        require(rows.all { it.size <= MAX_COLUMNS }) { "Le CSV contient trop de colonnes." }
        require(rows.drop(1).all { it.size <= width }) { "Certaines lignes contiennent plus de cellules que l'en-tête." }
        val dataRows = rows.drop(1).take(MAX_ROWS)
        val summaries = (0 until width).map { columnIndex ->
            val values = dataRows.mapNotNull { it.getOrNull(columnIndex)?.trim()?.takeIf(String::isNotEmpty) }
            val numbers = values.mapNotNull(::parseNumber)
            OrionCsvColumnSummary(
                name = header[columnIndex], nonEmptyCount = values.size, numericCount = numbers.size,
                minimum = numbers.minOrNull(), maximum = numbers.maxOrNull(),
                average = numbers.takeIf { it.isNotEmpty() }?.average()
            )
        }
        return OrionCsvAnalysis(dataRows.size, width, delimiter, summaries, rows.take(MAX_PREVIEW_ROWS))
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val candidates = listOf(',', ';', '\t')
        return candidates.maxByOrNull { delimiter -> countOutsideQuotes(firstLine, delimiter) } ?: ','
    }

    private fun countOutsideQuotes(line: String, delimiter: Char): Int {
        var quoted = false; var count = 0; var index = 0
        while (index < line.length) {
            when (line[index]) {
                '"' -> if (quoted && index + 1 < line.length && line[index + 1] == '"') index++ else quoted = !quoted
                delimiter -> if (!quoted) count++
            }; index++
        }
        return count
    }

    private fun parse(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>(); val field = StringBuilder(); var quoted = false; var index = 0
        fun finishField() { require(field.length <= MAX_FIELD_CHARS) { "Champ CSV trop long." }; row += field.toString(); field.setLength(0) }
        fun finishRow() { finishField(); if (row.any { it.isNotBlank() }) rows += row.toList(); row = mutableListOf(); require(rows.size <= MAX_ROWS + 1) { "CSV contenant trop de lignes." } }
        while (index < text.length) {
            val char = text[index]
            when {
                char == '"' && quoted && index + 1 < text.length && text[index + 1] == '"' -> { field.append('"'); index++ }
                char == '"' -> quoted = !quoted
                char == delimiter && !quoted -> finishField()
                (char == '\n' || char == '\r') && !quoted -> { finishRow(); if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++ }
                else -> field.append(char)
            }
            require(field.length <= MAX_FIELD_CHARS) { "Champ CSV trop long." }; index++
        }
        require(!quoted) { "CSV invalide : guillemet non fermé." }
        if (field.isNotEmpty() || row.isNotEmpty()) finishRow()
        return rows
    }

    private fun parseNumber(raw: String): Double? {
        val normalized = raw.replace(" ", "").replace("\u00A0", "").replace(',', '.')
        if (!normalized.matches(Regex("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?"))) return null
        return normalized.toDoubleOrNull()?.takeIf(Double::isFinite)
    }
}