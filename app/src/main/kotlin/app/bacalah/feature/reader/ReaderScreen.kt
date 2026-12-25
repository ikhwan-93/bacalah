package app.bacalah.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.format.Labels
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.ui.components.GlassSurface
import app.bacalah.ui.components.SkeletonBox
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
    container: AppContainer,
    mangaId: MangaId,
    chapterId: ChapterId,
    initialPage: Int,
    onBack: () -> Unit,
) {
    val model: ReaderViewModel = viewModel(
        key = "${mangaId.value}/${chapterId.value}",
        factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    mangaId = mangaId,
                    chapterId = chapterId,
                    initialPage = initialPage,
                    reader = container.reader,
                    manga = container.manga,
                    progress = container.progress,
                    settings = container.settings,
                )
            }
        },
    )
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current

    // Sticky immersive mode: hide system bars while reading and restore them on exit; keep screen awake.
    val activity = remember(context) { context.findHostActivity() }
    val view = LocalView.current
    DisposableEffect(activity, view) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.let { c ->
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val leaveReader: () -> Unit = {
        model.saveProgress(model.state.value.currentPage)
        onBack()
    }

    BackHandler {
        leaveReader()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        model.saveProgress(model.state.value.currentPage)
    }
    DisposableEffect(Unit) {
        onDispose {
            model.saveProgress(model.state.value.currentPage)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950),
    ) {
        when {
            state.loading -> ChapterLoadingContent()

            state.error != null && state.pageCount == 0 -> MessageContent(
                title = "Couldn’t open chapter",
                message = state.error.orEmpty(),
                primaryLabel = "Retry",
                onPrimary = { model.retry() },
                onBack = leaveReader,
            )

            state.chapterUnavailable || state.isExternal -> {
                val mangaDexUrl = state.externalUrl
                    ?: "https://mangadex.org/title/${mangaId.value}"
                val titleText = if (state.chapterUnavailable) {
                    "Chapter unavailable"
                } else {
                    "Read on MangaDex"
                }
                val explanation = when {
                    state.chapterUnavailable && state.externalUrl == null ->
                        "This chapter is no longer available to read."
                    state.chapterUnavailable ->
                        "This chapter is unavailable in the app. It may be available on MangaDex."
                    else ->
                        "This chapter is hosted externally and isn't available to read inside Bacalah."
                }
                MessageContent(
                    title = titleText,
                    message = explanation,
                    primaryLabel = "Open on MangaDex",
                    onPrimary = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mangaDexUrl)))
                        } catch (_: Exception) {
                            // No browser available.
                        }
                    },
                    onBack = leaveReader,
                )
            }

            state.pageCount > 0 && state.chapter != null -> ReaderContent(
                state = state,
                model = model,
                reducedMotion = reducedMotion,
                onExit = leaveReader,
            )

            else -> MessageContent(
                title = "Chapter unavailable",
                message = "This chapter has no readable pages.",
                primaryLabel = null,
                onPrimary = {},
                onBack = leaveReader,
            )
        }
    }
}

