package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Bounded, read-only extraction for OOXML Office files.
 *
 * Supports DOCX paragraphs, PPTX slide text and XLSX cell values. It does not
 * execute macros, formulas, embedded objects or external relationships.
 */
object OrionOfficeDocumentParser {
    const val MAX_COMPRESSED_BYTES = 10 * 1024 * 1024
    const val MAX_EXPANDED_BYTES = 2 * 1024 * 1024
    const val MAX_ENTRIES = 512
    const val MAX_SINGLE_ENTRY_BYTES = 1024 * 1024

    fun extract(bytes: ByteArray, extension: String): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_COMPRESSED_BYTES) {
            "Document OOXML vide ou trop volumineux."
        }
        val format = extension.trim().lowercase().removePrefix(".")
        require(format in SUPPORTED_FORMATS) { "Format Office non pris en charge : $format" }
        val entries = readBoundedArchive(bytes)
        val extracted = when (format) {
            "docx" -> extractDocx(entries)
            "pptx" -> extractPptx(entries)
            "xlsx" -> extractXlsx(entries)
            else -> error("Format non pris en charge.")
        }.trim()
        require(extracted.isNotEmpty()) { "Aucun texte exploitable trouvé dans le document." }
        require(extracted.length <= MAX_EXPANDED_BYTES) { "Texte extrait trop volumineux." }
        return extracted
    }

    private fun readBoundedArchive(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        var totalExpanded = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    require(entries.size < MAX_ENTRIES) { "Trop d'entrées dans l'archive Office." }
                    val name = entry.name
                    require(name.isNotBlank() && !name.startsWith("/") &&
                        name.split('/').none { it == ".." } && '\\' !in name) {
                        "Chemin d'entrée ZIP invalide."
                    }
                    require(name !in entries) { "Entrée ZIP dupliquée." }
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var entrySize = 0
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        entrySize += count
                        totalExpanded += count
                        require(entrySize <= MAX_SINGLE_ENTRY_BYTES) {
                            "Une entrée Office dépasse la limite autorisée."
                        }
                        require(totalExpanded <= MAX_EXPANDED_BYTES) {
                            "Archive Office décompressée trop volumineuse."
                        }
                        output.write(buffer, 0, count)
                    }
                    entries[name] = output.toByteArray()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return entries
    }

    private fun extractDocx(entries: Map<String, ByteArray>): String {
        val document = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Document DOCX sans word/document.xml.")
        val xml = parseXml(document)
        val paragraphs = xml.getElementsByTagNameNS("*", "p")
        val lines = mutableListOf<String>()
        for (index in 0 until paragraphs.length) {
            val paragraph = paragraphs.item(index)
            val text = collectText(paragraph)
            if (text.isNotBlank()) lines += text
        }
        return lines.joinToString("\n")
    }

    private fun extractPptx(entries: Map<String, ByteArray>): String {
        val slideNames = entries.keys.filter {
            it.matches(Regex("ppt/slides/slide[0-9]+\\.xml"))
        }.sortedBy { name -> Regex("[0-9]+").find(name.substringAfterLast("slide"))?.value?.toIntOrNull() ?: Int.MAX_VALUE }
        require(slideNames.isNotEmpty()) { "Présentation PPTX sans diapositives." }
        return slideNames.joinToString("\n\n") { name ->
            val slide = parseXml(entries.getValue(name))
            val paragraphs = slide.getElementsByTagNameNS("*", "p")
            (0 until paragraphs.length).mapNotNull { index ->
                collectText(paragraphs.item(index)).takeIf { it.isNotBlank() }
            }.joinToString("\n")
        }
    }

    private fun extractXlsx(entries: Map<String, ByteArray>): String {
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { bytes ->
            val xml = parseXml(bytes)
            val items = xml.getElementsByTagNameNS("*", "si")
            (0 until items.length).map { index -> collectText(items.item(index)) }
        }.orEmpty()
        val sheets = entries.keys.filter {
            it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml"))
        }.sortedBy { name -> Regex("[0-9]+").find(name.substringAfterLast("sheet"))?.value?.toIntOrNull() ?: Int.MAX_VALUE }
        require(sheets.isNotEmpty()) { "Classeur XLSX sans feuilles." }

        val lines = mutableListOf<String>()
        sheets.forEachIndexed { sheetIndex, name ->
            val xml = parseXml(entries.getValue(name))
            val rows = xml.getElementsByTagNameNS("*", "row")
            for (rowIndex in 0 until rows.length) {
                val row = rows.item(rowIndex) as? Element ?: continue
                val cells = row.getElementsByTagNameNS("*", "c")
                val values = mutableListOf<String>()
                for (cellIndex in 0 until cells.length) {
                    val cell = cells.item(cellIndex) as? Element ?: continue
                    val reference = cell.getAttribute("r").ifBlank { "cell-${cellIndex + 1}" }
                    val type = cell.getAttribute("t")
                    val value = when (type) {
                        "s" -> {
                            val index = cell.getElementsByTagNameNS("*", "v")
                                .item(0)?.textContent?.toIntOrNull()
                            index?.let { sharedStrings.getOrNull(it) }.orEmpty()
                        }
                        "inlineStr" -> cell.getElementsByTagNameNS("*", "is")
                            .item(0)?.let(::collectText).orEmpty()
                        else -> cell.getElementsByTagNameNS("*", "v")
                            .item(0)?.textContent.orEmpty()
                    }
                    if (value.isNotBlank()) values += "$reference: $value"
                }
                if (values.isNotEmpty()) lines += "Feuille ${sheetIndex + 1}, ligne ${rowIndex + 1} — " + values.joinToString(" | ")
            }
        }
        return lines.joinToString("\n")
    }

    private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            // These JAXP properties are not exposed as Android SDK constants.
            // The parser features above remain the mandatory XXE protections.
            runCatching {
                setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
            }
            runCatching {
                setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
            }
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw IllegalArgumentException("Référence XML externe interdite.") }
        return builder.parse(ByteArrayInputStream(bytes))
    }

    private fun collectText(node: Node): String {
        val values = mutableListOf<String>()
        val pending = java.util.ArrayDeque<Node>()
        pending.addLast(node)
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            if (current.nodeType == Node.ELEMENT_NODE && current.localName == "t") {
                values += current.textContent.orEmpty()
                continue
            }
            val children = current.childNodes
            // Reverse insertion preserves the original document order with a LIFO stack.
            for (index in children.length - 1 downTo 0) {
                pending.addLast(children.item(index))
            }
        }
        return values.joinToString("").replace(Regex("\\s+"), " ").trim()
    }

    private val SUPPORTED_FORMATS = setOf("docx", "xlsx", "pptx")
}
