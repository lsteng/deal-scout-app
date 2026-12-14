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

    @Transaction
    suspend fun upsertPreservingUserState(incoming: List<DealEntity>) {
        if (incoming.isEmpty()) return
        val merged = incoming.map { fresh ->
            val existing = getDealById(fresh.id)
            if (existing == null) {
                fresh
            } else {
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
                    itemCode = fresh.itemCode ?: existing.itemCode,
                    startDateEpochDay = fresh.startDateEpochDay ?: existing.startDateEpochDay,
                    endDateEpochDay = fresh.endDateEpochDay ?: existing.endDateEpochDay,
                    dateRangeText = fresh.dateRangeText.ifBlank { existing.dateRangeText },
                    detailFetched = fresh.detailFetched || existing.detailFetched,
                )
            }
        }
        insertDeals(merged)
    }
}
