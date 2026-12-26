package com.example

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DealEntity
import com.example.data.DealRepository
import com.example.ocr.OcrStatus
import com.example.ocr.PriceTagOcrResult
import com.example.ocr.PriceTagOcrRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OcrPipelineTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = context.getSharedPreferences("test_ocr_prefs_${System.nanoTime()}", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun makeDeal(
        id: String,
        priceTagUrl: String = "https://static.daybuy.tw/tag_$id.jpg",
        itemCode: String? = null,
        originalPrice: Int? = 599,
        publishedAtMillis: Long = 1_766_700_000_000L,
        fetchedAtMillis: Long = 1_766_700_000_000L,
        ocrStatus: OcrStatus = OcrStatus.NONE,
        ocrSalePrice: Int? = null,
        ocrDiscountAmount: Int? = null,
        ocrSourceImageUrl: String? = null,
    ): DealEntity = DealEntity(
        id = id,
        title = "商品 $id",
        description = "測試商品 $id",
        imageUrl = "https://static.daybuy.tw/img_$id.jpg",
        originalPrice = originalPrice,
        itemCode = itemCode,
        sourceUrl = "https://www.daybuy.tw/costco/$id/",
        publishedAtMillis = publishedAtMillis,
        fetchedAtMillis = fetchedAtMillis,
        priceTagImageUrl = priceTagUrl,
        ocrStatus = ocrStatus.key,
        ocrSalePrice = ocrSalePrice,
        ocrDiscountAmount = ocrDiscountAmount,
        ocrSourceImageUrl = ocrSourceImageUrl,
    )

    @Test
    fun `drains all 40 pending deals without 25-item truncation in stable priority order`() = runBlocking {
        // Pre-mark parser version as applied so only drain behavior is tested here
        prefs.edit().putInt(DealRepository.KEY_APPLIED_PARSER_VERSION, 2).commit()

        val deals = (1..40).map { idx ->
            makeDeal(
                id = "deal_%02d".format(idx),
                publishedAtMillis = if (idx <= 20) 2_000_000L else 1_000_000L,
                fetchedAtMillis = 10_000L + idx,
            )
        }
        db.dealDao().insertDeals(deals)

        val processedOrder = Collections.synchronizedList(mutableListOf<String>())
        val fakeRunner = object : PriceTagOcrRunner {
            override suspend fun recognizePriceTag(
                imageUrl: String,
                originalPriceHint: Int?,
                itemCodeHint: String?,
                refererUrl: String,
            ): PriceTagOcrResult {
                processedOrder.add(imageUrl)
                return PriceTagOcrResult(
                    salePrice = 479,
                    originalPrice = originalPriceHint,
                    discountAmount = 120,
                    status = OcrStatus.SUCCESS,
                    reason = "test_ok",
                )
            }
        }

        val repo = DealRepository(
            context = context,
            dealDao = db.dealDao(),
            ocrEngine = fakeRunner,
            ocrPrefs = prefs,
            ocrParserVersion = 2,
            ocrBatchSize = 10,
        )

        repo.processPendingPriceTagOcr()

        val all = db.dealDao().getAllDealsSnapshot()
        assertEquals(40, all.size)
        assertEquals(40, all.count { it.ocrStatusEnum == OcrStatus.SUCCESS && it.ocrSalePrice == 479 })
        assertEquals(40, processedOrder.size)
        // Newest publishedAtMillis group (deal_01..deal_20) must be drained before older group (deal_21..deal_40)
        val first20Urls = processedOrder.take(20).toSet()
        assertTrue(first20Urls.all { url -> (1..20).any { url.endsWith("tag_deal_%02d.jpg".format(it)) } })
    }

    @Test
    fun `retries FAILED deals with backoff and per-session cap without hot looping`() = runBlocking {
        prefs.edit().putInt(DealRepository.KEY_APPLIED_PARSER_VERSION, 2).commit()

        val tagUrl = "https://static.daybuy.tw/tag_flaky.jpg"
        db.dealDao().insertDeal(
            makeDeal(
                id = "deal_flaky",
                priceTagUrl = tagUrl,
                ocrStatus = OcrStatus.FAILED,
                ocrSourceImageUrl = tagUrl,
            )
        )

        var currentTime = 1_000_000L
        val callCount = AtomicInteger(0)
        val fakeRunner = object : PriceTagOcrRunner {
            override suspend fun recognizePriceTag(
                imageUrl: String,
                originalPriceHint: Int?,
                itemCodeHint: String?,
                refererUrl: String,
            ): PriceTagOcrResult {
                callCount.incrementAndGet()
                return PriceTagOcrResult(
                    salePrice = null,
                    originalPrice = originalPriceHint,
                    discountAmount = null,
                    status = OcrStatus.FAILED,
                    reason = "network_timeout",
                )
            }
        }

        val repo = DealRepository(
            context = context,
            dealDao = db.dealDao(),
            ocrEngine = fakeRunner,
            ocrPrefs = prefs,
            ocrParserVersion = 2,
            clockMillis = { currentTime },
            failedRetryBackoffMillis = 60_000L,
            maxFailedRetriesPerSession = 2,
        )

        // Pass 1: Previously persisted FAILED deal IS retried (attempt #1 in this session)
        repo.processPendingPriceTagOcr()
        assertEquals(1, callCount.get())

        // Pass 2 immediately (within 60s backoff): MUST NOT hot-loop
        currentTime += 5_000L
        repo.processPendingPriceTagOcr()
        assertEquals(1, callCount.get())

        // Pass 3 after backoff elapsed: allowed to retry (attempt #2, reaching session cap = 2)
        currentTime += 65_000L
        repo.processPendingPriceTagOcr()
        assertEquals(2, callCount.get())

        // Pass 4 even after another long backoff: session cap reached, MUST NOT retry again
        currentTime += 600_000L
        repo.processPendingPriceTagOcr()
        assertEquals(2, callCount.get())
    }

    @Test
    fun `resets orphaned PENDING deals while skipping actively in-flight deals`() = runBlocking {
        prefs.edit().putInt(DealRepository.KEY_APPLIED_PARSER_VERSION, 2).commit()

        val activeTag = "https://static.daybuy.tw/tag_active.jpg"
        val staleTag = "https://static.daybuy.tw/tag_stale.jpg"
        db.dealDao().insertDeals(
            listOf(
                makeDeal(id = "deal_active", priceTagUrl = activeTag, ocrStatus = OcrStatus.NONE),
                makeDeal(
                    id = "deal_stale",
                    priceTagUrl = staleTag,
                    ocrStatus = OcrStatus.PENDING,
                    ocrSourceImageUrl = staleTag,
                ),
            )
        )

        val activeEntered = CompletableDeferred<Unit>()
        val releaseActive = CompletableDeferred<Unit>()
        val fakeRunner = object : PriceTagOcrRunner {
            override suspend fun recognizePriceTag(
                imageUrl: String,
                originalPriceHint: Int?,
                itemCodeHint: String?,
                refererUrl: String,
            ): PriceTagOcrResult {
                if (imageUrl == activeTag) {
                    activeEntered.complete(Unit)
                    releaseActive.await()
                }
                return PriceTagOcrResult(
                    salePrice = 399,
                    originalPrice = originalPriceHint,
                    discountAmount = 200,
                    status = OcrStatus.SUCCESS,
                    reason = "test_ok",
                )
            }
        }

        val repo = DealRepository(
            context = context,
            dealDao = db.dealDao(),
            ocrEngine = fakeRunner,
            ocrPrefs = prefs,
            ocrParserVersion = 2,
        )

        val activeJob = async(Dispatchers.IO) {
            repo.ensureDealPriceTagOcr("deal_active", forceReRun = false)
        }
        activeEntered.await()

        // While deal_active is actively in-flight PENDING, recoverStalePendingOcr must ONLY reset deal_stale
        val resetCount = repo.recoverStalePendingOcr()
        assertEquals(1, resetCount)
        assertEquals(OcrStatus.PENDING, db.dealDao().getDealById("deal_active")?.ocrStatusEnum)
        assertEquals(OcrStatus.NONE, db.dealDao().getDealById("deal_stale")?.ocrStatusEnum)

        releaseActive.complete(Unit)
        activeJob.await()

        // Drain now processes the recovered deal_stale to SUCCESS
        repo.processPendingPriceTagOcr()
        assertEquals(OcrStatus.SUCCESS, db.dealDao().getDealById("deal_active")?.ocrStatusEnum)
        assertEquals(OcrStatus.SUCCESS, db.dealDao().getDealById("deal_stale")?.ocrStatusEnum)
        assertEquals(399, db.dealDao().getDealById("deal_stale")?.ocrSalePrice)
    }

    @Test
    fun `cross-item cache shares ONLY SUCCESS and never inherits NO_PRICE or FAILED`() = runBlocking {
        prefs.edit().putInt(DealRepository.KEY_APPLIED_PARSER_VERSION, 2).commit()

        val noPriceImg = "https://static.daybuy.tw/shared_no_price.jpg"
        val failedImg = "https://static.daybuy.tw/shared_failed.jpg"
        val successImg = "https://static.daybuy.tw/shared_success.jpg"

        db.dealDao().insertDeals(
            listOf(
                // Existing cached rows with different statuses
                makeDeal(
                    id = "seed_no_price",
                    itemCode = "111111",
                    priceTagUrl = noPriceImg,
                    ocrStatus = OcrStatus.NO_PRICE,
                    ocrSourceImageUrl = noPriceImg,
                ),
                makeDeal(
                    id = "seed_failed",
                    itemCode = "222222",
                    priceTagUrl = failedImg,
                    ocrStatus = OcrStatus.FAILED,
                    ocrSourceImageUrl = failedImg,
                ),
                makeDeal(
                    id = "seed_success",
                    itemCode = "333333",
                    priceTagUrl = successImg,
                    ocrStatus = OcrStatus.SUCCESS,
                    ocrSalePrice = 479,
                    ocrDiscountAmount = 120,
                    ocrSourceImageUrl = successImg,
                ),
                // New deals sharing the same image URLs & item codes
                makeDeal(id = "target_from_no_price", itemCode = "111111", priceTagUrl = noPriceImg),
                makeDeal(id = "target_from_failed", itemCode = "222222", priceTagUrl = failedImg),
                makeDeal(id = "target_from_success", itemCode = "333333", priceTagUrl = successImg),
            )
        )

        val invokedUrls = Collections.synchronizedList(mutableListOf<String>())
        val fakeRunner = object : PriceTagOcrRunner {
            override suspend fun recognizePriceTag(
                imageUrl: String,
                originalPriceHint: Int?,
                itemCodeHint: String?,
                refererUrl: String,
            ): PriceTagOcrResult {
                invokedUrls.add(imageUrl)
                return PriceTagOcrResult(
                    salePrice = 459,
                    originalPrice = originalPriceHint,
                    discountAmount = 140,
                    status = OcrStatus.SUCCESS,
                    reason = "fresh_ocr",
                )
            }
        }

        val repo = DealRepository(
            context = context,
            dealDao = db.dealDao(),
            ocrEngine = fakeRunner,
            ocrPrefs = prefs,
            ocrParserVersion = 2,
        )

        // target_from_no_price MUST run OCR (must NOT inherit NO_PRICE)
        assertTrue(repo.ensureDealPriceTagOcr("target_from_no_price"))
        assertEquals(OcrStatus.SUCCESS, db.dealDao().getDealById("target_from_no_price")?.ocrStatusEnum)
        assertEquals(459, db.dealDao().getDealById("target_from_no_price")?.ocrSalePrice)

        // target_from_failed MUST run OCR (must NOT inherit FAILED)
        assertTrue(repo.ensureDealPriceTagOcr("target_from_failed"))
        assertEquals(OcrStatus.SUCCESS, db.dealDao().getDealById("target_from_failed")?.ocrStatusEnum)
        assertEquals(459, db.dealDao().getDealById("target_from_failed")?.ocrSalePrice)

        // target_from_success MUST hit cache directly without invoking OCR engine
        assertTrue(repo.ensureDealPriceTagOcr("target_from_success"))
        assertEquals(OcrStatus.SUCCESS, db.dealDao().getDealById("target_from_success")?.ocrStatusEnum)
        assertEquals(479, db.dealDao().getDealById("target_from_success")?.ocrSalePrice)

        assertEquals(listOf(noPriceImg, failedImg), invokedUrls)
    }

    @Test
    fun `parser version upgrade resets only NO_PRICE once and preserves SUCCESS and FAILED`() = runBlocking {
        // Simulate previous app version (version 1) already recorded in SharedPreferences
        prefs.edit().putInt(DealRepository.KEY_APPLIED_PARSER_VERSION, 1).commit()

        db.dealDao().insertDeals(
            listOf(
                makeDeal(
                    id = "deal_no_price",
                    ocrStatus = OcrStatus.NO_PRICE,
                    ocrSourceImageUrl = "https://static.daybuy.tw/tag_deal_no_price.jpg",
                ),
                makeDeal(
                    id = "deal_success",
                    ocrStatus = OcrStatus.SUCCESS,
                    ocrSalePrice = 479,
                    ocrDiscountAmount = 120,
                    ocrSourceImageUrl = "https://static.daybuy.tw/tag_deal_success.jpg",
                ),
                makeDeal(
                    id = "deal_failed",
                    ocrStatus = OcrStatus.FAILED,
                    ocrSourceImageUrl = "https://static.daybuy.tw/tag_deal_failed.jpg",
                ),
            )
        )

        val repo = DealRepository(
            context = context,
            dealDao = db.dealDao(),
            ocrEngine = object : PriceTagOcrRunner {
                override suspend fun recognizePriceTag(
                    imageUrl: String,
                    originalPriceHint: Int?,
                    itemCodeHint: String?,
                    refererUrl: String,
                ): PriceTagOcrResult = PriceTagOcrResult(null, originalPriceHint, null, OcrStatus.NO_PRICE, "noop")
            },
            ocrPrefs = prefs,
            ocrParserVersion = 2,
        )

        val firstReset = repo.ensureOcrParserVersionMigrated()
        assertEquals(1, firstReset)
        assertEquals(2, prefs.getInt(DealRepository.KEY_APPLIED_PARSER_VERSION, -1))

        // NO_PRICE was reset to NONE with cleared ocrSourceImageUrl
        val resetNoPrice = db.dealDao().getDealById("deal_no_price")!!
        assertEquals(OcrStatus.NONE, resetNoPrice.ocrStatusEnum)
        assertNull(resetNoPrice.ocrSourceImageUrl)

        // SUCCESS preserved completely untouched
        val preservedSuccess = db.dealDao().getDealById("deal_success")!!
        assertEquals(OcrStatus.SUCCESS, preservedSuccess.ocrStatusEnum)
        assertEquals(479, preservedSuccess.ocrSalePrice)

        // FAILED left untouched by parser upgrade (handled separately by FAILED retry)
        val preservedFailed = db.dealDao().getDealById("deal_failed")!!
        assertEquals(OcrStatus.FAILED, preservedFailed.ocrStatusEnum)

        // Subsequent launch with same parser version must NOT reset NO_PRICE again
        db.dealDao().updateOcrResult(
            id = "deal_no_price",
            ocrSalePrice = null,
            ocrDiscountAmount = null,
            ocrStatus = OcrStatus.NO_PRICE.key,
            ocrSourceImageUrl = "https://static.daybuy.tw/tag_deal_no_price.jpg",
        )
        val secondReset = repo.ensureOcrParserVersionMigrated()
        assertEquals(0, secondReset)
        assertEquals(OcrStatus.NO_PRICE, db.dealDao().getDealById("deal_no_price")?.ocrStatusEnum)
    }
}
