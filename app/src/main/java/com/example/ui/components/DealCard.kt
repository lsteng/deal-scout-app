package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.ExpiryStatus
import com.example.data.formatNumber
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.LocalDealSemanticColors
import com.example.ui.theme.PriceTextStyleCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun DealCard(
    deal: DealEntity,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenReminder: () -> Unit,
    onPhotoClick: ((images: List<String>, initialIndex: Int, title: String) -> Unit)? = null,
    onPhotoUnavailable: ((message: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDealSemanticColors.current
    val status = deal.expiryStatus()
    val isExpired = status == ExpiryStatus.EXPIRED
    val daysRemaining = deal.daysRemaining()
    val primaryImageUrl = deal.imageUrl ?: deal.priceTagImageUrl
    val hasRealPhoto = !primaryImageUrl.isNullOrBlank()
    val gallery = remember(deal.imageUrl, deal.priceTagImageUrl, deal.galleryUrls) { deal.galleryList }
    val priceTagIndex = remember(deal.imageUrl, deal.priceTagImageUrl, deal.galleryUrls) {
        deal.priceTagGalleryIndex()
    }
    val hasDistinctPriceTag = deal.hasDistinctPriceTagPhoto && priceTagIndex >= 0
    val effectiveSalePrice = deal.effectiveSalePrice
    val effectiveDiscount = deal.effectiveDiscountAmount

    var photoLoadState by remember(primaryImageUrl) {
        mutableStateOf(
            if (hasRealPhoto) ViewerImageLoadState.LOADING else ViewerImageLoadState.FAILED
        )
    }
    var priceTagThumbLoadState by remember(deal.priceTagImageUrl) {
        mutableStateOf(
            if (deal.hasPriceTagPhoto) ViewerImageLoadState.LOADING else ViewerImageLoadState.FAILED
        )
    }

    val zoomPhotoLabel = stringResource(R.string.action_zoom_photo)
    val loadFailedMessage = stringResource(R.string.viewer_image_load_failed)
    val loadingMessage = stringResource(R.string.viewer_image_loading)

    val openPriceTagViewer: () -> Unit = {
        val targetIndex = priceTagIndex.takeIf { it >= 0 } ?: 0
        when {
            gallery.isNotEmpty() && (
                !hasDistinctPriceTag && photoLoadState == ViewerImageLoadState.SUCCESS ||
                    hasDistinctPriceTag && priceTagThumbLoadState != ViewerImageLoadState.FAILED
                ) -> {
                onPhotoClick?.invoke(gallery, targetIndex, "${deal.title} · 價牌照")
            }
            priceTagThumbLoadState == ViewerImageLoadState.FAILED -> {
                onPhotoUnavailable?.invoke(loadFailedMessage)
            }
            else -> {
                onPhotoUnavailable?.invoke(loadingMessage)
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("deal_card_${deal.id}")
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isExpired) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isExpired) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            },
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isExpired) 0.dp else 2.dp,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Product Photo Hero Strip — intercepts taps to open full-screen viewer without opening detail
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9.5f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .testTag("deal_card_photo_${deal.id}")
                    .clickable(
                        onClickLabel = zoomPhotoLabel,
                        onClick = {
                            when {
                                hasRealPhoto && photoLoadState == ViewerImageLoadState.SUCCESS && gallery.isNotEmpty() -> {
                                    onPhotoClick?.invoke(gallery, 0, deal.title)
                                }
                                hasRealPhoto && photoLoadState == ViewerImageLoadState.LOADING -> {
                                    onPhotoUnavailable?.invoke(loadingMessage)
                                }
                                else -> {
                                    onPhotoUnavailable?.invoke(loadFailedMessage)
                                }
                            }
                        },
                    ),
            ) {
                val grayscaleMatrix = ColorMatrix().apply { setToSaturation(0.15f) }
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(if (hasRealPhoto) primaryImageUrl else R.drawable.img_deal_placeholder)
                        .crossfade(true)
                        .build(),
                    placeholder = if (hasRealPhoto) null else painterResource(R.drawable.img_deal_placeholder),
                    error = painterResource(R.drawable.img_deal_placeholder),
                    contentDescription = deal.title,
                    contentScale = ContentScale.Crop,
                    colorFilter = if (isExpired) ColorFilter.colorMatrix(grayscaleMatrix) else null,
                    onLoading = {
                        if (hasRealPhoto) photoLoadState = ViewerImageLoadState.LOADING
                    },
                    onSuccess = {
                        photoLoadState = if (hasRealPhoto) {
                            ViewerImageLoadState.SUCCESS
                        } else {
                            ViewerImageLoadState.FAILED
                        }
                    },
                    onError = {
                        photoLoadState = ViewerImageLoadState.FAILED
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (isExpired) 0.65f else 1f),
                )

                // Subtle top/bottom vignette for badge legibility
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.34f),
                                0.38f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.56f),
                            )
                        )
                )

                // Top-left badges: Category + Expiry status
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryPill(category = deal.categoryEnum)
                    ExpiryStatusPill(status = status, daysRemaining = daysRemaining)
                }

                // Top-right Favorite Heart (48dp touch target)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                ) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("favorite_button_${deal.id}"),
                    ) {
                        Icon(
                            imageVector = if (deal.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = stringResource(
                                if (deal.isFavorite) R.string.action_unfavorite else R.string.action_favorite
                            ),
                            tint = if (deal.isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                // Bottom-left Discount Ribbon or Expired stamp
                if (effectiveDiscount != null && !isExpired) {
                    Surface(
                        color = semantic.discountTag,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = "現折 NT$${formatNumber(effectiveDiscount)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = semantic.onDiscountTag,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                } else if (isExpired) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = "優惠已過期 · 僅供歷史價格參考",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                } else if (deal.hasPriceTagPhoto && !hasDistinctPriceTag) {
                    // Hero image itself is the warehouse price-tag photo
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocalOffer,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.label_price_tag_full),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                        }
                    }
                }

                // Bottom-right: When BOTH product photo AND price-tag photo exist, show tappable
                // price-tag thumbnail pill (>= 48dp touch target) so users can inspect the price tag in 1 tap!
                if (hasDistinctPriceTag) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                onClickLabel = stringResource(R.string.action_view_price_tag),
                                onClick = openPriceTagViewer,
                            )
                            .testTag("deal_card_pricetag_${deal.id}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(deal.priceTagImageUrl)
                                    .crossfade(true)
                                    .build(),
                                error = painterResource(R.drawable.img_deal_placeholder),
                                contentDescription = stringResource(R.string.action_view_price_tag),
                                contentScale = ContentScale.Crop,
                                onLoading = { priceTagThumbLoadState = ViewerImageLoadState.LOADING },
                                onSuccess = { priceTagThumbLoadState = ViewerImageLoadState.SUCCESS },
                                onError = { priceTagThumbLoadState = ViewerImageLoadState.FAILED },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomIn,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.label_price_tag_photo),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                }
                                Text(
                                    text = "1/${gallery.size} 張",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                } else if (hasRealPhoto && photoLoadState == ViewerImageLoadState.SUCCESS) {
                    // Standard Zoom affordance pill when only 1 image or no distinct price-tag
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ZoomIn,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            if (gallery.size > 1) {
                                Text(
                                    text = "1/${gallery.size}",
                                    style = CodeTextStyle,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Content Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .alpha(if (isExpired) 0.78f else 1f),
            ) {
                // Title
                Text(
                    text = deal.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Description snippet
                if (deal.description.isNotBlank()) {
                    Text(
                        text = deal.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Price + Reminder Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        when {
                            effectiveSalePrice != null -> {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        color = if (isExpired) {
                                            semantic.expiredBadgeContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.padding(bottom = 3.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.label_sale_price),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isExpired) {
                                                semantic.expiredBadge
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = "NT$${formatNumber(effectiveSalePrice)}",
                                        style = PriceTextStyleCard,
                                        color = if (isExpired) {
                                            semantic.expiredBadge
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    if (deal.originalPrice != null && deal.originalPrice != effectiveSalePrice) {
                                        Text(
                                            text = "原價 $${formatNumber(deal.originalPrice)}",
                                            style = CodeTextStyle.copy(textDecoration = TextDecoration.LineThrough),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 2.dp),
                                        )
                                    }
                                }
                                if (deal.isSalePriceFromOcr) {
                                    Text(
                                        text = stringResource(R.string.ocr_disclaimer),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            deal.hasPriceTagPhoto -> {
                                // Price-tag photo exists but OCR didn't confirm a sale price: NEVER fabricate!
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(onClick = openPriceTagViewer)
                                            .testTag("deal_card_see_pricetag_pill_${deal.id}"),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PhotoLibrary,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.price_see_tag_photo),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                                if (deal.originalPrice != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.label_original_price),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = "NT$${formatNumber(deal.originalPrice)}",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = if (isExpired) {
                                                semantic.expiredBadge
                                            } else {
                                                MaterialTheme.colorScheme.secondary
                                            },
                                        )
                                    }
                                }
                            }
                            deal.originalPrice != null -> {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.padding(bottom = 3.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.label_original_price),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = "NT$${formatNumber(deal.originalPrice)}",
                                        style = PriceTextStyleCard,
                                        color = if (isExpired) {
                                            semantic.expiredBadge
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    )
                                }
                            }
                            effectiveDiscount != null -> {
                                Text(
                                    text = "現折 NT$${formatNumber(effectiveDiscount)}",
                                    style = PriceTextStyleCard,
                                    color = if (isExpired) semantic.expiredBadge else MaterialTheme.colorScheme.primary,
                                )
                            }
                            deal.priceText.isNotBlank() -> {
                                Text(
                                    text = deal.priceText,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (isExpired) semantic.expiredBadge else MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            else -> {
                                Text(
                                    text = "價格待確認",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!deal.itemCode.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "貨號 #${deal.itemCode}",
                                    style = CodeTextStyle,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Reminder Button (48dp touch target)
                    val hasReminder = deal.reminderAtMillis != null
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (hasReminder) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenReminder)
                            .testTag("reminder_button_${deal.id}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = if (hasReminder) {
                                    Icons.Filled.NotificationsActive
                                } else {
                                    Icons.Outlined.NotificationsNone
                                },
                                contentDescription = stringResource(R.string.action_set_reminder),
                                tint = if (hasReminder) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (hasReminder) {
                                    formatReminderShort(deal.reminderAtMillis!!)
                                } else {
                                    "提醒"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasReminder) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Footer Metadata: Store, Item Code, Validity Period
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = buildString {
                                append(deal.storeName)
                                if (!deal.itemCode.isNullOrBlank()) {
                                    append(" · #${deal.itemCode}")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (deal.dateRangeText.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = if (isExpired) {
                                    semantic.expiredBadge
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = deal.dateRangeText,
                                style = CodeTextStyle,
                                color = if (isExpired) {
                                    semantic.expiredBadge
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CategoryPill(
    category: DealCategory,
    modifier: Modifier = Modifier,
) {
    val (label, bg, fg) = when (category) {
        DealCategory.SIGHTINGS -> Triple(
            "賣場目擊",
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.onSecondary,
        )
        DealCategory.COSTCO -> Triple(
            "好市多優惠",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimary,
        )
        DealCategory.MANUAL -> Triple(
            "自訂目擊",
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.onTertiary,
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun ExpiryStatusPill(
    status: ExpiryStatus,
    daysRemaining: Long?,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDealSemanticColors.current
    val (label, bg, fg) = when (status) {
        ExpiryStatus.EXPIRED -> Triple(
            stringResource(R.string.badge_expired),
            semantic.expiredBadgeContainer,
            semantic.expiredBadge,
        )
        ExpiryStatus.EXPIRING_SOON -> {
            val text = when (daysRemaining) {
                0L -> "今天截止"
                1L -> "明天截止"
                else -> "剩 $daysRemaining 天"
            }
            Triple(text, semantic.expiringSoonContainer, semantic.expiringSoon)
        }
        ExpiryStatus.ACTIVE -> {
            val text = if (daysRemaining != null) "剩 $daysRemaining 天" else stringResource(R.string.badge_active)
            Triple(text, semantic.activeBadgeContainer, semantic.activeBadge)
        }
        ExpiryStatus.NO_DATE -> Triple(
            stringResource(R.string.badge_no_date),
            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            MaterialTheme.colorScheme.onSurface,
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

fun formatReminderShort(millis: Long): String {
    val fmt = SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN).apply {
        timeZone = TimeZone.getTimeZone("Asia/Taipei")
    }
    return fmt.format(Date(millis))
}
