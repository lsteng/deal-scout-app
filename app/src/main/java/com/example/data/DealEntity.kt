package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.ocr.OcrStatus
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

enum class DealCategory(val key: String) {
    SIGHTINGS("SIGHTINGS"),
    COSTCO("COSTCO"),
    MANUAL("MANUAL");

    companion object {
        fun fromKey(key: String): DealCategory =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SIGHTINGS
    }
}

enum class ExpiryStatus {
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED,
    NO_DATE,
}

data class PriceHistoryEntry(
    val date: String,
    val priceText: String,
    val priceAmount: Int? = null,
)

object PriceHistoryCodec {
    private const val FIELD_SEP = "\t"

    fun encode(entries: List<PriceHistoryEntry>): String {
        if (entries.isEmpty()) return ""
        return entries.joinToString("\n") { entry ->
            val safeDate = entry.date.replace("\t", " ").replace("\n", " ").trim()
            val safePrice = entry.priceText.replace("\t", " ").replace("\n", " ").trim()
            val amountStr = entry.priceAmount?.toString().orEmpty()
            "$safeDate$FIELD_SEP$safePrice$FIELD_SEP$amountStr"
        }
    }

    fun decode(raw: String): List<PriceHistoryEntry> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split(FIELD_SEP)
                if (parts.size < 2) return@mapNotNull null
                val date = parts[0].trim()
                val priceText = parts[1].trim()
                if (date.isBlank() && priceText.isBlank()) return@mapNotNull null
                val amount = parts.getOrNull(2)?.trim()?.toIntOrNull()
                PriceHistoryEntry(
                    date = date,
                    priceText = priceText,
                    priceAmount = amount,
                )
            }
            .toList()
    }
}

data class DealProductItem(
    val id: String,
    val name: String,
    val description: String,
    val imageUrl: String?,
    val detailUrl: String? = null,
    val salePrice: Int? = null,
    val originalPrice: Int? = null,
    val discountAmount: Int? = null,
    val itemCode: String? = null,
)

