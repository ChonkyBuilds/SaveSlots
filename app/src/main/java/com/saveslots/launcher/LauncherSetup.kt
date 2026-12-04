package com.saveslots.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * What a launcher integration shows in SaveSlots setup ([LauncherIntegration.setup]): a status line
 * on its row under "Launcher integrations", and its own page, opened from that row.
 *
 * Both are composables, so an integration can keep its state in its own view model:
 * `viewModel<MyLauncherSetupViewModel>()` gives [status] and [Page] the same instance while setup
 * is open. Setup draws the page's title bar and handles back (B); the page draws everything
 * below it, including any buttons of its own (e.g. "Write … configuration").
 */
interface LauncherSetup {
    /** The row's status line, e.g. "5 emulators enabled · configuration written". */
    @Composable
    fun status(): LauncherStatus

    /** The launcher's settings page; fill [modifier] (the area below setup's title bar). */
    @Composable
    fun Page(host: SetupHost, modifier: Modifier)

    /**
     * Its step in SaveSlots' setup wizard (first launch after installing): set the launcher up
     * from scratch, reusing what earlier installs left behind where it can, then call [onDone].
     * B goes back from the wizard's first screen unless the step handles it (BackHandler).
     * By default the settings page with a Done button.
     */
    @Composable
    fun Wizard(host: SetupHost, modifier: Modifier, onDone: () -> Unit) {
        Column(modifier) {
            Page(host, Modifier.weight(1f).fillMaxWidth())
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Done") }
        }
    }
}

/** A launcher's state for its row; [attention] shows it highlighted (something to do). */
data class LauncherStatus(val text: String, val attention: Boolean = false)

/** What setup lends a launcher's page. */
interface SetupHost {
    /** Opens the system folder picker; [onPicked] gets the chosen folder's path. */
    fun pickFolder(onPicked: (path: String) -> Unit)

    /** Shows a message in setup's dialog; [onDismiss] runs when the user closes it. */
    fun showMessage(text: String, onDismiss: () -> Unit = {})

    /**
     * Whether [openEmulators] works here: setup has the Emulators page, the setup wizard doesn't
     * (it has its own emulators step, before the launchers). Deliberately without a default:
     * Kotlin 2.0.21 left a default property getter out of the wizard's anonymous implementation
     * (AbstractMethodError at runtime), so every host states both.
     */
    val canOpenEmulators: Boolean

    /** Opens Setup → Emulators (where each emulator keeps its saves), if [canOpenEmulators]. */
    fun openEmulators()
}
