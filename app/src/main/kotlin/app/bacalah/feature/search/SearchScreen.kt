package app.bacalah.feature.search

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag
import app.bacalah.ui.LocalCoverTransitionKey
import app.bacalah.ui.LocalSharedTransitionScope
import app.bacalah.ui.components.CoverImage
import app.bacalah.ui.components.ErrorStrip
import app.bacalah.ui.components.Pill
import app.bacalah.ui.components.SectionHeading
import app.bacalah.ui.components.SkeletonBox
import app.bacalah.ui.displayName
import app.bacalah.ui.theme.BacalahColors
import app.bacalah.ui.theme.LocalReducedMotion
import app.bacalah.ui.theme.Motion
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenManga: (MangaId) -> Unit,
) {
    val model: SearchViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SearchViewModel(container.search, container.settings)
            }
        },
    )
    val state by model.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val coverTransitionKeyState = LocalCoverTransitionKey.current

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to listState.layoutInfo.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (totalItems > 0 && lastVisibleIndex != null && lastVisibleIndex >= totalItems - 5) {
                    model.loadMore()
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchFieldPill(
                query = state.query,
                onQueryChange = model::setQuery,
                onSubmit = {
                    model.submit()
                    keyboardController?.hide()
                },
                onClear = {
                    model.setQuery("")
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            FilterButton(
                activeCount = state.activeFilterCount,
                onClick = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    model.openFilters()
                },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.results.isNotEmpty() -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.loading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(BacalahColors.Ember),
                            )
                        }
                        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            SearchResultsList(
                                state = state,
                                listState = listState,
                                animatedVisibilityScope = animatedVisibilityScope,
                                onOpenManga = { mangaId, key ->
                                    coverTransitionKeyState.value = key
                                    onOpenManga(mangaId)
                                },
                                onLoadMore = model::loadMore,
                            )
                        }
                    }
                }

                state.loading && state.results.isEmpty() -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                    ) {
                        items(count = 6, key = { "skeleton_$it" }) {
                            SearchSkeletonRow()
                        }
                    }
                }

                !state.loading && state.error != null && state.results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    ) {
                        ErrorStrip(
                            message = state.error.orEmpty(),
                            onRetry = model::retry,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                !state.loading && state.hasSearched && state.results.isEmpty() && state.error == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Nothing matched. Try fewer words or another filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BacalahColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                else -> {
                    SearchIdleState(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                    )
                }
            }
        }
    }

    if (state.filterSheetOpen) {
        FilterSheet(
            state = state,
            onDismiss = model::closeFilters,
            onToggleStatus = model::toggleStatus,
            onToggleDemographic = model::toggleDemographic,
            onSetYear = model::setYear,
            onSetSort = model::setDraftSort,
            onCycleGenre = model::cycleGenre,
            onReset = model::resetDraft,
            onRetryTags = model::retryTags,
            onApply = model::applyFilters,
        )
    }
}

@Composable
private fun SearchFieldPill(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(BacalahColors.Ink800)
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = BacalahColors.TextSecondary,
            modifier = Modifier.size(20.dp),
        )
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = BacalahColors.TextPrimary),
            cursorBrush = SolidColor(BacalahColors.Ember),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search manga",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BacalahColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = BacalahColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Spacer(modifier = Modifier.width(12.dp))
        }
    }
}

