package com.orion.assistant

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.util.concurrent.TimeUnit

/** On-device PDF OCR and image OCR/label analysis with strict resource bounds. */
object AndroidVisualDocumentExtractor {
    private const val MAX_PDF_PAGES = 24
    private const val MAX_IMAGE_DIMENSION = 1_600
    private const val MAX_TEXT_CHARS = 100_000

    fun extractPdf(resolver: ContentResolver, uri: Uri): String {
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: error("PDF inaccessible.")
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                require(renderer.pageCount in 1..MAX_PDF_PAGES) { "PDF vide ou trop volumineux : maximum 24 pages." }
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    val output = StringBuilder()
                    for (index in 0 until renderer.pageCount) {
                        renderer.openPage(index).use { page ->
                            val scale = minOf(1f, MAX_IMAGE_DIMENSION.toFloat() / maxOf(page.width, page.height).toFloat())
                            val width = (page.width * scale).toInt().coerceAtLeast(1)
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            try {
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 30, TimeUnit.SECONDS)
                                if (result.text.isNotBlank()) output.append("\n[PAGE ").append(index + 1).append("]\n").append(result.text).append('\n')
                            } finally { bitmap.recycle() }
                        }
                        require(output.length <= MAX_TEXT_CHARS) { "Texte OCR trop volumineux." }
                    }
                    return output.toString().trim().ifBlank { "Aucun texte détecté dans ce PDF." }
                } finally { recognizer.close() }
            }
        }
    }

    fun analyzeImage(resolver: ContentResolver, uri: Uri): String {
        val bitmap = decodeBoundedBitmap(resolver, uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val text = Tasks.await(recognizer.process(image), 30, TimeUnit.SECONDS).text.take(MAX_TEXT_CHARS)
            val labels = Tasks.await(labeler.process(image), 30, TimeUnit.SECONDS)
                .filter { it.confidence >= 0.45f }.sortedByDescending { it.confidence }.take(8)
            return buildString {
                append("Analyse locale de l'image\n")
                append("Étiquettes visuelles probables : ")
                append(labels.joinToString(", ") { "${it.text} (${(it.confidence * 100).toInt()}%)" }.ifBlank { "aucune étiquette fiable" })
                append("\nTexte détecté par OCR :\n")
                append(text.ifBlank { "Aucun texte détecté." })
                append("\n\nNote : les étiquettes sont des prédictions du modèle, pas une identification certaine.")
            }
        } finally {
            recognizer.close()
            labeler.close()
            bitmap.recycle()
        }
    }

    private fun decodeBoundedBitmap(resolver: ContentResolver, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Image illisible ou format non pris en charge." }
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_IMAGE_DIMENSION) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Impossible de décoder l'image.")
    }
}