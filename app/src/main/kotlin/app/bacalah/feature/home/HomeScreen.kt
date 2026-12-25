package app.bacalah.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.data.ContinueReading
import app.bacalah.core.data.LatestUpdate
import app.bacalah.core.format.Labels
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.ui.LocalCoverTransitionKey
import app.bacalah.ui.LocalSharedTransitionScope
import app.bacalah.ui.components.CoverImage
import app.bacalah.ui.components.ErrorStrip
import app.bacalah.ui.components.SectionHeading
import app.bacalah.ui.components.SkeletonBox
import app.bacalah.ui.components.TagPill
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenManga: (MangaId) -> Unit,
    onOpenReader: (MangaId, ChapterId, Int) -> Unit,
    onSearchClick: () -> Unit,
) {
    val viewModel: HomeViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                HomeViewModel(container.home, container.history, container.settings)
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pullRefreshing by viewModel.pullRefreshing.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val coverTransitionKeyState = LocalCoverTransitionKey.current
    val lazyListState = rememberLazyListState()
    val nowMillis = remember { System.currentTimeMillis() }

    LaunchedEffect(lazyListState) {
        snapshotFlow {
            val info = lazyListState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (totalItems > 0 && lastVisibleIndex >= totalItems - 5) {
                    viewModel.loadMore()
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding(),
    ) {
        val refreshingWithContent = (state.popularLoading && state.popular.isNotEmpty()) ||
            (state.latestLoading && state.latest.isNotEmpty())
        if (refreshingWithContent) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(BacalahColors.Ember),
            )
        }

        val pullRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = pullRefreshing,
            onRefresh = viewModel::refreshFromPull,
            modifier = Modifier.fillMaxSize(),
            state = pullRefreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullRefreshState,
                    isRefreshing = pullRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = BacalahColors.Ink900,
                    color = BacalahColors.Ember,
                )
            },
        ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "header") {
                HomeHeader(onSearchClick = onSearchClick)
            }
            item(key = "header_gap") { Spacer(modifier = Modifier.height(32.dp)) }

            if (state.continueReading.isNotEmpty()) {
                item(key = "continue_heading") {
                    SectionHeading(
                        text = "Continue reading",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                item(key = "continue_gap") { Spacer(modifier = Modifier.height(12.dp)) }
                item(key = "continue_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            count = state.continueReading.size,
                            key = { index -> state.continueReading[index].manga.id.value },
                        ) { index ->
                            ContinueReadingCard(
                                item = state.continueReading[index],
                                onOpenReader = onOpenReader,
                                onRemove = { viewModel.removeHistory(it) },
                            )
                        }
                    }
                }
                item(key = "continue_section_gap") { Spacer(modifier = Modifier.height(32.dp)) }
            }

            item(key = "trending_heading") {
                SectionHeading(
                    text = "Trending today",
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            item(key = "trending_gap") { Spacer(modifier = Modifier.height(12.dp)) }
            item(key = "trending_content") {
                when {
                    state.popularLoading && state.popular.isEmpty() -> {
                        Box(modifier = Modifier.padding(start = 20.dp, end = 56.dp)) {
                            SkeletonBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 10f),
                                radius = 24.dp,
                            )
                        }
                    }
                    state.popularError != null && state.popular.isEmpty() -> {
                        ErrorStrip(
                            message = state.popularError.orEmpty(),
                            onRetry = viewModel::retryPopular,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                        )
                    }
                    state.popular.isEmpty() -> {
                        Text(
                            text = "Nothing trending right now",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BacalahColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                    else -> {
                        TrendingCarousel(
                            popular = state.popular,
                            reducedMotion = reducedMotion,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onCoverClick = { manga, key ->
                                coverTransitionKeyState.value = key
                                onOpenManga(manga.id)
                            },
                        )
                    }
                }
            }
            item(key = "trending_section_gap") { Spacer(modifier = Modifier.height(32.dp)) }

            item(key = "latest_heading") {
                SectionHeading(
                    text = "Latest updates",
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            item(key = "latest_gap") { Spacer(modifier = Modifier.height(16.dp)) }

            if (state.latestLoading && state.latest.isEmpty()) {
                items(count = 5, key = { "latest_skeleton_$it" }) {
                    Column {
                        Row(modifier = Modifier.padding(horizontal = 20.dp)) {
                            SkeletonBox(
                                modifier = Modifier.size(width = 56.dp, height = 80.dp),
                                radius = 10.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.padding(top = 8.dp)) {
                                SkeletonBox(modifier = Modifier.width(200.dp).height(18.dp), radius = 6.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                SkeletonBox(modifier = Modifier.width(112.dp).height(14.dp), radius = 6.dp)
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            } else {
                itemsIndexed(
                    items = state.latest,
                    key = { _, item -> "latest_${item.manga.id.value}" },
                ) { _, item ->
                    LatestUpdateRow(
                        item = item,
                        nowMillis = nowMillis,
                        reducedMotion = reducedMotion,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onClick = {
                            coverTransitionKeyState.value = "cover-latest-${item.manga.id.value}"
                            onOpenManga(item.manga.id)
                        },
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            if (state.latestError != null && !state.latestLoading) {
                item(key = "latest_error") {
                    ErrorStrip(
                        message = state.latestError.orEmpty(),
                        onRetry = viewModel::retryLatest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                    )
                }
            } else if (state.latestLoadingMore) {
                item(key = "latest_loading_more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = BacalahColors.Ember,
                            strokeWidth = 2.dp,
                        )
                    }
                }
            } else if (!state.latestHasMore && state.latest.isNotEmpty()) {
                item(key = "latest_end") {
                    Text(
                        text = "You're all caught up",
                        style = MaterialTheme.typography.bodySmall,
                        color = BacalahColors.TextTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun HomeHeader(onSearchClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                contentDescription = null,
                tint = BacalahColors.Ember,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Bacalah",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = BacalahColors.TextPrimary,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(BacalahColors.Ink800)
                .clickable(onClick = onSearchClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search",
                tint = BacalahColors.TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueReadingCard(
    item: ContinueReading,
    onOpenReader: (MangaId, ChapterId, Int) -> Unit,
    onRemove: (MangaId) -> Unit,
) {
    var showRemoveDialog by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = LocalReducedMotion.current
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.PressSpring,
        label = "continuePressScale",
    )

    Column(
        modifier = Modifier
            .width(128.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { onOpenReader(item.manga.id, item.chapterId, item.page) },
                onLongClick = { showRemoveDialog = true },
            ),
    ) {
        CoverImage(
            url = item.manga.coverUrl(512),
            contentDescription = item.manga.title,
            radius = 16.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.manga.title,
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextPrimary,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = Labels.continueProgress(item.chapterNumber, item.page),
            style = MaterialTheme.typography.bodySmall,
            color = BacalahColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    if (showRemoveDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveDialog = false },
            containerColor = BacalahColors.Ink900,
            titleContentColor = BacalahColors.TextPrimary,
            textContentColor = BacalahColors.TextSecondary,
            title = {
                Text(
                    text = "Remove from history?",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = item.manga.title,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRemoveDialog = false
                        onRemove(item.manga.id)
                    },
                ) {
                    Text(
                        text = "Remove from history",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.Ember,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDialog = false }) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.TextSecondary,
                    )
                }
            },
        )
    }
}

@Composable
private fun TrendingCarousel(
    popular: List<Manga>,
    reducedMotion: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onCoverClick: (Manga, String) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { popular.size })

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(start = 20.dp, end = 56.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val manga = popular[page]
            val coverKey = "cover-trending-${manga.id.value}"
            val sharedModifier = coverSharedModifier(
                key = coverKey,
                animatedVisibilityScope = animatedVisibilityScope,
            )
            val interactionSource = remember(manga.id) { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
                animationSpec = Motion.PressSpring,
                label = "heroPressScale",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .graphicsLayer {
                        val pageOffset = if (reducedMotion) {
                            0f
                        } else {
                            kotlin.math.abs(
                                (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction,
                            ).coerceIn(0f, 1f)
                        }
                        scaleX = (1f - 0.06f * pageOffset) * pressScale
                        scaleY = (1f - 0.06f * pageOffset) * pressScale
                        alpha = 1f - 0.15f * pageOffset
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(BacalahColors.Ink800)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = { onCoverClick(manga, coverKey) },
                    ),
            ) {
                CoverImage(
                    url = manga.coverUrl(512),
                    contentDescription = manga.title,
                    radius = 24.dp,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(sharedModifier),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.16f to BacalahColors.Ink950.copy(alpha = 0.72f),
                                0.4f to BacalahColors.Ink950.copy(alpha = 0.88f),
                                1.0f to BacalahColors.Ink950.copy(alpha = 0.92f),
                            ),
                        ),
                )
                HeroMeta(
                    manga = manga,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(),
                )
            }
        }

        if (popular.size > 7) {
            Text(
                text = "${pagerState.currentPage + 1} / ${popular.size}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = BacalahColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .semantics {
                        contentDescription = "Page ${pagerState.currentPage + 1} of ${popular.size}"
                    },
            )
        } else if (popular.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(popular.size) { index ->
                    val active = pagerState.currentPage == index
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 18.dp else 6.dp,
                        animationSpec = if (reducedMotion) {
                            snap()
                        } else {
                            spring(dampingRatio = 0.75f, stiffness = 380f)
                        },
                        label = "heroDotWidth",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(dotWidth)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(if (active) BacalahColors.Ember else BacalahColors.TextTertiary),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroMeta(manga: Manga, modifier: Modifier = Modifier) {
    val authors = manga.authors.filter { it.isNotBlank() }.joinToString(", ")
    val genres = manga.tags
        .filter { it.group == "genre" }
        .let { genreTags -> if (genreTags.isNotEmpty()) genreTags else manga.tags }
        .take(2)

    Column(modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Text(
            text = manga.title,
            style = MaterialTheme.typography.headlineSmall,
            color = BacalahColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (authors.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = authors,
                style = MaterialTheme.typography.bodyMedium,
                color = BacalahColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (genres.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                genres.forEach { tag ->
                    TagPill(text = tag.name)
                }
            }
        }
    }
}

@Composable
private fun LatestUpdateRow(
    item: LatestUpdate,
    nowMillis: Long,
    reducedMotion: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
) {
    val coverKey = "cover-latest-${item.manga.id.value}"
    val sharedModifier = coverSharedModifier(
        key = coverKey,
        animatedVisibilityScope = animatedVisibilityScope,
    )
    val interactionSource = remember(item.manga.id) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.PressSpring,
        label = "latestPressScale",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.Top,
    ) {
        CoverImage(
            url = item.manga.coverUrl(256),
            contentDescription = item.manga.title,
            radius = 10.dp,
            modifier = Modifier
                .size(width = 56.dp, height = 80.dp)
                .then(sharedModifier),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.padding(top = 4.dp)) {
            Text(
                text = item.manga.title,
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = Labels.latestUpdateLine(
                    item.chapterNumber,
                    item.chapterPublishAt,
                    item.manga.updatedAt,
                    nowMillis,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun coverSharedModifier(
    key: String,
    animatedVisibilityScope: AnimatedVisibilityScope,
): Modifier {
    val sts = LocalSharedTransitionScope.current
    return with(sts) {
        Modifier.sharedElement(
            rememberSharedContentState(key = key),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }
}
