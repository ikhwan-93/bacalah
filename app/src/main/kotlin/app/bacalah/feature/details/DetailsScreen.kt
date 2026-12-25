package app.bacalah.feature.details

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Brush as BrushIcon
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadState
import app.bacalah.core.format.Labels
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ReadingStatus
import app.bacalah.ui.LocalCoverTransitionKey
import app.bacalah.ui.LocalSharedTransitionScope
import app.bacalah.ui.components.CoverImage
import app.bacalah.ui.components.ErrorStrip
import app.bacalah.ui.components.GlassSurface
import app.bacalah.ui.components.ReadingDirectionSegments
import app.bacalah.ui.components.SectionHeading
import app.bacalah.ui.components.SkeletonBox
import app.bacalah.ui.components.TagPill
import app.bacalah.ui.displayName
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion

@OptIn(
    ExperimentalSharedTransitionApi::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3Api::class,
)
@Composable
fun DetailsScreen(
    container: AppContainer,
    mangaId: MangaId,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onBack: () -> Unit,
    onOpenReader: (MangaId, ChapterId, Int) -> Unit,
) {
    val viewModel: DetailsViewModel = viewModel(
        key = "details-${mangaId.value}",
        factory = viewModelFactory {
            initializer {
                DetailsViewModel(
                    mangaId = mangaId,
                    manga = container.manga,
                    library = container.library,
                    progress = container.progress,
                    downloads = container.downloads,
                    settings = container.settings,
                    reader = container.reader,
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val listState = rememberLazyListState()
    var selectedTab by rememberSaveable(mangaId.value) { mutableStateOf(0) }
    var descriptionExpanded by rememberSaveable(mangaId.value) { mutableStateOf(false) }
    var chaptersNewestFirst by rememberSaveable(mangaId.value) { mutableStateOf(false) }
    var userPull by remember { mutableStateOf(false) }
    val displayedRows = remember(state.filteredRows, chaptersNewestFirst) {
        displayedChapterRows(state.filteredRows, chaptersNewestFirst)
    }

    LaunchedEffect(userPull, state.chaptersUpdating) {
        if (userPull && !state.chaptersUpdating) userPull = false
    }

    val topBarDp = WindowInsets.statusBars.getTop(LocalDensity.current).let { px ->
        with(LocalDensity.current) { (px + 56.dp.roundToPx()).toDp() }
    }
    val collapseThresholdPx = with(LocalDensity.current) { 220.dp.roundToPx() }
    val headerScrollPx = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else collapseThresholdPx
    val collapseFraction = (headerScrollPx.toFloat() / collapseThresholdPx).coerceIn(0f, 1f)
    val collapsed = headerScrollPx >= collapseThresholdPx

    val displayManga = state.displayManga
    val stats = state.details?.statistics
    val coverTransitionKeyState = LocalCoverTransitionKey.current
    val sharedCoverModifier = with(LocalSharedTransitionScope.current) {
        Modifier.sharedElement(
            rememberSharedContentState(key = coverTransitionKeyState.value),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950),
    ) {
        if (collapseFraction < 1f) {
            val parallaxPx = if (reducedMotion || listState.firstVisibleItemIndex != 0) {
                0f
            } else {
                -listState.firstVisibleItemScrollOffset * 0.5f
            }
            HeroBackdrop(
                coverUrl = displayManga?.coverUrl(512),
                parallaxOffsetPx = parallaxPx,
                alpha = 1f - collapseFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topBarDp),
        ) {
            val pullRefreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = userPull && state.chaptersUpdating && state.rows.isNotEmpty(),
                onRefresh = {
                    userPull = true
                    viewModel.retryChapters()
                },
                modifier = Modifier.fillMaxSize(),
                state = pullRefreshState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullRefreshState,
                        isRefreshing = userPull && state.chaptersUpdating && state.rows.isNotEmpty(),
                        modifier = Modifier.align(Alignment.TopCenter),
                        containerColor = BacalahColors.Ink900,
                        color = BacalahColors.Ember,
                    )
                },
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(key = "hero") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        when {
                            displayManga == null && state.detailsLoading -> DetailsHeaderSkeleton()
                            displayManga == null && state.detailsError != null -> {
                                DetailsRetryPanel(
                                    message = state.detailsError.orEmpty(),
                                    onRetry = viewModel::retry,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                )
                            }
                            displayManga != null -> {
                                if (state.detailsError != null) {
                                    ErrorStrip(
                                        message = state.detailsError.orEmpty(),
                                        onRetry = viewModel::retry,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 4.dp),
                                    )
                                }
                                HeaderContent(
                                    mangaTitle = displayManga.title,
                                    authors = displayManga.authors,
                                    artists = displayManga.artists,
                                    statusLabel = if (
                                        displayManga.status == PublicationStatus.UNKNOWN &&
                                            displayManga.year == null &&
                                            state.details == null
                                    ) {
                                        null
                                    } else {
                                        displayManga.status.displayName()
                                    },
                                    year = displayManga.year,
                                    score = stats?.average ?: stats?.rating,
                                    tags = displayManga.tags
                                        .filter { it.group == "genre" }
                                        .let { genreTags -> if (genreTags.isNotEmpty()) genreTags else displayManga.tags }
                                        .map { it.name }
                                        .distinct()
                                        .take(3),
                                    coverUrl = displayManga.coverUrl(512),
                                    coverModifier = Modifier.then(sharedCoverModifier),
                                    rows = state.rows,
                                    chaptersLoading = state.chaptersUpdating,
                                    progress = state.progress,
                                    preferredGroups = state.preferredGroups,
                                    inLibrary = state.inLibrary,
                                    libraryStatus = state.libraryStatus,
                                    onPrimaryAction = { action ->
                                        when (action) {
                                            is DetailsAction.Start -> onOpenReader(mangaId, action.chapterId, 0)
                                            is DetailsAction.Continue -> onOpenReader(mangaId, action.chapterId, action.page)
                                            is DetailsAction.ReadAgain -> onOpenReader(mangaId, action.chapterId, 0)
                                            DetailsAction.Unavailable -> Unit
                                        }
                                    },
                                    onSecondaryClick = {
                                        if (state.inLibrary) viewModel.openStatusSheet() else viewModel.addToLibrary()
                                    },
                                )
                            }
                        }
                    }
                }

                if (displayManga != null) {
                    stickyHeader(key = "tabs") {
                        DetailsTabs(
                            selectedTab = selectedTab,
                            chaptersLabel = "Chapters · ${state.rows.size}",
                            onSelect = { selectedTab = it },
                            reducedMotion = reducedMotion,
                        )
                    }

                    if (selectedTab == 0) {
                        item(key = "chapter_search") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ChapterSearchField(
                                    query = state.chapterQuery,
                                    onQueryChange = viewModel::setChapterQuery,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.rows.size > 1) {
                                    IconButton(
                                        onClick = { chaptersNewestFirst = !chaptersNewestFirst },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapVert,
                                            contentDescription = if (chaptersNewestFirst) {
                                                "Sort chapters: oldest first"
                                            } else {
                                                "Sort chapters: newest first"
                                            },
                                            tint = BacalahColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        if (state.chaptersUpdating && state.rows.isNotEmpty()) {
                            item(key = "chapters_updating") {
                                UpdatingStrip(modifier = Modifier.padding(bottom = 8.dp))
                            }
                        }

                        if (state.rows.isNotEmpty() && state.filteredRows.isEmpty() && state.chapterQuery.isNotBlank()) {
                            item(key = "chapters_no_match") {
                                Text(
                                    text = "No chapters match \"${state.chapterQuery.trim()}\"",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BacalahColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                                )
                            }
                        } else if (state.rows.isEmpty()) {
                            when {
                                state.chaptersUpdating -> {
                                    items(count = 6, key = { "chapter_skeleton_$it" }) {
                                        ChapterRowSkeleton(
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                state.chaptersError != null -> {
                                    item(key = "chapters_error_empty") {
                                        ErrorStrip(
                                            message = state.chaptersError.orEmpty(),
                                            onRetry = viewModel::retryChapters,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 12.dp),
                                        )
                                    }
                                }
                                else -> {
                                    item(key = "chapters_empty") {
                                        Text(
                                            text = "No chapters for this language yet",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = BacalahColors.TextSecondary,
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            items(
                                items = displayedRows,
                                key = { row -> "chapter_${row.volume}_${row.number}_${row.title}" },
                            ) { row ->
                                ChapterListItem(
                                    row = row,
                                    chosen = chosenChapter(row, state.preferredGroups),
                                    progressRead = state.progress,
                                    downloads = state.downloads,
                                    onOpen = { target ->
                                        onOpenReader(mangaId, target.id, -1)
                                    },
                                    onOpenSheet = { viewModel.openChapterSheet(row) },
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                )
                            }

                            if (state.chaptersError != null && state.rows.isNotEmpty() && !state.chaptersUpdating) {
                                item(key = "chapters_error_strip") {
                                    ErrorStrip(
                                        message = state.chaptersError.orEmpty(),
                                        onRetry = viewModel::retryChapters,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        detailsTabItems(
                            manga = displayManga,
                            statsVotes = stats?.votes,
                            average = stats?.average,
                            bayesian = stats?.rating,
                            distribution = stats?.distribution ?: emptyMap(),
                            follows = stats?.follows ?: 0L,
                            comments = stats?.comments,
                            descriptionExpanded = descriptionExpanded,
                            onToggleDescription = { descriptionExpanded = !descriptionExpanded },
                            direction = state.mangaDirection ?: state.globalDirection,
                            onDirectionChange = viewModel::setDirection,
                            allChosenCompleted = run {
                                val ids = state.rows.mapNotNull { chosenChapter(it, state.preferredGroups)?.id }.distinct()
                                ids.isNotEmpty() && ids.all { state.progress[it]?.completed == true }
                            },
                            onDownloadAllClick = viewModel::openDownloadAllSheet,
                            onMarkSeriesRead = viewModel::markSeriesRead,
                            onOpenMangaDex = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://mangadex.org/title/${mangaId.value}")),
                                    )
                                }.getOrDefault(Unit)
                            },
                        )
                    }
                }
            }
            }
        }

        // Always-visible top glass controls; back stays reachable on loading and error states.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(BacalahColors.Ink950.copy(alpha = collapseFraction))
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleButton(
                    onClick = onBack,
                    contentDescription = "Back",
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                )
                if (collapsed && displayManga != null) {
                    Text(
                        text = displayManga.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = BacalahColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                GlassCircleButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "https://mangadex.org/title/${mangaId.value}")
                            putExtra(Intent.EXTRA_SUBJECT, displayManga?.title ?: "MangaDex")
                        }
                        runCatching { context.startActivity(Intent.createChooser(send, null)) }.getOrDefault(Unit)
                    },
                    contentDescription = "Share",
                    icon = Icons.Rounded.Share,
                    modifier = Modifier.padding(start = 8.dp),
                )
                GlassCircleButton(
                    onClick = {
                        if (state.inLibrary) viewModel.openStatusSheet() else viewModel.addToLibrary()
                    },
                    contentDescription = if (state.inLibrary) "Library status" else "Add to Library",
                    icon = if (state.inLibrary) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    iconTint = if (state.inLibrary) BacalahColors.Ember else BacalahColors.TextPrimary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }

    if (state.statusSheetOpen) {
        StatusSheet(
            inLibrary = state.inLibrary,
            currentStatus = state.libraryStatus,
            onSelect = viewModel::setStatus,
            onRemove = viewModel::removeFromLibrary,
            onDismiss = viewModel::closeStatusSheet,
        )
    }

    val sheetRow = state.chapterSheetRow
    if (sheetRow != null) {
        ChapterOptionsSheet(
            row = sheetRow,
            preferredGroupIds = state.preferredGroups,
            chosen = chosenChapter(sheetRow, state.preferredGroups),
            progressRead = state.progress,
            downloads = state.downloads,
            onOpenVersion = { chapter ->
                viewModel.closeChapterSheet()
                onOpenReader(mangaId, chapter.id, -1)
            },
            onPreferGroup = { group -> viewModel.preferGroup(group) },
            onMarkRead = { chapterId, read ->
                viewModel.markRead(chapterId, read)
                viewModel.closeChapterSheet()
            },
            onDownload = { chapterId ->
                viewModel.download(chapterId)
                viewModel.closeChapterSheet()
            },
            onDeleteDownload = { chapterId ->
                viewModel.deleteDownload(chapterId)
                viewModel.closeChapterSheet()
            },
            onDismiss = viewModel::closeChapterSheet,
        )
    }

    if (state.downloadAllSheetOpen) {
        val toDownload = viewModel.downloadAllIds()
        ModalBottomSheet(
            onDismissRequest = viewModel::closeDownloadAllSheet,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = BacalahColors.Ink900,
            scrimColor = Color.Black.copy(alpha = 0.5f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = if (toDownload.isEmpty()) {
                        "All readable chapters are already downloaded"
                    } else {
                        "Download ${toDownload.size} ${if (toDownload.size == 1) "chapter" else "chapters"}?"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Every readable chapter that is not saved yet will be queued for offline reading.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = viewModel::closeDownloadAllSheet) {
                        Text(text = "Cancel", color = BacalahColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = viewModel::downloadAll,
                        enabled = toDownload.isNotEmpty(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BacalahColors.Ember,
                            contentColor = BacalahColors.OnEmber,
                            disabledContainerColor = BacalahColors.Ink800,
                            disabledContentColor = BacalahColors.TextTertiary,
                        ),
                    ) {
                        Text(text = "Download", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    iconTint: Color = BacalahColors.TextPrimary,
) {
    GlassSurface(modifier = modifier.size(48.dp), shape = CircleShape) {
        IconButton(onClick = onClick, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun HeroBackdrop(
    coverUrl: String?,
    parallaxOffsetPx: Float,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.graphicsLayer { this.alpha = alpha }.clipToBounds()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = parallaxOffsetPx },
        ) {
            if (coverUrl != null) {
                CoverImage(
                    url = coverUrl,
                    contentDescription = null,
                    radius = 0.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(24.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BacalahColors.TealBloom),
                )
            }
        }
        // One subtle ember bloom behind the header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(BacalahColors.Ember.copy(alpha = 0.16f), Color.Transparent),
                        radius = 900f,
                    ),
                ),
        )
        // Scrim fading into Ink 950 by ~320dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to BacalahColors.Ink950.copy(alpha = 0.35f),
                        0.35f to BacalahColors.Ink950.copy(alpha = 0.62f),
                        0.72f to BacalahColors.Ink950.copy(alpha = 0.94f),
                        1.0f to BacalahColors.Ink950,
                    ),
                ),
        )
    }
}

@Composable
private fun DetailsHeaderSkeleton() {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row {
            SkeletonBox(modifier = Modifier.size(width = 112.dp, height = 160.dp), radius = 16.dp)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.padding(top = 8.dp)) {
                SkeletonBox(modifier = Modifier.fillMaxWidth().height(22.dp), radius = 6.dp)
                Spacer(modifier = Modifier.height(10.dp))
                SkeletonBox(modifier = Modifier.width(120.dp).height(16.dp), radius = 6.dp)
                Spacer(modifier = Modifier.height(12.dp))
                SkeletonBox(modifier = Modifier.width(140.dp).height(14.dp), radius = 6.dp)
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        SkeletonBox(modifier = Modifier.fillMaxWidth().height(48.dp), radius = 24.dp)
    }
}

@Composable
private fun DetailsRetryPanel(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(BacalahColors.Ink900)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Couldn't load manga",
            style = MaterialTheme.typography.titleMedium,
            color = BacalahColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = BacalahColors.Ember,
                contentColor = BacalahColors.OnEmber,
            ),
        ) {
            Text(text = "Try again", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderContent(
    mangaTitle: String,
    authors: List<String>,
    artists: List<String>,
    statusLabel: String?,
    year: Int?,
    score: Double?,
    tags: List<String>,
    coverUrl: String?,
    coverModifier: Modifier,
    rows: List<ChapterRow>,
    chaptersLoading: Boolean,
    progress: Map<ChapterId, app.bacalah.core.data.ReadingProgress>,
    preferredGroups: List<app.bacalah.core.model.GroupId>,
    inLibrary: Boolean,
    libraryStatus: ReadingStatus?,
    onPrimaryAction: (DetailsAction) -> Unit,
    onSecondaryClick: () -> Unit,
) {
    val action = remember(rows, progress, preferredGroups) {
        detailsAction(rows, progress, preferredGroups)
    }
    val initialLoading = rows.isEmpty() && chaptersLoading
    val ctaLabel = when {
        initialLoading -> "Start reading"
        action is DetailsAction.Start -> "Start reading"
        action is DetailsAction.Continue ->
            if (action.number.isNullOrBlank()) "Continue" else "Continue ${Labels.chapterShort(action.number)}"
        action is DetailsAction.ReadAgain -> "Read again"
        else -> "Unavailable"
    }
    val isPrimary = action is DetailsAction.Start || action is DetailsAction.Continue

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            CoverImage(
                url = coverUrl,
                contentDescription = mangaTitle,
                radius = 16.dp,
                modifier = Modifier
                    .size(width = 112.dp, height = 160.dp)
                    .then(coverModifier),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
                Text(
                    text = mangaTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val cleanAuthors = authors.filter { it.isNotBlank() }.distinct()
                val cleanArtists = artists.filter { it.isNotBlank() }.distinct()
                if (cleanAuthors.isNotEmpty()) {
                    MetaIconLine(icon = Icons.Rounded.Person, text = cleanAuthors.joinToString(", "))
                    Spacer(modifier = Modifier.height(4.dp))
                }
                if (cleanArtists.isNotEmpty() && cleanArtists != cleanAuthors) {
                    MetaIconLine(icon = Icons.Rounded.BrushIcon, text = cleanArtists.joinToString(", "))
                    Spacer(modifier = Modifier.height(4.dp))
                }
                val metaText = buildList {
                    statusLabel?.let { add(it) }
                    year?.let { add(it.toString()) }
                    score?.let { add("★ ${Labels.decimal(it)}") }
                }.joinToString(" · ")
                if (metaText.isNotEmpty()) {
                    val starIndex = metaText.indexOf('★')
                    Text(
                        text = buildAnnotatedString {
                            if (starIndex >= 0) {
                                append(metaText.substring(0, starIndex))
                                withStyle(androidx.compose.ui.text.SpanStyle(color = BacalahColors.Ember)) {
                                    append('★')
                                }
                                append(metaText.substring(starIndex + 1))
                            } else {
                                append(metaText)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = BacalahColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (tags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tags.forEach { tag -> TagPill(text = tag) }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { onPrimaryAction(action) },
                enabled = action !is DetailsAction.Unavailable,
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(48.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isPrimary) BacalahColors.Ember else BacalahColors.Ink800,
                    contentColor = if (isPrimary) BacalahColors.OnEmber else BacalahColors.TextPrimary,
                    disabledContainerColor = BacalahColors.Ink800,
                    disabledContentColor = BacalahColors.TextTertiary,
                ),
            ) {
                Text(
                    text = ctaLabel,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            GlassSurface(modifier = Modifier.weight(1f).height(48.dp), shape = CircleShape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSecondaryClick)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = if (inLibrary) (libraryStatus ?: ReadingStatus.READING).displayName() else "Add to Library",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun MetaIconLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = BacalahColors.TextSecondary, modifier = Modifier.size(13.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = BacalahColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DetailsTabs(
    selectedTab: Int,
    chaptersLabel: String,
    onSelect: (Int) -> Unit,
    reducedMotion: Boolean,
) {
    val labels = listOf(chaptersLabel, "Details")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BacalahColors.Ink950),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                labels.forEachIndexed { index, label ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = { onSelect(index) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedTab == index) BacalahColors.TextPrimary else BacalahColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
        val targetShift = if (selectedTab == 0) 0f else 1f
        val indicatorShift by animateFloatAsState(
            targetValue = targetShift,
            animationSpec = Motion.SpatialSpring,
            label = "detailsTabIndicator",
        )
        Box(modifier = Modifier.fillMaxWidth().height(2.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .graphicsLayer {
                        translationX = size.width * (if (reducedMotion) targetShift else indicatorShift)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(BacalahColors.Ember),
                )
            }
        }
    }
}

@Composable
private fun ChapterSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        placeholder = {
            Text(text = "Search chapters", style = MaterialTheme.typography.bodyMedium, color = BacalahColors.TextSecondary)
        },
        leadingIcon = {
            Icon(imageVector = Icons.Rounded.Search, contentDescription = null, tint = BacalahColors.TextSecondary)
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(imageVector = Icons.Rounded.Close, contentDescription = "Clear chapter search", tint = BacalahColors.TextSecondary)
                }
            }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = BacalahColors.TextPrimary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions.Default,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = BacalahColors.Ink800,
            unfocusedContainerColor = BacalahColors.Ink800,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = BacalahColors.Ember,
        ),
    )
}

@Composable
private fun UpdatingStrip(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(BacalahColors.Ember),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Updating…",
            style = MaterialTheme.typography.bodySmall,
            color = BacalahColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
private fun ChapterRowSkeleton(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SkeletonBox(modifier = Modifier.fillMaxWidth(0.6f).height(16.dp), radius = 8.dp)
            Spacer(modifier = Modifier.height(8.dp))
            SkeletonBox(modifier = Modifier.fillMaxWidth(0.85f).height(12.dp), radius = 8.dp)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChapterListItem(
    row: ChapterRow,
    chosen: Chapter?,
    progressRead: Map<ChapterId, app.bacalah.core.data.ReadingProgress>,
    downloads: Map<ChapterId, Download>,
    onOpen: (Chapter) -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.PressSpring,
        label = "chapterRowPress",
    )

    val displayChapter = chosen ?: row.chapters.firstOrNull()
    val metaChapter = displayChapter
    val groupLabel = metaChapter?.groups
        ?.map { it.name }
        ?.filter { it.isNotBlank() }
        ?.distinct()
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(", ")
        ?: "Unknown group"
    val metaLine = if (metaChapter != null) {
        "$groupLabel · ${Labels.pagesLabel(metaChapter.pages)} · ${Labels.date(metaChapter.publishAt)}"
    } else {
        groupLabel
    }
    val isRead = chosen?.let { progressRead[it.id]?.completed == true } ?: false
    val downloadStates = row.chapters.mapNotNull { downloads[it.id]?.state }
    val downloadIndicator = when {
        DownloadState.COMPLETED in downloadStates -> DownloadState.COMPLETED
        DownloadState.DOWNLOADING in downloadStates || DownloadState.QUEUED in downloadStates -> DownloadState.DOWNLOADING
        DownloadState.PAUSED in downloadStates || DownloadState.FAILED in downloadStates -> DownloadState.PAUSED
        else -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { displayChapter?.let(onOpen) },
                onLongClick = onOpenSheet,
            )
            .padding(start = 16.dp, end = if (row.chapters.size > 1) 4.dp else 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = Labels.chapterHeading(row.volume, row.number, row.title),
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isRead) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Read",
                    tint = BacalahColors.Ember,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            when (downloadIndicator) {
                DownloadState.COMPLETED -> {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Downloaded",
                        tint = BacalahColors.Ember,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = BacalahColors.Ember,
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                DownloadState.PAUSED, DownloadState.FAILED -> {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Download paused",
                        tint = BacalahColors.TextTertiary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                null -> Unit
            }
        }

        if (row.chapters.size > 1) {
            IconButton(onClick = onOpenSheet, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Versions and options",
                    tint = BacalahColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.detailsTabItems(
    manga: app.bacalah.core.model.Manga,
    statsVotes: Int?,
    average: Double?,
    bayesian: Double?,
    distribution: Map<Int, Int>,
    follows: Long,
    comments: Int?,
    descriptionExpanded: Boolean,
    onToggleDescription: () -> Unit,
    direction: ReadingDirection,
    onDirectionChange: (ReadingDirection) -> Unit,
    allChosenCompleted: Boolean,
    onDownloadAllClick: () -> Unit,
    onMarkSeriesRead: (Boolean) -> Unit,
    onOpenMangaDex: () -> Unit,
) {
    item(key = "description") {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(top = 32.dp)) {
            SectionHeading(text = "Description")
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = manga.description?.takeIf { it.isNotBlank() } ?: "No description available.",
                style = MaterialTheme.typography.bodyMedium,
                color = BacalahColors.TextPrimary,
                maxLines = if (descriptionExpanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis,
            )
            if (!manga.description.isNullOrBlank()) {
                TextButton(
                    onClick = onToggleDescription,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (descriptionExpanded) "Less" else "More",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.Ember,
                    )
                }
            }
        }
    }

    if (manga.altTitles.isNotEmpty()) {
        item(key = "alt_titles") {
            DetailSection(title = "Alternative titles") {
                Text(
                    text = manga.altTitles.distinct().joinToString("\n"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.TextSecondary,
                )
            }
        }
    }

    item(key = "credits_info") {
        DetailSection(title = "Information") {
            val authors = manga.authors.filter { it.isNotBlank() }
            val artists = manga.artists.filter { it.isNotBlank() }
            if (authors.isNotEmpty()) InfoRow("Authors", authors.joinToString(", "))
            if (artists.isNotEmpty()) InfoRow("Artists", artists.joinToString(", "))
            InfoRow("Status", manga.status.displayName())
            InfoRow("Year", manga.year?.toString() ?: "Unknown")
            InfoRow("Content rating", manga.contentRating.displayName())
            InfoRow(
                "Original language",
                manga.originalLanguage.takeIf { it.isNotBlank() }?.let { Labels.languageName(it) } ?: "Unknown",
            )
            val lastVol = manga.lastVolume
            val lastCh = manga.lastChapter
            if (!lastVol.isNullOrBlank()) InfoRow("Last volume", lastVol)
            if (!lastCh.isNullOrBlank()) InfoRow("Last chapter", Labels.chapterShort(lastCh))
        }
    }

    item(key = "rating_block") {
        DetailSection(title = "Ratings") {
            RatingCard(
                score = average ?: bayesian,
                votes = statsVotes,
                distribution = distribution,
                follows = follows,
                comments = comments,
            )
        }
    }

    item(key = "direction") {
        DetailSection(title = "Reading direction") {
            ReadingDirectionSegments(
                selected = direction,
                onSelect = onDirectionChange,
            )
        }
    }

    item(key = "series_actions") {
        DetailSection(title = "Actions") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TonalActionRow(
                    label = "Download all chapters",
                    icon = Icons.Rounded.Download,
                    onClick = onDownloadAllClick,
                )
                TonalActionRow(
                    label = if (allChosenCompleted) "Mark series as unread" else "Mark series as read",
                    icon = Icons.Rounded.CheckCircle,
                    onClick = { onMarkSeriesRead(!allChosenCompleted) },
                )
                TonalActionRow(
                    label = "Open on MangaDex",
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = onOpenMangaDex,
                )
            }
        }
    }
}

@Composable
private fun DetailSection(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 20.dp).padding(top = 32.dp)) {
        SectionHeading(text = title)
        Spacer(modifier = Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextSecondary,
            modifier = Modifier.weight(0.43f),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextPrimary,
            modifier = Modifier.weight(0.57f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatingCard(
    score: Double?,
    votes: Int?,
    distribution: Map<Int, Int>,
    follows: Long,
    comments: Int?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = score?.let { Labels.decimal(it) } ?: "—",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.padding(bottom = 4.dp)) {
                if (votes != null) {
                    Text(
                        text = "${Labels.compactCount(votes.toLong())} votes",
                        style = MaterialTheme.typography.bodySmall,
                        color = BacalahColors.TextSecondary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        val maxBucket = maxOf(1, distribution.values.maxOrNull() ?: 0)
        val barAreaHeight = 72.dp
        Row(
            modifier = Modifier.fillMaxWidth().height(barAreaHeight),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (star in 1..10) {
                val count = distribution[star] ?: 0
                val fraction = (count.toFloat() / maxBucket).coerceIn(0f, 1f)
                val barHeight = maxOf(2.dp, barAreaHeight * fraction)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(barHeight)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(if (count > 0) BacalahColors.Ember else BacalahColors.Ink800),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = "1 star", style = MaterialTheme.typography.bodySmall, color = BacalahColors.TextTertiary)
            Text(text = "10 stars", style = MaterialTheme.typography.bodySmall, color = BacalahColors.TextTertiary)
        }
        Spacer(modifier = Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${Labels.compactCount(follows)} followers",
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
                maxLines = 1,
            )
            if (comments != null) {
                Text(
                    text = "${Labels.compactCount(comments.toLong())} comments",
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TonalActionRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = BacalahColors.TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSheet(
    inLibrary: Boolean,
    currentStatus: ReadingStatus?,
    onSelect: (ReadingStatus) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BacalahColors.Ink900,
        scrimColor = Color.Black.copy(alpha = 0.5f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "Library status",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            ReadingStatus.entries.forEach { status ->
                val selected = inLibrary && status == (currentStatus ?: ReadingStatus.READING)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(status) }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = status.displayName(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(imageVector = Icons.Rounded.Check, contentDescription = null, tint = BacalahColors.Ember)
                    }
                }
            }
            if (inLibrary) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = BacalahColors.Hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onRemove)
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Remove from library",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.Ember,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterOptionsSheet(
    row: ChapterRow,
    preferredGroupIds: List<app.bacalah.core.model.GroupId>,
    chosen: Chapter?,
    progressRead: Map<ChapterId, app.bacalah.core.data.ReadingProgress>,
    downloads: Map<ChapterId, Download>,
    onOpenVersion: (Chapter) -> Unit,
    onPreferGroup: (app.bacalah.core.model.ScanlationGroup) -> Unit,
    onMarkRead: (ChapterId, Boolean) -> Unit,
    onDownload: (ChapterId) -> Unit,
    onDeleteDownload: (ChapterId) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BacalahColors.Ink900,
        scrimColor = Color.Black.copy(alpha = 0.5f),
    ) {
        val target = chosen ?: row.chapters.firstOrNull()
        val isRead = target?.let { progressRead[it.id]?.completed == true } ?: false
        val download = target?.let { downloads[it.id] }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        ) {
            item(key = "sheet_title") {
                Text(
                    text = Labels.chapterHeading(row.volume, row.number, row.title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            if (row.chapters.size > 1) {
                item(key = "versions_heading") {
                    Text(
                        text = "Read with another group",
                        style = MaterialTheme.typography.titleMedium,
                        color = BacalahColors.TextPrimary,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                items(row.chapters, key = { "version_${it.id.value}" }) { version ->
                    val groupLabel = version.groups.joinToString(", ") { it.name }.ifBlank { "Unknown group" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenVersion(version) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = groupLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = BacalahColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${Labels.pagesLabel(version.pages)} · ${Labels.date(version.publishAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BacalahColors.TextSecondary,
                            )
                        }
                        version.groups.firstOrNull()?.let { group ->
                            val alreadyPreferred = preferredGroupIds.firstOrNull() == group.id
                            TextButton(
                                onClick = { onPreferGroup(group) },
                                enabled = !alreadyPreferred,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = if (alreadyPreferred) "Preferred" else "Prefer this group",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (alreadyPreferred) BacalahColors.TextTertiary else BacalahColors.Ember,
                                )
                            }
                        }
                    }
                }
                item(key = "actions_divider") {
                    HorizontalDivider(
                        color = BacalahColors.Hairline,
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }

            item(key = "mark_read_action") {
                SheetActionRow(
                    text = if (isRead) "Mark as unread" else "Mark as read",
                    onClick = { target?.let { onMarkRead(it.id, !isRead) } },
                    enabled = target != null,
                )
            }
            if (target != null && chosen != null) {
                item(key = "download_action") {
                    SheetActionRow(
                        text = if (download != null) "Delete download" else "Download",
                        onClick = {
                            if (download != null) onDeleteDownload(target.id) else onDownload(target.id)
                        },
                    )
                }
            }
            if (row.chapters.size <= 1 && row.chapters.isNotEmpty()) {
                item(key = "prefer_single") {
                    val group = row.chapters.first().groups.firstOrNull()
                    if (group != null) {
                        val alreadyPreferred = preferredGroupIds.firstOrNull() == group.id
                        TextButton(
                            onClick = { onPreferGroup(group) },
                            enabled = !alreadyPreferred,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = if (alreadyPreferred) "Preferred" else "Prefer this group",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (alreadyPreferred) BacalahColors.TextTertiary else BacalahColors.Ember,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetActionRow(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) BacalahColors.TextPrimary else BacalahColors.TextTertiary,
        )
    }
}
