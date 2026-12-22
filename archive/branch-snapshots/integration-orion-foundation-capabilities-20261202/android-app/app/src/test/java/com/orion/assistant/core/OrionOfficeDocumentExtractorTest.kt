package com.orion.assistant.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionOfficeDocumentExtractorTest {
    @Test
    fun extractsDocxParagraphText() {
        val bytes = zip(
            "word/document.xml" to """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body><w:p><w:r><w:t>Bonjour ORION</w:t></w:r></w:p>
                  <w:p><w:r><w:t>Deuxième paragraphe</w:t></w:r></w:p></w:body>
                </w:document>
            """.trimIndent()
        )

        val text = OrionOfficeDocumentExtractor.extract("cours.docx", bytes)

        assertTrue(text.contains("Bonjour ORION"))
        assertTrue(text.contains("Deuxième paragraphe"))
    }

    @Test
    fun extractsPptxSlidesInNumericOrder() {
        val bytes = zip(
            "ppt/slides/slide2.xml" to slide("Deuxième"),
            "ppt/slides/slide1.xml" to slide("Première")
        )

        val text = OrionOfficeDocumentExtractor.extract("presentation.pptx", bytes)

        assertTrue(text.indexOf("Première") < text.indexOf("Deuxième"))
    }

    @Test
    fun extractsXlsxSharedStringsFromCells() {
        val bytes = zip(
            "xl/sharedStrings.xml" to """
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <si><t>Nom</t></si><si><t>ORION</t></si>
                </sst>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData><row r="1"><c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c></row></sheetData>
                </worksheet>
            """.trimIndent()
        )

        val text = OrionOfficeDocumentExtractor.extract("inventaire.xlsx", bytes)

        assertTrue(text.contains("Nom"))
        assertTrue(text.contains("ORION"))
    }

    @Test
    fun rejectsUnsupportedLegacyOfficeFormats() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionOfficeDocumentExtractor.extract("ancien.doc", byteArrayOf(1, 2, 3))
        }
    }

    @Test
    fun rejectsEmptyAndOversizedInputs() {
        assertThrows(IllegalArgumentException::class.java) {
            OrionOfficeDocumentExtractor.extract("document.docx", byteArrayOf())
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrionOfficeDocumentExtractor.extract("document.docx", ByteArray(8 * 1024 * 1024 + 1))
        }
    }

    @Test
    fun rejectsXmlWithDoctypeAndExternalEntity() {
        val bytes = zip(
            "word/document.xml" to """
                <!DOCTYPE w:document [<!ENTITY ext SYSTEM "file:///etc/passwd">]>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body><w:p><w:r><w:t>&ext;</w:t></w:r></w:p></w:body>
                </w:document>
            """.trimIndent()
        )

        assertThrows(Exception::class.java) {
            OrionOfficeDocumentExtractor.extract("malveillant.docx", bytes)
        }
    }

    private fun slide(value: String) = """
        <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
               xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
          <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>$value</a:t></a:r></a:p>
          </p:txBody></p:sp></p:spTree></p:cSld>
        </p:sld>
    """.trimIndent()

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
