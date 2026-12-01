package com.saveslots.launcher

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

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
}

/** A launcher's state for its row; [attention] shows it highlighted (something to do). */
data class LauncherStatus(val text: String, val attention: Boolean = false)

/** What setup lends a launcher's page. */
interface SetupHost {
    /** Opens the system folder picker; [onPicked] gets the chosen folder's path. */
    fun pickFolder(onPicked: (path: String) -> Unit)

    /** Shows a message in setup's dialog. */
    fun showMessage(text: String)
}
