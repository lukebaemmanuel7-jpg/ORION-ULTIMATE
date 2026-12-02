package com.orion.assistant.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionOfficeDocumentExtractorTest {
    @Test
    fun extractsParagraphTextFromDocxWithoutExecutingExternalContent() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>ORION</w:t></w:r></w:p>
              <w:p><w:r><w:t>Document sécurisé</w:t></w:r></w:p></w:body>
            </w:document>"""
        val bytes = zipOf("word/document.xml" to xml)
        val extracted = OrionOfficeDocumentExtractor.extract("notes.docx", bytes)
        assertTrue(extracted.contains("ORION"))
        assertTrue(extracted.contains("Document sécurisé"))
    }

    @Test
    fun extractsPowerPointSlideTextInSlideOrder() {
        val first = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>Première diapositive</a:t></a:r></a:p></p:sld>"""
        val second = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:p><a:r><a:t>Deuxième diapositive</a:t></a:r></a:p></p:sld>"""
        val bytes = zipOf("ppt/slides/slide2.xml" to second, "ppt/slides/slide1.xml" to first)
        val extracted = OrionOfficeDocumentExtractor.extract("slides.pptx", bytes)
        assertTrue(extracted.indexOf("Première") >= 0)
        assertTrue(extracted.indexOf("Deuxième") > extracted.indexOf("Première"))
    }

    @Test
    fun extractsSharedAndInlineStringsFromXlsxRows() {
        val shared = """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Produit</t></si><si><t>Quantité</t></si></sst>"""
        val sheet = """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Capteurs</t></is></c><c r="B2"><v>12</v></c></row></sheetData></worksheet>"""
        val extracted = OrionOfficeDocumentExtractor.extract(
            "inventory.xlsx",
            zipOf("xl/sharedStrings.xml" to shared, "xl/worksheets/sheet1.xml" to sheet)
        )
        assertTrue(extracted.contains("Produit"))
        assertTrue(extracted.contains("Quantité"))
        assertTrue(extracted.contains("Capteurs"))
        assertTrue(extracted.contains("12"))
    }

    @Test
    fun rejectsWindowsStyleArchiveTraversalPaths() {
        val malicious = zipOf("word\\..\\outside.xml" to "<root/>")
        var rejected = false
        try {
            OrionOfficeDocumentExtractor.extract("notes.docx", malicious)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Backslash traversal must be rejected", rejected)
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
