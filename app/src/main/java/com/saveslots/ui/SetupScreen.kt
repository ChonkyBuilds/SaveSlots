@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.saveslots.ui

import com.saveslots.SaveSlotsApp
import com.saveslots.domain.EmulatorLauncher
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import com.saveslots.util.treeUriToPath

@Composable
fun SetupScreen(vm: SetupViewModel, onBack: (() -> Unit)?) {
    val state by vm.state.collectAsState()

    // System folder picker. We hold All Files Access, so we only need the path it points at.
    var onFolderPicked by remember { mutableStateOf<(String) -> Unit>({}) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeUriToPath)?.let { onFolderPicked(it) }
    }
    fun pickFolder(onPicked: (String) -> Unit) {
        onFolderPicked = onPicked
        folderPicker.launch(null)
    }

    var showAddApp by remember { mutableStateOf(false) }
    var wizardButtons by remember { mutableStateOf<List<PadButton>?>(null) }   // non-null: wizard open
    var folderMenuFor by remember { mutableStateOf<String?>(null) }   // profile id: save-folder menu open
    // Which page: null = main settings, else a launcher integration's id or OTHER_LAUNCHERS.
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = page != null) { page = null }
    // Compose's D-pad focus search prefers a focusable already on screen over laying out more list
    // rows, so the back arrow / Write button only take focus once the list's first / last row shows.
    // The main page keeps its scroll position while a launcher's page is open.
    val mainListState = rememberLazyListState()
    val listState = if (page == null) mainListState else remember(page) { LazyListState() }
    val listAtStart by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val listAtEnd by remember(listState) {
        derivedStateOf { listState.layoutInfo.run { visibleItemsInfo.lastOrNull()?.index == totalItemsCount - 1 } }
    }

    // Controller navigation here is plain Compose focus: the D-pad moves between focusable rows
    // (each shows a ring via focusRing), A clicks, B goes back. See ui/input/Gamepad.kt.
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DeepNavy, SlotBlueDark)))
    ) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val back: (() -> Unit)? = if (page != null) ({ page = null }) else onBack
            if (back != null) IconButton(
                onClick = back,
                modifier = Modifier.focusProperties { canFocus = listAtStart }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            } else Spacer(Modifier.width(16.dp))
            Text(
                when (page) {
                    null -> "SaveSlots setup"
                    OTHER_LAUNCHERS -> "Other launchers"
                    else -> state.integrations.firstOrNull { it.first == page }?.second ?: "Launcher"
                },
                style = MaterialTheme.typography.titleLarge, color = TextPrimary
            )
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (page) {
            null -> {
            // ---- universal settings -----------------------------------------------------------
            item {
                Section("General") {
                    // Slots live here, not inside the app, so they survive uninstalling and can be
                    // backed up or synced. Changing it moves the existing slots along.
                    FolderRow("Save slots folder", state.slotsDir) { pickFolder(vm::setSlotsDir) }
                    DelayStepper(state.launchDelayMs, vm::setLaunchDelay)
                    RunningCheckStatus()
                }
            }
            item {
                Section("Controller") {
                    val mapping = LocalGamepad.current.mapping
                    Text(
                        "Standard controllers work automatically. If A and B (or X and Y) are swapped " +
                            "on yours, or buttons don't respond, configure them here.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ButtonMapping.MAPPABLE.forEach { button ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PadGlyph(button.glyph())
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    shortKeyName(mapping.code(button)),
                                    color = TextPrimary, style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedButton(onClick = { wizardButtons = ButtonMapping.FACE }, modifier = Modifier.focusRing(CircleShape)) {
                            Text("Configure A B X Y…", color = AccentCyan)
                        }
                        OutlinedButton(onClick = { wizardButtons = ButtonMapping.MAPPABLE }, modifier = Modifier.focusRing(CircleShape)) {
                            Text("Configure all buttons…", color = AccentCyan)
                        }
                        // Always shown: removing the focused button would throw focus somewhere random.
                        TextButton(onClick = { vm.setButtonMapping(null) }, modifier = Modifier.focusRing(CircleShape)) {
                            Text("Reset to default", color = TextSecondary)
                        }
                    }
                }
            }

            // ---- launcher integrations (docs/LAUNCHERS.md): one row each, opening its page -----
            item {
                Section("Launcher integrations") {
                    Text(
                        "How games reach SaveSlots. Pick a launcher to set it up; any other launcher can " +
                            "start SaveSlots with the game, and SaveSlots asks once which emulator to use.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                    for ((id, name) in state.integrations) {
                        val (status, attention) = integrationStatus(id, state)
                        IntegrationRow(name, status, attention) { page = id }
                    }
                    IntegrationRow(
                        "Other launchers",
                        if (state.rules.isEmpty()) "Not used yet"
                        else "${state.rules.size} setup${if (state.rules.size == 1) "" else "s"} made by the launch wizard",
                        attention = false
                    ) { page = OTHER_LAUNCHERS }
                }
            }
            }

            // ---- ES-DE: folders, emulators (and the Write button below) ------------------------
            ESDE_ID -> {
            if (state.loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = AccentCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reading ES-DE and scanning ROMs…", color = TextSecondary)
                    }
                }
            } else {
                state.problem?.let { problem -> item { Banner(problem) } }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FolderRow("ES-DE folder", state.esdeDir) { pickFolder(vm::setEsdeDir) }
                        FolderRow("ROMs folder", state.romDir) { pickFolder(vm::setRomDir) }
                        Text(
                            "Tick the emulators you want to launch through SaveSlots. Each becomes a " +
                                "\"saveslots_…\" alternative emulator in ES-DE.",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                    }
                }
                for (system in state.systems) {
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
            }

            // ---- launchers without an integration: launch-wizard setups ----------------------
            OTHER_LAUNCHERS -> {
            item {
                Text(
                    "Set the launcher to start com.saveslots/.MainActivity with the intent it would send " +
                        "the emulator (see docs/LAUNCHERS.md). The first game from a folder asks which " +
                        "emulator to use; change it later from the game menu (Start).",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary
                )
            }
            if (state.rules.isEmpty()) {
                item { Text("Nothing set up yet.", color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
            }
            items(state.rules, key = { "rule-${it.key}" }) { rule ->
                RuleRow(rule, onRemove = { vm.removeRule(rule.key) })
            }
            }

            // A registered integration without a settings page of its own.
            else -> item { Text("Nothing to set up for this launcher.", color = TextSecondary) }
            }
        }

        PadHints("A" to "Select", "B" to if (page != null || onBack != null) "Back" else "Exit", "L" to "Page up", "R" to "Page down",
            // The Write button below keeps clear of the navigation bar; without it, the hints must.
            modifier = Modifier.padding(top = 8.dp)
                .let { if (page == ESDE_ID) it else it.navigationBarsPadding().padding(bottom = 12.dp) })
        // Only on ES-DE's page: writing its config is part of setting up ES-DE.
        if (page == ESDE_ID) Button(
            onClick = vm::writeConfig,
            enabled = state.problem == null && !state.loading,
            colors = ButtonDefaults.buttonColors(containerColor = if (state.needsWrite || state.configMissing) AccentGold else AccentCyan),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).focusRing(CircleShape)
                .focusProperties { canFocus = listAtEnd }
        ) {
            Text(
                when {
                    state.configMissing -> "Write ES-DE configuration (not in this ES-DE folder yet)"
                    state.needsWrite -> "Write ES-DE configuration (changes pending)"
                    else -> "Write ES-DE configuration"
                },
                color = DeepNavy
            )
        }
    }

    if (showAddApp) {
        AddAppDialog(state, onAdd = { system, pkg -> vm.addApp(system, pkg); showAddApp = false },
            onDismiss = { showAddApp = false })
    }

    // Changing the slot folder while the current one has slots: move them, or start empty / use
    // what's already in the new folder (leaving the current one untouched).
    state.slotsFolderChoice?.let { change ->
        val (text, options) = if (change.targetHasSlots)
            "${change.target.path} already contains save slots. Use those instead of your current " +
                "ones? Your current folder (${state.slotsDir}) is left as it is." to
                listOf("Use the slots in the new folder" to TextPrimary, "Cancel" to TextSecondary)
        else
            "Your save slots are in ${state.slotsDir}. What should happen when switching to ${change.target.path}?" to
                listOf("Move my slots there" to TextPrimary,
                    "Start empty there (keep the current folder as it is)" to TextPrimary,
                    "Cancel" to TextSecondary)
        PadChoiceDialog(
            title = "Change save slots folder",
            text = text,
            options = options,
            onPick = { i ->
                when {
                    change.targetHasSlots && i == 0 -> vm.switchSlotsFolder()
                    !change.targetHasSlots && i == 0 -> vm.moveSlotsFolder()
                    !change.targetHasSlots && i == 1 -> vm.switchSlotsFolder()
                    else -> vm.cancelSlotsFolderChoice()
                }
            },
            onDismiss = vm::cancelSlotsFolderChoice
        )
    }
    state.message?.let { msg ->
        PadConfirmDialog(
            title = "SaveSlots", text = msg, confirmLabel = "OK", dismissLabel = null,
            onConfirm = vm::clearMessage, onDismiss = vm::clearMessage
        )
    }

    folderMenuFor?.let { id ->
        val o = state.systems.flatMap { it.options }.firstOrNull { it.profileId == id } ?: return@let
        SaveFolderMenu(
            o,
            onPick = { vm.setLocation(id, it.layoutId, it.baseDir); folderMenuFor = null },
            onBrowse = { folderMenuFor = null; pickFolder { dir -> vm.setBaseDir(id, dir) } },
            onDismiss = { folderMenuFor = null }
        )
    }

    wizardButtons?.let { buttons ->
        ButtonWizard(
            buttons = buttons,
            current = LocalGamepad.current.mapping,
            onDone = { vm.setButtonMapping(it); wizardButtons = null },
            onCancel = { wizardButtons = null }
        )
    }
    } // Box
}

