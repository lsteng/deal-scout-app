package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.theme.CodeTextStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ImageViewerRequest(
    val images: List<String>,
    val initialIndex: Int = 0,
    val title: String = "",
)

enum class ViewerImageLoadState {
    LOADING,
    SUCCESS,
    FAILED,
}

/**
 * Full-screen dark-scrim lightbox image viewer supporting:
 * - Pinch-to-zoom (1x..4x) and bounded drag-to-pan when zoomed
 * - Double-tap to zoom in (2.5x around tap point) or reset smoothly to 1x
 * - HorizontalPager swiping across multiple gallery photos with page indicator (e.g. 1 / 3)
 * - Automatic pager lock while zoomed in so panning does not accidentally switch pages
 * - Close button (48dp+) and hardware/gesture Back key dismissal
 * - Graceful error state with retry (never renders an empty black dead-end)
 */
@Composable
fun FullScreenImageViewerDialog(
    images: List<String>,
    initialIndex: Int = 0,
    title: String = "",
    onDismiss: () -> Unit,
) {
    val validImages = remember(images) {
        images.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    if (validImages.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val safeInitialIndex = initialIndex.coerceIn(0, validImages.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitialIndex,
        pageCount = { validImages.size },
    )
    var activeScale by remember { mutableFloatStateOf(1f) }
    var resetSignal by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        activeScale = 1f
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        BackHandler(onBack = onDismiss)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("fullscreen_image_viewer"),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeScale <= 1.02f,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("image_viewer_pager"),
            ) { page ->
                ZoomableGalleryImage(
                    imageUrl = validImages[page],
                    contentDescription = if (title.isNotBlank()) {
                        "$title (${page + 1}/${validImages.size})"
                    } else {
                        "${stringResource(R.string.detail_gallery)} ${page + 1}/${validImages.size}"
                    },
                    isCurrentPage = pagerState.currentPage == page,
                    resetSignal = resetSignal,
                    onScaleChanged = { newScale ->
                        if (pagerState.currentPage == page) {
                            activeScale = newScale
                        }
                    },
                )
            }

            // Top floating bar: Page indicator + Zoom indicator + Close button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            1f to Color.Transparent,
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (validImages.size > 1) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("image_viewer_page_indicator"),
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${validImages.size}",
                                    style = CodeTextStyle.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }

                        if (activeScale > 1.05f) {
                            val zoomLabel = "${((activeScale * 10f).roundToInt() / 10f)}x"
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp),
                                onClick = { resetSignal++ },
                                modifier = Modifier.testTag("image_viewer_zoom_reset"),
                            ) {
                                Text(
                                    text = "$zoomLabel · 還原",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.64f),
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("image_viewer_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_close_viewer),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }

            // Bottom floating bar: Dots + Title + Gesture hint
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.78f),
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (validImages.size in 2..12) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(validImages.size) { index ->
                                val selected = index == pagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .size(if (selected) 8.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) Color.White else Color.White.copy(alpha = 0.4f)
                                        )
                                )
                            }
                        }
                    }

                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Text(
                        text = stringResource(
                            if (validImages.size > 1) R.string.viewer_hint_gallery else R.string.viewer_hint_single
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableGalleryImage(
    imageUrl: String,
    contentDescription: String,
    isCurrentPage: Boolean,
    resetSignal: Int,
    onScaleChanged: (Float) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var retryCount by remember(imageUrl) { mutableIntStateOf(0) }
    var loadState by remember(imageUrl, retryCount) { mutableStateOf(ViewerImageLoadState.LOADING) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val scaleAnim = remember(imageUrl) { Animatable(1f) }
    val offsetXAnim = remember(imageUrl) { Animatable(0f) }
    val offsetYAnim = remember(imageUrl) { Animatable(0f) }

    fun clampOffset(x: Float, y: Float, scale: Float, size: IntSize): Offset {
        if (scale <= 1.01f || size.width <= 0 || size.height <= 0) return Offset.Zero
        val maxX = ((size.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((size.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(x.coerceIn(-maxX, maxX), y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(scaleAnim.value, isCurrentPage) {
        if (isCurrentPage) {
            onScaleChanged(scaleAnim.value)
        }
    }

    // Reset zoom cleanly when user swipes away from this page
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && scaleAnim.value != 1f) {
            scaleAnim.snapTo(1f)
            offsetXAnim.snapTo(0f)
            offsetYAnim.snapTo(0f)
        }
    }

    // Reset zoom smoothly when user taps the "還原" pill
    LaunchedEffect(resetSignal) {
        if (resetSignal > 0 && isCurrentPage && scaleAnim.value > 1.01f) {
            launch { scaleAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
            launch { offsetXAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
            launch { offsetYAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(imageUrl, loadState) {
                if (loadState != ViewerImageLoadState.SUCCESS) return@pointerInput
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        scope.launch {
                            if (scaleAnim.value > 1.05f) {
                                launch { scaleAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { offsetXAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { offsetYAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                            } else {
                                val targetScale = 2.5f
                                val centerX = containerSize.width / 2f
                                val centerY = containerSize.height / 2f
                                val rawX = (centerX - tapOffset.x) * (targetScale - 1f)
                                val rawY = (centerY - tapOffset.y) * (targetScale - 1f)
                                val clamped = clampOffset(rawX, rawY, targetScale, containerSize)
                                launch { scaleAnim.animateTo(targetScale, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { offsetXAnim.animateTo(clamped.x, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { offsetYAnim.animateTo(clamped.y, spring(stiffness = Spring.StiffnessMediumLow)) }
                            }
                        }
                    }
                )
            }
            .pointerInput(imageUrl, loadState) {
                if (loadState != ViewerImageLoadState.SUCCESS) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var panAccum = Offset.Zero
                    var isDragging = false
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val pressedCount = event.changes.count { it.pressed }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val currentScale = scaleAnim.value

                            if (pressedCount >= 2) {
                                isDragging = true
                                val newScale = (currentScale * zoomChange).coerceIn(1f, 4f)
                                val rawX = if (newScale > 1.02f) offsetXAnim.value + panChange.x else 0f
                                val rawY = if (newScale > 1.02f) offsetYAnim.value + panChange.y else 0f
                                val clamped = clampOffset(rawX, rawY, newScale, containerSize)

                                scope.launch {
                                    scaleAnim.snapTo(newScale)
                                    offsetXAnim.snapTo(clamped.x)
                                    offsetYAnim.snapTo(clamped.y)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            } else if (currentScale > 1.02f) {
                                // Only engage single-finger pan after exceeding touchSlop so double-tap reset works cleanly
                                if (!isDragging) {
                                    panAccum += panChange
                                    if (panAccum.getDistance() > touchSlop) {
                                        isDragging = true
                                    }
                                }
                                if (isDragging && panChange != Offset.Zero) {
                                    val clamped = clampOffset(
                                        offsetXAnim.value + panChange.x,
                                        offsetYAnim.value + panChange.y,
                                        currentScale,
                                        containerSize,
                                    )
                                    scope.launch {
                                        offsetXAnim.snapTo(clamped.x)
                                        offsetYAnim.snapTo(clamped.y)
                                    }
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) change.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(imageUrl)
                .setParameter("retry", retryCount)
                .crossfade(true)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onLoading = { loadState = ViewerImageLoadState.LOADING },
            onSuccess = { loadState = ViewerImageLoadState.SUCCESS },
            onError = { loadState = ViewerImageLoadState.FAILED },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    translationX = offsetXAnim.value
                    translationY = offsetYAnim.value
                }
                .testTag("image_viewer_photo"),
        )

        if (loadState == ViewerImageLoadState.LOADING) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(40.dp),
            )
        } else if (loadState == ViewerImageLoadState.FAILED) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(32.dp)
                    .testTag("image_viewer_error_state"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    text = stringResource(R.string.viewer_image_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { retryCount++ },
                    modifier = Modifier.testTag("image_viewer_retry_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.viewer_retry_load),
                        color = Color.White,
                    )
                }
            }
        }
    }
}
