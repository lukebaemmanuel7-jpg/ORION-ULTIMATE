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
        val first = """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Première diapositive</a:t></a:r></a:p></p:sld>"""
        val second = """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Deuxième diapositive</a:t></a:r></a:p></p:sld>"""
        val bytes = zipOf("ppt/slides/slide2.xml" to second, "ppt/slides/slide1.xml" to first)
        val extracted = OrionOfficeDocumentExtractor.extract("slides.pptx", bytes)
        assertTrue(extracted.indexOf("Première") < extracted.indexOf("Deuxième"))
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
