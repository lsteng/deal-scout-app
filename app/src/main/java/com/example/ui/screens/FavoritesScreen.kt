package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DealEntity
import com.example.ui.components.DealCard
import com.example.viewmodel.DealUiState
import com.example.viewmodel.ExpiryFilter

@Composable
fun FavoritesScreen(
    uiState: DealUiState,
    onSelectExpiryFilter: (ExpiryFilter) -> Unit,
    onOpenDeal: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenReminder: (DealEntity) -> Unit,
    onOpenPhotoViewer: (images: List<String>, initialIndex: Int, title: String) -> Unit,
    onPhotoUnavailable: (String) -> Unit,
    onGoToFeed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 720.dp) 2 else 1

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("favorites_list"),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.nav_favorites),
                        style = MaterialTheme.typography.headlineMedium,
                    )

                    // Stats Summary Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SummaryStatTile(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            label = "已收藏優惠",
                            value = "${uiState.favoriteCount} 件",
                            modifier = Modifier.weight(1f),
                        )
                        SummaryStatTile(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            label = "已排程提醒",
                            value = "${uiState.scheduledReminderCount} 筆",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    ExpirySegmentedControl(
                        selected = uiState.favoriteExpiryFilter,
                        activeCount = uiState.activeFavoriteCount,
                        expiredCount = uiState.expiredFavoriteCount,
                        allCount = uiState.favoriteCount,
                        onSelect = onSelectExpiryFilter,
                    )
                }
            }

            if (uiState.filteredFavorites.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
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
                                painter = painterResource(R.drawable.img_empty_bookmarks),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = if (uiState.favoriteCount == 0) {
                                    stringResource(R.string.empty_favorites_title)
                                } else {
                                    "此分類下尚無收藏商品"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.empty_favorites_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = onGoToFeed,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("favorites_go_to_feed_button"),
                            ) {
                                Text("前往瀏覽賣場優惠")
                            }
                        }
                    }
                }
            } else {
                items(
                    items = uiState.filteredFavorites,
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
private fun SummaryStatTile(
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            icon()
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
