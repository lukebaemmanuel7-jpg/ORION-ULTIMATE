package com.orion.assistant.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Looper
import androidx.annotation.WorkerThread
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * On-device Latin OCR adapter. Call from a worker thread; image bytes remain in memory
 * and are never uploaded or persisted by this adapter.
 */
class AndroidOrionVisionOcrProvider(
    private val maxDecodedPixels: Long = 4_000_000L,
    private val timeoutSeconds: Long = 30L
) : OrionOcrProvider {
    init {
        require(maxDecodedPixels in 250_000L..12_000_000L)
        require(timeoutSeconds in 1L..120L)
    }

    @WorkerThread
    override fun recognize(image: OrionVisionInput): OrionVisionOcrOutput {
        check(Looper.myLooper() != Looper.getMainLooper()) { "L'OCR doit être exécuté hors du thread principal." }
        require(image.bytes.size in 1..OrionVisionEngine.MAX_IMAGE_BYTES)
        require(image.mimeType.lowercase().substringBefore(';').trim() in setOf("image/jpeg", "image/png", "image/webp"))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width in 1..100_000 && height in 1..100_000) { "Dimensions d'image invalides." }
        val sourcePixels = width.toLong() * height.toLong()
        require(sourcePixels <= 100_000_000L) { "Image trop grande pour l'OCR local." }

        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > maxDecodedPixels) {
            sample *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(
            image.bytes, 0, image.bytes.size,
            BitmapFactory.Options().apply {
                inJustDecodeBounds = false
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: throw IllegalArgumentException("Décodage de l'image impossible.")

        try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val result = Tasks.await(
                    recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                    timeoutSeconds,
                    TimeUnit.SECONDS
                )
                val blocks = result.textBlocks.take(OrionVisionEngine.MAX_BLOCKS + 1).mapNotNull { block ->
                    val text = block.text.trim().take(OrionVisionEngine.MAX_BLOCK_CHARS + 1)
                        .takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val rect = block.boundingBox ?: Rect(0, 0, bitmap.width, bitmap.height)
                    OrionVisionTextBlock(
                        text = text,
                        confidence = null,
                        left = (rect.left.toFloat() / bitmap.width).coerceIn(0f, 1f),
                        top = (rect.top.toFloat() / bitmap.height).coerceIn(0f, 1f),
                        right = (rect.right.toFloat() / bitmap.width).coerceIn(0f, 1f),
                        bottom = (rect.bottom.toFloat() / bitmap.height).coerceIn(0f, 1f)
                    )
                }
                return OrionVisionOcrOutput(blocks)
            } finally {
                recognizer.close()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
