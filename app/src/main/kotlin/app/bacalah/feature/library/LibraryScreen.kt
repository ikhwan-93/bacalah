package app.bacalah.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.data.LibraryEntry
import app.bacalah.core.download.DownloadState
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingStatus
import app.bacalah.ui.LocalCoverTransitionKey
import app.bacalah.ui.LocalSharedTransitionScope
import app.bacalah.ui.components.CoverImage
import app.bacalah.ui.components.EmptyState
import app.bacalah.ui.components.Pill
import app.bacalah.ui.components.SkeletonBox
import app.bacalah.ui.displayName
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    container: AppContainer,
    animatedVisibilityScope: AnimatedVisibilityScope,
    initialShowDownloads: Boolean,
    onOpenManga: (MangaId) -> Unit,
    onOpenReader: (MangaId, ChapterId, Int) -> Unit,
    onSearchClick: () -> Unit,
) {
    val viewModel: LibraryViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                LibraryViewModel(container.library, container.downloads, container.manga)
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val coverTransitionKeyState = LocalCoverTransitionKey.current
    var initialStaggerActive by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(state.libraryLoaded, state.filteredEntries.isNotEmpty(), reducedMotion) {
        if (!state.libraryLoaded || state.filteredEntries.isEmpty()) return@LaunchedEffect
        if (reducedMotion) {
            initialStaggerActive = false
            return@LaunchedEffect
        }
        delay(600)
        initialStaggerActive = false
    }

    LaunchedEffect(initialShowDownloads) {
        if (initialShowDownloads) viewModel.showDownloads(true)
    }
    BackHandler(enabled = state.showDownloads) {
        viewModel.showDownloads(false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding(),
    ) {
        LibraryTopBar(
            showDownloads = state.showDownloads,
            onBackToGrid = { viewModel.showDownloads(false) },
        )

        if (state.showDownloads) {
            DownloadsBody(
                downloads = state.downloads,
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onCancel = viewModel::cancel,
                onOpenReader = onOpenReader,
            )
        } else {
            Spacer(modifier = Modifier.height(12.dp))
            FilterChipsRow(
                filter = state.filter,
                onSelect = viewModel::setFilter,
            )
            Spacer(modifier = Modifier.height(16.dp))
            DownloadsEntryRow(
                summary = downloadSummary(state.downloads.map { it.download }),
                onClick = { viewModel.showDownloads(true) },
            )
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
            ) {
                when {
                    !state.libraryLoaded -> LibrarySkeletonGrid()
                    state.entries.isEmpty() -> LibraryEmptyState(onSearchClick = onSearchClick)
                    state.filteredEntries.isEmpty() -> {
                        Text(
                            text = "Nothing here in this status",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BacalahColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 20.dp),
                        )
                    }
                    else -> {
                        LibraryGrid(
                            entries = state.filteredEntries,
                            initialStaggerActive = initialStaggerActive,
                            reducedMotion = reducedMotion,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onOpenManga = { mangaId, key ->
                                coverTransitionKeyState.value = key
                                onOpenManga(mangaId)
                            },
                            onStatusSheet = viewModel::openStatusSheet,
                        )
                    }
                }
            }
        }
    }

    val sheetMangaId = state.statusSheetMangaId
    if (sheetMangaId != null) {
        val currentStatus = state.entries.firstOrNull { it.manga.id == sheetMangaId }?.status
        LibraryStatusSheet(
            currentStatus = currentStatus,
            onSelect = { status -> viewModel.setStatus(sheetMangaId, status) },
            onRemove = { viewModel.remove(sheetMangaId) },
            onDismiss = viewModel::closeStatusSheet,
        )
    }
}

@Composable
private fun LibraryTopBar(showDownloads: Boolean, onBackToGrid: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = if (showDownloads) 8.dp else 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDownloads) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBackToGrid),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to library",
                    tint = BacalahColors.TextPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Downloads",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
            )
        } else {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun FilterChipsRow(filter: ReadingStatus?, onSelect: (ReadingStatus?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Pill(text = "All", selected = filter == null, onClick = { onSelect(null) })
        ReadingStatus.entries.forEach { status ->
            Pill(
                text = status.displayName(),
                selected = filter == status,
                onClick = { onSelect(status) },
            )
        }
    }
}

@Composable
private fun DownloadsEntryRow(summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = BacalahColors.TextSecondary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Downloads",
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun LibrarySkeletonGrid() {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(count = 6, key = { "skeleton_$it" }) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f),
                    radius = 16.dp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(16.dp),
                    radius = 6.dp,
                )
                Spacer(modifier = Modifier.height(6.dp))
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(12.dp),
                    radius = 6.dp,
                )
            }
        }
    }
}

