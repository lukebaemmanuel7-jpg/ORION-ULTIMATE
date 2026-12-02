package com.orion.assistant.core

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * Bounded, read-only text extraction for common Office Open XML containers.
 * It does not execute macros, resolve external relationships, or fetch linked content.
 */
object OrionOfficeDocumentExtractor {
    private const val MAX_ARCHIVE_BYTES = 8 * 1024 * 1024
    private const val MAX_EXPANDED_BYTES = 16 * 1024 * 1024
    private const val MAX_ENTRIES = 512

    fun extract(fileName: String, bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_ARCHIVE_BYTES) { "Document Office vide ou trop volumineux." }
        val extension = fileName.substringAfterLast('.', "").lowercase()
        require(extension in setOf("docx", "xlsx", "pptx")) { "Format Office non pris en charge." }
        val entries = linkedMapOf<String, ByteArray>()
        var expanded = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                count++
                require(count <= MAX_ENTRIES) { "Archive Office contenant trop d'éléments." }
                require(
                    !entry.name.startsWith("/") &&
                        !entry.name.contains('\\') &&
                        '\u0000' !in entry.name &&
                        !Regex("^[A-Za-z]:").containsMatchIn(entry.name) &&
                        entry.name.split('/').none { it == ".." }
                ) { "Chemin d'archive invalide." }
                if (entry.isDirectory) { zip.closeEntry(); continue }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    expanded += n
                    require(expanded <= MAX_EXPANDED_BYTES) { "Document Office décompressé trop volumineux." }
                    output.write(buffer, 0, n)
                }
                if (entry.name.endsWith(".xml") && (entry.name.startsWith("word/") ||
                        entry.name.startsWith("ppt/") || entry.name.startsWith("xl/"))) {
                    entries[entry.name] = output.toByteArray()
                }
                zip.closeEntry()
            }
        }
        val text = when (extension) {
            "docx" -> extractWord(entries)
            "pptx" -> extractSlides(entries)
            else -> extractWorkbook(entries)
        }.trim()
        require(text.isNotBlank()) { "Aucun texte exploitable trouvé dans ce document Office." }
        return text.take(200_000)
    }

    private fun extractWord(entries: Map<String, ByteArray>): String {
        val xml = entries["word/document.xml"] ?: error("Document DOCX principal introuvable.")
        return paragraphs(xml)
    }

    private fun extractSlides(entries: Map<String, ByteArray>): String {
        val slides = entries.filterKeys { it.matches(Regex("ppt/slides/slide[0-9]+\\.xml")) }
            .toSortedMap(compareBy { numericPart(it, "slide") })
        require(slides.isNotEmpty()) { "Aucune diapositive PPTX trouvée." }
        return slides.values.joinToString("\n\n") { paragraphs(it) }
    }

    private fun numericPart(path: String, prefix: String): Int =
        Regex("""${Regex.escape(prefix)}([0-9]+)\\.xml$""")
            .find(path)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE

    private fun extractWorkbook(entries: Map<String, ByteArray>): String {
        val shared = entries["xl/sharedStrings.xml"]?.let(::sharedStrings).orEmpty()
        val sheets = entries.filterKeys { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }
            .toSortedMap(compareBy { numericPart(it, "sheet") })
        require(sheets.isNotEmpty()) { "Aucune feuille XLSX trouvée." }
        return sheets.values.joinToString("\n") { sheet ->
            val document = parseXml(sheet)
            val rows = document.getElementsByTagNameNS("*", "row")
            (0 until rows.length).joinToString("\n") { rowIndex ->
                val cells = rows.item(rowIndex).childNodes
                (0 until cells.length).mapNotNull { cellIndex ->
                    val cell = cells.item(cellIndex)
                    if (cell.localName != "c") return@mapNotNull null
                    val type = cell.attributes?.getNamedItem("t")?.nodeValue.orEmpty()
                    val value = cell.childNodes.let { children ->
                        (0 until children.length).firstNotNullOfOrNull { i ->
                            children.item(i).takeIf { it.localName == "v" }?.textContent
                        }
                    }.orEmpty()
                    when (type) {
                        "s" -> shared.getOrNull(value.toIntOrNull() ?: -1).orEmpty()
                        "inlineStr" -> descendantText(cell)
                        else -> value
                    }
                }.joinToString("\t")
            }
        }
    }

    private fun sharedStrings(xml: ByteArray): List<String> {
        val document = parseXml(xml)
        val items = document.getElementsByTagNameNS("*", "si")
        return (0 until items.length).map { descendantText(items.item(it)) }
    }

    private fun paragraphs(xml: ByteArray): String {
        val document = parseXml(xml)
        val nodes = document.getElementsByTagNameNS("*", "p")
        return (0 until nodes.length).map { descendantText(nodes.item(it)) }
            .filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun descendantText(node: org.w3c.dom.Node): String {
        val texts = (node as? org.w3c.dom.Element)?.getElementsByTagNameNS("*", "t")
            ?: return node.textContent.orEmpty()
        return (0 until texts.length).joinToString("") { texts.item(it).textContent.orEmpty() }
    }

    private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(InputSource(ByteArrayInputStream(bytes)))
    }
}
