package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.ocr.OcrStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DealDao {

    @Query("SELECT * FROM deals ORDER BY publishedAtMillis DESC")
    fun observeAllDeals(): Flow<List<DealEntity>>

    @Query("SELECT * FROM deals WHERE isFavorite = 1 ORDER BY publishedAtMillis DESC")
    fun observeFavoriteDeals(): Flow<List<DealEntity>>

    @Query("SELECT * FROM deals WHERE id = :id LIMIT 1")
    fun observeDealById(id: String): Flow<DealEntity?>

    @Query("SELECT * FROM deals ORDER BY publishedAtMillis DESC")
    suspend fun getAllDealsSnapshot(): List<DealEntity>

    @Query("SELECT * FROM deals WHERE id = :id LIMIT 1")
    suspend fun getDealById(id: String): DealEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeal(deal: DealEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeals(deals: List<DealEntity>)

    @Query("UPDATE deals SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: String, isFavorite: Boolean)

    @Query("UPDATE deals SET reminderAtMillis = :reminderAtMillis WHERE id = :id")
    suspend fun updateReminder(id: String, reminderAtMillis: Long?)

    @Query("UPDATE deals SET reminderNote = :note WHERE id = :id")
    suspend fun updateReminderNote(id: String, note: String?)

    @Query("UPDATE deals SET itemsJson = :itemsJson WHERE id = :id")
    suspend fun updateItemsJson(id: String, itemsJson: String)

    @Query(
        """
        UPDATE deals
        SET ocrSalePrice = :ocrSalePrice,
            ocrDiscountAmount = :ocrDiscountAmount,
            ocrStatus = :ocrStatus,
            ocrSourceImageUrl = :ocrSourceImageUrl
        WHERE id = :id
        """
    )
    suspend fun updateOcrResult(
        id: String,
        ocrSalePrice: Int?,
        ocrDiscountAmount: Int?,
        ocrStatus: String,
        ocrSourceImageUrl: String?,
    )

    @Query(
        """
        SELECT * FROM deals
        WHERE ocrSourceImageUrl = :imageUrl
          AND ocrStatus = 'SUCCESS'
          AND ocrSalePrice IS NOT NULL
        LIMIT 1
        """
    )
    suspend fun findCachedOcrByImageUrl(imageUrl: String): DealEntity?

    @Query(
        """
        SELECT * FROM deals
        WHERE itemCode = :itemCode
          AND ocrSourceImageUrl = :imageUrl
          AND ocrStatus = 'SUCCESS'
          AND ocrSalePrice IS NOT NULL
        LIMIT 1
        """
    )
    suspend fun findCachedOcrByItemCodeAndImage(itemCode: String, imageUrl: String): DealEntity?

    @Query(
        """
        SELECT * FROM deals
        WHERE priceTagImageUrl IS NOT NULL
          AND priceTagImageUrl != ''
          AND salePrice IS NULL
          AND (
              ocrSourceImageUrl IS NULL
              OR ocrSourceImageUrl != priceTagImageUrl
              OR ocrStatus = 'NONE'
          )
        ORDER BY publishedAtMillis DESC, fetchedAtMillis DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getDealsNeedingOcr(limit: Int = 20): List<DealEntity>

    @Query(
        """
        SELECT * FROM deals
        WHERE priceTagImageUrl IS NOT NULL
          AND priceTagImageUrl != ''
          AND salePrice IS NULL
          AND ocrSourceImageUrl = priceTagImageUrl
          AND ocrStatus = 'FAILED'
        ORDER BY publishedAtMillis DESC, fetchedAtMillis DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getFailedDealsNeedingOcr(limit: Int = 200): List<DealEntity>

    @Query("SELECT id FROM deals WHERE ocrStatus = 'PENDING'")
    suspend fun getPendingOcrDealIds(): List<String>

    @Query(
        """
        UPDATE deals
        SET ocrStatus = 'NONE',
            ocrSourceImageUrl = NULL
        WHERE id IN (:ids)
          AND ocrStatus = 'PENDING'
        """
    )
    suspend fun resetStalePendingOcr(ids: List<String>): Int

    @Query(
        """
        UPDATE deals
        SET ocrStatus = 'NONE',
            ocrSalePrice = NULL,
            ocrDiscountAmount = NULL,
            ocrSourceImageUrl = NULL
        WHERE ocrStatus = 'NO_PRICE'
        """
    )
    suspend fun resetNoPriceOcrForParserUpgrade(): Int

    @Query("DELETE FROM deals WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        """
        DELETE FROM deals
        WHERE isFavorite = 0
          AND category != 'MANUAL'
          AND (
              isProduct = 0
              OR ((imageUrl IS NULL OR imageUrl = '')
                  AND (priceTagImageUrl IS NULL OR priceTagImageUrl = '')
                  AND salePrice IS NULL
                  AND ocrSalePrice IS NULL
                  AND originalPrice IS NULL
                  AND discountAmount IS NULL)
              OR title LIKE '%現場優惠情報%'
              OR title LIKE '%優惠情報%'
              OR title LIKE '%特價情報%'
              OR title LIKE '%目擊情報%'
              OR title LIKE '%賣場情報%'
              OR title LIKE '%優惠整理%'
              OR title LIKE '%優惠總整理%'
              OR title LIKE '%特價整理%'
              OR title LIKE '%本週優惠%'
              OR title LIKE '%本期優惠%'
              OR title LIKE '%新商品週報%'
              OR title LIKE '%商品週報%'
          )
        """
    )
    suspend fun deleteStaleArticlePlaceholders()

    @Transaction
    suspend fun upsertPreservingUserState(incoming: List<DealEntity>) {
        if (incoming.isEmpty()) return
        val merged = incoming.map { fresh ->
            val existing = getDealById(fresh.id)
            if (existing == null) {
                fresh
            } else {
                val keepFreshDates = fresh.publishedAtMillis >= existing.publishedAtMillis
                val resolvedPriceTagUrl = if (keepFreshDates) {
                    fresh.priceTagImageUrl ?: existing.priceTagImageUrl
                } else {
                    existing.priceTagImageUrl ?: fresh.priceTagImageUrl
                }
                val sameTagAsCachedOcr = !resolvedPriceTagUrl.isNullOrBlank() &&
                    resolvedPriceTagUrl == existing.ocrSourceImageUrl
                val mergedGallery = (
                    listOfNotNull(
                        fresh.imageUrl ?: existing.imageUrl,
                        resolvedPriceTagUrl,
                    ) + fresh.galleryList + existing.galleryList
                    ).distinct().take(12).joinToString("\n")

                fresh.copy(
                    isFavorite = existing.isFavorite,
                    reminderAtMillis = existing.reminderAtMillis,
                    reminderNote = existing.reminderNote,
                    description = if (fresh.description.length >= existing.description.length) {
                        fresh.description
                    } else {
                        existing.description
                    },
                    imageUrl = fresh.imageUrl ?: existing.imageUrl,
                    galleryUrls = mergedGallery,
                    itemsJson = if (fresh.itemsJson.length >= existing.itemsJson.length) {
                        fresh.itemsJson
                    } else {
                        existing.itemsJson
                    },
                    salePrice = fresh.salePrice ?: existing.salePrice,
                    originalPrice = fresh.originalPrice ?: existing.originalPrice,
                    discountAmount = fresh.discountAmount ?: existing.discountAmount,
                    priceText = fresh.priceText.ifBlank { existing.priceText },
                    itemCode = fresh.itemCode ?: existing.itemCode,
                    startDateEpochDay = if (keepFreshDates) {
                        fresh.startDateEpochDay ?: existing.startDateEpochDay
                    } else {
                        existing.startDateEpochDay ?: fresh.startDateEpochDay
                    },
                    endDateEpochDay = if (keepFreshDates) {
                        fresh.endDateEpochDay ?: existing.endDateEpochDay
                    } else {
                        existing.endDateEpochDay ?: fresh.endDateEpochDay
                    },
                    dateRangeText = if (keepFreshDates) {
                        fresh.dateRangeText.ifBlank { existing.dateRangeText }
                    } else {
                        existing.dateRangeText.ifBlank { fresh.dateRangeText }
                    },
                    publishedAtMillis = maxOf(fresh.publishedAtMillis, existing.publishedAtMillis),
                    detailFetched = fresh.detailFetched || existing.detailFetched,
                    isProduct = fresh.isProduct || existing.isProduct,
                    sourceArticleUrl = if (keepFreshDates) {
                        fresh.sourceArticleUrl.ifBlank { existing.sourceArticleUrl }
                    } else {
                        existing.sourceArticleUrl.ifBlank { fresh.sourceArticleUrl }
                    },
                    sourceArticleTitle = if (keepFreshDates) {
                        fresh.sourceArticleTitle.ifBlank { existing.sourceArticleTitle }
                    } else {
                        existing.sourceArticleTitle.ifBlank { fresh.sourceArticleTitle }
                    },
                    updatedAtText = fresh.updatedAtText.ifBlank { existing.updatedAtText },
                    fetchedAtMillis = maxOf(fresh.fetchedAtMillis, existing.fetchedAtMillis),
                    priceTagImageUrl = resolvedPriceTagUrl,
                    ocrSalePrice = when {
                        fresh.ocrSalePrice != null -> fresh.ocrSalePrice
                        sameTagAsCachedOcr -> existing.ocrSalePrice
                        else -> null
                    },
                    ocrDiscountAmount = when {
                        fresh.ocrDiscountAmount != null -> fresh.ocrDiscountAmount
                        sameTagAsCachedOcr -> existing.ocrDiscountAmount
                        else -> null
                    },
                    ocrStatus = when {
                        fresh.ocrStatus != OcrStatus.NONE.key -> fresh.ocrStatus
                        sameTagAsCachedOcr -> existing.ocrStatus
                        else -> OcrStatus.NONE.key
                    },
                    ocrSourceImageUrl = when {
                        !fresh.ocrSourceImageUrl.isNullOrBlank() -> fresh.ocrSourceImageUrl
                        sameTagAsCachedOcr -> existing.ocrSourceImageUrl
                        else -> null
                    },
                    priceHistoryJson = if (fresh.priceHistoryJson.length >= existing.priceHistoryJson.length) {
                        fresh.priceHistoryJson
                    } else {
                        existing.priceHistoryJson
                    },
                )
            }
        }
        insertDeals(merged)
    }
}
