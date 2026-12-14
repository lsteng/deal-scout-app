package com.example.scraper

import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.formatNumber

/**
 * Multi-type content blocks for rendering a parsed product article page inside
 * a LazyColumn (equivalent to RecyclerView with multiple ViewHolder types).
 */
sealed interface ArticleBlock {
    val id: String
    val viewType: String

    data class Heading(
        override val id: String,
        val text: String,
        val level: Int = 2,
    ) : ArticleBlock {
        override val viewType: String = "heading"
    }

    data class Image(
        override val id: String,
        val imageUrl: String,
        val caption: String? = null,
    ) : ArticleBlock {
        override val viewType: String = "image"
    }

    data class Paragraph(
        override val id: String,
        val text: String,
    ) : ArticleBlock {
        override val viewType: String = "paragraph"
    }

    data class BulletList(
        override val id: String,
        val items: List<String>,
    ) : ArticleBlock {
        override val viewType: String = "bullet_list"
    }

    data class SpecTable(
        override val id: String,
        val rows: List<List<String>>,
    ) : ArticleBlock {
        override val viewType: String = "spec_table"
    }

    data class Quote(
        override val id: String,
        val text: String,
    ) : ArticleBlock {
        override val viewType: String = "quote"
    }
}

data class ParsedProductPage(
    val url: String,
    val title: String,
    val coverImageUrl: String?,
    val salePrice: Int? = null,
    val originalPrice: Int? = null,
    val discountAmount: Int? = null,
    val priceText: String = "",
    val itemCode: String? = null,
    val storeName: String = "全台好市多",
    val dateRangeText: String = "",
    val startDateEpochDay: Long? = null,
    val endDateEpochDay: Long? = null,
    val isMarkedEnded: Boolean = false,
    val updatedAtText: String = "",
    val blocks: List<ArticleBlock> = emptyList(),
) {
    fun toBookmarkDealEntity(): DealEntity {
        val summaryDesc = blocks
            .filterIsInstance<ArticleBlock.Paragraph>()
            .take(4)
            .joinToString("\n\n") { it.text }
            .ifBlank { title }
        val gallery = buildList {
            if (!coverImageUrl.isNullOrBlank()) add(coverImageUrl)
            blocks.filterIsInstance<ArticleBlock.Image>().forEach { add(it.imageUrl) }
        }.distinct()

        return DealEntity(
            id = DealTextExtractor.canonicalProductId(itemCode, url.ifBlank { title }),
            title = title,
            description = summaryDesc,
            imageUrl = gallery.firstOrNull(),
            galleryUrls = gallery.joinToString("\n"),
            salePrice = salePrice,
            originalPrice = originalPrice,
            discountAmount = discountAmount,
            priceText = priceText.ifBlank {
                DealTextExtractor.buildPriceText(salePrice, originalPrice, discountAmount)
            },
            itemCode = itemCode,
            storeName = storeName,
            category = DealCategory.COSTCO.key,
            sourceUrl = url,
            startDateEpochDay = startDateEpochDay,
            endDateEpochDay = endDateEpochDay,
            dateRangeText = dateRangeText,
            isMarkedEnded = isMarkedEnded,
            publishedAtMillis = System.currentTimeMillis(),
            isFavorite = true,
            detailFetched = true,
            isProduct = true,
            updatedAtText = updatedAtText,
            fetchedAtMillis = System.currentTimeMillis(),
        )
    }
}

sealed interface ProductPageLoadState {
    data object Loading : ProductPageLoadState
    data class Success(val page: ParsedProductPage) : ProductPageLoadState
    data class NeedsBrowserFallback(
        val url: String,
        val fallbackTitle: String,
        val message: String,
    ) : ProductPageLoadState
    data class Error(val message: String) : ProductPageLoadState
}
