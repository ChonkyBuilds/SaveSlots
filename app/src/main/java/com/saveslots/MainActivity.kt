package com.saveslots

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.core.view.WindowCompat
import com.saveslots.data.model.LaunchRequest
import com.saveslots.domain.EsDeConfigWriter
import com.saveslots.ui.SaveSlotsNavHost
import com.saveslots.ui.theme.SaveSlotsTheme

class MainActivity : ComponentActivity() {

    private var hasPermission by mutableStateOf(false)

    private val storagePermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasPermission = Environment.isExternalStorageManager() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hasPermission = Environment.isExternalStorageManager()

        val request = parseIntent(intent)

        setContent {
            SaveSlotsTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (!hasPermission) {
                        com.saveslots.ui.PermissionRationale(onGrant = ::requestStoragePermission)
                    } else {
                        SaveSlotsNavHost(
                            request = request,
                            onFinish = ::finish
                        )
                    }
                }
            }
        }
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

    /** A game launch from ES-DE, or null when opened from the launcher icon (→ setup). */
    private fun parseIntent(intent: Intent): LaunchRequest? {
        // Logged at error level because some handheld ROMs (e.g. Retroid) drop everything below it.
        @Suppress("DEPRECATION")
        Log.e(TAG,"Launched with $intent extras=${intent.extras?.let { b -> b.keySet().associateWith { b.get(it) } }}")
        val profileId = intent.getStringExtra(EsDeConfigWriter.EXTRA_PROFILE) ?: return null
        val romPath = intent.getStringExtra(EsDeConfigWriter.EXTRA_ROM_PATH) ?: return null
        return LaunchRequest(romPath, profileId, Intent(intent))
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
