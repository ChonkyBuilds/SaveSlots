package com.saveslots.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import com.saveslots.util.documentUriToPath
import com.saveslots.util.treeUriToPath

private sealed interface MenuRow {
    data class Item(val item: TrackedItemUi) : MenuRow
    data object AddFile : MenuRow
    data object AddFolder : MenuRow
    data class Info(val field: InfoFieldUi) : MenuRow
    data object ChangeSetup : MenuRow
    data object Settings : MenuRow
}

/**
 * The game's own settings (Start in the slot picker): what its slots track, which the user can
 * change — switch the emulator's entries on/off, add files and folders, remove added ones — and
 * a way on to SaveSlots' settings. ▲▼ choose, A toggles / opens, B closes; touch works too.
 */
@Composable
fun GameMenu(
    gameName: String?,
    emulatorName: String?,
    items: List<TrackedItemUi>,
    infoFields: List<InfoFieldUi>,
    note: String?,
    onToggle: (TrackedItemUi) -> Unit,
    onToggleInfo: (InfoFieldUi) -> Unit,
    onChangeSetup: (() -> Unit)?,
    onRemove: (TrackedItemUi) -> Unit,
    onAdd: (path: String, isDir: Boolean) -> Unit,
    onNote: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val rows = items.map { MenuRow.Item(it) } + listOf(MenuRow.AddFile, MenuRow.AddFolder) +
        infoFields.map { MenuRow.Info(it) } + listOfNotNull(MenuRow.ChangeSetup.takeIf { onChangeSetup != null }) +
        MenuRow.Settings
    var highlighted by remember { mutableIntStateOf(0) }
    var toRemove by remember { mutableStateOf<TrackedItemUi?>(null) }
    val noPath = "SaveSlots can only track files on this device's storage (not Downloads or cloud apps)."

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { documentUriToPath(it)?.let { p -> onAdd(p, false) } ?: onNote(noPath) }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { treeUriToPath(it)?.let { p -> onAdd(p, true) } ?: onNote(noPath) }
    }

    fun activate(i: Int) {
        highlighted = i
        when (val row = rows.getOrNull(i)) {
            is MenuRow.Item -> if (row.item.custom) toRemove = row.item else onToggle(row.item)
            MenuRow.AddFile -> filePicker.launch(arrayOf("*/*"))
            MenuRow.AddFolder -> folderPicker.launch(null)
            is MenuRow.Info -> onToggleInfo(row.field)
            MenuRow.ChangeSetup -> onChangeSetup?.invoke()
            MenuRow.Settings -> onOpenSettings()
            null -> {}
        }
    }

    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        // Read `highlighted` live: several presses can arrive before the next recomposition.
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(rows.lastIndex)
            PadButton.A -> activate(highlighted)
            else -> {}
        }
    }) {
        Text(gameName ?: "This game", color = TextPrimary, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        emulatorName?.let { Text(it, color = TextSecondary) }
        Text(
            "Each slot of this game stores the ticked files and folders. Unticked ones are left alone.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(10.dp))

        val pad = LocalGamepad.current.padActive
        Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())) {
            rows.forEachIndexed { i, row ->
                if (row is MenuRow.Info && rows.getOrNull(i - 1) !is MenuRow.Info) {
                    Text("Shown in the slot list (read from the save)", color = TextSecondary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp))
                }
                MenuRowBox(highlighted = pad && i == highlighted, onClick = { activate(i) }) {
                    when (row) {
                        is MenuRow.Item -> TrackedRow(row.item)
                        MenuRow.AddFile -> ActionText("+  Add a file…")
                        MenuRow.AddFolder -> ActionText("+  Add a folder…")
                        is MenuRow.Info -> {
                            Checkbox(checked = row.field.shown, onCheckedChange = null,
                                colors = CheckboxDefaults.colors(checkedColor = ActiveGreen))
                            Spacer(Modifier.width(6.dp))
                            Text(row.field.label, color = TextPrimary)
                        }
                        MenuRow.ChangeSetup -> ActionText("Change emulator setup (this folder or game)…", TextPrimary)
                        MenuRow.Settings -> ActionText("SaveSlots settings…", TextPrimary)
                    }
                }
            }
        }
        if (items.isNotEmpty() && items.none { it.tracked }) {
            Text("Nothing is ticked: loading a slot won't change any files.", color = AccentGold,
                style = MaterialTheme.typography.bodySmall)
        }
        note?.let { Spacer(Modifier.height(6.dp)); Text(it, color = AccentGold, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
        val onItem = (rows.getOrNull(highlighted) as? MenuRow.Item)?.item
        val onInfo = (rows.getOrNull(highlighted) as? MenuRow.Info)?.field
        PadHints("▲▼" to "Choose", "A" to when {
            onInfo != null -> if (onInfo.shown) "Hide" else "Show"
            onItem == null -> "Select"
            onItem.custom -> "Remove"
            onItem.tracked -> "Untick"
            else -> "Tick"
        }, "B" to "Close")
    }

    toRemove?.let { item ->
        PadConfirmDialog(
            title = "Stop tracking?",
            text = "${item.folder}/${item.name}\n\nSlots keep the copies they already have, and the " +
                "${if (item.isDir) "folder" else "file"} itself isn't touched.",
            confirmLabel = "Stop tracking",
            onConfirm = { onRemove(item); toRemove = null },
            onDismiss = { toRemove = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MenuRowBox(highlighted: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(highlighted) { if (highlighted) bring.bringIntoView() }
    val shape = RoundedCornerShape(10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .bringIntoViewRequester(bring)
            .fillMaxWidth()
            .clip(shape)
            .border(2.dp, if (highlighted) AccentCyan else Color.Transparent, shape)
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        content = content
    )
}

@Composable
private fun RowScope.TrackedRow(item: TrackedItemUi) {
    Checkbox(checked = item.tracked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = ActiveGreen))
    Spacer(Modifier.width(6.dp))
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (item.isDir) "▸ " else "") + item.name, color = TextPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            (item.label ?: if (item.custom) "added" else null)?.let {
                Spacer(Modifier.width(8.dp))
                Text(it, color = AccentCyan, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(item.folder, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.status, color = if (item.status.first().isDigit()) ActiveGreen else TextSecondary,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ActionText(text: String, color: Color = AccentCyan) =
    Text(text, color = color, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
