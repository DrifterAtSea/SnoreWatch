package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.monitor.SnoreAlertController
import com.example.monitor.SnoreMonitorViewModel
import com.example.ui.SnoreWatchScreen
import com.example.ui.theme.SnoreWatchTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SnoreMonitorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            SnoreWatchTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val playingAudioPath by viewModel.playingAudioPath.collectAsStateWithLifecycle()
                val exportMessage by viewModel.exportMessage.collectAsStateWithLifecycle()
                val isAlertActive by SnoreAlertController.isAlertActive.collectAsStateWithLifecycle()

                LaunchedEffect(isAlertActive) {
                    if (isAlertActive) {
                        val intent = Intent(this@MainActivity, AlertActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        startActivity(intent)
                    }
                }

                var hasAudioPermission by remember {
                    mutableStateOf(checkAudioPermission())
                }
                var permanentlyDeniedAudio by remember { mutableStateOf(false) }
                var startPendingAfterGrant by remember { mutableStateOf(false) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasAudioPermission = checkAudioPermission()
                            if (hasAudioPermission) {
                                permanentlyDeniedAudio = false
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) { results ->
                    val audioGranted = results[Manifest.permission.RECORD_AUDIO]
                        ?: checkAudioPermission()
                    hasAudioPermission = audioGranted
                    if (audioGranted) {
                        permanentlyDeniedAudio = false
                        if (startPendingAfterGrant) {
                            startPendingAfterGrant = false
                            viewModel.startMonitoring()
                        }
                    } else {
                        startPendingAfterGrant = false
                        permanentlyDeniedAudio = !ActivityCompat.shouldShowRequestPermissionRationale(
                            this,
                            Manifest.permission.RECORD_AUDIO,
                        )
                    }
                }

                fun requestRequiredPermissions(startWhenGranted: Boolean) {
                    startPendingAfterGrant = startWhenGranted
                    val needed = buildList {
                        if (!checkAudioPermission()) {
                            add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !checkNotificationPermission()
                        ) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (needed.isEmpty()) {
                        hasAudioPermission = true
                        if (startWhenGranted) {
                            viewModel.startMonitoring()
                        }
                    } else {
                        permissionLauncher.launch(needed.toTypedArray())
                    }
                }

                SnoreWatchScreen(
                    uiState = uiState,
                    playingAudioPath = playingAudioPath,
                    exportMessage = exportMessage,
                    hasAudioPermission = hasAudioPermission,
                    permanentlyDeniedAudio = permanentlyDeniedAudio,
                    onStartMonitoringClick = {
                        if (checkAudioPermission() &&
                            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || checkNotificationPermission())
                        ) {
                            viewModel.startMonitoring()
                        } else {
                            requestRequiredPermissions(startWhenGranted = true)
                        }
                    },
                    onStopMonitoringClick = { viewModel.stopMonitoring() },
                    onRequestPermissionClick = { requestRequiredPermissions(startWhenGranted = false) },
                    onOpenSettingsClick = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null),
                        )
                        startActivity(intent)
                    },
                    onNotificationsEnabledChanged = { viewModel.updateNotificationsEnabled(it) },
                    onConsecutiveSnoresChanged = { viewModel.updateConsecutiveSnores(it) },
                    onTimeWindowChanged = { viewModel.updateTimeWindowSeconds(it) },
                    onMinSnoreConfidenceChanged = { viewModel.updateMinSnoreConfidencePercent(it) },
                    onMinSoundLevelChanged = { viewModel.updateMinSoundLevelPercent(it) },
                    onAlertVolumeChanged = { viewModel.updateAlertVolumePercent(it) },
                    onToggleLoggingClick = { viewModel.toggleLoggingEnabled() },
                    onTogglePlayClip = { viewModel.togglePlayClip(it) },
                    onExportLogClick = { viewModel.exportLogToCsv() },
                    onDismissExportMessage = { viewModel.clearExportMessage() },
                    onClearLogClick = { viewModel.clearRecentDetections() },
                    onTestAlertClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !checkNotificationPermission()
                        ) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                        viewModel.testAlertFeedback()
                    },
                )
            }
        }
    }

    private fun checkAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
