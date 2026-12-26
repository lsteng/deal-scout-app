package com.example.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface PriceTagOcrRunner {
    suspend fun recognizePriceTag(
        imageUrl: String,
        originalPriceHint: Int?,
        itemCodeHint: String?,
        refererUrl: String = "https://www.daybuy.tw/",
    ): PriceTagOcrResult
}

/**
 * Strictly on-device ML Kit Chinese+Latin Text Recognition engine for warehouse price-tag photos.
 * - Images are downloaded directly from the original source and processed locally on-device.
 * - No images are uploaded to third-party servers, and no API key or cloud service is used.
 * - All failures are caught safely and returned as [OcrStatus.FAILED] without blocking UI rendering.
 */
class PriceTagOcrEngine(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) : PriceTagOcrRunner {

    companion object {
        private const val TAG = "PriceTagOcrEngine"
        private const val MAX_BITMAP_DIMENSION = 1600
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognizePriceTag(
        imageUrl: String,
        originalPriceHint: Int?,
        itemCodeHint: String?,
        refererUrl: String,
    ): PriceTagOcrResult = withContext(Dispatchers.IO) {
        var bitmap: Bitmap? = null
        try {
            bitmap = downloadAndDecodeBitmap(imageUrl, refererUrl)
            if (bitmap == null) {
                return@withContext PriceTagOcrResult(
                    salePrice = null,
                    originalPrice = originalPriceHint,
                    discountAmount = null,
                    status = OcrStatus.FAILED,
                    reason = "bitmap_download_failed",
                )
            }
            val visionText = runOnDeviceOcr(bitmap)
            val ocrLines = buildList {
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox
                        add(
                            OcrTextLine(
                                text = line.text,
                                heightPx = box?.height() ?: 0,
                                topPx = box?.top ?: 0,
                            )
                        )
                    }
                }
            }
            val parsed = PriceTagTextParser.parse(
                lines = ocrLines,
                originalPriceHint = originalPriceHint,
                itemCodeHint = itemCodeHint,
            )
            Log.d(
                TAG,
                "OCR url=${imageUrl.substringAfterLast('/')} orig=$originalPriceHint -> sale=${parsed.salePrice} disc=${parsed.discountAmount} status=${parsed.status} (${parsed.reason})"
            )
            parsed
        } catch (t: Throwable) {
            Log.w(TAG, "On-device OCR failed for $imageUrl: ${t.message}")
            PriceTagOcrResult(
                salePrice = null,
                originalPrice = originalPriceHint,
                discountAmount = null,
                status = OcrStatus.FAILED,
                reason = t.javaClass.simpleName,
            )
        } finally {
            bitmap?.recycle()
        }
    }

    private fun downloadAndDecodeBitmap(imageUrl: String, refererUrl: String): Bitmap? {
        val request = Request.Builder()
            .url(imageUrl)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Referer", refererUrl.ifBlank { "https://www.daybuy.tw/" })
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .get()
            .build()

        val bytes = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.bytes()
        } ?: return null

        if (bytes.isEmpty()) return null

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        val width = boundsOpts.outWidth
        val height = boundsOpts.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (width / sampleSize > MAX_BITMAP_DIMENSION || height / sampleSize > MAX_BITMAP_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private suspend fun runOnDeviceOcr(bitmap: Bitmap): Text =
        suspendCancellableCoroutine { cont ->
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(visionText)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
}
