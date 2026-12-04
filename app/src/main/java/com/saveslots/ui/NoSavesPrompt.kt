package com.saveslots.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import com.saveslots.util.documentUriToPath
import com.saveslots.util.treeUriToPath

private sealed interface PromptRow {
    data class Suggestion(val s: SuggestionUi) : PromptRow
    data object PickFile : PromptRow
    data object PickFolder : PromptRow
    data object PlayWithout : PromptRow
}

/**
 * This game's slots would hold no files ([NoSavesUi]): pick the save (a suggestion named after
 * the ROM, or any file / folder), or play this once without slots. ▲▼ choose, A picks, B closes.
 */
@Composable
fun NoSavesPrompt(
    p: NoSavesUi,
    gameName: String?,
    onAdd: (path: String, isDir: Boolean) -> Unit,
    onNote: (String) -> Unit,
    onPlayWithout: () -> Unit,
    onDismiss: () -> Unit
) {
    val rows = p.suggestions.map { PromptRow.Suggestion(it) } +
        listOf(PromptRow.PickFile, PromptRow.PickFolder, PromptRow.PlayWithout)
    var highlighted by remember { mutableIntStateOf(0) }
    val noPath = "SaveSlots can only track files on this device's storage (not Downloads or cloud apps)."
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { documentUriToPath(it)?.let { path -> onAdd(path, false) } ?: onNote(noPath) }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { treeUriToPath(it)?.let { path -> onAdd(path, true) } ?: onNote(noPath) }
    }

    fun activate(i: Int) {
        if (p.busy) return
        highlighted = i
        when (val row = rows.getOrNull(i)) {
            is PromptRow.Suggestion -> onAdd(row.s.path, row.s.isDir)
            PromptRow.PickFile -> filePicker.launch(arrayOf("*/*"))
            PromptRow.PickFolder -> folderPicker.launch(null)
            PromptRow.PlayWithout -> onPlayWithout()
            null -> {}
        }
    }

    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(rows.lastIndex)
            PadButton.A -> activate(highlighted)
            else -> {}
        }
    }) {
        Text("Which files are this game's save?", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        gameName?.let { Text(it, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Spacer(Modifier.height(6.dp))
        Text(p.reason, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        val pad = LocalGamepad.current.padActive
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            rows.forEachIndexed { i, row ->
                if (i == 0 && row is PromptRow.Suggestion) {
                    Text("Named after the game", color = TextSecondary, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 6.dp, bottom = 2.dp))
                }
                MenuRowBox(highlighted = pad && i == highlighted, onClick = { activate(i) }) {
                    when (row) {
                        is PromptRow.Suggestion -> Column(Modifier.weight(1f)) {
                            Text((if (row.s.isDir) "▸ " else "") + row.s.name, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(row.s.folder, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(row.s.detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        PromptRow.PickFile -> Text("+  Pick a file…", color = AccentCyan, modifier = Modifier.padding(4.dp))
                        PromptRow.PickFolder -> Text("+  Pick a folder…", color = AccentCyan, modifier = Modifier.padding(4.dp))
                        PromptRow.PlayWithout -> Column(Modifier.padding(4.dp)) {
                            Text("Play without slots this time", color = TextPrimary)
                            Text("Starts the game with its save as it is; nothing is stored", color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        if (p.busy) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentCyan)
        }
        p.note?.let { Spacer(Modifier.height(6.dp)); Text(it, color = AccentGold, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
        PadHints("▲▼" to "Choose", "A" to "Select", "B" to if (p.onLoad) "Cancel" else "Not now")
    }
}
