package com.saveslots.ui

import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.focusRequester
import com.saveslots.ui.input.focusRing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.saveslots.SaveSlotsApp
import com.saveslots.data.model.LaunchRequest

private const val ROUTE_LAUNCH = "launch"
private const val ROUTE_SETUP = "setup"

/**
 * [request] != null: a game launch → its profile (named by the launcher, or a launch rule, or
 * made now by the launch wizard) → slot picker (setup reachable from the game menu).
 * [request] == null: opened from the app icon → setup.
 */
@Composable
fun SaveSlotsNavHost(
    request: LaunchRequest?,
    onFinish: () -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    NavHost(navController = navController, startDestination = if (request != null) ROUTE_LAUNCH else ROUTE_SETUP) {
        if (request != null) composable(ROUTE_LAUNCH) {
            val app = context.applicationContext as SaveSlotsApp
            var profileId by remember { mutableStateOf(request.profileId) }
            var resolving by remember { mutableStateOf(request.profileId == null) }
            var wizardRun by remember { mutableIntStateOf(0) }   // > 0 while the wizard is open
            LaunchedEffect(Unit) {
                if (profileId == null) {
                    profileId = app.launchRules.profileFor(request.romPath)
                    if (profileId == null) wizardRun = 1
                    resolving = false
                }
            }
            when {
                resolving -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                wizardRun > 0 -> {
                    val wizardVm: LaunchWizardViewModel = viewModel(key = "wizard$wizardRun")
                    LaunchedEffect(wizardVm) { wizardVm.start(request, wholeFolder = true) }
                    LaunchWizardScreen(
                        wizardVm,
                        onDone = { profileId = it; wizardRun = 0 },
                        // Nothing set up yet: back to the launcher. Re-running: back to the slots.
                        onCancel = { if (profileId == null) onFinish() else wizardRun = 0 }
                    )
                }
                else -> profileId?.let { id ->
                    SlotsRoute(
                        request.copy(profileId = id), onFinish,
                        onNavigateSettings = { navController.navigate(ROUTE_SETUP) },
                        // Only for launches without a profile: the setup is ours to change.
                        onChangeSetup = if (request.profileId == null) ({ wizardRun++ }) else null
                    )
                }
            }
        }
        composable(ROUTE_SETUP) {
            SetupScreen(
                vm = viewModel(),
                onBack = if (request != null) ({ navController.popBackStack() }) else null
            )
        }
    }
}

/** The slot picker for [request], whose profile is known; relays the launch once a slot is loaded. */
@Composable
private fun SlotsRoute(
    request: LaunchRequest,
    onFinish: () -> Unit,
    onNavigateSettings: () -> Unit,
    onChangeSetup: (() -> Unit)?
) {
    val context = LocalContext.current
    // One view model per profile: changing the setup starts the picker afresh.
    val slotsVm: SaveSlotViewModel = viewModel(key = "slots-${request.profileId}")
    LaunchedEffect(request) { slotsVm.init(request) }

    // Relay the launch to the real emulator then close this Activity.
    // On failure stay open so the error is visible.
    LaunchedEffect(Unit) {
        slotsVm.events.collect { event ->
            if (event is SaveSlotEvent.LaunchEmulator) {
                try {
                    (context.applicationContext as SaveSlotsApp).emulatorLauncher
                        .forward(context, request.forwardIntent, event.targetComponent)
                    onFinish()
                } catch (e: Exception) {
                    Log.e("SaveSlots", "Emulator launch failed", e)
                    slotsVm.onLaunchFailed("Could not start emulator: ${e.message}")
                }
            }
        }
    }

    val state by slotsVm.state.collectAsState()
    SaveSlotScreen(
        state = state,
        onRequestLoad = slotsVm::requestLoadSlot,
        onConfirmLoad = slotsVm::confirmLoadSlot,
        onCancelLoad = slotsVm::cancelLoad,
        onDismissEmulatorRunning = slotsVm::dismissEmulatorRunning,
        onSortChange = slotsVm::setSort,
        onCreateSlot = slotsVm::createSlot,
        onRenameSlot = slotsVm::renameSlot,
        onDeleteSlot = slotsVm::deleteSlot,
        onNavigateSettings = onNavigateSettings,
        onDismissError = slotsVm::clearError,
        gameMenu = GameMenuActions(
            onOpen = slotsVm::openGameMenu,
            onToggle = { slotsVm.setTracked(it.key, !it.tracked) },
            onRemove = { slotsVm.removeCustom(it.key) },
            onAdd = slotsVm::addCustom,
            onNote = slotsVm::showTrackingNote,
            onToggleInfo = { slotsVm.setInfoShown(it.field, !it.shown) },
            onChangeSetup = onChangeSetup
        )
    )
}

@Composable
fun PermissionRationale(onGrant: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = "Save Slots needs All Files Access to read and write emulator save files.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            // Focused up front so a controller's A button presses it.
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Button(onClick = onGrant, modifier = Modifier.focusRequester(focus).focusRing(CircleShape)) {
                Text("Grant Permission")
            }
        }
    }
}
