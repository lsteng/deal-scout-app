package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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
                  AND salePrice IS NULL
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
                    galleryUrls = if (fresh.galleryUrls.length >= existing.galleryUrls.length) {
                        fresh.galleryUrls
                    } else {
                        existing.galleryUrls
                    },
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
                )
            }
        }
        insertDeals(merged)
    }
}
