package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.example.R
import com.example.data.DealEntity
import com.example.export.WeeklyDateWindow
import com.example.export.WeeklyDealExporter
import com.example.export.WeeklyExportFormat
import com.example.export.WeeklyExportPayload
import com.example.ui.components.AddDealBottomSheet
import com.example.ui.components.FullScreenImageViewerDialog
import com.example.ui.components.ImageViewerRequest
import com.example.ui.components.ReminderBottomSheet
import com.example.ui.screens.DealDetailScreen
import com.example.ui.screens.DealsFeedScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.ProductArticleScreen
import com.example.ui.screens.WebCaptureScreen
import com.example.viewmodel.DealViewModel

const val ROUTE_DEALS = "deals"
const val ROUTE_FAVORITES = "favorites"
const val ROUTE_BROWSER = "browser"
const val ROUTE_DETAIL = "detail/{dealId}"
const val ROUTE_PRODUCT_ARTICLE = "product_article?url={url}&title={title}"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = ROUTE_DEALS,
        labelRes = R.string.nav_deals,
        selectedIcon = Icons.Filled.LocalOffer,
        unselectedIcon = Icons.Outlined.LocalOffer,
        tag = "nav_deals",
    ),
    TopLevelDestination(
        route = ROUTE_FAVORITES,
        labelRes = R.string.nav_favorites,
        selectedIcon = Icons.Filled.Favorite,
        unselectedIcon = Icons.Outlined.FavoriteBorder,
        tag = "nav_favorites",
    ),
    TopLevelDestination(
        route = ROUTE_BROWSER,
        labelRes = R.string.nav_browser,
        selectedIcon = Icons.Filled.Language,
        unselectedIcon = Icons.Outlined.Language,
        tag = "nav_browser",
    ),
)