/** A keycode's name without the "BUTTON_" prefix (BUTTON_L1 → L1), for compact display. */
private fun shortKeyName(code: Int) = ButtonMapping.keyName(code).removePrefix("BUTTON_")

private fun PadButton.wizardLabel() = when (this) {
    PadButton.A -> "A (confirm)"
    PadButton.B -> "B (back)"
    PadButton.Up -> "D-pad up"
    PadButton.Down -> "D-pad down"
    PadButton.Left -> "D-pad left"
    PadButton.Right -> "D-pad right"
    PadButton.L -> "L shoulder"
    PadButton.R -> "R shoulder"
    else -> name
}

/**
 * Asks for each of [buttons] in turn and records the keycode it sends; the other buttons keep their
 * [current] codes. Every press is captured, so Skip / Cancel are touch-only (or system back).
 */
@Composable
private fun ButtonWizard(
    buttons: List<PadButton>,
    current: ButtonMapping,
    onDone: (ButtonMapping) -> Unit,
    onCancel: () -> Unit
) {
    val assigned = remember { mutableStateMapOf<PadButton, Int>() }
    var step by remember { mutableIntStateOf(0) }
    var warning by remember { mutableStateOf<String?>(null) }

    /** The button already using [code]: one set in this run, or one this run doesn't change. */
    fun owner(code: Int): PadButton? =
        assigned.entries.firstOrNull { it.value == code }?.key
            ?: ButtonMapping.MAPPABLE.firstOrNull { it !in buttons && current.code(it) == code }

    fun assign(code: Int) {
        if (step >= buttons.size) return
        owner(code)?.let {
            warning = "${shortKeyName(code)} is already used for ${it.wizardLabel()} — press a different button."
            return
        }
        warning = null
        assigned[buttons[step]] = code
        if (++step == buttons.size) onDone(current.with(assigned))
    }

    PadCapture(::assign)
    PadOverlay(onDismiss = onCancel) {
        Text(
            if (buttons.size == ButtonMapping.MAPPABLE.size) "Configure all buttons" else "Configure buttons",
            color = TextPrimary, style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        buttons.getOrNull(step)?.let {
            Text("Press ${it.wizardLabel()} on your controller.", color = AccentCyan)
        }
        Spacer(Modifier.height(10.dp))
        // Two columns once there are more than the four face buttons, so the card stays short.
        val columns = if (buttons.size > 4) buttons.chunked((buttons.size + 1) / 2) else listOf(buttons)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            columns.forEach { column ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    column.forEach { button ->
                        val i = buttons.indexOf(button)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (i == step) "▶" else " ", color = AccentCyan, fontFamily = FontFamily.Monospace)
                            Spacer(Modifier.width(6.dp))
                            PadGlyph(button.glyph())
                            Spacer(Modifier.width(8.dp))
                            Text(
                                assigned[button]?.let(::shortKeyName) ?: if (i == step) "press it now" else "…",
                                color = if (i == step) AccentCyan else TextPrimary,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
        warning?.let { Spacer(Modifier.height(8.dp)); Text(it, color = AccentGold) }
        Spacer(Modifier.height(8.dp))
        Text(
            "Your controller lacks this button? Tap Skip to keep its current setting " +
                "(${buttons.getOrNull(step)?.let { shortKeyName(current.code(it)) } ?: "—"}).",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("Cancel", color = TextSecondary) }
            TextButton(onClick = { buttons.getOrNull(step)?.let { assign(current.code(it)) } }) {
                Text("Skip", color = AccentCyan)
            }
        }
    }
}

/** Launch delay as a stepper: ◀▶ adjust it when focused (a text field is unusable with a controller). */
/** Whether SaveSlots may detect an emulator left running (see EmulatorLauncher.isRunning). */
@Composable
private fun RunningCheckStatus() {
    val context = LocalContext.current
    // Re-checked on every recomposition (cheap).
    val on = (context.applicationContext as SaveSlotsApp).emulatorLauncher.canDetectRunning(context)
    val text = if (on) {
        "Running-emulator check: on. Before swapping saves, SaveSlots warns if the emulator " +
            "still has a game open."
    } else {
        "Running-emulator check: off. Optional: to be warned when an emulator still has a game " +
            "open (it could overwrite the swapped save), run once from a PC:\n" +
            EmulatorLauncher.GRANT_COMMAND
    }
    Text(text, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DelayStepper(ms: Int, onChange: (Int) -> Unit) {
    fun step(d: Int) = onChange((ms + d).coerceIn(0, 5000))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .focusRing()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { step(-100); true }
                    Key.DirectionRight -> { step(100); true }
                    else -> false
                }
            }
            .focusable()
            .padding(4.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text("Delay before launching the emulator", color = TextPrimary)
            Text("◀ ▶ to adjust", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = { step(-100) }, modifier = Modifier.focusProperties { canFocus = false }) {
            Icon(Icons.Default.Remove, contentDescription = "Less", tint = AccentCyan)
        }
        Text("$ms ms", color = TextPrimary, modifier = Modifier.widthIn(min = 64.dp))
        IconButton(onClick = { step(100) }, modifier = Modifier.focusProperties { canFocus = false }) {
            Icon(Icons.Default.Add, contentDescription = "More", tint = AccentCyan)
        }
    }
}

@Composable
private fun OptionCard(o: OptionUi, vm: SetupViewModel, onChangeFolder: () -> Unit) {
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
                Text(
                    "${o.appLabel}  →  ES-DE: ${o.esdeLabel}",
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall
                )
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
    }
}

/**
 * Where a profile looks for saves: each layout with the folder it means, the one SaveSlots
 * detected marked, and Browse. ▲▼ choose, A picks, B cancels; touch: tap a choice.
 */
@Composable
private fun SaveFolderMenu(
    o: OptionUi,
    onPick: (LocationChoiceUi) -> Unit,
    onBrowse: () -> Unit,
    onDismiss: () -> Unit
) {
    val count = o.locations.size + if (o.canBrowse) 1 else 0
    var highlighted by remember { mutableIntStateOf(o.locations.indexOfFirst { it.selected }.coerceAtLeast(0)) }
    fun pick(i: Int) = if (i < o.locations.size) onPick(o.locations[i]) else onBrowse()

    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(count - 1)
            PadButton.A -> if (count > 0) pick(highlighted)
            else -> {}
        }
    }) {
        Text("Save folder", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Text(o.title, color = TextSecondary)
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
        o.locations.forEachIndexed { i, loc ->
            Choice(i, loc.selected) {
                Text(loc.label, color = TextPrimary)
                Text(loc.preview, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace)
                loc.detected?.let {
                    Text("Detected: $it", color = ActiveGreen, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (o.canBrowse) {
            val custom = o.locations.none { it.selected }
            Choice(o.locations.size, custom) {
                Text("Browse for a folder…", color = AccentCyan)
                if (custom) o.folder?.let {
                    Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        PadHints("▲▼" to "Choose", "A" to "Select", "B" to "Cancel")
    }
}

@Composable
private fun AddAppDialog(state: SetupUiState, onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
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
                    state.systems.forEachIndexed { i, s ->
                        FilterChip(
                            selected = s.name == system, onClick = { system = s.name }, label = { Text(s.name) },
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

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = AccentCyan)
        HorizontalDivider(color = CardBorder)
        content()
    }
}

/** Setup page ids: a launcher integration's own id (its page), or launchers without one. */
private const val ESDE_ID = "esde"
private const val OTHER_LAUNCHERS = "other-launchers"

/**
 * One line about an integration's state for its row, and whether it needs the user (gold).
 * New integrations with a settings page add their case here and a page in SetupScreen.
 */
private fun integrationStatus(id: String, state: SetupUiState): Pair<String, Boolean> = when (id) {
    ESDE_ID -> when {
        state.loading -> "Reading ES-DE and scanning ROMs…" to false
        state.problem != null -> state.problem to true
        else -> {
            val n = state.systems.sumOf { s -> s.options.count { it.enabled } }
            val written = when {
                state.configMissing -> "configuration not written to this ES-DE folder yet"
                state.needsWrite -> "changes not written to ES-DE yet"
                n == 0 -> "no emulators enabled yet"
                else -> "configuration written"
            }
            "$n emulator${if (n == 1) "" else "s"} enabled · $written" to (state.configMissing || state.needsWrite)
        }
    }
    else -> "" to false
}

/** A launcher in "Launcher integrations": its name and state; opens its page. */
@Composable
private fun IntegrationRow(name: String, status: String, attention: Boolean, onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().background(CardSurface, RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen).padding(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
            if (status.isNotEmpty()) {
                Text(status, color = if (attention) AccentGold else TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("›", color = AccentCyan, style = MaterialTheme.typography.titleLarge)
    }
}

/** A launch-wizard setup: what it applies to, what it uses, and Remove. */
@Composable
private fun RuleRow(rule: LaunchRuleUi, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(CardSurface, RoundedCornerShape(10.dp)).padding(10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.label, color = TextPrimary, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text(rule.detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onRemove, modifier = Modifier.focusRing(CircleShape)) { Text("Remove", color = DangerRed) }
    }
}

@Composable
private fun FolderRow(label: String, path: String, onChange: () -> Unit) {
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
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().focusRing().selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, color = TextPrimary)
    }
}

@Composable
private fun Label(text: String) =
    Text(text, color = TextSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Banner(text: String) {
    Text(
        text, color = TextPrimary,
        modifier = Modifier.fillMaxWidth().background(DangerRed.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).padding(12.dp)
    )
}
