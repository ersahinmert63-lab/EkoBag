package com.antigravity.ekobag

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.antigravity.ekobag.ui.EkoBagAppScreen
import com.antigravity.ekobag.ui.EkoBagViewModel
import com.antigravity.ekobag.ui.EkoPalette

class MainActivity : ComponentActivity() {
    private var viewModelRef: EkoBagViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 201)
            }
        }

        setContent {
            val vm: EkoBagViewModel = viewModel()
            viewModelRef = vm
            val state by vm.uiState.collectAsStateWithLifecycle()

            val filePicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isNotEmpty()) vm.sendFiles(uris)
            }

            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projectionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                    val proj = projectionManager.getMediaProjection(result.resultCode, result.data!!)
                    if (proj != null) vm.startOwnScreenBroadcast(proj)
                }
            }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = EkoPalette.Amber,
                    secondary = EkoPalette.Indigo,
                    background = EkoPalette.Bg,
                    surface = EkoPalette.Card,
                    onBackground = EkoPalette.TextPrimary,
                    onSurface = EkoPalette.TextPrimary
                )
            ) {
                EkoBagAppScreen(
                    state = state,
                    vm = vm,
                    onPickFiles = { filePicker.launch(arrayOf("*/*")) },
                    onRequestPhoneShare = { projectionLauncher.launch(projectionManager.createScreenCaptureIntent()) },
                    onOpenNotificationSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModelRef?.refreshNotificationPermission()
    }
}
