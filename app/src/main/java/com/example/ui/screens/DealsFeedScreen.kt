package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DealEntity
import com.example.ui.components.DealCard
import com.example.viewmodel.DealSortOrder
import com.example.viewmodel.DealUiState
import com.example.viewmodel.ExpiryFilter
import com.example.viewmodel.SourceFilter

@Composable
fun DealsFeedScreen(
    uiState: DealUiState,
    onRefresh: () -> Unit,
    onSelectExpiryFilter: (ExpiryFilter) -> Unit,
    onSelectSourceFilter: (SourceFilter) -> Unit,
    onSelectSortOrder: (DealSortOrder) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenDeal: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenReminder: (DealEntity) -> Unit,
    onOpenPhotoViewer: (images: List<String>, initialIndex: Int, title: String) -> Unit,
    onPhotoUnavailable: (String) -> Unit,
    onOpenWebCapture: () -> Unit,
    onOpenAddDeal: () -> Unit,
    onOpenExportWeekly: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showSortMenu by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 720.dp) 2 else 1

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("deals_feed_list"),
        ) {
            // 1. Editorial Hero Banner
            item(span = { GridItemSpan(maxLineSpan) }) {
                HeroBannerHeader(
                    uiState = uiState,
                    onRefresh = onRefresh,
                    onOpenWebCapture = onOpenWebCapture,
                    onOpenAddDeal = onOpenAddDeal,
                )
            }

            // 1b. Non-blocking live sync progress indicator
            if (uiState.syncState.isRefreshing) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SyncProgressCard(
                        progressText = uiState.syncState.progressText ?: "正在同步賣場最新商品…",
                        progressFraction = uiState.syncState.progressFraction,
                    )
                }
            }

            // 2. Prominent Expired vs Active Segmented Filter
            item(span = { GridItemSpan(maxLineSpan) }) {
                ExpirySegmentedControl(
                    selected = uiState.expiryFilter,
                    activeCount = uiState.activeCount,
                    expiredCount = uiState.expiredCount,
                    allCount = uiState.allDealsCount,
                    onSelect = onSelectExpiryFilter,
                )
            }

            // 3. Search Bar + Sort Button
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.testTag("clear_search_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = stringResource(R.string.action_clear_search),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("search_input"),
                    )

                    Box {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showSortMenu = true }
                                .testTag("sort_menu_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Sort,
                                    contentDescription = "排序方式",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                        ) {
                            DealSortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = order.label,
                                            fontWeight = if (order == uiState.sortOrder) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            color = if (order == uiState.sortOrder) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    },
                                    onClick = {
                                        onSelectSortOrder(order)
                                        showSortMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 4. Source Filter Chips (Sightings vs Costco Deals vs Manual) + Export Weekly List
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val chips = listOf(
                            SourceFilter.ALL to stringResource(R.string.source_all),
                            SourceFilter.SIGHTINGS to stringResource(R.string.source_sightings),
                            SourceFilter.COSTCO to stringResource(R.string.source_costco),
                            SourceFilter.MANUAL to stringResource(R.string.source_manual),
                        )
                        chips.forEach { (filter, label) ->
                            FilterChip(
                                selected = uiState.sourceFilter == filter,
                                onClick = { onSelectSourceFilter(filter) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.testTag("source_chip_${filter.name.lowercase()}"),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onOpenExportWeekly,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("export_weekly_list_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_export_weekly),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }

            // 5. Sync / Browser-Fallback Guidance Banner when headless HTTP is challenged
            if (uiState.syncState.needsBrowserFallback && !uiState.syncState.statusMessage.isNullOrBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SyncFallbackBanner(
                        message = uiState.syncState.statusMessage,
                        onOpenWebCapture = onOpenWebCapture,
                        onOpenAddDeal = onOpenAddDeal,
                    )
                }
            }

            // 6. Deal Cards or Empty States
            if (uiState.filteredDeals.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (uiState.allDealsCount == 0) {
                        EmptyInitialDealsCard(
                            isRefreshing = uiState.syncState.isRefreshing,
                            onRefresh = onRefresh,
                            onOpenWebCapture = onOpenWebCapture,
                            onOpenAddDeal = onOpenAddDeal,
                        )
                    } else {
                        EmptyFilteredCard(
                            expiryFilter = uiState.expiryFilter,
                            onSwitchToAll = {
                                onSelectExpiryFilter(ExpiryFilter.ALL)
                                onSelectSourceFilter(SourceFilter.ALL)
                                onSearchQueryChange("")
                            },
                        )
                    }
                }
            } else {
                items(
                    items = uiState.filteredDeals,
                    key = { it.id },
                ) { deal ->
                    DealCard(
                        deal = deal,
                        onClick = { onOpenDeal(deal.id) },
                        onToggleFavorite = { onToggleFavorite(deal.id) },
                        onOpenReminder = { onOpenReminder(deal) },
                        onPhotoClick = onOpenPhotoViewer,
                        onPhotoUnavailable = onPhotoUnavailable,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroBannerHeader(
    uiState: DealUiState,
    onRefresh: () -> Unit,
    onOpenWebCapture: () -> Unit,
    onOpenAddDeal: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondary,
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(R.drawable.img_warehouse_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color(0xE8142748),
                            0.62f to Color(0xC91B3A6B),
                            1f to Color(0x998C1222),
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Surface(
                            color = Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "DAYBUY.TW · 賣場目擊 & 好市多",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                        Text(
                            text = (if (uiState.syncState.isRefreshing) uiState.syncState.progressText else uiState.syncState.statusMessage)
                                ?.take(42)
                                ?: stringResource(R.string.hero_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                        )
                    }

                    // Refresh button (48dp target)
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.2f),
                    ) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !uiState.syncState.isRefreshing,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("refresh_deals_button"),
                        ) {
                            if (uiState.syncState.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.action_refresh),
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }

                // Bottom quick actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenWebCapture)
                            .testTag("hero_web_capture_button"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_web_capture),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }

                    Surface(
                        color = Color.White.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenAddDeal)
                            .testTag("hero_add_deal_button"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.action_add_deal),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExpirySegmentedControl(
    selected: ExpiryFilter,
    activeCount: Int,
    expiredCount: Int,
    allCount: Int,
    onSelect: (ExpiryFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        Triple(ExpiryFilter.ACTIVE, "未過期 ($activeCount)", "filter_expiry_active"),
        Triple(ExpiryFilter.EXPIRED, "已過期 ($expiredCount)", "filter_expiry_expired"),
        Triple(ExpiryFilter.ALL, "全部 ($allCount)", "filter_expiry_all"),
    )

    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (filter, label, tag) ->
            SegmentedButton(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = if (filter == ExpiryFilter.EXPIRED) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    activeContentColor = if (filter == ExpiryFilter.EXPIRED) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                ),
                modifier = Modifier.testTag(tag),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SyncProgressCard(
    progressText: String,
    progressFraction: Float?,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_progress_card"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (progressFraction != null) {
                    Text(
                        text = "${(progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (progressFraction != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}

@Composable
private fun SyncFallbackBanner(
    message: String,
    onOpenWebCapture: () -> Unit,
    onOpenAddDeal: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = Icons.Outlined.WifiOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onOpenWebCapture,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("banner_web_capture_button"),
                ) {
                    Text("開啟網頁擷取")
                }
                OutlinedButton(
                    onClick = onOpenAddDeal,
                    modifier = Modifier.testTag("banner_add_deal_button"),
                ) {
                    Text("手動新增 / 匯入")
                }
            }
        }
    }
}

@Composable
private fun EmptyInitialDealsCard(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenWebCapture: () -> Unit,
    onOpenAddDeal: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.img_deal_placeholder),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(150.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (isRefreshing) "正在從 daybuy.tw 讀取賣場情報…" else stringResource(R.string.empty_deals_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.empty_deals_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onOpenWebCapture,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("empty_web_capture_button"),
                ) {
                    Text("網頁擷取")
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("empty_retry_button"),
                ) {
                    Text(stringResource(R.string.action_refresh))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenAddDeal,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("empty_add_deal_button"),
            ) {
                Text("新增賣場目擊情報 / 貼上文章連結")
            }
        }
    }
}

@Composable
private fun EmptyFilteredCard(
    expiryFilter: ExpiryFilter,
    onSwitchToAll: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(
                text = when (expiryFilter) {
                    ExpiryFilter.ACTIVE -> "目前沒有未過期的優惠商品"
                    ExpiryFilter.EXPIRED -> "目前沒有已過期的優惠商品"
                    ExpiryFilter.ALL -> stringResource(R.string.empty_filter_title)
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.empty_filter_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = onSwitchToAll,
                modifier = Modifier.testTag("reset_filters_button"),
            ) {
                Text("顯示全部優惠情報")
            }
        }
    }
}
