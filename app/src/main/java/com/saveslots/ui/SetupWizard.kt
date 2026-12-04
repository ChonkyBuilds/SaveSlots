package com.saveslots.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.saveslots.SaveSlotsApp
import com.saveslots.domain.EmulatorLauncher
import com.saveslots.launcher.SetupHost
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import com.saveslots.util.treeUriToPath
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * The setup wizard ([SetupWizardViewModel]). Shown by MainActivity instead of the app while setup
 * isn't done: after installing (always, even if an earlier install left its setup behind), or
 * when started again from setup. Controller: plain Compose focus like setup (A selects, B back).
 */
@Composable
fun SetupWizard(hasStoragePermission: Boolean, onGrantStorage: () -> Unit, onExit: () -> Unit) {
    val vm: SetupWizardViewModel = viewModel()
    val s by vm.state.collectAsState()
    val launchers = (LocalContext.current.applicationContext as SaveSlotsApp).launchers.all
    LaunchedEffect(Unit) { vm.start() }

    var onFolderPicked by remember { mutableStateOf<(String) -> Unit>({}) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeUriToPath)?.let { onFolderPicked(it) }
    }
    var message by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val host = object : SetupHost {
        override val canOpenEmulators = false   // the wizard has its own emulators step
        override fun openEmulators() {}
        override fun pickFolder(onPicked: (path: String) -> Unit) {
            onFolderPicked = onPicked
            folderPicker.launch(null)
        }
        override fun showMessage(text: String, onDismiss: () -> Unit) { message = text to onDismiss }
    }

    // First step: leave the app (after installing) or close the wizard (re-run).
    BackHandler { if (!vm.back()) { if (s.rerun) vm.close() else onExit() } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DeepNavy, SlotBlueDark)))) {
            val title = when (s.step) {
                SetupStep.PERMISSIONS -> "Permissions"
                SetupStep.FOLDER -> "SaveSlots folder"
                SetupStep.MIGRATE -> "Bring your save slots"
                SetupStep.EMULATORS -> "Emulators"
                SetupStep.LAUNCHERS -> "Launchers"
                SetupStep.LAUNCHER -> launchers.firstOrNull { it.id == s.launcherId }?.name ?: "Launcher"
            }
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Set up SaveSlots", color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }

            val body = Modifier.weight(1f).fillMaxWidth()
            when (s.step) {
                SetupStep.PERMISSIONS -> PermissionsStep(hasStoragePermission, onGrantStorage, { vm.goTo(SetupStep.FOLDER) }, body)
                SetupStep.FOLDER -> FolderStep(s, onChange = { host.pickFolder(vm::setRoot) }, onContinue = vm::confirmFolder, body)
                SetupStep.MIGRATE -> MigrateStep(s, onCheck = vm::recheckSlots, onContinue = { vm.goTo(SetupStep.EMULATORS) }, body)
                SetupStep.EMULATORS -> {
                    val emulatorsVm: EmulatorsViewModel = viewModel()
                    LaunchedEffect(Unit) { emulatorsVm.refresh() }   // a restored setup, new apps
                    EmulatorsPage(
                        emulatorsVm, host, body,
                        intro = "These emulators SaveSlots knows are installed. Check where each keeps its saves " +
                            "(\"Set up\" uses the folder shown). Any you skip are guessed the first time a game " +
                            "is launched, and can be checked later in Setup → Emulators.",
                        footer = {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                PrimaryButton("Continue") { vm.goTo(SetupStep.LAUNCHERS) }
                            }
                        }
                    )
                }
                SetupStep.LAUNCHERS -> LaunchersStep(s, onOpen = vm::openLauncher, onFinish = vm::finish, body)
                SetupStep.LAUNCHER -> {
                    val setup = launchers.firstOrNull { it.id == s.launcherId }?.setup
                    if (setup == null) LaunchedEffect(Unit) { vm.goTo(SetupStep.LAUNCHERS) }
                    else key(s.launcherId) { setup.Wizard(host, body) { vm.launcherDone(s.launcherId!!) } }
                }
            }
            PadHints("A" to "Select", "B" to "Back",
                modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 12.dp))
        }

        message?.let { (text, onDismiss) ->
            fun close() { message = null; onDismiss() }
            PadConfirmDialog(title = "SaveSlots", text = text, confirmLabel = "OK", dismissLabel = null,
                onConfirm = ::close, onDismiss = ::close)
        }
    }
}

/** A step's layout: scrolling text and rows, then its buttons at the bottom. */
@Composable
private fun StepLayout(
    modifier: Modifier,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
    }
}

/** The step's main button, focused when the step opens so A presses it. */
@Composable
private fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(enabled) { if (enabled) runCatching { focus.requestFocus() } }
    Button(
        onClick = onClick, enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = DeepNavy),
        modifier = Modifier.fillMaxWidth().focusRequester(focus).focusRing(CircleShape)
    ) { FitText(text) }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().focusRing(CircleShape)) {
        FitText(text, color = AccentCyan)
    }
}

@Composable
private fun Body(text: String) = Text(text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)