@Composable
fun DealScoutApp(
    viewModel: DealViewModel,
    initialDealId: String? = null,
    onConsumeInitialDealId: () -> Unit = {},
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val inFlightOcrDealIds by viewModel.inFlightOcrDealIds.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var reminderTargetDeal by remember { mutableStateOf<DealEntity?>(null) }
    var showAddDealSheet by remember { mutableStateOf(false) }
    var imageViewerRequest by remember { mutableStateOf<ImageViewerRequest?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportDialogCount by remember { mutableStateOf(0) }
    var exportDialogWindow by remember { mutableStateOf<WeeklyDateWindow?>(null) }
    var pendingSavePayload by remember { mutableStateOf<WeeklyExportPayload?>(null) }

    val writePayloadToUri: (Uri?) -> Unit = { uri ->
        val payload = pendingSavePayload
        pendingSavePayload = null
        if (uri != null && payload != null) {
            val saved = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.content.toByteArray(Charsets.UTF_8))
                    stream.flush()
                } ?: error("Cannot open output stream")
            }.isSuccess
            viewModel.emitMessage(
                if (saved) {
                    context.getString(R.string.export_save_success, payload.fileName)
                } else {
                    context.getString(R.string.export_save_failed)
                }
            )
        }
    }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(WeeklyExportFormat.JSON.mimeType),
        onResult = writePayloadToUri,
    )
    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(WeeklyExportFormat.MARKDOWN.mimeType),
        onResult = writePayloadToUri,
    )

    val sharePayload: (WeeklyExportPayload) -> Unit = { payload ->
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, payload.fileName)
            putExtra(Intent.EXTRA_TITLE, payload.fileName)
            putExtra(Intent.EXTRA_TEXT, payload.content)
        }
        val launched = runCatching {
            context.startActivity(
                Intent.createChooser(shareIntent, context.getString(R.string.export_dialog_title))
            )
        }.isSuccess
        if (!launched) {
            viewModel.emitMessage(context.getString(R.string.export_save_failed))
        }
    }

    val openExportWeekly: () -> Unit = {
        val (count, window) = viewModel.currentWeeklyCountAndWindow()
        if (count == 0) {
            viewModel.emitMessage(context.getString(R.string.export_empty_message, window.weekRangeDisplay))
        } else {
            exportDialogCount = count
            exportDialogWindow = window
            showExportDialog = true
        }
    }

    val openPhotoViewer: (List<String>, Int, String) -> Unit = { images, initialIndex, title ->
        val cleanImages = images.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanImages.isNotEmpty()) {
            imageViewerRequest = ImageViewerRequest(
                images = cleanImages,
                initialIndex = initialIndex.coerceIn(0, cleanImages.lastIndex),
                title = title,
            )
        }
    }
    val showPhotoUnavailableMessage: (String) -> Unit = { message ->
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(initialDealId) {
        if (!initialDealId.isNullOrBlank()) {
            navController.navigate("detail/$initialDealId")
            onConsumeInitialDealId()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isTopLevel = currentRoute in setOf(ROUTE_DEALS, ROUTE_FAVORITES, ROUTE_BROWSER)

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail && isTopLevel) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    topLevelDestinations.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = {
                                NavIconWithBadge(
                                    dest = dest,
                                    selected = selected,
                                    favoriteCount = uiState.favoriteCount,
                                )
                            },
                            label = { Text(stringResource(dest.labelRes)) },
                            modifier = Modifier.testTag(dest.tag),
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                floatingActionButton = {
                    if (currentRoute == ROUTE_DEALS) {
                        FloatingActionButton(
                            onClick = { showAddDealSheet = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("fab_add_deal"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.action_add_deal),
                            )
                        }
                    }
                },
                bottomBar = {
                    if (!useNavRail && isTopLevel) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            topLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        NavIconWithBadge(
                                            dest = dest,
                                            selected = selected,
                                            favoriteCount = uiState.favoriteCount,
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag(dest.tag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_DEALS,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    composable(ROUTE_DEALS) {
                        DealsFeedScreen(
                            uiState = uiState,
                            onRefresh = { viewModel.refreshFromDayBuy() },
                            onSelectExpiryFilter = viewModel::setExpiryFilter,
                            onSelectSourceFilter = viewModel::setSourceFilter,
                            onSelectSortOrder = viewModel::setSortOrder,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onOpenDeal = { dealId -> navController.navigate("detail/$dealId") },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onOpenReminder = { deal -> reminderTargetDeal = deal },
                            onOpenPhotoViewer = openPhotoViewer,
                            onPhotoUnavailable = showPhotoUnavailableMessage,
                            onOpenWebCapture = { navigateTopLevel(ROUTE_BROWSER) },
                            onOpenAddDeal = { showAddDealSheet = true },
                            onOpenExportWeekly = openExportWeekly,
                        )
                    }

                    composable(ROUTE_FAVORITES) {
                        FavoritesScreen(
                            uiState = uiState,
                            onSelectExpiryFilter = viewModel::setFavoriteExpiryFilter,
                            onOpenDeal = { dealId -> navController.navigate("detail/$dealId") },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onOpenReminder = { deal -> reminderTargetDeal = deal },
                            onOpenPhotoViewer = openPhotoViewer,
                            onPhotoUnavailable = showPhotoUnavailableMessage,
                            onGoToFeed = { navigateTopLevel(ROUTE_DEALS) },
                        )
                    }

                    composable(ROUTE_BROWSER) {
                        WebCaptureScreen(
                            onExtractJson = { rawJson, pageUrl, onDone ->
                                viewModel.importFromWebViewJson(rawJson, pageUrl, onDone)
                            },
                            onCapturedNavigateToFeed = { navigateTopLevel(ROUTE_DEALS) },
                        )
                    }

                    composable(
                        route = ROUTE_DETAIL,
                        arguments = listOf(navArgument("dealId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val dealId = backStackEntry.arguments?.getString("dealId").orEmpty()
                        val dealFlow = remember(dealId) { viewModel.observeDeal(dealId) }
                        val deal by dealFlow.collectAsStateWithLifecycle(initialValue = null)
                        val isEnriching by viewModel.isEnrichingDeal.collectAsStateWithLifecycle()
                        val relatedDeals = remember(uiState.allDeals, dealId, deal?.category) {
                            uiState.allDeals
                                .filter { it.id != dealId }
                                .sortedWith(
                                    compareBy<DealEntity> { it.isExpired() }
                                        .thenByDescending { it.category == deal?.category }
                                        .thenByDescending { it.publishedAtMillis }
                                )
                                .take(8)
                        }

                        DealDetailScreen(
                            deal = deal,
                            relatedDeals = relatedDeals,
                            isEnriching = isEnriching,
                            onBack = { navController.popBackStack() },
                            onEnrichDetail = { force -> viewModel.enrichDealDetail(dealId, force) },
                            onCaptureFromWebViewHtml = { rawHtml, pageUrl ->
                                viewModel.enrichDealFromWebViewHtml(dealId, rawHtml, pageUrl)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(dealId) },
                            onToggleOtherFavorite = viewModel::toggleFavorite,
                            onOpenOtherDeal = { targetId -> navController.navigate("detail/$targetId") },
                            onOpenProductArticle = { targetUrl, targetTitle ->
                                val encodedUrl = Uri.encode(targetUrl)
                                val encodedTitle = Uri.encode(targetTitle)
                                navController.navigate("product_article?url=$encodedUrl&title=$encodedTitle")
                            },
                            onOpenReminder = { target -> reminderTargetDeal = target },
                            onSaveNote = { note -> viewModel.updateReminderNote(dealId, note) },
                            onAddProductItem = { name, sale, orig, disc, code, img, detailUrl, desc ->
                                viewModel.addProductItem(dealId, name, sale, orig, disc, code, img, detailUrl, desc)
                            },
                            onRemoveProductItem = { itemId ->
                                viewModel.removeProductItem(dealId, itemId)
                            },
                            onDeleteDeal = { viewModel.deleteDeal(dealId) },
                            onOpenPhotoViewer = openPhotoViewer,
                            onPhotoUnavailable = showPhotoUnavailableMessage,
                            onEnsurePriceTagOcr = { viewModel.ensureDealPriceTagOcr(dealId) },
                            onRetryPriceTagOcr = { viewModel.retryDealPriceTagOcr(dealId) },
                            isOcrRunning = dealId in inFlightOcrDealIds,
                        )
                    }

                    composable(
                        route = ROUTE_PRODUCT_ARTICLE,
                        arguments = listOf(
                            navArgument("url") {
                                type = NavType.StringType
                                defaultValue = ""
                            },
                            navArgument("title") {
                                type = NavType.StringType
                                defaultValue = ""
                            },
                        ),
                    ) { backStackEntry ->
                        val url = backStackEntry.arguments?.getString("url").orEmpty()
                        val title = backStackEntry.arguments?.getString("title").orEmpty()
                        val productPageState by viewModel.productPageState.collectAsStateWithLifecycle()

                        ProductArticleScreen(
                            productUrl = url,
                            fallbackTitle = title,
                            loadState = productPageState,
                            onLoadPage = { viewModel.loadProductArticle(url, title) },
                            onParseRenderedHtml = { rawHtml, currentUrl ->
                                viewModel.parseProductArticleFromWebViewHtml(rawHtml, currentUrl, title)
                            },
                            onBookmarkPage = { page -> viewModel.bookmarkProductPage(page) },
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }

    reminderTargetDeal?.let { target ->
        ReminderBottomSheet(
            deal = target,
            onDismiss = { reminderTargetDeal = null },
            onSchedule = { triggerAtMillis, label ->
                viewModel.scheduleReminder(target.id, triggerAtMillis, label)
            },
            onCancelReminder = { viewModel.cancelReminder(target.id) },
            onSendTestNotification = { viewModel.sendTestNotification(target) },
        )
    }

    if (showAddDealSheet) {
        AddDealBottomSheet(
            isImportingUrl = uiState.syncState.isImportingUrl,
            onDismiss = { showAddDealSheet = false },
            onImportUrl = { url ->
                viewModel.importSingleUrl(url) { imported ->
                    if (imported != null) {
                        showAddDealSheet = false
                        navController.navigate("detail/${imported.id}")
                    }
                }
            },
            onSaveManual = { title, sale, original, discount, code, store, endDate, imgUrl, desc, category ->
                viewModel.addManualDeal(
                    title = title,
                    salePrice = sale,
                    originalPrice = original,
                    discountAmount = discount,
                    itemCode = code,
                    storeName = store,
                    endDateIso = endDate,
                    imageUrl = imgUrl,
                    description = desc,
                    category = category,
                )
            },
        )
    }

    imageViewerRequest?.let { request ->
        FullScreenImageViewerDialog(
            images = request.images,
            initialIndex = request.initialIndex,
            title = request.title,
            onDismiss = { imageViewerRequest = null },
        )
    }

    if (showExportDialog) {
        val window = exportDialogWindow ?: WeeklyDealExporter.currentTaipeiWeekWindow()
        WeeklyExportDialog(
            window = window,
            itemCount = exportDialogCount,
            onDismiss = { showExportDialog = false },
            onSaveFile = { format ->
                val payload = viewModel.buildWeeklyExport(format)
                showExportDialog = false
                if (payload == null) {
                    viewModel.emitMessage(
                        context.getString(R.string.export_empty_message, window.weekRangeDisplay)
                    )
                } else {
                    pendingSavePayload = payload
                    when (format) {
                        WeeklyExportFormat.JSON -> saveJsonLauncher.launch(payload.fileName)
                        WeeklyExportFormat.MARKDOWN -> saveMarkdownLauncher.launch(payload.fileName)
                    }
                }
            },
            onShare = { format ->
                val payload = viewModel.buildWeeklyExport(format)
                showExportDialog = false
                if (payload == null) {
                    viewModel.emitMessage(
                        context.getString(R.string.export_empty_message, window.weekRangeDisplay)
                    )
                } else {
                    sharePayload(payload)
                }
            },
        )
    }
}

@Composable
private fun WeeklyExportDialog(
    window: WeeklyDateWindow,
    itemCount: Int,
    onDismiss: () -> Unit,
    onSaveFile: (WeeklyExportFormat) -> Unit,
    onShare: (WeeklyExportFormat) -> Unit,
) {
    var selectedFormat by remember { mutableStateOf(WeeklyExportFormat.JSON) }
    val previewFileName = WeeklyDealExporter.buildFileName(window, selectedFormat)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "本週（${window.weekRangeDisplay}，Asia/Taipei）共 $itemCount 件商品",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.export_format_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WeeklyExportFormat.entries.forEach { format ->
                        FilterChip(
                            selected = selectedFormat == format,
                            onClick = { selectedFormat = format },
                            label = { Text(format.label) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_format_${format.extension}"),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "檔名：$previewFileName",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "欄位：商品名、貨號、OCR 價格、期限、備註",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { onShare(selectedFormat) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("export_share_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.export_action_share))
                }
                Button(
                    onClick = { onSaveFile(selectedFormat) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("export_save_file_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.export_action_save_file))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("export_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun NavIconWithBadge(
    dest: TopLevelDestination,
    selected: Boolean,
    favoriteCount: Int,
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.route == ROUTE_FAVORITES && favoriteCount > 0) {
        BadgedBox(
            badge = {
                Badge { Text(text = if (favoriteCount > 99) "99+" else "$favoriteCount") }
            }
        ) {
            Icon(imageVector = icon, contentDescription = null)
        }
    } else {
        Icon(imageVector = icon, contentDescription = null)
    }
}