@Composable
private fun ChapterLoadingContent() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            SkeletonBox(
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(360.dp),
                radius = 8.dp,
            )
            CircularProgressIndicator(
                color = BacalahColors.Ember,
                strokeWidth = 2.dp,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun MessageContent(
    title: String?,
    message: String,
    primaryLabel: String?,
    onPrimary: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = BacalahColors.TextPrimary,
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = BacalahColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (primaryLabel != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onPrimary,
                    shape = CircleShape,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BacalahColors.Ember,
                        contentColor = BacalahColors.OnEmber,
                    ),
                ) {
                    Text(text = primaryLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
            Button(
                onClick = onBack,
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BacalahColors.Ink800,
                    contentColor = BacalahColors.TextPrimary,
                ),
            ) {
                Text(text = "Back", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private data class ReaderPaneSnapshot(
    val chapter: Chapter,
    val pageCount: Int,
    val pagePaths: Map<Int, String>,
    val failedPages: Set<Int>,
    val nextChapter: Chapter?,
)

@Composable
private fun ReaderContent(
    state: ReaderUiState,
    model: ReaderViewModel,
    reducedMotion: Boolean,
    onExit: () -> Unit,
) {
    val pageCount = state.pageCount
    val direction = state.direction
    val chapter = state.chapter ?: return
    val scope = rememberCoroutineScope()

    // Keep the outgoing pane's pages and label intact during the 220ms chapter handoff animation:
    // state already points at the new chapter while AnimatedContent still renders the old chapter id.
    val paneSnapshots = remember { mutableMapOf<ChapterId, ReaderPaneSnapshot>() }
    paneSnapshots[chapter.id] = ReaderPaneSnapshot(chapter, pageCount, state.pagePaths, state.failedPages, state.nextChapter)
    if (paneSnapshots.size > 3) {
        paneSnapshots.keys.filter { it != chapter.id }.take(paneSnapshots.size - 3).forEach { paneSnapshots.remove(it) }
    }

    var goToPage by remember { mutableStateOf<(Int) -> Unit>({}) }
    var activePagerState by remember { mutableStateOf<androidx.compose.foundation.pager.PagerState?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                customActions = buildList {
                    if (state.currentPage < pageCount) {
                        add(CustomAccessibilityAction("Next page") { goToPage(state.currentPage + 1); true })
                    }
                    if (state.currentPage > 0) {
                        add(CustomAccessibilityAction("Previous page") { goToPage(state.currentPage - 1); true })
                    }
                }
            },
    ) {
        AnimatedContent(
            targetState = chapter.id,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val duration = 220
                if (reducedMotion) {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                } else {
                    val offsetSign = if (direction == ReadingDirection.RIGHT_TO_LEFT) -1 else 1
                    (slideInHorizontally(tween(duration, easing = EaseOut)) { full -> offsetSign * full } +
                        fadeIn(tween(duration, easing = EaseOut))) togetherWith
                        (slideOutHorizontally(tween(duration, easing = EaseOut)) { full -> -offsetSign * full } +
                            fadeOut(tween(duration, easing = EaseOut)))
                }
            },
            label = "chapterHandoff",
        ) { animatedChapterId ->
            key(animatedChapterId) {
                val isCurrentPane = animatedChapterId == chapter.id
                val savedSnapshot = if (isCurrentPane) null else paneSnapshots[animatedChapterId]
                val paneChapter = savedSnapshot?.chapter ?: chapter
                val panePageCount = savedSnapshot?.pageCount ?: pageCount
                val panePagePaths = savedSnapshot?.pagePaths ?: state.pagePaths
                val paneFailedPages = savedSnapshot?.failedPages ?: state.failedPages
                val paneNextChapter = savedSnapshot?.nextChapter ?: state.nextChapter
                val paneState = if (isCurrentPane) {
                    state
                } else {
                    state.copy(
                        chapter = paneChapter,
                        pageCount = panePageCount,
                        pagePaths = panePagePaths,
                        failedPages = paneFailedPages,
                        nextChapter = paneNextChapter,
                    )
                }
                val isVertical = direction == ReadingDirection.VERTICAL
                val targetPageCount = panePageCount.coerceAtLeast(1)
                val pagerState = rememberPagerState(
                    initialPage = state.currentPage.coerceIn(0, targetPageCount),
                    pageCount = { targetPageCount + 1 },
                )
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = state.currentPage.coerceIn(0, targetPageCount),
                )
                var sliderJob by remember { mutableStateOf<Job?>(null) }

                val localGoToPage: (Int) -> Unit = { target ->
                    val safeTarget = target.coerceIn(0, targetPageCount)
                    sliderJob?.cancel()
                    sliderJob = scope.launch {
                        if (isVertical) {
                            if (reducedMotion) listState.scrollToItem(safeTarget) else listState.animateScrollToItem(safeTarget)
                        } else {
                            if (reducedMotion || kotlin.math.abs(safeTarget - pagerState.currentPage) > 3) {
                                pagerState.scrollToPage(safeTarget)
                            } else {
                                pagerState.animateScrollToPage(safeTarget)
                            }
                        }
                    }
                }

                SideEffect {
                    if (animatedChapterId == chapter.id) {
                        goToPage = localGoToPage
                        activePagerState = pagerState
                    }
                }

                LaunchedEffect(pagerState, isVertical, direction == ReadingDirection.RIGHT_TO_LEFT) {
                    if (!isVertical) {
                        // Sync the newly active holder to the current page before collecting so switching
                        // from vertical (or flipping RTL/LTR reverseLayout) never restores a stale pager page.
                        val target = model.state.value.currentPage.coerceIn(0, targetPageCount)
                        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
                        snapshotFlow { pagerState.currentPage }
                            .distinctUntilChanged()
                            .collect { page -> model.onPageSettled(page) }
                    }
                }

                LaunchedEffect(listState, isVertical) {
                    if (isVertical) {
                        // Jump instantly to the current page and wait until LazyColumn has laid out that item
                        // before collecting centre-page changes, so stale index 0 is never emitted or persisted.
                        val target = model.state.value.currentPage.coerceIn(0, targetPageCount)
                        listState.scrollToItem(target)
                        snapshotFlow {
                            listState.layoutInfo.visibleItemsInfo.any { it.index == target }
                        }.filter { it }.first()
                        snapshotFlow {
                            val info = listState.layoutInfo
                            val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2
                            info.visibleItemsInfo
                                .firstOrNull { it.offset <= centre && it.offset + it.size >= centre }
                                ?.index ?: listState.firstVisibleItemIndex
                        }.distinctUntilChanged().collect { page -> model.onPageSettled(page) }
                    }
                }

                val onPageTap: (ReaderTap) -> Unit = { tap ->
                    val currentIndex = activePagerState?.currentPage ?: state.currentPage
                    when (tap) {
                        ReaderTap.Next -> goToPage(currentIndex + 1)
                        ReaderTap.Previous -> goToPage(currentIndex - 1)
                        ReaderTap.ToggleChrome -> model.toggleChrome()
                    }
                }

                if (isVertical) {
                    VerticalPages(
                        state = paneState,
                        model = model,
                        listState = listState,
                        onExit = onExit,
                        reducedMotion = reducedMotion,
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = direction == ReadingDirection.RIGHT_TO_LEFT,
                        userScrollEnabled = !state.zoomed,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { index ->
                        if (index == targetPageCount) {
                            EndCardPage(
                                chapter = paneChapter,
                                nextChapter = paneNextChapter,
                                nextChapterLookupFailed = state.nextChapterLookupFailed,
                                onRetryNextChapter = { model.retryNextChapterLookup() },
                                onNextChapter = { model.nextChapter() },
                                onBackToDetails = {
                                    model.saveProgress(model.state.value.currentPage)
                                    onExit()
                                },
                                reducedMotion = reducedMotion,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            ZoomablePageSlot(
                                index = index,
                                path = panePagePaths[index],
                                failed = index in paneFailedPages,
                                direction = direction,
                                reducedMotion = reducedMotion,
                                onLoadNeeded = { model.loadPageIfNeeded(index) },
                                onRetry = { model.retryPage(index) },
                                onTap = onPageTap,
                                onZoomChange = { zoomed -> model.setZoomed(zoomed) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        PageCounterPill(
            currentPage = state.currentPage,
            pageCount = pageCount,
            chapterKey = chapter.id,
            chromeVisible = state.chromeVisible,
            reducedMotion = reducedMotion,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        ChapterTitleToast(
            chapter = chapter,
            chapterKey = chapter.id,
            reducedMotion = reducedMotion,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        ReaderChrome(
            state = state,
            model = model,
            onBack = {
                model.saveProgress(model.state.value.currentPage)
                onExit()
            },
            onSliderChange = { value -> goToPage(value.roundToInt()) },
            reducedMotion = reducedMotion,
        )

        if (state.error != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        bottom = if (state.chromeVisible) 96.dp else 24.dp,
                    )
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BacalahColors.Ink900)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { model.retry() }) {
                    Text(
                        text = "Retry",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.Ember,
                    )
                }
                IconButton(onClick = { model.clearError() }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss error",
                        tint = BacalahColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePageSlot(
    index: Int,
    path: String?,
    failed: Boolean,
    direction: ReadingDirection,
    reducedMotion: Boolean,
    onLoadNeeded: () -> Unit,
    onRetry: () -> Unit,
    onTap: (ReaderTap) -> Unit,
    onZoomChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(index, path) {
        if (path == null && !failed) onLoadNeeded()
    }

    val scale = remember { Animatable(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    var boxWidth by remember { mutableFloatStateOf(1f) }
    val currentWidth by rememberUpdatedState(boxWidth)
    val currentTap by rememberUpdatedState(onTap)

    Box(
        modifier = modifier
            .background(BacalahColors.Ink950)
            .onSizeChanged { boxWidth = it.width.toFloat() }
            .pointerInput(direction) {
                // Consume gestures only for multi-touch pinch or while already zoomed, so single-finger
                // drags at 1x fall through to the pager's page-turn swipe. A fling at the horizontal pan
                // edge turns the page in the same direction as tap zones / pager for RTL and LTR.
                awaitEachGesture {
                    val velocityTracker = VelocityTracker()
                    awaitFirstDown(requireUnconsumed = false)
                    var event = awaitPointerEvent(PointerEventPass.Main)
                    while (event.changes.any { it.pressed }) {
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale.value > 1.01f) {
                            event.changes.filter { it.pressed }.forEach { change ->
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                            }
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val nextScale = (scale.value * zoom).coerceIn(1f, 4f)
                            scope.launch { scale.snapTo(nextScale) }
                            if (nextScale > 1.01f) {
                                val maxX = size.width * (nextScale - 1f) / 2f
                                val maxY = size.height * (nextScale - 1f) / 2f
                                offset = Offset(
                                    (offset.x + pan.x * nextScale).coerceIn(-maxX, maxX),
                                    (offset.y + pan.y * nextScale).coerceIn(-maxY, maxY),
                                )
                                onZoomChange(true)
                            } else {
                                offset = Offset.Zero
                                onZoomChange(false)
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        }
                        event = awaitPointerEvent(PointerEventPass.Main)
                    }
                    if (scale.value <= 1.01f) {
                        offset = Offset.Zero
                        onZoomChange(false)
                    } else {
                        val maxX = size.width * (scale.value - 1f) / 2f
                        val turn = shouldTurnPageOnFling(
                            velocityX = velocityTracker.calculateVelocity().x,
                            offsetX = offset.x,
                            maxOffsetX = maxX,
                            direction = direction,
                        )
                        if (turn != null) {
                            offset = Offset.Zero
                            scope.launch { scale.snapTo(1f) }
                            onZoomChange(false)
                            currentTap(turn)
                        }
                    }
                }
            }
            .pointerInput(direction) {
                detectTapGestures(
                    onDoubleTap = {
                        val next = if (scale.value > 1.05f) 1f else 2f
                        if (next <= 1f) offset = Offset.Zero
                        scope.launch {
                            if (reducedMotion) scale.snapTo(next) else scale.animateTo(next, Motion.SpatialSpring)
                        }
                        onZoomChange(next > 1f)
                    },
                    onTap = { tapOffset ->
                        currentTap(pagedTap(tapOffset.x, currentWidth, direction))
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            when {
                path != null -> {
                    val context = LocalContext.current
                    val request = remember(path) {
                        ImageRequest.Builder(context).data(File(path)).build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = "Page ${index + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                failed -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(BacalahColors.Ink900)
                            .clickable(onClick = onRetry),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Tap to retry",
                            style = MaterialTheme.typography.labelLarge,
                            color = BacalahColors.TextPrimary,
                        )
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        SkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(420.dp),
                            radius = 8.dp,
                        )
                        CircularProgressIndicator(
                            color = BacalahColors.Ember,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalPages(
    state: ReaderUiState,
    model: ReaderViewModel,
    listState: LazyListState,
    onExit: () -> Unit,
    reducedMotion: Boolean,
) {
    val chapter = state.chapter ?: return
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        items(
            count = state.pageCount,
            key = { index -> "page_$index" },
        ) { index ->
            VerticalPageItem(
                index = index,
                path = state.pagePaths[index],
                failed = index in state.failedPages,
                onLoadNeeded = { model.loadPageIfNeeded(index) },
                onRetry = { model.retryPage(index) },
                onToggleChrome = { model.toggleChrome() },
            )
        }
        item(key = "end_card") {
            EndCardPage(
                chapter = chapter,
                nextChapter = state.nextChapter,
                nextChapterLookupFailed = state.nextChapterLookupFailed,
                onRetryNextChapter = { model.retryNextChapterLookup() },
                onNextChapter = { model.nextChapter() },
                onBackToDetails = {
                    model.saveProgress(model.state.value.currentPage)
                    onExit()
                },
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 560.dp),
            )
        }
    }
}

@Composable
private fun VerticalPageItem(
    index: Int,
    path: String?,
    failed: Boolean,
    onLoadNeeded: () -> Unit,
    onRetry: () -> Unit,
    onToggleChrome: () -> Unit,
) {
    LaunchedEffect(index, path) {
        if (path == null && !failed) onLoadNeeded()
    }

    val context = LocalContext.current
    val request = remember(path) {
        path?.let { ImageRequest.Builder(context).data(File(it)).build() }
    }
    val painter = rememberAsyncImagePainter(model = request)
    val intrinsic = painter.intrinsicSize
    val ratio = if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
        intrinsic.width / intrinsic.height
    } else {
        0.7f
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (path != null) Modifier else Modifier.height(480.dp))
            .then(if (path != null) Modifier.aspectRatio(ratio) else Modifier)
            .background(BacalahColors.Ink950),
        contentAlignment = Alignment.Center,
    ) {
        when {
            failed -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .padding(24.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(BacalahColors.Ink900)
                        .clickable(onClick = onRetry),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Tap to retry",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.Ember,
                    )
                }
            }

            path != null -> {
                // Image itself renders at full width; taps toggle chrome without blocking scroll.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { onToggleChrome() })
                        },
                ) {
                    Image(
                        painter = painter,
                        contentDescription = "Page ${index + 1}",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            else -> {
                CircularProgressIndicator(
                    color = BacalahColors.Ember,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}

@Composable
private fun EndCardPage(
    chapter: Chapter,
    nextChapter: Chapter?,
    nextChapterLookupFailed: Boolean,
    onRetryNextChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onBackToDetails: () -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    val enter: EnterTransition = if (reducedMotion) {
        fadeIn(tween(120))
    } else {
        fadeIn(Motion.EffectsTween) + slideInVertically(
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = 220f,
                visibilityThreshold = IntOffset(1, 1),
            ),
        ) { full -> full / 4 }
    }

    Box(
        modifier = modifier
            .background(BacalahColors.Ink950)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(visible = appeared, enter = enter, exit = ExitTransition.None) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = "End of ${Labels.chapterShort(chapter.number)}",
                        style = MaterialTheme.typography.headlineSmall,
                        color = BacalahColors.TextPrimary,
                    )
                    if (nextChapter != null) {
                        Text(
                            text = readerChapterLabel(nextChapter),
                            style = MaterialTheme.typography.titleMedium,
                            color = BacalahColors.TextPrimary,
                        )
                        if (!nextChapter.title.isNullOrBlank()) {
                            Text(
                                text = nextChapter.title.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = BacalahColors.TextSecondary,
                            )
                        }
                        Button(
                            onClick = onNextChapter,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BacalahColors.Ember,
                                contentColor = BacalahColors.OnEmber,
                            ),
                        ) {
                            Text(text = "Next chapter", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Text(
                            text = if (nextChapterLookupFailed) {
                                "Couldn't check for next chapter"
                            } else {
                                "You're up to date"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = BacalahColors.TextSecondary,
                        )
                        if (nextChapterLookupFailed) {
                            Button(
                                onClick = onRetryNextChapter,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BacalahColors.Ember,
                                    contentColor = BacalahColors.OnEmber,
                                ),
                            ) {
                                Text(text = "Try again", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Button(
                            onClick = onBackToDetails,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BacalahColors.Ink800,
                                contentColor = BacalahColors.TextPrimary,
                            ),
                        ) {
                            Text(text = "Back to details", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageCounterPill(
    currentPage: Int,
    pageCount: Int,
    chapterKey: ChapterId,
    chromeVisible: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var visible by remember(chapterKey) { mutableStateOf(false) }
    var isFirst by remember(chapterKey) { mutableStateOf(true) }
    val popScale = remember { Animatable(1f) }

    LaunchedEffect(currentPage, chapterKey) {
        if (isFirst) {
            isFirst = false
            return@LaunchedEffect
        }
        visible = true
        if (!reducedMotion) {
            popScale.snapTo(0.92f)
            popScale.animateTo(1f, Motion.SpatialSpring)
        }
        delay(1400)
        visible = false
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = if (chromeVisible) 88.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(Motion.EffectsTween),
            exit = fadeOut(Motion.EffectsTween),
        ) {
            GlassSurface(shape = CircleShape) {
                Text(
                    text = "${minOf(currentPage + 1, pageCount)} / $pageCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextPrimary,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = popScale.value
                            scaleY = popScale.value
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ChapterTitleToast(
    chapter: Chapter,
    chapterKey: ChapterId,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var visible by remember(chapterKey) { mutableStateOf(false) }
    LaunchedEffect(chapterKey) {
        visible = true
        delay(2500)
        visible = false
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 72.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) fadeIn(tween(120)) else fadeIn(Motion.EffectsTween),
            exit = if (reducedMotion) fadeOut(tween(120)) else fadeOut(Motion.EffectsTween),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(BacalahColors.Ink900)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = Labels.chapterHeading(chapter.volume, chapter.number, chapter.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ReaderChrome(
    state: ReaderUiState,
    model: ReaderViewModel,
    onBack: () -> Unit,
    onSliderChange: (Float) -> Unit,
    reducedMotion: Boolean,
) {
    val pageCount = state.pageCount
    val chapter = state.chapter
    val risePx = with(LocalDensity.current) { 12.dp.roundToPx() }
    val topEnter: EnterTransition = if (reducedMotion) {
        fadeIn(tween(120))
    } else {
        fadeIn(Motion.EffectsTween) + slideInVertically(Motion.EffectsOffsetTween) { -risePx }
    }
    val topExit: ExitTransition = if (reducedMotion) {
        fadeOut(tween(120))
    } else {
        fadeOut(Motion.EffectsTween) + slideOutVertically(Motion.EffectsOffsetTween) { -risePx }
    }
    val bottomEnter: EnterTransition = if (reducedMotion) {
        fadeIn(tween(120))
    } else {
        fadeIn(Motion.EffectsTween) + slideInVertically(Motion.EffectsOffsetTween) { risePx }
    }
    val bottomExit: ExitTransition = if (reducedMotion) {
        fadeOut(tween(120))
    } else {
        fadeOut(Motion.EffectsTween) + slideOutVertically(Motion.EffectsOffsetTween) { risePx }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = state.chromeVisible,
            enter = topEnter,
            exit = topExit,
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = BacalahColors.TextPrimary,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    ) {
                        Text(
                            text = readerChapterLabel(chapter),
                            style = MaterialTheme.typography.labelLarge,
                            color = BacalahColors.TextSecondary,
                        )
                        if (!chapter?.title.isNullOrBlank()) {
                            Text(
                                text = chapter.title.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = BacalahColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ReadingModeButton(
                        direction = state.direction,
                        onClick = { model.cycleDirection() },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.chromeVisible,
            enter = bottomEnter,
            exit = bottomExit,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    var dragValue by remember(state.chapter?.id) { mutableStateOf<Float?>(null) }
                    val shownPage = dragValue?.roundToInt()
                        ?: minOf(state.currentPage + 1, pageCount)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$shownPage / $pageCount",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = BacalahColors.TextPrimary,
                            maxLines = 1,
                            modifier = Modifier
                                .widthIn(min = 64.dp)
                                .padding(end = 8.dp),
                        )
                        Slider(
                            value = dragValue
                                ?: state.currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)).toFloat(),
                            onValueChange = {
                                dragValue = it
                                model.showChrome()
                            },
                            onValueChangeFinished = {
                                val target = dragValue?.roundToInt()
                                dragValue = null
                                if (target != null) onSliderChange(target.toFloat())
                            },
                            valueRange = 0f..(pageCount - 1).coerceAtLeast(1).toFloat(),
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(BacalahColors.Ember),
                                )
                            },
                            track = { sliderState ->
                                val rangeStart = sliderState.valueRange.start
                                val rangeEnd = sliderState.valueRange.endInclusive
                                val fraction = if (rangeEnd > rangeStart) {
                                    ((sliderState.value - rangeStart) / (rangeEnd - rangeStart)).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp),
                                ) {
                                    val barHeight = size.height
                                    val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
                                    drawRoundRect(
                                        color = BacalahColors.Ink800,
                                        size = size,
                                        cornerRadius = radius,
                                    )
                                    val activeWidth = size.width * fraction
                                    if (activeWidth > 0f) {
                                        drawRoundRect(
                                            color = BacalahColors.EmberBright,
                                            topLeft = Offset.Zero,
                                            size = Size(activeWidth, barHeight),
                                            cornerRadius = radius,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        ReadingModeButton(
                            direction = state.direction,
                            onClick = { model.cycleDirection() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingModeButton(
    direction: ReadingDirection,
    onClick: () -> Unit,
) {
    val icon = when (direction) {
        ReadingDirection.RIGHT_TO_LEFT -> Icons.Rounded.SwapHoriz
        ReadingDirection.LEFT_TO_RIGHT -> Icons.AutoMirrored.Rounded.MenuBook
        ReadingDirection.VERTICAL -> Icons.Rounded.ViewDay
    }
    val directionLabel = when (direction) {
        ReadingDirection.RIGHT_TO_LEFT -> "Right to left"
        ReadingDirection.LEFT_TO_RIGHT -> "Left to right"
        ReadingDirection.VERTICAL -> "Vertical"
    }
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = "Reading mode: $directionLabel",
            tint = BacalahColors.TextPrimary,
        )
    }
}

private fun readerChapterLabel(chapter: Chapter?): String {
    val number = chapter?.number?.takeIf { it.isNotBlank() } ?: return "Oneshot"
    val volume = chapter.volume?.takeIf { it.isNotBlank() }
    return listOfNotNull(volume?.let { "Vol. $it" }, "Ch. $number").joinToString(" ")
}

private fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