@Composable
private fun FilterButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(BacalahColors.Ink800)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Search filters",
                tint = BacalahColors.TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        if (activeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = 2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(BacalahColors.Ember),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "$activeCount",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = BacalahColors.OnEmber,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SearchResultsList(
    state: SearchUiState,
    listState: LazyListState,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenManga: (MangaId, String) -> Unit,
    onLoadMore: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
    ) {
        item(key = "total_count") {
            Text(
                text = "${state.total} results",
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
            )
        }
        items(
            items = state.results,
            key = { it.id.value },
        ) { manga ->
            SearchResultRow(
                manga = manga,
                animatedVisibilityScope = animatedVisibilityScope,
                onClick = {
                    val key = "cover-search-${manga.id.value}"
                    onOpenManga(manga.id, key)
                },
            )
        }
        when {
            state.loadingMore -> {
                item(key = "paging_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = BacalahColors.Ember,
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
            state.pagingError != null -> {
                item(key = "paging_error") {
                    ErrorStrip(
                        message = state.pagingError,
                        onRetry = onLoadMore,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SearchResultRow(
    manga: Manga,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
) {
    val key = "cover-search-${manga.id.value}"
    val sts = LocalSharedTransitionScope.current
    val sharedModifier = with(sts) {
        Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember(manga.id) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.PressSpring,
        label = "searchRowPressScale",
    )

    val metaParts = buildList {
        add(manga.status.displayName())
        manga.year?.let { add(it.toString()) }
        if (manga.tags.isNotEmpty()) add("${manga.tags.size} tags")
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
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
            url = manga.coverUrl(256),
            contentDescription = manga.title,
            radius = 10.dp,
            modifier = Modifier
                .size(width = 56.dp, height = 80.dp)
                .then(sharedModifier),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.padding(top = 4.dp)) {
            Text(
                text = manga.title,
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = metaParts,
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchSkeletonRow() {
    Row(modifier = Modifier.fillMaxWidth()) {
        SkeletonBox(
            modifier = Modifier.size(width = 56.dp, height = 80.dp),
            radius = 10.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.padding(top = 8.dp)) {
            SkeletonBox(modifier = Modifier.width(200.dp).height(16.dp), radius = 6.dp)
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBox(modifier = Modifier.width(112.dp).height(12.dp), radius = 6.dp)
        }
    }
}

@Composable
private fun SearchIdleState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = BacalahColors.TextSecondary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Search MangaDex",
            style = MaterialTheme.typography.headlineSmall,
            color = BacalahColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Search by title, genre, status or year",
            style = MaterialTheme.typography.bodyMedium,
            color = BacalahColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    state: SearchUiState,
    onDismiss: () -> Unit,
    onToggleStatus: (PublicationStatus) -> Unit,
    onToggleDemographic: (String) -> Unit,
    onSetYear: (Int?) -> Unit,
    onSetSort: (SearchSort) -> Unit,
    onCycleGenre: (String) -> Unit,
    onReset: () -> Unit,
    onRetryTags: () -> Unit,
    onApply: () -> Unit,
) {
    val draft = state.draftFilters
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BacalahColors.Ink900,
        scrimColor = Color.Black.copy(alpha = 0.5f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Filters",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                SectionHeading(text = "Sort", modifier = Modifier.padding(top = 20.dp, bottom = 12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    SearchSort.entries.forEach { sort ->
                        Pill(
                            text = sort.label,
                            selected = draft.sort == sort,
                            onClick = { onSetSort(sort) },
                        )
                    }
                }

                SectionHeading(text = "Status", modifier = Modifier.padding(top = 32.dp, bottom = 12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    listOf(
                        PublicationStatus.ONGOING,
                        PublicationStatus.COMPLETED,
                        PublicationStatus.HIATUS,
                        PublicationStatus.CANCELLED,
                    ).forEach { status ->
                        Pill(
                            text = status.displayName(),
                            selected = status in draft.status,
                            onClick = { onToggleStatus(status) },
                        )
                    }
                }

                SectionHeading(text = "Demographics", modifier = Modifier.padding(top = 32.dp, bottom = 12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    listOf(
                        "shounen" to "Shounen",
                        "shoujo" to "Shoujo",
                        "seinen" to "Seinen",
                        "josei" to "Josei",
                    ).forEach { (id, label) ->
                        Pill(
                            text = label,
                            selected = id in draft.demographics,
                            onClick = { onToggleDemographic(id) },
                        )
                    }
                }

                SectionHeading(text = "Year", modifier = Modifier.padding(top = 32.dp, bottom = 12.dp))
                YearPicker(
                    selectedYear = draft.year,
                    onSetYear = onSetYear,
                )

                SectionHeading(text = "Genres", modifier = Modifier.padding(top = 32.dp, bottom = 4.dp))
                Text(
                    text = "Tap to include, tap again to exclude",
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                when {
                    state.tagsLoading && state.tags.isEmpty() -> {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            repeat(12) {
                                SkeletonBox(
                                    modifier = Modifier.size(width = 96.dp, height = 48.dp),
                                    radius = 24.dp,
                                )
                            }
                        }
                    }
                    state.tagsError != null && state.tags.isEmpty() -> {
                        ErrorStrip(
                            message = state.tagsError,
                            onRetry = onRetryTags,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    else -> {
                        val genreTags = state.tags.filter { it.group == "genre" || it.group == "theme" }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                            modifier = Modifier.padding(bottom = 20.dp),
                        ) {
                            genreTags.forEach { tag ->
                                GenreChip(
                                    tag = tag,
                                    included = tag.id in draft.genres,
                                    excluded = tag.id in draft.excludedGenres,
                                    onClick = { onCycleGenre(tag.id) },
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BacalahColors.Ink900)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onReset,
                    colors = ButtonDefaults.textButtonColors(contentColor = BacalahColors.TextSecondary),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = "Reset", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BacalahColors.Ember,
                        contentColor = BacalahColors.OnEmber,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = "Show results", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun YearPicker(
    selectedYear: Int?,
    onSetYear: (Int?) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(BacalahColors.Ink800)
                .clickable { expanded = true }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = selectedYear?.toString() ?: "Any year",
                style = MaterialTheme.typography.labelLarge,
                color = BacalahColors.TextPrimary,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = BacalahColors.TextSecondary,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = BacalahColors.Ink900,
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text(text = "Any year", style = MaterialTheme.typography.labelLarge, color = BacalahColors.TextPrimary) },
                onClick = {
                    onSetYear(null)
                    expanded = false
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            for (year in 2026 downTo 1990) {
                DropdownMenuItem(
                    text = { Text(text = "$year", style = MaterialTheme.typography.labelLarge, color = BacalahColors.TextPrimary) },
                    onClick = {
                        onSetYear(year)
                        expanded = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun GenreChip(
    tag: Tag,
    included: Boolean,
    excluded: Boolean,
    onClick: () -> Unit,
) {
    val background = when {
        included -> BacalahColors.Ember
        excluded -> Color.Transparent
        else -> BacalahColors.Ink800
    }
    val contentColor = when {
        included -> BacalahColors.OnEmber
        else -> BacalahColors.TextPrimary
    }
    Row(
        modifier = Modifier
            .semantics {
                stateDescription = if (included) "Included" else if (excluded) "Excluded" else ""
            }
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .height(48.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .clip(CircleShape)
                .background(background)
                .then(
                    if (excluded) {
                        Modifier.border(1.dp, BacalahColors.Ember, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (included) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (excluded) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = tag.name,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
        }
    }
}
