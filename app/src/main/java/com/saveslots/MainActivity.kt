package com.saveslots

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.saveslots.data.model.LaunchRequest
import com.saveslots.launcher.LaunchContract
import com.saveslots.ui.SaveSlotsNavHost
import com.saveslots.ui.SetupWizard
import com.saveslots.ui.input.GamepadDispatcher
import com.saveslots.ui.input.LocalGamepad
import kotlinx.coroutines.launch
import com.saveslots.ui.theme.SaveSlotsTheme

class MainActivity : ComponentActivity() {

    private var hasPermission by mutableStateOf(false)

    /** The current ES-DE game launch, or null for setup. Replaced by [onNewIntent]. */
    private var request by mutableStateOf<LaunchRequest?>(null)

    // B / Escape → the same path as the system back gesture, so Compose BackHandlers see it.
    private val gamepad = GamepadDispatcher(onBack = { onBackPressedDispatcher.onBackPressed() })

    private val storagePermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasPermission = Environment.isExternalStorageManager() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hasPermission = Environment.isExternalStorageManager()

        request = parseIntent(intent)
        lifecycleScope.launch {
            (application as SaveSlotsApp).prefs.buttonMapping.collect { gamepad.mapping = it }
        }

        val compose = ComposeView(this).apply { setContent {
            // Keep the Compose root focused even in touch mode, so key events always travel the
            // focus path through KeyRoot below (pre-IME dispatch follows focus).
            val rootView = LocalView.current
            LaunchedEffect(rootView) {
                rootView.isFocusableInTouchMode = true
                rootView.requestFocus()
            }
            SaveSlotsTheme { CompositionLocalProvider(LocalGamepad provides gamepad) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // The wizard runs first after installing (and when started again from setup); a
                    // game launch arriving meanwhile waits in `request` until it's done.
                    val setupDone by (application as SaveSlotsApp).setupDone.collectAsState()
                    if (setupDone == null) {
                        // Still reading the settings (a moment): show nothing rather than flash the wizard.
                    } else if (setupDone == false) {
                        SetupWizard(
                            hasStoragePermission = hasPermission,
                            onGrantStorage = ::requestStoragePermission,
                            onExit = ::finish
                        )
                    } else if (!hasPermission) {
                        com.saveslots.ui.PermissionRationale(onGrant = ::requestStoragePermission)
                    } else {
                        // A new launch starts a fresh navigation graph (and fresh ViewModels).
                        key(request) {
                            SaveSlotsNavHost(
                                request = request,
                                onFinish = ::finish
                            )
                        }
                    }
                }
            } }
        } }
        setContentView(KeyRoot().apply { addView(compose) })
    }

    /**
     * Controller keys are taken in the *pre-IME* stage, the first one apps can hook, so they never
     * trigger focus moves or other view handling first. Think of it as a Qt event filter installed
     * on the window's root widget.
     */
    private inner class KeyRoot : FrameLayout(this@MainActivity) {
        override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean =
            gamepad.dispatch(event, ::dispatchToViews) || super.dispatchKeyEventPreIme(event)
    }

    /** Fallback for when no view has focus (so the pre-IME path above isn't taken). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        gamepad.dispatch(event, ::dispatchToViews) || super.dispatchKeyEvent(event)

    private fun dispatchToViews(event: KeyEvent) = super.dispatchKeyEvent(event)

    /**
     * A launch while SaveSlots is already running (e.g. setup left open in the background) arrives
     * here instead of creating a new Activity (launchMode singleTask). ES-DE commands without
     * %ACTIVITY_CLEAR_TASK% (e.g. melonDS) would otherwise just bring the old screen back.
     * Launcher-icon intents are ignored, so they don't discard an open slot picker.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newRequest = parseIntent(intent) ?: return
        setIntent(intent)   // so a recreation (e.g. after a config change) sees this launch
        request = newRequest
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) gamepad.focusedSince = SystemClock.uptimeMillis()
    }

    override fun onResume() {
        super.onResume()
        hasPermission = Environment.isExternalStorageManager()
    }

    private fun requestStoragePermission() {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        storagePermLauncher.launch(intent)
    }

    /**
     * A game launch (from ES-DE or any launcher following [LaunchContract]), or null when opened
     * from the app icon (→ setup).
     */
    private fun parseIntent(intent: Intent): LaunchRequest? {
        // Logged at error level because some handheld ROMs (e.g. Retroid) drop everything below it.
        @Suppress("DEPRECATION")
        Log.e(TAG,"Launched with $intent extras=${intent.extras?.let { b -> b.keySet().associateWith { b.get(it) } }}")
        return LaunchContract.parse(intent)
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
