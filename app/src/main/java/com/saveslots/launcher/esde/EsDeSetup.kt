package com.saveslots.launcher.esde

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.saveslots.launcher.LauncherSetup
import com.saveslots.launcher.LauncherStatus
import com.saveslots.launcher.SetupHost
import com.saveslots.ui.Banner
import com.saveslots.ui.FolderRow
import com.saveslots.ui.Label
import com.saveslots.ui.RadioRow
import com.saveslots.ui.SaveFolderMenu
import com.saveslots.ui.input.focusRing
import com.saveslots.ui.theme.*

/**
 * ES-DE's part of SaveSlots setup: its row status and its page (ES-DE and ROMs folders, the
 * emulators ES-DE can launch through SaveSlots, and writing ES-DE's config). State lives in
 * [EsDeSetupViewModel], shared by [status] and [Page] while setup is open.
 */
class EsDeSetup : LauncherSetup {

    @Composable
    override fun status(): LauncherStatus {
        val vm: EsDeSetupViewModel = viewModel()
        val s by vm.state.collectAsState()
        return when {
            s.loading -> LauncherStatus("Reading ES-DE and scanning ROMs…")
            s.problem != null -> LauncherStatus(s.problem!!, attention = true)
            else -> {
                val n = s.systems.sumOf { sys -> sys.options.count { it.enabled } }
                val written = when {
                    s.configMissing -> "configuration not written to this ES-DE folder yet"
                    s.needsWrite -> "configuration needs writing"
                    n == 0 -> "no emulators enabled yet"
                    else -> "configuration written"
                }
                LauncherStatus("$n emulator${if (n == 1) "" else "s"} enabled · $written", s.configMissing || s.needsWrite)
            }
        }
    }

    @Composable
    override fun Page(host: SetupHost, modifier: Modifier) {
        val vm: EsDeSetupViewModel = viewModel()
        EsDeSetupPage(vm, host, modifier)
    }

    /**
     * Two screens: the ES-DE and ROMs folders, then the emulators. Emulators SaveSlots' config file
     * didn't restore but ES-DE's config still names (from before reinstalling) start ticked
     * ([EsDeSetupViewModel.adoptWritten]). Writing the config finishes the step.
     */
    @Composable
    override fun Wizard(host: SetupHost, modifier: Modifier, onDone: () -> Unit) {
        val vm: EsDeSetupViewModel = viewModel()
        val s by vm.state.collectAsState()
        var emulators by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { vm.refresh() }   // settings may have just been restored
        BackHandler(enabled = emulators) { emulators = false }

        if (emulators) {
            EsDeSetupPage(
                vm, host, modifier, showFolders = false,
                writeLabel = "Write ES-DE configuration and finish",
                // Finish once the user has read what was written (restart ES-DE).
                onWritten = { text -> host.showMessage(text, onDone) }
            )
            return
        }
        // On the emulators screen the page shows them.
        LaunchedEffect(s.message) { s.message?.let { host.showMessage(it); vm.clearMessage() } }
        // Continue takes focus once ES-DE has been read, so A goes on (the folders are usually right).
        val next = remember { FocusRequester() }
        val ready = !s.loading && s.problem == null
        LaunchedEffect(ready) { if (ready) runCatching { next.requestFocus() } }
        Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Where are ES-DE's folder (with its gamelists and settings) and your ROMs?",
                color = TextSecondary, style = MaterialTheme.typography.bodyMedium
            )
            FolderRow("ES-DE folder", s.esdeDir) { host.pickFolder(vm::setEsdeDir) }
            FolderRow("ROMs folder", s.romDir) { host.pickFolder(vm::setRomDir) }
            when {
                s.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = AccentCyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Reading ES-DE and scanning ROMs…", color = TextSecondary)
                }
                s.problem != null -> Banner(s.problem!!)
                else -> Text(
                    "Found games for ${s.systems.size} system${if (s.systems.size == 1) "" else "s"} with an emulator SaveSlots can use.",
                    color = ActiveGreen, style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { emulators = true; vm.adoptWritten() },
                enabled = ready,
                modifier = Modifier.fillMaxWidth().focusRequester(next).focusRing(CircleShape)
            ) { Text("Continue") }
        }
    }
}

/**
 * The emulators ES-DE can launch through SaveSlots. [showFolders]: with the ES-DE and ROMs folder
 * rows (the wizard asks for them first). [onWritten] (wizard) gets the write's message instead of
 * the page showing it, so the wizard can move on when it is closed.
 */