object DealProductItemCodec {
    fun encode(items: List<DealProductItem>): String {
        if (items.isEmpty()) return ""
        val arr = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("description", item.description)
                if (!item.imageUrl.isNullOrBlank()) put("imageUrl", item.imageUrl)
                if (!item.detailUrl.isNullOrBlank()) put("detailUrl", item.detailUrl)
                if (item.salePrice != null) put("salePrice", item.salePrice)
                if (item.originalPrice != null) put("originalPrice", item.originalPrice)
                if (item.discountAmount != null) put("discountAmount", item.discountAmount)
                if (!item.itemCode.isNullOrBlank()) put("itemCode", item.itemCode)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(raw: String): List<DealProductItem> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isBlank()) continue
                    add(
                        DealProductItem(
                            id = obj.optString("id").ifBlank { "item_$i" },
                            name = name,
                            description = obj.optString("description").trim(),
                            imageUrl = obj.optString("imageUrl").takeIf { it.isNotBlank() },
                            detailUrl = obj.optString("detailUrl").takeIf { it.isNotBlank() },
                            salePrice = if (obj.has("salePrice") && !obj.isNull("salePrice")) obj.optInt("salePrice") else null,
                            originalPrice = if (obj.has("originalPrice") && !obj.isNull("originalPrice")) obj.optInt("originalPrice") else null,
                            discountAmount = if (obj.has("discountAmount") && !obj.isNull("discountAmount")) obj.optInt("discountAmount") else null,
                            itemCode = obj.optString("itemCode").takeIf { it.isNotBlank() },
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

@Entity(tableName = "deals")
data class DealEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val imageUrl: String?,
    val galleryUrls: String = "",
    val itemsJson: String = "",
    val salePrice: Int? = null,
    val originalPrice: Int? = null,
    val discountAmount: Int? = null,
    val priceText: String = "",
    val itemCode: String? = null,
    val storeName: String = "全台好市多",
    val category: String = DealCategory.SIGHTINGS.key,
    val sourceUrl: String = "",
    val startDateEpochDay: Long? = null,
    val endDateEpochDay: Long? = null,
    val dateRangeText: String = "",
    val isMarkedEnded: Boolean = false,
    val publishedAtMillis: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val reminderAtMillis: Long? = null,
    val reminderNote: String? = null,
    val detailFetched: Boolean = false,
    val isProduct: Boolean = true,
    val sourceArticleUrl: String = "",
    val sourceArticleTitle: String = "",
    val updatedAtText: String = "",
    val fetchedAtMillis: Long = 0L,
    val priceTagImageUrl: String? = null,
    val ocrSalePrice: Int? = null,
    val ocrDiscountAmount: Int? = null,
    val ocrStatus: String = OcrStatus.NONE.key,
    val ocrSourceImageUrl: String? = null,
    val priceHistoryJson: String = "",
) {
    val categoryEnum: DealCategory
        get() = DealCategory.fromKey(category)

    val ocrStatusEnum: OcrStatus
        get() = OcrStatus.fromKey(ocrStatus)

    val effectiveSalePrice: Int?
        get() = salePrice ?: ocrSalePrice

    val isSalePriceFromOcr: Boolean
        get() = salePrice == null && ocrSalePrice != null

    val effectiveDiscountAmount: Int?
        get() = discountAmount
            ?: ocrDiscountAmount
            ?: if (originalPrice != null && effectiveSalePrice != null && originalPrice > effectiveSalePrice!!) {
                originalPrice - effectiveSalePrice!!
            } else {
                null
            }

    val hasPriceTagPhoto: Boolean
        get() = !priceTagImageUrl.isNullOrBlank()

    val hasDistinctPriceTagPhoto: Boolean
        get() {
            val tag = priceTagImageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return false
            return tag != imageUrl?.trim()
        }

    val galleryList: List<String>
        get() {
            val combined = buildList {
                if (!imageUrl.isNullOrBlank()) add(imageUrl.trim())
                if (!priceTagImageUrl.isNullOrBlank()) add(priceTagImageUrl.trim())
                galleryUrls.split("\n")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .forEach { add(it) }
            }
            return combined.distinct()
        }

    fun priceTagGalleryIndex(): Int {
        val tag = priceTagImageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return -1
        return galleryList.indexOf(tag)
    }

    val productItems: List<DealProductItem>
        get() = DealProductItemCodec.decode(itemsJson)

    val priceHistoryList: List<PriceHistoryEntry>
        get() = PriceHistoryCodec.decode(priceHistoryJson)

    fun hasVisualOrPriceData(): Boolean =
        !imageUrl.isNullOrBlank() ||
            !priceTagImageUrl.isNullOrBlank() ||
            salePrice != null ||
            ocrSalePrice != null ||
            originalPrice != null ||
            discountAmount != null

    /**
     * Returns parsed product items if present; otherwise synthesizes visual image+text
     * catalog cards from the deal's own gallery photos and description paragraphs so the
     * detail screen's product catalog list is always populated cleanly.
     */
    fun displayProductItems(): List<DealProductItem> {
        val parsed = productItems
        if (parsed.isNotEmpty()) return parsed

        val paragraphs = description.split("\n\n", "\n")
            .map { it.trim() }
            .filter { it.length >= 4 }
        val photos = galleryList

        if (photos.size > 1) {
            return photos.mapIndexed { idx, photoUrl ->
                val isTagPhoto = photoUrl == priceTagImageUrl?.trim()
                val text = when {
                    isTagPhoto -> "賣場現場價牌實拍照片，點擊上方大圖可雙指放大檢視完整優惠金額與期間。"
                    else -> paragraphs.getOrNull(idx) ?: paragraphs.firstOrNull() ?: description
                }
                DealProductItem(
                    id = "${id}_photo_$idx",
                    name = when {
                        idx == 0 -> title
                        isTagPhoto -> "$title（現場價牌照）"
                        else -> "$title（實拍圖 ${idx + 1}）"
                    },
                    description = text,
                    imageUrl = photoUrl,
                    salePrice = if (idx == 0) effectiveSalePrice else null,
                    originalPrice = if (idx == 0) originalPrice else null,
                    discountAmount = if (idx == 0) effectiveDiscountAmount else null,
                    itemCode = if (idx == 0) itemCode else null,
                )
            }
        }

        return listOf(
            DealProductItem(
                id = "${id}_main",
                name = title,
                description = description.ifBlank { "依賣場現場標示與優惠公告為準。" },
                imageUrl = imageUrl ?: priceTagImageUrl,
                salePrice = effectiveSalePrice,
                originalPrice = originalPrice,
                discountAmount = effectiveDiscountAmount,
                itemCode = itemCode,
            )
        )
    }

    fun isExpired(todayEpochDay: Long = currentTaiwanEpochDay()): Boolean {
        if (isMarkedEnded) return true
        return endDateEpochDay != null && endDateEpochDay < todayEpochDay
    }

    fun daysRemaining(todayEpochDay: Long = currentTaiwanEpochDay()): Long? {
        if (isMarkedEnded) return -1L
        return endDateEpochDay?.let { it - todayEpochDay }
    }

    fun expiryStatus(todayEpochDay: Long = currentTaiwanEpochDay()): ExpiryStatus {
        if (isExpired(todayEpochDay)) return ExpiryStatus.EXPIRED
        val remaining = daysRemaining(todayEpochDay) ?: return ExpiryStatus.NO_DATE
        return if (remaining in 0..3) ExpiryStatus.EXPIRING_SOON else ExpiryStatus.ACTIVE
    }

    fun displayPriceSummary(): String {
        val sale = effectiveSalePrice
        val disc = effectiveDiscountAmount
        return when {
            sale != null && disc != null ->
                "優惠價 NT$${formatNumber(sale)}（現折 $${formatNumber(disc)}）"
            sale != null -> "優惠價 NT$${formatNumber(sale)}"
            hasPriceTagPhoto && originalPrice != null ->
                "優惠價見價牌照片（原價 NT$${formatNumber(originalPrice)}）"
            hasPriceTagPhoto -> "優惠價見價牌照片"
            disc != null -> "現折 NT$${formatNumber(disc)}"
            originalPrice != null -> "原價 NT$${formatNumber(originalPrice)}"
            priceText.isNotBlank() -> priceText
            else -> "價格待確認"
        }
    }
}

fun currentTaiwanEpochDay(nowMillis: Long = System.currentTimeMillis()): Long {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei")).apply {
        timeInMillis = nowMillis
    }
    return ymdToEpochDay(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )
}

fun ymdToEpochDay(year: Int, month: Int, day: Int): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(year, month - 1, day, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return utcCal.timeInMillis / 86_400_000L
}

fun epochDayToYmdString(epochDay: Long): String {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = epochDay * 86_400_000L
    }
    val y = utcCal.get(Calendar.YEAR)
    val m = utcCal.get(Calendar.MONTH) + 1
    val d = utcCal.get(Calendar.DAY_OF_MONTH)
    return "%04d/%02d/%02d".format(y, m, d)
}

fun epochDayToTaipeiMorningMillis(epochDay: Long, hourOfDay: Int = 9, minute: Int = 0): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = epochDay * 86_400_000L
    }
    val y = utcCal.get(Calendar.YEAR)
    val m = utcCal.get(Calendar.MONTH) + 1
    val d = utcCal.get(Calendar.DAY_OF_MONTH)
    val taipeiCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei")).apply {
        clear()
        set(y, m - 1, d, hourOfDay, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return taipeiCal.timeInMillis
}

fun formatNumber(value: Int): String = "%,d".format(value)
