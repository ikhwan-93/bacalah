package app.bacalah.feature.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bacalah.core.AppContainer
import app.bacalah.core.AppInfo
import app.bacalah.core.format.Labels
import app.bacalah.core.model.ReadingDirection
import app.bacalah.ui.components.SectionHeading
import app.bacalah.ui.theme.BacalahColors
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val CuratedLanguageCodes = listOf(
    "en", "id", "ja", "ko", "zh", "es", "pt-br", "fr",
    "de", "it", "ru", "ar", "tr", "pl", "vi", "th",
)

internal fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = 1024.0 * 1024.0
    return if (bytes < mb) {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", bytes / mb)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onOpenDownloads: () -> Unit) {
    val model: SettingsViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SettingsViewModel(container.settings, container.backup, container.downloads, container)
            }
        },
    )
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showLanguageSheet by rememberSaveable { mutableStateOf(false) }
    var confirmAdultOpen by rememberSaveable { mutableStateOf(false) }
    var pendingExportFileName by rememberSaveable { mutableStateOf("") }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refreshStorage() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val fileName = pendingExportFileName
            scope.launch {
                try {
                    val json = model.exportBackup(fileName)
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: throw IOException("The selected location could not be opened.")
                        stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    }
                    Toast.makeText(context, "Backup saved as $fileName", Toast.LENGTH_LONG).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Toast.makeText(
                        context,
                        "Backup export failed: ${t.message ?: Labels.errorMessage(t)}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.readBytes().toString(Charsets.UTF_8)
                        }
                    } ?: throw IOException("The selected file could not be opened.")
                    model.importBackup(text)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Toast.makeText(
                        context,
                        "Backup import failed: ${t.message ?: Labels.errorMessage(t)}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BacalahColors.Ink950)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = BacalahColors.TextPrimary,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            )
        }

        item(key = "heading_reading") { SettingsSectionHeader("Reading") }
        item(key = "language") {
            SettingsRow(
                title = "Language",
                trailing = {
                    Text(
                        text = Labels.languageName(state.language),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.TextSecondary,
                        textAlign = TextAlign.End,
                    )
                },
                onClick = { showLanguageSheet = true },
            )
        }
        item(key = "data_saver") {
            SettingsToggleRow(
                title = "Data saver",
                caption = "Smaller images when reading online",
                checked = state.dataSaver,
                onToggle = { model.setDataSaver(it) },
            )
        }
        item(key = "reading_direction") {
            ReadingDirectionRow(
                selected = state.readingDirection,
                onSelect = { model.setReadingDirection(it) },
            )
        }

        item(key = "heading_content") { SettingsSectionHeader("Content") }
        item(key = "adult_content") {
            SettingsToggleRow(
                title = "Show adult content",
                checked = state.showAdultContent,
                onToggle = { value ->
                    if (value) confirmAdultOpen = true else model.setShowAdultContent(false)
                },
            )
        }

        item(key = "heading_groups") { SettingsSectionHeader("Preferred groups") }
        if (state.preferredGroups.isEmpty()) {
            item(key = "groups_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(BacalahColors.Ink900)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = "Prefer a group from a manga's chapter list to see it here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.TextSecondary,
                    )
                }
            }
        } else {
            itemsIndexed(
                items = state.preferredGroups,
                key = { _, group -> "group_${group.id.value}" },
            ) { index, group ->
                PreferredGroupRow(
                    name = group.name?.takeIf { it.isNotBlank() } ?: "Group ${group.id.value.take(6)}",
                    canMoveUp = index > 0,
                    canMoveDown = index < state.preferredGroups.lastIndex,
                    onMoveUp = { model.moveGroup(group.id, up = true) },
                    onMoveDown = { model.moveGroup(group.id, up = false) },
                    onRemove = { model.removeGroup(group.id) },
                )
            }
        }

        item(key = "heading_data") { SettingsSectionHeader("Data") }
        item(key = "export_backup") {
            SettingsRow(
                title = "Export backup",
                caption = if (state.busy) null else "Save a copy to a file",
                trailing = {
                    if (state.busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = BacalahColors.Ember,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Upload,
                            contentDescription = null,
                            tint = BacalahColors.TextSecondary,
                        )
                    }
                },
                onClick = if (state.busy) {
                    null
                } else {
                    {
                        val name = "bacalah-backup-" +
                            LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) +
                            ".json"
                        pendingExportFileName = name
                        exportLauncher.launch(name)
                    }
                },
            )
        }
        item(key = "import_backup") {
            SettingsRow(
                title = "Import backup",
                caption = if (state.busy) null else "Restore from a backup file",
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = BacalahColors.TextSecondary,
                    )
                },
                onClick = if (state.busy) {
                    null
                } else {
                    {
                        importLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    }
                },
            )
        }
        item(key = "storage") {
            SettingsRow(
                title = "Downloads: ${state.completedDownloads} " +
                    "${if (state.completedDownloads == 1) "chapter" else "chapters"} · ${formatStorageSize(state.downloadBytes)}",
                caption = "Online cache: ${formatStorageSize(state.onlineBytes)}",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = BacalahColors.TextTertiary,
                    )
                },
                onClick = onOpenDownloads,
            )
        }

        item(key = "heading_about") { SettingsSectionHeader("About") }
        item(key = "version") {
            SettingsRow(
                title = "Version",
                trailing = {
                    Text(
                        text = AppInfo.VERSION,
                        style = MaterialTheme.typography.bodyMedium,
                        color = BacalahColors.TextSecondary,
                    )
                },
            )
        }
        item(key = "mangadex_attribution") {
            SettingsRow(
                title = "Data from MangaDex",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = BacalahColors.TextSecondary,
                    )
                },
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://mangadex.org")),
                        )
                    } catch (_: Exception) {
                        Toast.makeText(context, "No app available to open the link", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        item(key = "manrope_licence") {
            Text(
                text = "Typeface: Manrope — SIL Open Font License 1.1",
                style = MaterialTheme.typography.bodySmall,
                color = BacalahColors.TextSecondary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }

    if (showLanguageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLanguageSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = BacalahColors.Ink900,
            scrimColor = Color.Black.copy(alpha = 0.5f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            ) {
                Text(
                    text = "Language",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(items = CuratedLanguageCodes, key = { it }) { code ->
                        val isCurrent = code == state.language
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isCurrent) BacalahColors.Ink800 else Color.Transparent,
                                )
                                .clickable(role = Role.Button) {
                                    model.setLanguage(code)
                                    showLanguageSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = Labels.languageName(code),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isCurrent) BacalahColors.Ember else BacalahColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCurrent) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = BacalahColors.Ember,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmAdultOpen) {
        AlertDialog(
            onDismissRequest = { confirmAdultOpen = false },
            containerColor = BacalahColors.Ink900,
            titleContentColor = BacalahColors.TextPrimary,
            textContentColor = BacalahColors.TextSecondary,
            title = {
                Text(
                    text = "Show adult content?",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = "Shows 18+ titles across Home and Search",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAdultOpen = false
                        model.setShowAdultContent(true)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Show",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.Ember,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmAdultOpen = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = BacalahColors.TextSecondary,
                    )
                }
            },
        )
    }

    val report = state.importReport
    if (report != null) {
        ModalBottomSheet(
            onDismissRequest = { model.clearImportReport() },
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Backup imported",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BacalahColors.TextPrimary,
                )
                Text(
                    text = "${report.addedLibraryEntries} added, ${report.updatedRecords} updated",
                    style = MaterialTheme.typography.titleMedium,
                    color = BacalahColors.TextPrimary,
                )
                Text(
                    text = if (report.settingsApplied) {
                        "Settings were applied"
                    } else {
                        "Settings were not applied (not a fresh install)"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = BacalahColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { model.clearImportReport() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BacalahColors.Ember,
                        contentColor = BacalahColors.OnEmber,
                    ),
                ) {
                    Text(text = "Done", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Column {
        Spacer(modifier = Modifier.height(12.dp))
        SectionHeading(
            text = text,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .then(clickModifier)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
            )
            if (caption != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextSecondary,
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    caption: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onToggle,
            )
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = BacalahColors.TextPrimary,
            )
            if (caption != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = BacalahColors.TextSecondary,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BacalahColors.OnEmber,
                checkedTrackColor = BacalahColors.Ember,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = BacalahColors.TextSecondary,
                uncheckedTrackColor = BacalahColors.Ink800,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingDirectionRow(
    selected: ReadingDirection,
    onSelect: (ReadingDirection) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Default reading direction",
            style = MaterialTheme.typography.titleMedium,
            color = BacalahColors.TextPrimary,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DirectionSegment(
                label = "Right to left",
                isSelected = selected == ReadingDirection.RIGHT_TO_LEFT,
                onClick = { onSelect(ReadingDirection.RIGHT_TO_LEFT) },
            )
            DirectionSegment(
                label = "Left to right",
                isSelected = selected == ReadingDirection.LEFT_TO_RIGHT,
                onClick = { onSelect(ReadingDirection.LEFT_TO_RIGHT) },
            )
            DirectionSegment(
                label = "Vertical",
                isSelected = selected == ReadingDirection.VERTICAL,
                onClick = { onSelect(ReadingDirection.VERTICAL) },
            )
        }
    }
}

@Composable
private fun DirectionSegment(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (isSelected) BacalahColors.Ember else BacalahColors.Ink800)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isSelected) BacalahColors.OnEmber else BacalahColors.TextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PreferredGroupRow(
    name: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BacalahColors.Ink900)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            color = BacalahColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(4.dp))
        GroupIconButton(
            onClick = onMoveUp,
            enabled = canMoveUp,
            icon = Icons.Rounded.ArrowUpward,
            contentDescription = "Move group up",
            enabledTint = BacalahColors.TextPrimary,
        )
        GroupIconButton(
            onClick = onMoveDown,
            enabled = canMoveDown,
            icon = Icons.Rounded.ArrowDownward,
            contentDescription = "Move group down",
            enabledTint = BacalahColors.TextPrimary,
        )
        GroupIconButton(
            onClick = onRemove,
            enabled = true,
            icon = Icons.Rounded.Close,
            contentDescription = "Remove group",
            enabledTint = BacalahColors.TextSecondary,
        )
    }
}

@Composable
private fun GroupIconButton(
    onClick: () -> Unit,
    enabled: Boolean,
    icon: ImageVector,
    contentDescription: String,
    enabledTint: Color,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = enabledTint,
            disabledContentColor = BacalahColors.TextTertiary,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) enabledTint else BacalahColors.TextTertiary,
        )
    }
}
