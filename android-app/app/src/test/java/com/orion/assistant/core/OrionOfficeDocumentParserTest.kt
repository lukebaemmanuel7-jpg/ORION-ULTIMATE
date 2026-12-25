package com.orion.assistant.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OrionOfficeDocumentParserTest {
    @Test
    fun extractsDocxParagraphsWithoutExecutingEmbeddedContent() {
        val bytes = zip(
            "word/document.xml" to """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>Bonjour</w:t></w:r></w:p>
                    <w:p><w:r><w:t>ORION CORE</w:t></w:r></w:p>
                  </w:body>
                </w:document>
            """.trimIndent()
        )

        val text = OrionOfficeDocumentParser.extract(bytes, "docx")
        assertTrue(text.contains("Bonjour"))
        assertTrue(text.contains("ORION CORE"))
    }

    @Test
    fun extractsPptxSlideTextInNumericOrder() {
        val bytes = zip(
            "ppt/slides/slide2.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <a:p><a:r><a:t>Deuxième</a:t></a:r></a:p>
                </p:sld>
            """.trimIndent(),
            "ppt/slides/slide1.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <a:p><a:r><a:t>Première</a:t></a:r></a:p>
                </p:sld>
            """.trimIndent()
        )

        val text = OrionOfficeDocumentParser.extract(bytes, "pptx")
        assertTrue(text.indexOf("Première") < text.indexOf("Deuxième"))
    }

    @Test
    fun extractsXlsxSharedAndInlineCellValues() {
        val bytes = zip(
            "xl/sharedStrings.xml" to """
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <si><t>Produit</t></si><si><t>ORION</t></si>
                </sst>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
                    <row r="2"><c r="A2" t="inlineStr"><is><t>Version</t></is></c><c r="B2"><v>1.0</v></c></row>
                  </sheetData>
                </worksheet>
            """.trimIndent()
        )

        val text = OrionOfficeDocumentParser.extract(bytes, "xlsx")
        assertTrue(text.contains("A1: Produit"))
        assertTrue(text.contains("B1: ORION"))
        assertTrue(text.contains("A2: Version"))
        assertTrue(text.contains("B2: 1.0"))
    }

    @Test
    fun extractsTextFromDeeplyNestedDocxWithoutRecursiveTraversal() {
        val depth = 10_000
        val nestedOpen = "<w:sdt>".repeat(depth)
        val nestedClose = "</w:sdt>".repeat(depth)
        val document = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p>$nestedOpen<w:r><w:t>Deep content</w:t></w:r>$nestedClose</w:p></w:body>
            </w:document>
        """.trimIndent()
        val bytes = zip("word/document.xml" to document)

        val text = OrionOfficeDocumentParser.extract(bytes, "docx")
        assertTrue(text.contains("Deep content"))
    }

    @Test
    fun rejectsXmlExternalEntitiesAndZipTraversal() {
        val xxe = zip(
            "word/document.xml" to """<!DOCTYPE x [<!ENTITY ext SYSTEM "file:///etc/passwd">]>
                <w:document xmlns:w="urn:w"><w:body><w:p><w:r><w:t>&ext;</w:t></w:r></w:p></w:body></w:document>"""
        )
        assertThrows(Exception::class.java) {
            OrionOfficeDocumentParser.extract(xxe, "docx")
        }

        val traversal = zip("../outside.txt" to "secret", "word/document.xml" to
            """<w:document xmlns:w="urn:w"><w:body><w:p><w:r><w:t>ok</w:t></w:r></w:p></w:body></w:document>""")
        assertThrows(Exception::class.java) {
            OrionOfficeDocumentParser.extract(traversal, "docx")
        }
    }

    @Test
    fun enforcesExpandedArchiveAndFormatLimits() {
        val oversized = zip("word/document.xml" to "<x>" + "a".repeat(OrionOfficeDocumentParser.MAX_SINGLE_ENTRY_BYTES) + "</x>")
        assertThrows(Exception::class.java) {
            OrionOfficeDocumentParser.extract(oversized, "docx")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrionOfficeDocumentParser.extract(byteArrayOf(1, 2, 3), "pdf")
        }
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