@Composable
private fun LibraryEmptyState(onSearchClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = BacalahColors.TextSecondary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
        EmptyState(
            title = "Nothing saved yet",
            actionLabel = "Find something in Search",
            onAction = onSearchClick,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun LibraryGrid(
    entries: List<LibraryEntry>,
    initialStaggerActive: Boolean,
    reducedMotion: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenManga: (MangaId, String) -> Unit,
    onStatusSheet: (MangaId) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(
            items = entries,
            key = { _, entry -> entry.manga.id.value },
        ) { index, entry ->
            LibraryCard(
                entry = entry,
                index = index,
                animateInitial = initialStaggerActive && index < 8 && !reducedMotion,
                reducedMotion = reducedMotion,
                animatedVisibilityScope = animatedVisibilityScope,
                onOpenManga = onOpenManga,
                onStatusSheet = onStatusSheet,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun LibraryCard(
    entry: LibraryEntry,
    index: Int,
    animateInitial: Boolean,
    reducedMotion: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenManga: (MangaId, String) -> Unit,
    onStatusSheet: (MangaId) -> Unit,
) {
    val startHidden = remember { animateInitial }
    val alpha = remember { Animatable(if (startHidden) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (startHidden) {
            delay(minOf(index, 7) * 30L)
            alpha.animateTo(1f, animationSpec = Motion.EffectsTween)
        } else {
            alpha.snapTo(1f)
        }
    }

    val coverKey = "cover-library-${entry.manga.id.value}"
    val sts = LocalSharedTransitionScope.current
    val sharedModifier = with(sts) {
        Modifier.sharedElement(
            rememberSharedContentState(key = coverKey),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.PressSpring,
        label = "libraryPressScale",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                this.alpha = alpha.value
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { onOpenManga(entry.manga.id, coverKey) },
                onLongClick = { onStatusSheet(entry.manga.id) },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        ) {
            CoverImage(
                url = entry.manga.coverUrl(512),
                contentDescription = entry.manga.title,
                radius = 16.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .then(sharedModifier),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onStatusSheet(entry.manga.id) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(BacalahColors.Ink950.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Library options",
                        tint = BacalahColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = entry.manga.title,
            style = MaterialTheme.typography.titleMedium,
            color = BacalahColors.TextPrimary,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = entry.status.displayName(),
            style = MaterialTheme.typography.bodySmall,
            color = BacalahColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DownloadsBody(
    downloads: List<DownloadRowUi>,
    onPause: (ChapterId) -> Unit,
    onResume: (ChapterId) -> Unit,
    onCancel: (ChapterId) -> Unit,
    onOpenReader: (MangaId, ChapterId, Int) -> Unit,
) {
    if (downloads.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                title = "No downloads yet",
                body = "Download chapters from a manga's details page to read offline.",
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(items = downloads, key = { it.download.chapterId.value }) { row ->
            DownloadRowCard(
                row = row,
                onPause = { onPause(row.download.chapterId) },
                onResume = { onResume(row.download.chapterId) },
                onCancel = { onCancel(row.download.chapterId) },
                onOpen = if (row.download.state == DownloadState.COMPLETED) {
                    { onOpenReader(row.download.mangaId, row.download.chapterId, 0) }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun DownloadRowCard(
    row: DownloadRowUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    val download = row.download
    val cardClickModifier = if (onOpen != null) {
        Modifier.clickable(role = Role.Button, onClick = onOpen)
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .then(cardClickModifier)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            CoverImage(
                url = row.coverUrl,
                contentDescription = row.title,
                radius = 10.dp,
                modifier = Modifier.size(width = 56.dp, height = 80.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = BacalahColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = row.chapterHeading,
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val active = download.state == DownloadState.DOWNLOADING ||
                    download.state == DownloadState.QUEUED ||
                    download.state == DownloadState.PAUSED
                if (active) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (download.pagesTotal > 0) {
                                (download.pagesDone.toFloat() / download.pagesTotal).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = BacalahColors.EmberBright,
                        trackColor = BacalahColors.Ink800,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${download.pagesDone} / ${download.pagesTotal}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = BacalahColors.TextSecondary,
                    )
                } else {
                    Spacer(modifier = Modifier.height(6.dp))
                }

                val stateLabel = when (download.state) {
                    DownloadState.QUEUED -> "Queued"
                    DownloadState.DOWNLOADING -> "Downloading"
                    DownloadState.PAUSED -> "Paused"
                    DownloadState.FAILED -> "Failed · Retry"
                    DownloadState.COMPLETED -> "Saved"
                }
                val stateColor = when (download.state) {
                    DownloadState.DOWNLOADING, DownloadState.FAILED -> BacalahColors.Ember
                    else -> BacalahColors.TextSecondary
                }
                if (download.state == DownloadState.FAILED) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onResume)
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = stateColor,
                        )
                    }
                } else {
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = stateColor,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        ) {
            when (download.state) {
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                    DownloadTextButton(text = "Pause", color = BacalahColors.TextPrimary, onClick = onPause)
                    DownloadTextButton(text = "Cancel", color = BacalahColors.TextSecondary, onClick = onCancel)
                }
                DownloadState.PAUSED -> {
                    DownloadTextButton(text = "Resume", color = BacalahColors.TextPrimary, onClick = onResume)
                    DownloadTextButton(text = "Cancel", color = BacalahColors.TextSecondary, onClick = onCancel)
                }
                DownloadState.FAILED -> {
                    DownloadTextButton(text = "Cancel", color = BacalahColors.TextSecondary, onClick = onCancel)
                }
                DownloadState.COMPLETED -> {
                    DownloadTextButton(text = "Delete download", color = BacalahColors.TextSecondary, onClick = onCancel)
                }
            }
        }
    }
}

@Composable
private fun DownloadTextButton(text: String, color: Color, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryStatusSheet(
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
                val selected = currentStatus == status
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onSelect(status) }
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
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = BacalahColors.Ember,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = BacalahColors.Hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onRemove)
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Remove from library",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.EmberBright,
                )
            }
        }
    }
}
