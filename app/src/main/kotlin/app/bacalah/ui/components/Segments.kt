package app.bacalah.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bacalah.core.model.ReadingDirection
import app.bacalah.ui.theme.BacalahColors

private val ReadingDirectionSegmentsOptions = listOf(
    ReadingDirection.RIGHT_TO_LEFT to "Right to left",
    ReadingDirection.LEFT_TO_RIGHT to "Left to right",
    ReadingDirection.VERTICAL to "Vertical",
)

/**
 * Segmented reading direction control. A single-row equal-width bar at normal font scales;
 * switches to wrapping pills once the system font scale makes a single row unreadable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingDirectionSegments(
    selected: ReadingDirection,
    onSelect: (ReadingDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val largeFont = LocalDensity.current.fontScale >= 1.4f
    if (largeFont) {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReadingDirectionSegmentsOptions.forEach { (value, label) ->
                ReadingDirectionSegment(
                    label = label,
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    shape = CircleShape,
                    modifier = Modifier,
                )
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(BacalahColors.Ink800)
                .padding(4.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReadingDirectionSegmentsOptions.forEach { (value, label) ->
                ReadingDirectionSegment(
                    label = label,
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ReadingDirectionSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (selected) BacalahColors.Ember else BacalahColors.Ink800)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) BacalahColors.OnEmber else BacalahColors.TextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
