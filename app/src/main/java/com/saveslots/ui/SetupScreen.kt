@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.saveslots.ui

import com.saveslots.SaveSlotsApp
import com.saveslots.domain.EmulatorLauncher
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import com.saveslots.launcher.LauncherStatus
import com.saveslots.launcher.SetupHost
import com.saveslots.util.treeUriToPath

@Composable
fun SetupScreen(vm: SetupViewModel, onBack: (() -> Unit)?) {
    val state by vm.state.collectAsState()
    val integrations = (LocalContext.current.applicationContext as SaveSlotsApp).launchers.all

    // System folder picker. We hold All Files Access, so we only need the path it points at.
    var onFolderPicked by remember { mutableStateOf<(String) -> Unit>({}) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeUriToPath)?.let { onFolderPicked(it) }
    }
    fun pickFolder(onPicked: (String) -> Unit) {
        onFolderPicked = onPicked
        folderPicker.launch(null)
    }
    // What setup lends a launcher integration's page.
    var afterMessage by remember { mutableStateOf<() -> Unit>({}) }
    var wizardButtons by remember { mutableStateOf<List<PadButton>?>(null) }   // non-null: wizard open
    // Which page: null = main settings, EMULATORS, OTHER_LAUNCHERS, or a launcher integration's id.
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val host = object : SetupHost {
        override fun pickFolder(onPicked: (path: String) -> Unit) = pickFolder(onPicked)
        override fun showMessage(text: String, onDismiss: () -> Unit) { afterMessage = onDismiss; vm.message(text) }
        override val canOpenEmulators get() = true
        override fun openEmulators() { page = EMULATORS }
    }
    val emulatorsVm: EmulatorsViewModel = viewModel()
    BackHandler(enabled = page != null) { page = null }
    // Compose's D-pad focus search prefers a focusable already on screen over laying out more list
    // rows, so the back arrow only takes focus once the list's first row shows.
    val listState = rememberLazyListState()
    val listAtStart by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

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
                // On a launcher's page B goes back; the arrow is for touch only.
                modifier = Modifier.focusProperties { canFocus = page == null && listAtStart }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            } else Spacer(Modifier.width(16.dp))
            Text(
                when (page) {
                    null -> "SaveSlots setup"
                    EMULATORS -> "Emulators"
                    OTHER_LAUNCHERS -> "Other launchers"
                    else -> integrations.firstOrNull { it.id == page }?.name ?: "Launcher"
                },
                style = MaterialTheme.typography.titleLarge, color = TextPrimary
            )
        }

        when (val p = page) {
            null -> LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Section("General") {
                        // SaveSlots' own folder, outside the app so it survives uninstalling: save
                        // slots (saves, which can be synced), the setup (config), emulator definitions.
                        FolderRow("SaveSlots folder", state.rootDir) { pickFolder(vm::setRootDir) }
                        Text(
                            "Save slots are kept in ${state.rootDir}/saves; only that folder is meant to be " +
                                "synced between devices.",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                        DelayStepper(state.launchDelayMs, vm::setLaunchDelay)
                        RunningCheckStatus(state.rootDir)
                        IntegrationRow(
                            "Run the setup wizard again",
                            "Permissions, SaveSlots folder, emulators and launchers, step by step",
                            attention = false,
                            onOpen = vm::rerunWizard
                        )
                    }
                }
            item {
                Section("Emulators") {
                    val es by emulatorsVm.state.collectAsState()
                    val all = es.platforms.flatMap { it.rows }
                    val setUp = all.count { it.setUp }
                    val toCheck = all.count { it.setUp && !it.confirmed }
                    IntegrationRow(
                        "Emulators and their save folders",
                        when {
                            es.loading -> "Looking for emulators…"
                            es.problems.isNotEmpty() -> "${es.problems.size} save definition(s) have mistakes"
                            toCheck > 0 -> "$setUp set up · $toCheck guessed, check them"
                            else -> "$setUp set up · ${all.size - setUp} more installed"
                        },
                        attention = toCheck > 0 || es.problems.isNotEmpty()
                    ) { page = EMULATORS }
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

                // One row per registered launcher integration (docs/LAUNCHERS.md), then launchers
                // without one. Each opens its page.
                item {
                    Section("Launcher integrations") {
                        Text(
                            "How games reach SaveSlots. Pick a launcher to set it up; any other launcher can " +
                                "start SaveSlots with the game, and SaveSlots asks once which emulator to use.",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary
                        )
                        for (integration in integrations) {
                            val status = integration.setup?.status() ?: LauncherStatus("")
                            IntegrationRow(integration.name, status.text, status.attention) { page = integration.id }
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
            OTHER_LAUNCHERS -> OtherLaunchersPage(state, vm, Modifier.weight(1f).fillMaxWidth())
            EMULATORS -> {
                LaunchedEffect(Unit) { emulatorsVm.refresh() }
                EmulatorsPage(emulatorsVm, host, Modifier.weight(1f).fillMaxWidth())
            }
            else -> {
                val setup = integrations.firstOrNull { it.id == p }?.setup
                if (setup != null) setup.Page(host, Modifier.weight(1f).fillMaxWidth())
                else Text("Nothing to set up for this launcher.", color = TextSecondary,
                    modifier = Modifier.weight(1f).padding(16.dp))
            }
        }

        PadHints("A" to "Select", "B" to if (page != null || onBack != null) "Back" else "Exit", "L" to "Page up", "R" to "Page down",
            modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 12.dp))
    }

    // Changing the SaveSlots folder: use the SaveSlots folder that's there, or move everything /
    // start empty there (the current folder is left as it is unless moved).
    state.folderChoice?.let { change ->
        val existing = change.targetHasSlots || change.targetHasConfig
        val (text, options) = if (existing)
            "${change.target.path} is a SaveSlots folder already (" +
                listOfNotNull("save slots".takeIf { change.targetHasSlots }, "a saved setup".takeIf { change.targetHasConfig })
                    .joinToString(" and ") +
                "). Use it instead of your current one?" +
                (if (change.targetHasConfig) " Its setup replaces the current one." else "") +
                " Your current folder (${state.rootDir}) is left as it is." to
                listOf("Use that folder" to TextPrimary, "Cancel" to TextSecondary)
        else
            "SaveSlots keeps your save slots, setup and emulator definitions in ${state.rootDir}. " +
                "What should happen when switching to ${change.target.path}?" to
                listOf("Move everything there" to TextPrimary,
                    "Start with no save slots there (keep the current folder as it is)" to TextPrimary,
                    "Cancel" to TextSecondary)
        PadChoiceDialog(
            title = "Change SaveSlots folder",
            text = text,
            options = options,
            onPick = { i ->
                when {
                    existing && i == 0 -> vm.switchFolder()
                    !existing && i == 0 -> vm.moveFolder()
                    !existing && i == 1 -> vm.switchFolder()
                    else -> vm.cancelFolderChoice()
                }
            },
            onDismiss = vm::cancelFolderChoice
        )
    }
    state.message?.let { msg ->
        fun close() { vm.clearMessage(); afterMessage().also { afterMessage = {} } }
        PadConfirmDialog(
            title = "SaveSlots", text = msg, confirmLabel = "OK", dismissLabel = null,
            onConfirm = ::close, onDismiss = ::close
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

/** Page ids for launchers without an integration and for emulators (never a registered integration's id). */
private const val OTHER_LAUNCHERS = "other-launchers"
private const val EMULATORS = "emulators"

/** Launchers without an integration: how to set one up, and the launch wizard's setups. */
@Composable
private fun OtherLaunchersPage(state: SetupUiState, vm: SetupViewModel, modifier: Modifier) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
private fun RunningCheckStatus(rootDir: String) {
    val context = LocalContext.current
    // Re-checked on every recomposition (cheap).
    val on = (context.applicationContext as SaveSlotsApp).emulatorLauncher.canDetectRunning(context)
    // Off: put the script that turns it on into the SaveSlots folder (again if the folder changed).
    var script by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rootDir, on) {
        if (on || rootDir.isEmpty()) return@LaunchedEffect
        script = withContext(Dispatchers.IO) {
            runCatching { EmulatorLauncher.writeGrantScript(File(rootDir), context.packageName).path }
                .onFailure { Log.e("SaveSlots", "Writing the grant script failed", it) }.getOrNull()
        }
    }
    if (on) {
        Text(
            "Running-emulator check: on. Before swapping saves, SaveSlots warns if the emulator " +
                "still has a game open.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        return
    }
    val path = script
    Column {
        Text(
            "Running-emulator check: off. Optional: to be warned when an emulator still has a game " +
                "open (it could overwrite the swapped save), run this script once as root (many " +
                "handhelds have a tool for running scripts as root), or from a PC with " +
                "adb shell sh <the script>:",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        Text(
            path ?: EmulatorLauncher.GRANT_COMMAND,
            color = TextPrimary, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall
        )
    }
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
