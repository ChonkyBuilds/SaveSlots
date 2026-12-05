package com.saveslots.launcher.daijishou

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.saveslots.launcher.LauncherSetup
import com.saveslots.launcher.LauncherStatus
import com.saveslots.launcher.SetupHost
import com.saveslots.launcher.daijishou.DaijishouPlatformWriter.Mode
import com.saveslots.ui.input.PadConfirmDialog
import com.saveslots.ui.input.focusRing
import com.saveslots.ui.theme.*

/**
 * Daijishō's part of SaveSlots setup: its row status and its page (the emulators per platform,
 * and writing the platform files to import). State lives in [DaijishouSetupViewModel], shared by
 * [status] and [Page] while setup is open.
 */
class DaijishouSetup : LauncherSetup {

    @Composable
    override fun status(): LauncherStatus {
        val vm: DaijishouSetupViewModel = viewModel()
        val s by vm.state.collectAsState()
        if (s.loading) return LauncherStatus("Looking for emulators…")
        val n = s.platforms.sumOf { it.enabledCount }
        if (n == 0 && !s.needsWrite) return LauncherStatus("No emulators enabled yet")
        val files = if (s.needsWrite) "platform files need writing" else "platform files written"
        return LauncherStatus("$n emulator${if (n == 1) "" else "s"} enabled · $files", s.needsWrite)
    }

    @Composable
    override fun Page(host: SetupHost, modifier: Modifier) {
        DaijishouSetupPage(viewModel(), host, modifier)
    }

    /** The page; writing the platform files finishes the step. */
    @Composable
    override fun Wizard(host: SetupHost, modifier: Modifier, onDone: () -> Unit) {
        val vm: DaijishouSetupViewModel = viewModel()
        LaunchedEffect(Unit) { vm.refresh() }   // settings may have just been restored
        DaijishouSetupPage(
            vm, host, modifier, writeLabel = "Write platform files and finish",
            // Finish once the user has read how to import them.
            onWritten = { text -> host.showMessage(text, onDone) }
        )
    }
}

/**
 * The platforms and their emulators; a platform's emulators show when its row is opened (those
 * with an emulator enabled start open). [onWritten] (wizard) gets the write's message instead of
 * the page showing it, so the wizard can move on when it is closed.
 */
@Composable
private fun DaijishouSetupPage(
    vm: DaijishouSetupViewModel,
    host: SetupHost,
    modifier: Modifier,
    writeLabel: String? = null,
    onWritten: ((String) -> Unit)? = null
) {
    val s by vm.state.collectAsState()
    LaunchedEffect(s.message) { s.message?.let { host.showMessage(it); vm.clearMessage() } }
    var open by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(s.loading) {
        if (!s.loading && open == null) open = s.platforms.filter { it.enabledCount > 0 }.map { it.id }.toSet()
    }
    val opened = open.orEmpty()
    var confirmReplace by remember { mutableStateOf(false) }

    // Compose's D-pad focus search prefers a focusable already on screen over laying out more list
    // rows, so the Write button only takes focus once the list's last row shows.
    val listState = rememberLazyListState()
    val listAtEnd by remember {
        derivedStateOf { listState.layoutInfo.run { visibleItemsInfo.lastOrNull()?.index == totalItemsCount - 1 } }
    }

    Box(modifier) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (s.loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = AccentCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Looking for emulators…", color = TextSecondary)
                    }
                }
                return@LazyColumn
            }
            item {
                Text(
                    "Tick the emulators you want to play through SaveSlots: each platform with one ticked " +
                        "gets a platform file to import into Daijishō, with a \"SaveSlots: …\" player per emulator " +
                        "that asks for a save slot before the game starts. Where each emulator keeps its saves is " +
                        "set in Setup → Emulators, for every launcher. The files go to ${s.dir}.",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
            }
            item(key = "mode") {
                Column {
                    ModeRow(
                        "Separate SaveSlots platforms (recommended)",
                        "A new \"… (SaveSlots)\" platform per platform: add your games folder to it. " +
                            "Your own platforms stay as they are.",
                        selected = s.mode == Mode.SEPARATE
                    ) { vm.setMode(Mode.SEPARATE) }
                    ModeRow(
                        "Add to Daijishō's platforms",
                        "The SaveSlots players join your own platform (e.g. Nintendo DS): importing replaces it, " +
                            "and a Daijishō update can undo it.",
                        selected = s.mode == Mode.REPLACE
                    ) { if (s.mode != Mode.REPLACE) confirmReplace = true }
                }
            }
            if (s.platforms.isEmpty()) {
                item {
                    Text("No emulator Daijishō knows is installed.", color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            for (platform in s.platforms) {
                val isOpen = platform.id in opened
                item(key = "pf-${platform.id}") {
                    PlatformRow(platform, isOpen) { open = if (isOpen) opened - platform.id else opened + platform.id }
                }
                if (isOpen) {
                    items(platform.options, key = { it.profileId }) { option ->
                        OptionCard(option, vm, onOpenEmulators = if (host.canOpenEmulators) host::openEmulators else null)
                    }
                }
            }
        }
        Button(
            onClick = {
                if (onWritten == null) vm.write()
                else vm.write(takeMessage = true) { text -> onWritten(text) }
            },
            enabled = !s.loading,
            colors = ButtonDefaults.buttonColors(containerColor = if (s.needsWrite) AccentGold else AccentCyan),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRing(CircleShape)
                .focusProperties { canFocus = listAtEnd }
        ) {
            Text(
                when {
                    writeLabel != null -> writeLabel
                    s.needsWrite -> "Write Daijishō platform files (changes pending)"
                    else -> "Write Daijishō platform files"
                },
                color = DeepNavy
            )
        }
    }
    if (confirmReplace) {
        PadConfirmDialog(
            title = "Add to Daijishō's platforms?",
            text = "Importing a file then **replaces your Daijishō platform** (e.g. Nintendo DS) with SaveSlots' " +
                "copy of Daijishō's own, plus the SaveSlots players.\n\n" +
                "• **All your customizations of that platform are erased:** players you edited or added, and " +
                "its other settings. Its folders, games and play stats stay.\n" +
                "• **A Daijishō platform update can remove the SaveSlots players** (or the platform may stop " +
                "working with them): import the file again then.",
            confirmLabel = "Add to Daijishō's platforms", confirmColor = AccentGold, otherInputCancels = true,
            onConfirm = { confirmReplace = false; vm.setMode(Mode.REPLACE) },
            onDismiss = { confirmReplace = false }
        )
    }
    } // Box
}