/** A permission: what it's for, and whether SaveSlots has it. */
@Composable
private fun PermissionCard(name: String, granted: Boolean, required: Boolean, text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().background(CardSurface, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = TextPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                when {
                    granted -> "✓ Granted"
                    required -> "Required"
                    else -> "Optional · off"
                },
                color = if (granted) ActiveGreen else if (required) AccentGold else TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text(text, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        action()
    }
}

@Composable
private fun PermissionsStep(granted: Boolean, onGrant: () -> Unit, onContinue: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    // Re-checked on each recomposition (cheap); granting it needs a PC, so it rarely changes here.
    val runningCheck = (context.applicationContext as SaveSlotsApp).emulatorLauncher.canDetectRunning(context)
    StepLayout(modifier, buttons = {
        if (granted) PrimaryButton("Continue", onClick = onContinue)
        else PrimaryButton("Grant all files access", onClick = onGrant)
    }) {
        Body("SaveSlots swaps your emulators' save files before each game starts. For that it needs:")
        PermissionCard(
            "All files access", granted, required = true,
            "To read and write emulator saves, the ROM headers that identify games, ES-DE's settings, " +
                "and SaveSlots' own folder. Android opens a settings screen: turn it on there, then come back."
        )
        PermissionCard(
            "Running-emulator check", runningCheck, required = false,
            "Lets SaveSlots warn you when an emulator still has a game open in the background (it could " +
                "write that game's save over the slot you load). Android doesn't let apps turn it on: " +
                "run ${EmulatorLauncher.GRANT_SCRIPT} (SaveSlots puts it in its folder) once as root, " +
                "e.g. with your handheld's script tool, or from a PC. Any time later is fine:"
        ) {
            Text(EmulatorLauncher.GRANT_COMMAND, color = TextPrimary, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FolderStep(s: SetupWizardState, onChange: () -> Unit, onContinue: () -> Unit, modifier: Modifier) {
    StepLayout(modifier, buttons = { PrimaryButton("Use this folder", enabled = !s.busy, onClick = onContinue) }) {
        Body(
            "SaveSlots keeps its files in one folder on this device: its setup (config), extra emulator " +
                "definitions (emulators) and, unless you choose another place later, your save slots " +
                "(saves). It stays when SaveSlots is uninstalled."
        )
        FolderRow("SaveSlots folder", s.root, onChange)
        val config = s.config
        if (config != null) {
            Text(
                "Found SaveSlots' setup from ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(config.savedAt))}" +
                    " (${config.emulatorSetups} emulator setup${if (config.emulatorSetups == 1) "" else "s"}). It fills in the next steps.",
                color = ActiveGreen, style = MaterialTheme.typography.bodySmall
            )
        } else {
            Text("No saved setup in this folder: you'll set SaveSlots up from scratch.",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Save slots: ${s.slotsDir}" + if (s.slotGames > 0) " (${s.slotGames} games)" else " (none yet)",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace
        )
        s.error?.let { Banner(it) }
    }
}

@Composable
private fun MigrateStep(s: SetupWizardState, onCheck: () -> Unit, onContinue: () -> Unit, modifier: Modifier) {
    StepLayout(modifier, buttons = {
        PrimaryButton(if (s.slotGames > 0) "Continue" else "Continue without slots", onClick = onContinue)
        SecondaryButton("Check again", onCheck)
    }) {
        if (s.slotGames > 0) {
            Text("Found save slots for ${s.slotGames} game${if (s.slotGames == 1) "" else "s"}.",
                color = ActiveGreen, style = MaterialTheme.typography.bodyMedium)
        } else {
            Body("There are no save slots in this folder yet:")
            Text(s.slotsDir, color = TextPrimary, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        Body(
            "Moving from another device or restoring a backup? Copy the \"saves\" folder from there into " +
                "${s.root} now, with a file manager or from a PC (adb push), then press Check again."
        )
        Body(
            "Copy only the saves folder: it can be shared and synced between devices. The rest of the " +
                "SaveSlots folder is this device's setup."
        )
        Body("Starting fresh? Just continue: slots are created as you play.")
    }
}

@Composable
private fun LaunchersStep(s: SetupWizardState, onOpen: (String) -> Unit, onFinish: () -> Unit, modifier: Modifier) {
    val launchers = (LocalContext.current.applicationContext as SaveSlotsApp).launchers.all.filter { it.setup != null }
    StepLayout(modifier, buttons = {
        // Not "without a launcher": one may be set up already (restored, or on a re-run); its row says.
        PrimaryButton("Finish", onClick = onFinish)
    }) {
        Body("How do you start your games? Pick your launcher to connect it to SaveSlots.")
        for (l in launchers) {
            val done = l.id in s.doneLaunchers
            // The integration's own status line (e.g. on a re-run: what's set up already).
            val status = l.setup!!.status()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().focusRing().background(CardSurface, RoundedCornerShape(10.dp))
                    .clickable { onOpen(l.id) }.padding(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(l.name, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                    if (done) Text("✓ Set up", color = ActiveGreen, style = MaterialTheme.typography.bodySmall)
                    if (status.text.isNotEmpty()) {
                        Text(status.text, color = if (status.attention && !done) AccentGold else TextSecondary,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("›", color = AccentCyan, style = MaterialTheme.typography.titleLarge)
            }
        }
        Column(Modifier.fillMaxWidth().background(CardSurface, RoundedCornerShape(10.dp)).padding(12.dp)) {
            Text("Other launchers", color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(
                "Nothing to set up here: have the launcher start SaveSlots instead of the emulator " +
                    "(docs/LAUNCHERS.md). The first game from a folder asks which emulator to use.",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
