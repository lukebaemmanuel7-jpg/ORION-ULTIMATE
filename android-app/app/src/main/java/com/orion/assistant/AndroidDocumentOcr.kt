package com.orion.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * On-device OCR for PDFs and raster images.
 * This extracts text only; it is not semantic image understanding.
 */
class AndroidDocumentOcr(context: Context) {
    private val cacheDirectory = context.applicationContext.cacheDir

    fun extractPdf(bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_INPUT_BYTES) {
            "PDF vide ou trop volumineux."
        }
        val temporary = File(cacheDirectory, "orion-pdf-${System.nanoTime()}.pdf")
        try {
            FileOutputStream(temporary).use { output -> output.write(bytes); output.fd.sync() }
            ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    require(renderer.pageCount in 1..MAX_PDF_PAGES) {
                        "Le PDF doit contenir entre 1 et $MAX_PDF_PAGES pages."
                    }
                    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try {
                        val output = StringBuilder()
                        for (index in 0 until renderer.pageCount) {
                            renderer.openPage(index).use { page ->
                                val scale = minOf(2.0, MAX_RENDER_DIMENSION.toDouble() / maxOf(page.width, page.height))
                                val width = (page.width * scale).toInt().coerceAtLeast(1)
                                val height = (page.height * scale).toInt().coerceAtLeast(1)
                                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                try {
                                    page.render(bitmap, Rect(0, 0, width, height), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val text = Tasks.await(
                                        recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                                        OCR_TIMEOUT_SECONDS,
                                        TimeUnit.SECONDS
                                    ).text.trim()
                                    if (text.isNotEmpty()) {
                                        if (output.isNotEmpty()) output.append("\n\n")
                                        output.append("[Page ${index + 1}]\n").append(text)
                                    }
                                    require(output.length <= MAX_OUTPUT_CHARACTERS) {
                                        "Le texte OCR du PDF dépasse la limite autorisée."
                                    }
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }
                        return output.toString().trim().also {
                            require(it.isNotEmpty()) { "Aucun texte OCR exploitable dans le PDF." }
                        }
                    } finally {
                        recognizer.close()
                    }
                }
            }
        } finally {
            temporary.delete()
        }
    }

    fun extractImageText(bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_INPUT_BYTES) {
            "Image vide ou trop volumineuse."
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
            bounds.outWidth.toLong() * bounds.outHeight <= MAX_IMAGE_PIXELS) {
            "Dimensions d'image invalides ou trop importantes."
        }
        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight)
        val bitmap = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: throw IllegalArgumentException("Format d'image non pris en charge.")
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return Tasks.await(
                recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                OCR_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
            ).text.trim().also {
                require(it.isNotEmpty()) { "Aucun texte détecté dans l'image." }
                require(it.length <= MAX_OUTPUT_CHARACTERS) { "Texte OCR trop volumineux." }
            }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }

    private fun calculateSampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width / sample, height / sample) > MAX_RENDER_DIMENSION) {
            sample *= 2
        }
        return sample
    }

    private companion object {
        const val MAX_INPUT_BYTES = 10 * 1024 * 1024
        const val MAX_PDF_PAGES = 20
        const val MAX_RENDER_DIMENSION = 1800
        const val MAX_IMAGE_PIXELS = 40_000_000L
        const val MAX_OUTPUT_CHARACTERS = 500_000
        const val OCR_TIMEOUT_SECONDS = 30L
    }
}
