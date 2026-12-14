package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.formatNumber
import com.example.scraper.ArticleBlock
import com.example.scraper.ParsedProductPage
import com.example.scraper.ProductPageLoadState
import com.example.scraper.WebViewExtractScript
import com.example.scraper.sanitizeHttpUrl
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.LocalDealSemanticColors
import com.example.ui.theme.PriceTextStyleLarge

/**
 * Level 3 Screen: Parses a specific product link clicked from the Level 2 product list
 * and renders its content as a multi-view-type LazyColumn (Compose equivalent of
 * RecyclerView with multiple ViewHolder types: Header, Heading, Image, Paragraph,
 * BulletList, SpecTable, Quote, and Footer).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductArticleScreen(
    productUrl: String,
    fallbackTitle: String,
    loadState: ProductPageLoadState,
    onLoadPage: () -> Unit,
    onParseRenderedHtml: (rawEvalResult: String?, currentUrl: String) -> Unit,
    onBookmarkPage: (ParsedProductPage) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var showInlineBrowser by remember { mutableStateOf(false) }
    var zoomedImage by remember { mutableStateOf<Pair<String, String?>?>(null) }

    LaunchedEffect(productUrl) {
        onLoadPage()
    }

    val currentTitle = when (loadState) {
        is ProductPageLoadState.Success -> loadState.page.title
        else -> fallbackTitle.ifBlank { "商品圖文詳情" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = currentTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("product_article_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showInlineBrowser = !showInlineBrowser },
                        modifier = Modifier.testTag("product_article_toggle_browser"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Language,
                            contentDescription = "內建瀏覽器解析",
                        )
                    }
                    IconButton(
                        onClick = {
                            showInlineBrowser = false
                            onLoadPage()
                        },
                        modifier = Modifier.testTag("product_article_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "重新解析圖文",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (showInlineBrowser) {
            InlineWebViewHtmlCapture(
                targetUrl = productUrl,
                actionLabel = "擷取此頁並轉成圖文閱讀",
                onCaptureHtml = { rawHtml, currentUrl ->
                    onParseRenderedHtml(rawHtml, currentUrl)
                    showInlineBrowser = false
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
            return@Scaffold
        }

        when (loadState) {
            is ProductPageLoadState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "正在解析商品頁面圖文內容…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = productUrl,
                            style = CodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
            }

            is ProductPageLoadState.NeedsBrowserFallback -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = loadState.fallbackTitle.ifBlank { "需要瀏覽器載入此商品頁" },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = loadState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = { showInlineBrowser = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("product_article_open_inline_browser"),
                            ) {
                                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("以內建瀏覽器載入並轉成圖文")
                            }
                            OutlinedButton(
                                onClick = {
                                    sanitizeHttpUrl(loadState.url)?.let { safe ->
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("改用外部瀏覽器開啟原網頁")
                            }
                        }
                    }
                }
            }

            is ProductPageLoadState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(loadState.message, style = MaterialTheme.typography.titleMedium)
                        Button(onClick = onLoadPage) { Text("重試") }
                    }
                }
            }

            is ProductPageLoadState.Success -> {
                val page = loadState.page
                // Multi-View-Type LazyColumn (RecyclerView Multi-ViewHolder equivalent)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag("product_article_multitype_list"),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // ViewType 1: Header (Cover + Title + Price Tag + Meta + Bookmark Action)
                    item(key = "article_header", contentType = "header") {
                        ProductArticleHeaderViewHolder(
                            page = page,
                            onBookmark = { onBookmarkPage(page) },
                            onZoomCover = { url -> zoomedImage = url to page.title },
                        )
                    }

                    // ViewType 2..7: Ordered Multi-Type Article Blocks
                    items(
                        items = page.blocks,
                        key = { it.id },
                        contentType = { it.viewType },
                    ) { block ->
                        when (block) {
                            is ArticleBlock.Heading -> HeadingBlockViewHolder(block)
                            is ArticleBlock.Image -> ImageBlockViewHolder(
                                block = block,
                                onClickZoom = { zoomedImage = block.imageUrl to block.caption },
                            )
                            is ArticleBlock.Paragraph -> ParagraphBlockViewHolder(block)
                            is ArticleBlock.BulletList -> BulletListBlockViewHolder(block)
                            is ArticleBlock.SpecTable -> SpecTableBlockViewHolder(block)
                            is ArticleBlock.Quote -> QuoteBlockViewHolder(block)
                        }
                    }

                    // ViewType 8: Footer Actions (Share + Open Original Page)
                    item(key = "article_footer", contentType = "footer") {
                        ProductArticleFooterViewHolder(
                            page = page,
                            onOpenBrowserFallback = { showInlineBrowser = true },
                        )
                    }
                }
            }
        }
    }

    zoomedImage?.let { (imgUrl, caption) ->
        ArticleZoomDialog(
            imageUrl = imgUrl,
            caption = caption,
            onDismiss = { zoomedImage = null },
        )
    }
}

@Composable
private fun ProductArticleHeaderViewHolder(
    page: ParsedProductPage,
    onBookmark: () -> Unit,
    onZoomCover: (String) -> Unit,
) {
    val semantic = LocalDealSemanticColors.current
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!page.coverImageUrl.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onZoomCover(page.coverImageUrl) },
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(page.coverImageUrl)
                            .crossfade(true)
                            .build(),
                        placeholder = painterResource(R.drawable.img_deal_placeholder),
                        error = painterResource(R.drawable.img_deal_placeholder),
                        contentDescription = page.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Price strip
                if (page.salePrice != null || page.discountAmount != null || page.originalPrice != null) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (page.salePrice != null) {
                            Text(
                                text = "NT$${formatNumber(page.salePrice)}",
                                style = PriceTextStyleLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (page.originalPrice != null && page.originalPrice != page.salePrice) {
                            Text(
                                text = "原價 $${formatNumber(page.originalPrice)}",
                                style = CodeTextStyle.copy(textDecoration = TextDecoration.LineThrough),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                        if (page.discountAmount != null) {
                            Surface(
                                color = semantic.discountTag,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.padding(bottom = 2.dp),
                            ) {
                                Text(
                                    text = "現折 $${formatNumber(page.discountAmount)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = semantic.onDiscountTag,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Store / Date / Code meta chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = page.storeName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!page.itemCode.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Tag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "#${page.itemCode}",
                                style = CodeTextStyle,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }

                if (page.dateRangeText.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = page.dateRangeText,
                            style = CodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Button(
                    onClick = onBookmark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("product_article_bookmark_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("收藏此單品至我的收藏提醒")
                }
            }
        }
    }
}

@Composable
private fun HeadingBlockViewHolder(block: ArticleBlock.Heading) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = block.text,
            style = if (block.level <= 2) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun ImageBlockViewHolder(
    block: ArticleBlock.Image,
    onClickZoom: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClickZoom),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(block.imageUrl)
                        .crossfade(true)
                        .build(),
                    placeholder = painterResource(R.drawable.img_deal_placeholder),
                    error = painterResource(R.drawable.img_deal_placeholder),
                    contentDescription = block.caption ?: "商品實拍照片",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.ZoomIn,
                            contentDescription = "放大圖片",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (!block.caption.isNullOrBlank()) {
                Text(
                    text = block.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ParagraphBlockViewHolder(block: ArticleBlock.Paragraph) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = block.text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun BulletListBlockViewHolder(block: ArticleBlock.BulletList) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            block.items.forEach { bullet ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = bullet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpecTableBlockViewHolder(block: ArticleBlock.SpecTable) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            block.rows.forEachIndexed { rowIdx, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (rowIdx == 0) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else if (rowIdx % 2 == 1) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { cell ->
                        Text(
                            text = cell,
                            style = if (rowIdx == 0) {
                                MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (rowIdx < block.rows.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun QuoteBlockViewHolder(block: ArticleBlock.Quote) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.FormatQuote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = block.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
private fun ProductArticleFooterViewHolder(
    page: ParsedProductPage,
    onOpenBrowserFallback: () -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "${page.title}\n${page.url}")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "分享商品圖文"))
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("分享")
            }

            OutlinedButton(
                onClick = {
                    sanitizeHttpUrl(page.url)?.let { safe ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("原網頁")
            }
        }

        OutlinedButton(
            onClick = onOpenBrowserFallback,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
        ) {
            Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("內容不完整？用內建瀏覽器重新擷取此頁")
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InlineWebViewHtmlCapture(
    targetUrl: String,
    actionLabel: String,
    onCaptureHtml: (rawEvalResult: String?, currentUrl: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentUrl by remember(targetUrl) { mutableStateOf(targetUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(modifier = modifier.navigationBarsPadding()) {
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) currentUrl = url
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val next = request?.url?.toString() ?: return false
                            return !(next.startsWith("https://") || next.startsWith("http://"))
                        }
                    }
                    loadUrl(targetUrl)
                    webViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Button(
                onClick = {
                    val view = webViewRef ?: return@Button
                    view.evaluateJavascript(WebViewExtractScript.CAPTURE_DOCUMENT_HTML_JS) { rawHtml ->
                        onCaptureHtml(rawHtml, currentUrl)
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(50.dp)
                    .testTag("inline_webview_capture_button"),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ArticleZoomDialog(
    imageUrl: String,
    caption: String?,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = caption ?: "圖片預覽",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp)),
                )
                if (!caption.isNullOrBlank()) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "關閉圖片預覽",
                    tint = Color.White,
                )
            }
        }
    }
}
