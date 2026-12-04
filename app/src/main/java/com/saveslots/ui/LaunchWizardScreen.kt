package com.saveslots.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.saveslots.launcher.LaunchTarget
import com.saveslots.ui.input.PadHints
import com.saveslots.ui.input.focusRing
import com.saveslots.ui.theme.*
import com.saveslots.util.treeUriToPath

/**
 * The launch wizard (see [LaunchWizardViewModel]): emulator app → system → save location (only
 * while the app's setup for the system isn't confirmed) → which games it applies to. Controller: plain Compose focus (▲▼ move, A selects, B goes back a step).
 */
@Composable
fun LaunchWizardScreen(vm: LaunchWizardViewModel, onDone: (LaunchTarget) -> Unit, onCancel: () -> Unit) {
    val s by vm.state.collectAsState()
    LaunchedEffect(s.done) { s.done?.let(onDone) }
    BackHandler { if (!vm.back()) onCancel() }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeUriToPath)?.let(vm::pickFolder)
    }
    // Each step starts with focus on its first row, so the controller works right away.
    val first = remember(s.step, s.loading) { FocusRequester() }
    LaunchedEffect(s.step, s.loading) { withFrameNanos { }; runCatching { first.requestFocus() } }

    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DeepNavy, SlotBlueDark)))
            .statusBarsPadding().navigationBarsPadding().padding(16.dp)
    ) {
        Text("Set up ${s.romName.ifEmpty { "this game" }}", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        Text(
            "This launcher didn't say which emulator to use, so tell SaveSlots once.",
            style = MaterialTheme.typography.bodySmall, color = TextSecondary
        )
        Spacer(Modifier.height(12.dp))
        if (s.loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentCyan)
            }
            return@Column
        }
        // A fresh scroll position per step: each step's list starts at its top (the suggestion).
        val listState = remember(s.step) { LazyListState() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (s.step) {
                WizardStep.App -> appStep(s, vm, first)
                WizardStep.System -> systemStep(s, vm, first)
                WizardStep.Saves -> savesStep(s, vm, first) { folderPicker.launch(null) }
                WizardStep.Scope -> scopeStep(s, vm, first)
            }
        }
        s.message?.let { Text(it, color = AccentGold, style = MaterialTheme.typography.bodySmall) }
        PadHints("A" to "Select", "B" to if (s.step == WizardStep.App) "Cancel" else "Back",
            modifier = Modifier.padding(top = 8.dp))
    }
}

private fun LazyListScope.heading(text: String) = item {
    Text(text, color = AccentCyan, style = MaterialTheme.typography.titleMedium)
}

private fun LazyListScope.appStep(s: WizardUiState, vm: LaunchWizardViewModel, first: FocusRequester) {
    heading("Which app is the emulator?")
    itemsIndexed(s.apps, key = { _, a -> a.packageName }) { i, a ->
        WizardRow(
            title = a.label,
            subtitle = a.definitionName?.let { "Recognised ($it): save location found automatically" } ?: a.packageName,
            highlight = a.definitionId != null,
            focus = if (i == 0) first else null
        ) { vm.pickApp(a) }
    }
}

private fun LazyListScope.systemStep(s: WizardUiState, vm: LaunchWizardViewModel, first: FocusRequester) {
    heading("Which system are the games in ${s.romFolder.substringAfterLast('/')}?")
    // The guess first, then the platforms SaveSlots knows the app for, then the rest.
    val ordered = (listOfNotNull(s.system) + s.systems.filter { it in s.appSystems } + s.systems).distinct()
    itemsIndexed(ordered, key = { _, sys -> sys }) { i, sys ->
        WizardRow(
            title = "${s.systemNames[sys] ?: sys}  ($sys)",
            subtitle = when {
                sys == s.system -> "Suggested from the folder / file type"
                sys in s.appSystems -> "SaveSlots knows where ${s.app?.label} keeps these saves"
                else -> null
            },
            highlight = sys == s.system, focus = if (i == 0) first else null
        ) { vm.pickSystem(sys) }
    }
}

private fun LazyListScope.savesStep(s: WizardUiState, vm: LaunchWizardViewModel, first: FocusRequester, browse: () -> Unit) {
    if (s.custom) {
        heading("Where does ${s.app?.label} keep its saves?")
        item {
            Text(
                "SaveSlots doesn't know this app. Pick the folder it saves in: SaveSlots will keep the " +
                    "files named after each game (e.g. ${s.romName}.*) in your slots. Or pick each " +
                    "game's save files yourself: SaveSlots asks the first time the game is launched.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
        }
        item {
            WizardRow(title = (if (s.location != null) "● " else "○ ") + "Choose the save folder…",
                subtitle = s.location?.baseDir ?: "Not chosen yet",
                highlight = s.location != null, focus = first, onClick = browse)
        }
        item {
            WizardRow(title = (if (s.perGame) "● " else "○ ") + "I'll pick each game's save files",
                subtitle = "SaveSlots asks the first time the game is launched (or later, once it has saved)",
                highlight = s.perGame, onClick = vm::choosePerGame)
        }
    } else {
        heading("Where does ${s.app?.label} keep its saves?")
        itemsIndexed(s.locations, key = { i, _ -> "loc$i" }) { i, loc ->
            WizardRow(
                title = (if (loc.selected) "● " else "○ ") + loc.label,
                subtitle = loc.preview + (loc.detected?.let { "\nDetected: $it" } ?: ""),
                highlight = loc.selected, focus = if (i == 0) first else null
            ) { vm.chooseLocation(loc) }
        }
        item {
            val custom = s.locations.none { it.selected } && s.location != null
            WizardRow(title = (if (custom) "● " else "○ ") + "Browse for a folder…",
                subtitle = if (custom) s.location?.baseDir else null, highlight = custom, onClick = browse)
        }
    }
    item { WizardButton("Continue", enabled = s.location != null || s.perGame, onClick = vm::toScope) }
}

private fun LazyListScope.scopeStep(s: WizardUiState, vm: LaunchWizardViewModel, first: FocusRequester) {
    heading("Use this setup for")
    item {
        WizardRow(title = (if (s.wholeFolder) "● " else "○ ") + "Every game in this folder",
            subtitle = s.romFolder, highlight = s.wholeFolder, focus = first) { vm.setWholeFolder(true) }
    }
    item {
        WizardRow(title = (if (!s.wholeFolder) "● " else "○ ") + "Only ${s.romName}",
            subtitle = "Other games in the folder will ask again", highlight = !s.wholeFolder) { vm.setWholeFolder(false) }
    }
    item {
        Text(
            "${s.app?.label} · ${s.system} · ${s.savesSummary}\n" +
                "Change the emulator later from the game menu (Start); where it keeps saves in Setup → Emulators.",
            style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.padding(vertical = 6.dp)
        )
    }
    item { WizardButton("Start", enabled = true, onClick = vm::finish) }
}

@Composable
private fun WizardRow(
    title: String, subtitle: String?, highlight: Boolean,
    focus: FocusRequester? = null, onClick: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .let { if (focus != null) it.focusRequester(focus) else it }
            .focusRing()
            .background(if (highlight) CardSurface else CardSurface.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(title, color = TextPrimary)
        subtitle?.let {
            Text(it, color = if (highlight) AccentCyan else TextSecondary, style = MaterialTheme.typography.bodySmall,
                fontFamily = if (it.startsWith("/")) FontFamily.Monospace else null)
        }
    }
}

@Composable
private fun WizardButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRing(CircleShape)) {
        Text(text)
    }
}
