package com.uvr.watchsensor.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavHostController
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.uvr.watchsensor.sensor.DataSource
import com.uvr.watchsensor.sensor.SENSOR_PERMISSIONS

private const val TAG = "MainActivity"
private const val ROUTE_CONNECTION = "connection"
private const val ROUTE_STREAMING  = "streaming"

/**
 * Single-activity host.
 *
 * Permission handling:
 *  - Requests BODY_SENSORS + BODY_SENSORS_BACKGROUND (API 33+) on launch.
 *  - Re-requests if still denied when the user presses Send (via ViewModel
 *    callback [MainViewModel.onPermissionRequired]).
 *  - After every permission result, calls [MainViewModel.onPermissionsResult]
 *    so the ViewModel knows whether it can proceed.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    // ── Required permissions ──────────────────────────────────────────────────

    private val requiredPermissions: List<String>
        get() = buildList {
            // Sensor permissions — kept in SensorRepository as the single source of truth
            addAll(SENSOR_PERMISSIONS)
            // Additional permissions required by the app
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

    // ── Permission launcher ───────────────────────────────────────────────────

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        Log.i(TAG, "Permission results: $results")
        val allGranted = requiredPermissions.all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
        viewModel.onPermissionsResult(allGranted)
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the screen on while this app is in the foreground
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setTheme(android.R.style.Theme_DeviceDefault)

        // Give the ViewModel a way to trigger permission requests
        // (called when user presses Send but permission isn't granted).
        viewModel.onPermissionRequired = { requestAllPermissions() }

        // Initial permission request on first launch
        requestAllPermissions()

        setContent {
            val navController = rememberSwipeDismissableNavController()
            val uiState by viewModel.uiState.collectAsState()

            // Auto-navigate to streaming once connected
            LaunchedEffect(uiState.connectionStatus) {
                if (uiState.connectionStatus == ConnectionStatus.CONNECTED &&
                    navController.currentDestination?.route == ROUTE_CONNECTION
                ) {
                    navController.navigate(ROUTE_STREAMING)
                }
            }

            WatchSensorNavHost(
                navController  = navController,
                uiState        = uiState,
                viewModel      = viewModel,
                finishActivity = { finish() },
            )
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun requestAllPermissions() {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        Log.i(TAG, "Missing permissions: $missing")
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            // All already granted — inform the ViewModel
            viewModel.onPermissionsResult(allGranted = true)
        }
    }

    /** Convenience: check right now (no dialog) whether sensors are accessible. */
    fun bodySensorsGranted(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) ==
                PackageManager.PERMISSION_GRANTED
}

// ─────────────────────────────────────────────────────────────────────────────
// NavHost
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun WatchSensorNavHost(
    navController: NavHostController,
    uiState: AppUiState,
    viewModel: MainViewModel,
    finishActivity: () -> Unit,
) {
    SwipeDismissableNavHost(
        navController    = navController,
        startDestination = ROUTE_CONNECTION,
    ) {
        // ── Screen 1: Connection ──────────────────────────────────────────────
        composable(ROUTE_CONNECTION) {
            ConnectionScreen(
                uiState      = uiState,
                onIpChange   = viewModel::setServerIp,
                onPortChange = viewModel::setServerPort,
                onConnect    = viewModel::connect,
                onDisconnect = viewModel::disconnect,
            )
        }

        // ── Screen 2: Streaming ───────────────────────────────────────────────
        composable(ROUTE_STREAMING) {
            StreamingScreen(
                uiState            = uiState,
                onSensorToggle     = { source: DataSource, on: Boolean -> viewModel.setSourceToggle(source, on) },
                onIntervalDecrease = {},
                onIntervalIncrease = {},
                onSend             = viewModel::startStreaming,
                onStop             = viewModel::stopStreaming,
                onQuit             = { viewModel.quit(finishActivity) },
            )
        }
    }
}