@Composable
private fun EsDeSetupPage(
    vm: EsDeSetupViewModel,
    host: SetupHost,
    modifier: Modifier,
    showFolders: Boolean = true,
    writeLabel: String? = null,
    onWritten: ((String) -> Unit)? = null
) {
    val s by vm.state.collectAsState()
    var showAddApp by remember { mutableStateOf(false) }
    var folderMenuFor by remember { mutableStateOf<String?>(null) }   // profile id: save-folder menu open
    LaunchedEffect(s.message) { s.message?.let { host.showMessage(it); vm.clearMessage() } }

    // Compose's D-pad focus search prefers a focusable already on screen over laying out more list
    // rows, so the Write button only takes focus once the list's last row shows.
    val listState = rememberLazyListState()
    val listAtEnd by remember {
        derivedStateOf { listState.layoutInfo.run { visibleItemsInfo.lastOrNull()?.index == totalItemsCount - 1 } }
    }

    Column(modifier) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (s.loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = AccentCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reading ES-DE and scanning ROMs…", color = TextSecondary)
                    }
                }
                return@LazyColumn
            }
            s.problem?.let { problem -> item { Banner(problem) } }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showFolders) {
                        FolderRow("ES-DE folder", s.esdeDir) { host.pickFolder(vm::setEsdeDir) }
                        FolderRow("ROMs folder", s.romDir) { host.pickFolder(vm::setRomDir) }
                    }
                    Text(
                        "Tick the emulators you want to launch through SaveSlots. Each becomes a " +
                            "\"saveslots_…\" alternative emulator in ES-DE.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                }
            }
            for (system in s.systems) {
                item(key = "sys-${system.name}") {
                    Text(
                        "${system.fullName}  ·  ${system.romCount} games",
                        style = MaterialTheme.typography.titleMedium, color = AccentCyan,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(system.options, key = { it.profileId }) { option ->
                    OptionCard(option, vm, onChangeFolder = { folderMenuFor = option.profileId })
                }
            }
            item {
                OutlinedButton(onClick = { showAddApp = true }, modifier = Modifier.fillMaxWidth().focusRing(CircleShape)) {
                    Text("Add another app (e.g. a custom emulator build)…", color = AccentCyan)
                }
            }
        }
        Button(
            onClick = {
                if (onWritten == null) vm.writeConfig()
                else vm.writeConfig(takeMessage = true) { text -> onWritten(text) }
            },
            enabled = s.problem == null && !s.loading,
            colors = ButtonDefaults.buttonColors(containerColor = if (s.needsWrite || s.configMissing) AccentGold else AccentCyan),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRing(CircleShape)
                .focusProperties { canFocus = listAtEnd }
        ) {
            Text(
                when {
                    writeLabel != null -> writeLabel
                    s.configMissing -> "Write ES-DE configuration (not in this ES-DE folder yet)"
                    s.needsWrite -> "Write ES-DE configuration (changes pending)"
                    else -> "Write ES-DE configuration"
                },
                color = DeepNavy
            )
        }
    }

    if (showAddApp) {
        AddAppDialog(s, onAdd = { system, pkg -> vm.addApp(system, pkg); showAddApp = false },
            onDismiss = { showAddApp = false })
    }
    folderMenuFor?.let { id ->
        val o = s.systems.flatMap { it.options }.firstOrNull { it.profileId == id } ?: return@let
        SaveFolderMenu(
            title = o.title, current = o.folder, locations = o.locations, canBrowse = o.canBrowse,
            onPick = { vm.setLocation(id, it.layoutId, it.baseDir); folderMenuFor = null },
            onBrowse = { folderMenuFor = null; host.pickFolder { dir -> vm.setBaseDir(id, dir) } },
            onDismiss = { folderMenuFor = null }
        )
    }
}

@Composable
private fun OptionCard(o: OptionUi, vm: EsDeSetupViewModel, onChangeFolder: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (o.enabled) ActiveGreen else CardBorder, RoundedCornerShape(10.dp))
            .background(CardSurface, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        val canToggle = o.enabled || o.definitionName != null
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().focusRing().toggleable(
                value = o.enabled, enabled = canToggle, role = Role.Checkbox,
                onValueChange = { vm.setEnabled(o.profileId, it) }
            )
        ) {
            Checkbox(
                checked = o.enabled,
                onCheckedChange = null,   // the whole row toggles (one focus stop per row)
                enabled = canToggle,
                colors = CheckboxDefaults.colors(checkedColor = ActiveGreen)
            )
            Column(Modifier.weight(1f)) {
                Text(o.title, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                Text("${o.appLabel}  →  ES-DE: ${o.esdeLabel}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                o.note?.let { Text(it, color = AccentGold, style = MaterialTheme.typography.bodySmall) }
                if (o.enabled) {
                    // For launching through another launcher by hand (docs/LAUNCHERS.md).
                    Text("Profile ID for other launchers: ${o.profileId}", color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                if (o.definitionName == null) {
                    Text("No save definition for this emulator yet", color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!o.enabled) return@Column

        if (o.definitionChoices.size > 1) {
            Label("Save format like")
            o.definitionChoices.forEach { (id, name) ->
                RadioRow(name, selected = name == o.definitionName) { vm.setDefinition(o.profileId, id) }
            }
        }
        o.folder?.let { FolderRow("Save folder", it, onChangeFolder) }
        o.optionals.forEach { opt ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().focusRing().toggleable(
                    value = opt.enabled, role = Role.Checkbox,
                    onValueChange = { vm.setOptional(o.profileId, opt.index, it) }
                )
            ) {
                Checkbox(checked = opt.enabled, onCheckedChange = null)
                Text("Include ${opt.label.lowercase()}", color = TextPrimary)
            }
        }
        o.detected?.let { Text(it, color = AccentCyan, style = MaterialTheme.typography.bodySmall) }
        if (o.adopted) {
            Text("Re-enabled from ES-DE's configuration; the save folder is SaveSlots' guess, check it.",
                color = AccentGold, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AddAppDialog(state: EsDeSetupState, onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var system by remember { mutableStateOf(state.systems.firstOrNull()?.name) }
    // AlertDialog is its own window: controller input there uses Android's default fallbacks
    // (A = click, B = back) and Compose focus, so give it a starting focus and visible rings.
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = { Text("Add an app", color = TextPrimary) },
        text = {
            Column {
                Label("Platform")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.systems.forEachIndexed { i, sys ->
                        FilterChip(
                            selected = sys.name == system, onClick = { system = sys.name }, label = { Text(sys.name) },
                            modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier
                        )
                    }
                }
                Label("App")
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(state.apps, key = { it.packageName }) { app ->
                        Column(
                            Modifier.fillMaxWidth()
                                .focusRing()
                                .clickable(enabled = system != null) { onAdd(system!!, app.packageName) }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(app.label, color = TextPrimary)
                            Text(app.packageName, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}
