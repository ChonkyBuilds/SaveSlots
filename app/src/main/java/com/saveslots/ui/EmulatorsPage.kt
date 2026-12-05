package com.saveslots.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saveslots.launcher.SetupHost
import com.saveslots.ui.input.focusRing
import com.saveslots.ui.theme.*

/**
 * Setup → Emulators ([EmulatorsViewModel]): where each emulator app keeps each platform's saves,
 * for every launcher. Also the setup wizard's emulators step ([footer]: its Continue button).
 */
@Composable
fun EmulatorsPage(
    vm: EmulatorsViewModel,
    host: SetupHost,
    modifier: Modifier,
    intro: String? = null,
    footer: (@Composable () -> Unit)? = null
) {
    val s by vm.state.collectAsState()
    var folderMenuFor by remember { mutableStateOf<EmulatorRowUi?>(null) }
    var coreMenuFor by remember { mutableStateOf<Pair<EmulatorRowUi, CoreRowUi>?>(null) }
    var showAddApp by remember { mutableStateOf(false) }
    LaunchedEffect(s.message) { s.message?.let { host.showMessage(it); vm.clearMessage() } }

    Column(modifier) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    intro ?: ("Where each emulator keeps its saves, per platform. Every launcher uses this. " +
                        "SaveSlots guesses it the first time a game is launched; check the guesses here."),
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
            }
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
            s.problems.forEach { p -> item { Banner("Save definition left out: $p") } }
            if (s.platforms.isEmpty()) {
                item {
                    Text("No emulator SaveSlots knows is installed. Add one below if yours isn't listed.",
                        color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            for (platform in s.platforms) {
                item(key = "p-${platform.name}") {
                    Text(
                        platform.fullName + if (platform.romCount > 0) "  ·  ${platform.romCount} games" else "",
                        style = MaterialTheme.typography.titleMedium, color = AccentCyan,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(platform.rows, key = { "r-${it.platform}-${it.packageName}" }) { row ->
                    EmulatorCard(row, vm, onChangeFolder = { folderMenuFor = row }, onChangeCore = { coreMenuFor = row to it })
                }
            }
            if (s.hiddenPlatforms > 0 || s.showAll) {
                item {
                    TextButton(onClick = { vm.setShowAll(!s.showAll) }, modifier = Modifier.focusRing(CircleShape)) {
                        Text(
                            if (s.showAll) "Show only platforms with games"
                            else "Show all platforms (${s.hiddenPlatforms} more without games in a launcher)",
                            color = AccentCyan
                        )
                    }
                }
            }
            item {
                OutlinedButton(onClick = { showAddApp = true }, modifier = Modifier.fillMaxWidth().focusRing(CircleShape)) {
                    Text("Add an app SaveSlots doesn't list…", color = AccentCyan)
                }
            }
        }
        footer?.invoke()
    }

    folderMenuFor?.let { row ->
        SaveFolderMenu(
            title = "${row.appLabel} · ${row.platform}", current = row.folder, locations = row.locations,
            canBrowse = row.canBrowse,
            onPick = { vm.setLocation(row.platform, row.packageName, it.layoutId, it.baseDir); folderMenuFor = null },
            onBrowse = {
                folderMenuFor = null
                host.pickFolder { dir -> vm.setBaseDir(row.platform, row.packageName, dir) }
            },
            onDismiss = { folderMenuFor = null }
        )
    }
    coreMenuFor?.let { (row, core) ->
        SaveFolderMenu(
            title = "${row.appLabel} · ${core.name} · ${row.platform}", current = core.folder, locations = core.locations,
            canBrowse = row.canBrowse,
            onPick = { vm.setCoreLocation(row.platform, row.packageName, core.core, it.layoutId, it.baseDir); coreMenuFor = null },
            onBrowse = {
                coreMenuFor = null
                host.pickFolder { dir -> vm.setCoreBaseDir(row.platform, row.packageName, core.core, dir) }
            },
            onDismiss = { coreMenuFor = null }
        )
    }
    if (showAddApp) {
        AddEmulatorDialog(
            s, vm,
            onAdd = { platform, pkg, def -> vm.addApp(platform, pkg, def); showAddApp = false },
            onDismiss = { showAddApp = false }
        )
    }
}

@Composable
private fun EmulatorCard(
    r: EmulatorRowUi, vm: EmulatorsViewModel, onChangeFolder: () -> Unit, onChangeCore: (CoreRowUi) -> Unit
) {
    val attention = r.setUp && !r.confirmed
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, when { attention -> AccentGold; r.setUp -> ActiveGreen; else -> CardBorder }, RoundedCornerShape(10.dp))
            .background(CardSurface, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(r.appLabel + if (!r.installed) "  (not installed)" else "", color = TextPrimary,
            style = MaterialTheme.typography.bodyLarge)
        Text(r.packageName, color = TextSecondary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        when {
            r.definitionName == null -> Text(
                "Game-specific saves: SaveSlots doesn't know where this app keeps saves, so you pick each " +
                    "game's save files the first time the game is launched (or in its game menu, Start).",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall
            )
            !r.setUp -> {
                Text(
                    "Not set up yet. The first launch will use SaveSlots' guess: ${r.folder ?: "…"}" +
                        (r.guessReason?.let { " ($it)" } ?: ""),
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall
                )
                SmallButton("Set up with this folder") { vm.setUp(r.platform, r.packageName) }
                CoreList(r, onChange = null)
            }
            else -> {
                if (r.strategyLine != null) {
                    // An app with libretro cores: its setting in short, then each core's folder (changeable per core).
                    ChangeRow("Saves like ${r.definitionName} · ${r.strategyLine}", onChangeFolder)
                    CoreList(r, onChange = onChangeCore)
                } else {
                    Text("Saves like ${r.definitionName}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    r.folder?.let { FolderRow("Save folder", it, onChangeFolder) }
                }
                r.optionals.forEach { opt ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().focusRing().toggleable(
                            value = opt.enabled, role = Role.Checkbox,
                            onValueChange = { vm.setOptional(r.platform, r.packageName, opt.index, it) }
                        )
                    ) {
                        Checkbox(checked = opt.enabled, onCheckedChange = null)
                        Text("Include ${opt.label.lowercase()}", color = TextPrimary)
                    }
                }
                r.detected?.let { Text(it, color = AccentCyan, style = MaterialTheme.typography.bodySmall) }
                if (attention) {
                    Text("This is SaveSlots' guess" + (r.guessReason?.let { " ($it)" } ?: "") + ". Is it right?",
                        color = AccentGold, style = MaterialTheme.typography.bodySmall)
                    SmallButton("Looks right") { vm.confirm(r.platform, r.packageName) }
                }
            }
        }
        if (r.setUp) {
            TextButton(onClick = { vm.remove(r.platform, r.packageName) }, modifier = Modifier.focusRing(CircleShape)) {
                Text("Forget this setup", color = TextSecondary)
            }
        }
    }
}

/** One line with a Change action at its end. */
@Composable
private fun ChangeRow(text: String, onChange: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().clickable(onClick = onChange).padding(4.dp)
    ) {
        Text(text, color = TextPrimary, modifier = Modifier.weight(1f))
        Text("Change", color = AccentCyan, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/**
 * A RetroArch-style app's cores: name (▶ marks the one a launcher runs through SaveSlots), save
 * folder, and the platform's games with a save there. Cores in use (or with their own setting)
 * are listed; the others ES-DE offers (installed or not, which can't be seen) are folded behind
 * "Show all N cores". Each line opens the core's own save setting ([onChange]; null before the
 * app is set up). A core with its own setting shows its folder in cyan.
 */
@Composable
private fun CoreList(r: EmulatorRowUi, onChange: ((CoreRowUi) -> Unit)?) {
    val cores = r.cores
    if (cores.isEmpty()) return
    var showAll by remember(r.platform, r.packageName) { mutableStateOf(false) }
    val relevant = cores.filter { it.used || it.overridden || it.saves > 0 }
    val shown = if (showAll) cores else relevant
    Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
        if (relevant.isEmpty() && !showAll)
            Text("No core in use found yet", color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp))
        shown.forEach { core ->
            val used = core.used || core.saves > 0
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
                    .let { if (onChange != null) it.focusRing().clickable { onChange(core) } else it }
                    .padding(horizontal = 4.dp, vertical = 3.dp)
            ) {
                val small = MaterialTheme.typography.bodySmall
                Text(core.name + (core.launchedBy?.let { "  ▶ via $it" } ?: ""),
                    color = if (used) TextPrimary else TextSecondary, style = small,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.34f))
                Text(core.folder + if (core.overridden) "  (own setting)" else "",
                    color = if (core.overridden) AccentCyan else TextSecondary, style = small, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.52f))
                Text(if (core.saves == 1) "1 save" else "${core.saves} saves", color = TextSecondary, style = small,
                    maxLines = 1, modifier = Modifier.weight(0.14f))
            }
        }
        if (cores.size > relevant.size) {
            Text(
                if (showAll) "Show only cores in use" else "Show all ${cores.size} cores",
                color = AccentCyan, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.focusRing().clickable { showAll = !showAll }.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.focusRing(CircleShape)) { Text(text, color = AccentCyan) }
}

/** Pick a platform and an app, then how it keeps saves (like a known emulator, or per game). */
@Composable
private fun AddEmulatorDialog(
    s: EmulatorsState, vm: EmulatorsViewModel,
    onAdd: (platform: String, pkg: String, definitionId: String) -> Unit, onDismiss: () -> Unit
) {
    val platforms = s.addPlatforms
    var platform by remember { mutableStateOf(platforms.firstOrNull()?.first) }
    var app by remember { mutableStateOf<String?>(null) }
    // AlertDialog is its own window: controller input there uses Android's default fallbacks
    // (A = click, B = back) and Compose focus, so give it a starting focus and visible rings.
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(app) { runCatching { firstFocus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = { Text(if (app == null) "Add an app" else "How does it keep saves?", color = TextPrimary) },
        text = {
            Column {
                if (app == null) {
                    Label("Platform")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        platforms.forEachIndexed { i, (name, full) ->
                            FilterChip(
                                selected = name == platform, onClick = { platform = name }, label = { Text(full) },
                                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier
                            )
                        }
                    }
                    Label("App")
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(s.apps, key = { it.packageName }) { a ->
                            Column(
                                Modifier.fillMaxWidth().focusRing()
                                    .clickable(enabled = platform != null) { app = a.packageName }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(a.label, color = TextPrimary)
                                Text(a.packageName, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                } else {
                    val p = platform!!
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        val formats = vm.formatsFor(p)
                        items(formats, key = { it.first }) { (id, name) ->
                            Text(
                                "Saves like $name", color = TextPrimary,
                                modifier = Modifier.fillMaxWidth()
                                    .let { if (id == formats.first().first) it.focusRequester(firstFocus) else it }
                                    .focusRing().clickable { onAdd(p, app!!, id) }.padding(vertical = 8.dp)
                            )
                        }
                        item {
                            Column(
                                Modifier.fillMaxWidth()
                                    .let { if (formats.isEmpty()) it.focusRequester(firstFocus) else it }
                                    .focusRing().clickable { onAdd(p, app!!, "") }.padding(vertical = 8.dp)
                            ) {
                                Text("I'll pick each game's save files", color = TextPrimary)
                                Text("SaveSlots asks the first time the game is launched", color = TextSecondary,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (app != null) app = null else onDismiss() }) {
                Text(if (app != null) "Back" else "Cancel", color = TextSecondary)
            }
        }
    )
}
