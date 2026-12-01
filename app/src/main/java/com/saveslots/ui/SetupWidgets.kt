package com.saveslots.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*

/* Building blocks for setup and launcher setup pages (LauncherSetup), so they look alike. */

/** A titled group of settings. */
@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = AccentCyan)
        HorizontalDivider(color = CardBorder)
        content()
    }
}

/** A folder setting: label, path, and "Change" (the whole row is one focus stop). */
@Composable
internal fun FolderRow(label: String, path: String, onChange: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().clickable(onClick = onChange).padding(4.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextPrimary)
            Text(path, color = TextSecondary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        Text("Change", color = AccentCyan, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

@Composable
internal fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, color = TextPrimary)
    }
}

@Composable
internal fun Label(text: String) =
    Text(text, color = TextSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))

/** A problem to fix, highlighted. */
@Composable
internal fun Banner(text: String) {
    Text(
        text, color = TextPrimary,
        modifier = Modifier.fillMaxWidth().background(DangerRed.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).padding(12.dp)
    )
}

/** One choice in a save-folder menu: a layout at its default (or detected) folder. */
data class LocationChoiceUi(
    val layoutId: String,
    val baseDir: String,
    val label: String,
    val preview: String,                  // the folder it means, for display
    val selected: Boolean,
    val detected: String?                 // why SaveSlots thinks the emulator uses it, if it does
)

/**
 * Where a profile looks for saves: each layout with the folder it means, the one SaveSlots
 * detected marked, and Browse. ▲▼ choose, A picks, B cancels; touch: tap a choice.
 * [current] is the folder in use (shown under Browse when it's none of the [locations]).
 */
@Composable
internal fun SaveFolderMenu(
    title: String,
    current: String?,
    locations: List<LocationChoiceUi>,
    canBrowse: Boolean,
    onPick: (LocationChoiceUi) -> Unit,
    onBrowse: () -> Unit,
    onDismiss: () -> Unit
) {
    val count = locations.size + if (canBrowse) 1 else 0
    var highlighted by remember { mutableIntStateOf(locations.indexOfFirst { it.selected }.coerceAtLeast(0)) }
    fun pick(i: Int) = if (i < locations.size) onPick(locations[i]) else onBrowse()

    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(count - 1)
            PadButton.A -> if (count > 0) pick(highlighted)
            else -> {}
        }
    }) {
        Text("Save folder", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Text(title, color = TextSecondary)
        Spacer(Modifier.height(12.dp))
        val pad = LocalGamepad.current.padActive
        @Composable
        fun Choice(i: Int, selected: Boolean, content: @Composable ColumnScope.() -> Unit) {
            val shape = RoundedCornerShape(10.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .border(2.dp, if (pad && i == highlighted) AccentCyan else Color.Transparent, shape)
                    .focusProperties { canFocus = false }
                    .clickable { pick(i) }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                RadioButton(selected = selected, onClick = null)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f), content = content)
            }
        }
        locations.forEachIndexed { i, loc ->
            Choice(i, loc.selected) {
                Text(loc.label, color = TextPrimary)
                Text(loc.preview, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace)
                loc.detected?.let {
                    Text("Detected: $it", color = ActiveGreen, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (canBrowse) {
            val custom = locations.none { it.selected }
            Choice(locations.size, custom) {
                Text("Browse for a folder…", color = AccentCyan)
                if (custom) current?.let {
                    Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        PadHints("▲▼" to "Choose", "A" to "Select", "B" to "Cancel")
    }
}