/** One of the two ways to add SaveSlots to Daijishō: A picks it. */
@Composable
private fun ModeRow(title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = AccentCyan))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(text, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A platform's row: A opens or closes its emulators. */
@Composable
private fun PlatformRow(p: DjPlatformUi, isOpen: Boolean, onToggle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().clickable(onClick = onToggle).padding(vertical = 6.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, color = AccentCyan)
            Text(
                "${p.options.size} emulator${if (p.options.size == 1) "" else "s"}" +
                    if (p.enabledCount > 0) "  ·  ${p.enabledCount} through SaveSlots" else "",
                color = if (p.enabledCount > 0) ActiveGreen else TextSecondary, style = MaterialTheme.typography.bodySmall
            )
        }
        Text(if (isOpen) "▾" else "›", color = AccentCyan, style = MaterialTheme.typography.titleLarge)
    }
}

/**
 * One emulator: ticking it offers it on the platform's SaveSlots platform. Its saves line comes
 * from the emulator setup; [onOpenEmulators] (setup, not the wizard) makes it a link to the
 * Emulators page.
 */
@Composable
private fun OptionCard(o: DjOptionUi, vm: DaijishouSetupViewModel, onOpenEmulators: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (o.enabled) ActiveGreen else CardBorder, RoundedCornerShape(10.dp))
            .background(CardSurface, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().focusRing().toggleable(
                value = o.enabled, role = Role.Checkbox,
                onValueChange = { vm.setEnabled(o.profileId, it) }
            )
        ) {
            Checkbox(
                checked = o.enabled,
                onCheckedChange = null,   // the whole row toggles (one focus stop per row)
                colors = CheckboxDefaults.colors(checkedColor = ActiveGreen)
            )
            Column(Modifier.weight(1f)) {
                Text(o.title, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                Text(o.appLabel, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                if (onOpenEmulators == null || !o.enabled) {
                    Text(o.saves, color = if (o.savesAttention) AccentGold else TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (onOpenEmulators != null && o.enabled) {
            // A focus stop of its own: A on it opens the Emulators page.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().focusRing().clickable(onClick = onOpenEmulators).padding(4.dp)
            ) {
                Text(o.saves, color = if (o.savesAttention) AccentGold else TextSecondary,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("Emulators ›", color = AccentCyan, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
