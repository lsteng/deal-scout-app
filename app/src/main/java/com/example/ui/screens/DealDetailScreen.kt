package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.DealEntity
import com.example.data.DealProductItem
import com.example.data.ExpiryStatus
import com.example.data.formatNumber
import com.example.ocr.OcrStatus
import com.example.scraper.sanitizeHttpUrl
import com.example.ui.components.AddProductItemBottomSheet
import com.example.ui.components.CategoryPill
import com.example.ui.components.ExpiryStatusPill
import com.example.ui.components.ProductCatalogItemCard
import com.example.ui.components.RelatedDealRowCard
import com.example.ui.components.ViewerImageLoadState
import com.example.ui.components.formatReminderShort
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.LocalDealSemanticColors
import com.example.ui.theme.PriceTextStyleLarge

/**
 * Level 2 Screen: Displays the deal overview AND a virtualized LazyColumn (RecyclerView)
 * of individual products parsed from this deal page (e.g. https://www.daybuy.tw/costco/280607/).
 * Tapping any product item drills down into Level 3 (ProductArticleScreen) to parse and render
 * that product's linked page as multi-view-type blocks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DealDetailScreen(
    deal: DealEntity?,
    relatedDeals: List<DealEntity>,
    isEnriching: Boolean,
    onBack: () -> Unit,
    onEnrichDetail: (forceRefresh: Boolean) -> Unit,
    onCaptureFromWebViewHtml: (rawEvalResult: String?, pageUrl: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleOtherFavorite: (String) -> Unit,
    onOpenOtherDeal: (String) -> Unit,
    onOpenProductArticle: (url: String, title: String) -> Unit,
    onOpenReminder: (DealEntity) -> Unit,
    onSaveNote: (String) -> Unit,
    onAddProductItem: (
        name: String,
        salePrice: Int?,
        originalPrice: Int?,
        discountAmount: Int?,
        itemCode: String?,
        imageUrl: String?,
        detailUrl: String?,
        description: String,
    ) -> Unit,
    onRemoveProductItem: (String) -> Unit,
    onDeleteDeal: () -> Unit,
    onOpenPhotoViewer: (images: List<String>, initialIndex: Int, title: String) -> Unit,
    onPhotoUnavailable: (String) -> Unit,
    onEnsurePriceTagOcr: () -> Unit = {},
    onRetryPriceTagOcr: () -> Unit = {},
    isOcrRunning: Boolean = false,
) {
    val context = LocalContext.current
    val semantic = LocalDealSemanticColors.current
    var showInlineBrowser by remember { mutableStateOf(false) }
    var showAddProductSheet by remember { mutableStateOf(false) }
    val zoomPhotoLabel = stringResource(R.string.action_zoom_photo)
    val loadFailedMessage = stringResource(R.string.viewer_image_load_failed)
    val loadingMessage = stringResource(R.string.viewer_image_loading)

    LaunchedEffect(deal?.id) {
        if (deal != null && (!deal.detailFetched || deal.productItems.isEmpty())) {
            onEnrichDetail(false)
        }
    }

    LaunchedEffect(deal?.id, deal?.ocrStatus) {
        if (deal != null && deal.hasPriceTagPhoto && deal.salePrice == null) {
            val needsAutoOcr = when (deal.ocrStatusEnum) {
                OcrStatus.NONE, OcrStatus.FAILED -> true
                OcrStatus.PENDING -> !isOcrRunning
                OcrStatus.SUCCESS, OcrStatus.NO_PRICE -> false
            }
            if (needsAutoOcr) {
                onEnsurePriceTagOcr()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showInlineBrowser) showInlineBrowser = false else onBack()
                        },
                        modifier = Modifier.testTag("detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    if (deal != null) {
                        IconButton(
                            onClick = {
                                val shareText = buildString {
                                    append("【${deal.title}】\n")
                                    append("價格：${deal.displayPriceSummary()}\n")
                                    if (deal.dateRangeText.isNotBlank()) append("期間：${deal.dateRangeText}\n")
                                    append("賣場：${deal.storeName}\n")
                                    if (deal.sourceUrl.isNotBlank()) append(deal.sourceUrl)
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(intent, "分享優惠情報"))
                            },
                            modifier = Modifier.testTag("detail_share_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = stringResource(R.string.action_share),
                            )
                        }
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier.testTag("detail_favorite_button"),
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
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (deal == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text("找不到此筆優惠商品", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        if (showInlineBrowser && sanitizeHttpUrl(deal.sourceUrl) != null) {
            InlineWebViewHtmlCapture(
                targetUrl = deal.sourceUrl,
                actionLabel = "擷取此頁商品清單（名稱、圖片、連結）",
                onCaptureHtml = { rawHtml, currentUrl ->
                    onCaptureFromWebViewHtml(rawHtml, currentUrl)
                    showInlineBrowser = false
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
            return@Scaffold
        }

        val images = deal.galleryList
        val status = deal.expiryStatus()
        val isExpired = status == ExpiryStatus.EXPIRED
        val displayProductItems = remember(deal.id, deal.itemsJson, deal.galleryUrls, deal.description, deal.title) {
            deal.displayProductItems()
        }
        val hasExplicitItems = remember(deal.itemsJson) { deal.productItems.isNotEmpty() }
        var noteText by remember(deal.id, deal.reminderNote) {
            mutableStateOf(deal.reminderNote.orEmpty())
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("deal_detail_lazy_list"),
            contentPadding = PaddingValues(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Hero Gallery Pager (tap any loaded photo to open full-screen zoomable viewer)
            item(key = "detail_gallery", contentType = "gallery") {
                val pageLoadStates = remember(deal.id, images) {
                    mutableStateMapOf<Int, ViewerImageLoadState>()
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (images.isEmpty()) {
                        AsyncImage(
                            model = R.drawable.img_deal_placeholder,
                            contentDescription = deal.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val pagerState = rememberPagerState(pageCount = { images.size })
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("detail_hero_pager"),
                        ) { page ->
                            val currentState = pageLoadStates[page] ?: ViewerImageLoadState.LOADING
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("detail_hero_photo_$page")
                                    .clickable(
                                        onClickLabel = zoomPhotoLabel,
                                        onClick = {
                                            when (currentState) {
                                                ViewerImageLoadState.SUCCESS -> {
                                                    onOpenPhotoViewer(images, page, deal.title)
                                                }
                                                ViewerImageLoadState.LOADING -> {
                                                    onPhotoUnavailable(loadingMessage)
                                                }
                                                ViewerImageLoadState.FAILED -> {
                                                    onPhotoUnavailable(loadFailedMessage)
                                                }
                                            }
                                        },
                                    ),
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(images[page])
                                        .crossfade(true)
                                        .build(),
                                    error = painterResource(R.drawable.img_deal_placeholder),
                                    contentDescription = "${deal.title} 照片 ${page + 1}",
                                    contentScale = ContentScale.Crop,
                                    onLoading = { pageLoadStates[page] = ViewerImageLoadState.LOADING },
                                    onSuccess = { pageLoadStates[page] = ViewerImageLoadState.SUCCESS },
                                    onError = { pageLoadStates[page] = ViewerImageLoadState.FAILED },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }

                        val priceTagIdx = deal.priceTagGalleryIndex()
                        val isCurrentSlidePriceTag = priceTagIdx >= 0 && pagerState.currentPage == priceTagIdx
                        if (isCurrentSlidePriceTag) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.LocalOffer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.label_price_tag_full),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        } else if (priceTagIdx >= 0) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.75f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onOpenPhotoViewer(images, priceTagIdx, "${deal.title} · 價牌照")
                                    }
                                    .testTag("detail_hero_jump_pricetag_button"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PhotoLibrary,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.action_view_price_tag),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                }
                            }
                        }

                        if (pageLoadStates[pagerState.currentPage] == ViewerImageLoadState.SUCCESS) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomIn,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.viewer_tap_to_zoom),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                        }

                        if (images.size > 1) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${images.size}",
                                    style = CodeTextStyle,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp),
                            ) {
                                repeat(images.size) { index ->
                                    Box(
                                        modifier = Modifier
                                            .size(if (index == pagerState.currentPage) 8.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (index == pagerState.currentPage) {
                                                    Color.White
                                                } else {
                                                    Color.White.copy(alpha = 0.45f)
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Title + Badges + Price + Period + Reminder Summary
            item(key = "detail_overview", contentType = "overview") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CategoryPill(category = deal.categoryEnum)
                        ExpiryStatusPill(status = status, daysRemaining = deal.daysRemaining())
                    }

                    Text(
                        text = deal.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    // 3-Column Price Breakdown Card (優惠價 | 原價 | 現折)
                    val effectiveSalePrice = deal.effectiveSalePrice
                    val effectiveDiscount = deal.effectiveDiscountAmount
                    val priceTagIndex = deal.priceTagGalleryIndex()

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isExpired) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_price_three_col_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.detail_price_section),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                when {
                                    deal.isSalePriceFromOcr -> {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = "價牌本機辨識",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                    effectiveSalePrice == null && deal.hasPriceTagPhoto -> {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.price_see_tag_photo),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                    effectiveSalePrice == null && deal.originalPrice != null -> {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = "僅有原價資訊",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Column 1: 優惠價 / 特價
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = stringResource(R.string.label_sale_price),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = when {
                                            effectiveSalePrice != null -> "NT$${formatNumber(effectiveSalePrice)}"
                                            deal.hasPriceTagPhoto -> "見價牌照片"
                                            else -> "—"
                                        },
                                        style = if (effectiveSalePrice != null) {
                                            MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
                                        } else {
                                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                        },
                                        color = when {
                                            effectiveSalePrice != null && isExpired -> semantic.expiredBadge
                                            effectiveSalePrice != null -> MaterialTheme.colorScheme.primary
                                            deal.hasPriceTagPhoto -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }

                                VerticalDivider(
                                    modifier = Modifier.height(44.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )

                                // Column 2: 原價
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = stringResource(R.string.label_original_price),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val showStrikethrough = effectiveSalePrice != null &&
                                        deal.originalPrice != null &&
                                        deal.originalPrice != effectiveSalePrice
                                    Text(
                                        text = deal.originalPrice?.let { "NT$${formatNumber(it)}" } ?: "—",
                                        style = if (showStrikethrough) {
                                            MaterialTheme.typography.titleMedium.copy(
                                                textDecoration = TextDecoration.LineThrough,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        } else {
                                            MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                        },
                                        color = when {
                                            deal.originalPrice == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                            showStrikethrough -> MaterialTheme.colorScheme.onSurfaceVariant
                                            isExpired -> semantic.expiredBadge
                                            else -> MaterialTheme.colorScheme.secondary
                                        },
                                    )
                                }

                                VerticalDivider(
                                    modifier = Modifier.height(44.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )

                                // Column 3: 現折
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = "現折",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = effectiveDiscount?.let { "-$${formatNumber(it)}" } ?: "—",
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                        color = when {
                                            effectiveDiscount == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                            isExpired -> semantic.expiredBadge
                                            else -> semantic.discountTag
                                        },
                                    )
                                }
                            }

                            if (effectiveDiscount != null) {
                                val pctText = if (deal.originalPrice != null && deal.originalPrice > 0) {
                                    val pct = (effectiveDiscount * 100) / deal.originalPrice
                                    "（約省 $pct%）"
                                } else {
                                    ""
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Surface(
                                    color = if (isExpired) {
                                        semantic.expiredBadgeContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(
                                        text = "本次現折 NT$${formatNumber(effectiveDiscount)}$pctText",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isExpired) {
                                            semantic.expiredBadge
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }

                            // OCR disclaimer + direct price-tag photo zoom button
                            if (deal.isSalePriceFromOcr || deal.hasPriceTagPhoto) {
                                val isActivelyRunningOcr = deal.ocrStatusEnum == OcrStatus.PENDING && isOcrRunning
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                if (deal.isSalePriceFromOcr) {
                                    Text(
                                        text = stringResource(R.string.ocr_disclaimer),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("detail_ocr_disclaimer"),
                                    )
                                } else if (isActivelyRunningOcr) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text(
                                            text = stringResource(R.string.ocr_running_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else if (deal.salePrice == null) {
                                    Text(
                                        text = "${stringResource(R.string.price_see_tag_photo)}（${stringResource(R.string.ocr_disclaimer)}）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                if (deal.hasPriceTagPhoto && images.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val idx = priceTagIndex.takeIf { it >= 0 } ?: 0
                                                onOpenPhotoViewer(images, idx, "${deal.title} · 價牌照")
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("detail_open_pricetag_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.ZoomIn,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_view_price_tag))
                                        }
                                        if (deal.salePrice == null && !isActivelyRunningOcr) {
                                            OutlinedButton(
                                                onClick = onRetryPriceTagOcr,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("detail_retry_ocr_button"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.action_retry_ocr))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Historical Price Records card (when available from product page)
                    val historyEntries = remember(deal.priceHistoryJson) { deal.priceHistoryList }
                    if (historyEntries.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_price_history_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.detail_price_history_section),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                historyEntries.forEachIndexed { idx, entry ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = entry.date,
                                            style = CodeTextStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = entry.priceText,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Period & Store card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.detail_period_section),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            DetailMetaRow(
                                icon = Icons.Outlined.Storefront,
                                label = "賣場地點",
                                value = deal.storeName,
                            )
                            DetailMetaRow(
                                icon = Icons.Outlined.Schedule,
                                label = "優惠期間",
                                value = deal.dateRangeText.ifBlank { "未標明截止日（依賣場現場標示）" },
                            )
                            if (!deal.itemCode.isNullOrBlank()) {
                                DetailMetaRow(
                                    icon = Icons.Outlined.Tag,
                                    label = "商品貨號",
                                    value = "#${deal.itemCode}",
                                )
                            }
                            if (deal.updatedAtText.isNotBlank()) {
                                DetailMetaRow(
                                    icon = Icons.Outlined.Update,
                                    label = "更新時間",
                                    value = deal.updatedAtText,
                                )
                            }
                            if (deal.sourceArticleTitle.isNotBlank()) {
                                DetailMetaRow(
                                    icon = Icons.Outlined.Article,
                                    label = "來源情報",
                                    value = deal.sourceArticleTitle,
                                )
                            }
                        }
                    }

                    // Reminder & Note card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.detail_reminder_section),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (deal.reminderAtMillis != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.NotificationsActive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = "已設定提醒：${formatReminderShort(deal.reminderAtMillis)}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = { onOpenReminder(deal) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("detail_reminder_button"),
                                ) {
                                    Icon(
                                        imageVector = if (deal.reminderAtMillis != null) {
                                            Icons.Filled.NotificationsActive
                                        } else {
                                            Icons.Outlined.NotificationsNone
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (deal.reminderAtMillis != null) "修改提醒時間" else "設定到期提醒")
                                }

                                OutlinedButton(
                                    onClick = onToggleFavorite,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("detail_fav_action_button"),
                                ) {
                                    Icon(
                                        imageVector = if (deal.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (deal.isFavorite) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (deal.isFavorite) "已收藏" else "收藏")
                                }
                            }

                            OutlinedTextField(
                                value = noteText,
                                onValueChange = { noteText = it },
                                label = { Text("個人採買備註（如：要買 2 盒、週六順路買）") },
                                leadingIcon = { Icon(Icons.Outlined.EditNote, contentDescription = null) },
                                trailingIcon = {
                                    if (noteText.trim() != deal.reminderNote.orEmpty()) {
                                        OutlinedButton(
                                            onClick = { onSaveNote(noteText) },
                                            modifier = Modifier
                                                .padding(end = 6.dp)
                                                .testTag("detail_save_note_button"),
                                        ) {
                                            Text("儲存")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // Summary description
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.detail_desc_section),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = deal.description.ifBlank { "無額外文字說明。" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 3. Level 2 Product List Header (parsed from e.g. daybuy.tw/costco/280607/)
            item(key = "product_list_header", contentType = "product_list_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Inventory2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.detail_product_list_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "${displayProductItems.size} 項",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            if (isEnriching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { showAddProductSheet = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("detail_add_product_item_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_add_product_item), style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Text(
                        text = "點擊任一商品項目即可前往解析該商品頁面的完整圖文內容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (sanitizeHttpUrl(deal.sourceUrl) != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onEnrichDetail(true) },
                                enabled = !isEnriching,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("detail_reparse_list_button"),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("重新解析商品清單", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showInlineBrowser = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("detail_browser_capture_list_button"),
                            ) {
                                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("瀏覽器擷取此頁清單", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // 4. Level 2 Virtualized Product List Items (click -> Level 3 multi-type screen!)
            itemsIndexed(
                items = displayProductItems,
                key = { _, item -> item.id },
                contentType = { _, _ -> "product_item" },
            ) { index, productItem ->
                ProductCatalogItemCard(
                    index = index + 1,
                    item = productItem,
                    canRemove = hasExplicitItems,
                    onOpenProductArticle = { clicked: DealProductItem ->
                        val targetUrl = sanitizeHttpUrl(clicked.detailUrl) ?: sanitizeHttpUrl(deal.sourceUrl)
                        if (targetUrl != null) {
                            onOpenProductArticle(targetUrl, clicked.name)
                        } else if (!clicked.imageUrl.isNullOrBlank()) {
                            onOpenPhotoViewer(listOf(clicked.imageUrl), 0, clicked.name)
                        }
                    },
                    onPreviewImage = { url, caption ->
                        onOpenPhotoViewer(listOf(url), 0, caption)
                    },
                    onRemove = { onRemoveProductItem(productItem.id) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            // 5. Related Deals Header + Items
            if (relatedDeals.isNotEmpty()) {
                item(key = "related_header", contentType = "related_header") {
                    Text(
                        text = stringResource(R.string.detail_more_deals_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    )
                }

                items(
                    items = relatedDeals,
                    key = { "related_${it.id}" },
                    contentType = { "related_deal" },
                ) { otherDeal ->
                    RelatedDealRowCard(
                        deal = otherDeal,
                        onOpenDeal = onOpenOtherDeal,
                        onToggleFavorite = onToggleOtherFavorite,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            // 6. Footer Actions
            item(key = "detail_footer", contentType = "footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val safeSourceUrl = sanitizeHttpUrl(deal.sourceUrl)
                    val safeArticleUrl = sanitizeHttpUrl(deal.sourceArticleUrl)
                        ?.takeIf { it.trimEnd('/') != safeSourceUrl?.trimEnd('/') }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (safeSourceUrl != null) {
                            Button(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeSourceUrl))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("detail_open_source_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInBrowser,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("開啟商品原網頁")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onDeleteDeal()
                                onBack()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("detail_delete_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (safeArticleUrl != null) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeArticleUrl))
                                context.startActivity(intent)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("detail_open_article_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Article,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("查看來源情報文章")
                        }
                    }
                }
            }
        }
    }

    if (showAddProductSheet) {
        AddProductItemBottomSheet(
            onDismiss = { showAddProductSheet = false },
            onSave = { name, sale, orig, disc, code, img, detailUrl, desc ->
                onAddProductItem(name, sale, orig, disc, code, img, detailUrl, desc)
                showAddProductSheet = false
            },
        )
    }
}

@Composable
private fun DetailMetaRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
