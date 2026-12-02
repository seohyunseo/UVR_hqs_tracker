package com.uvr.watchsensor.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.MeasureCallback
import androidx.health.services.client.MeasureClient
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DeltaDataType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

private const val TAG = "SensorRepository"

/**
 * A single Heart Rate reading emitted to [SensorRepository.flow].
 *
 * @param bpm       Heart rate in beats per minute.
 * @param status    Health Services status code (0 = default/unknown).
 * @param timestamp Unix epoch milliseconds.
 */
data class HeartRatePayload(
    val bpm: Int,
    val status: Int,
    val timestamp: Long,
)

/**
 * Permissions required by Google Health Services for heart-rate access.
 */
val SENSOR_PERMISSIONS: List<String> = listOf(
    Manifest.permission.BODY_SENSORS,
)

object SensorRepository {

    private val _flow = MutableSharedFlow<HeartRatePayload>(replay = 1, extraBufferCapacity = 64)
    val flow: SharedFlow<HeartRatePayload> = _flow.asSharedFlow()

    private var measureClient: MeasureClient? = null
    
    // Track the active callback so we can unregister it
    private var activeHrCallback: MeasureCallback? = null
    
    // Scope for suspend functions (checking capabilities)
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    fun hasPermission(context: Context): Boolean {
        val missing = SENSOR_PERMISSIONS.filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) !=
                    PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) Log.w(TAG, "Missing sensor permissions: $missing")
        return missing.isEmpty()
    }

    /**
     * Connects to Google Health Services and verifies heart rate capabilities.
     */
    fun initialize(
        context: Context,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!hasPermission(context)) {
            val msg = "BODY_SENSORS permission not granted."
            Log.e(TAG, msg)
            onError(msg)
            return
        }

        measureClient = HealthServices.getClient(context.applicationContext).measureClient

        scope.launch {
            try {
                val capabilities = measureClient?.getCapabilitiesAsync()?.await()
                if (capabilities != null && DataType.HEART_RATE_BPM in capabilities.supportedDataTypesMeasure) {
                    Log.i(TAG, "Health Services initialized, HR supported.")
                    onReady()
                } else {
                    onError("Heart Rate not supported on this device.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error checking capabilities", e)
                onError(e.message ?: "Unknown error during initialization")
            }
        }
    }

    fun startHeartRate() {
        if (activeHrCallback != null) { Log.d(TAG, "HR tracker already active"); return }
        val client = measureClient ?: run { Log.e(TAG, "startHeartRate() before initialize()"); return }

        val hrCallback = object : MeasureCallback {
            override fun onAvailabilityChanged(dataType: DeltaDataType<*, *>, availability: Availability) {
                Log.d(TAG, "HR Availability changed: $availability")
            }

            override fun onDataReceived(data: DataPointContainer) {
                val heartRatePoints = data.getData(DataType.HEART_RATE_BPM)
                for (dp in heartRatePoints) {
                    val bpm = dp.value.toInt()
                    
                    // Convert system boot duration to epoch millis
                    val durationSinceBootMillis = dp.timeDurationFromBoot.toMillis()
                    val bootEpochMillis = System.currentTimeMillis() - SystemClock.elapsedRealtime()
                    val timestamp = bootEpochMillis + durationSinceBootMillis

                    // Google doesn't use the Samsung integer statuses, default to 0
                    val status = 0 
                    
                    Log.d(TAG, "HR: bpm=$bpm status=$status")
                    _flow.tryEmit(HeartRatePayload(bpm = bpm, status = status, timestamp = timestamp))
                }
            }
        }

        try {
            client.registerMeasureCallback(DataType.HEART_RATE_BPM, hrCallback)
            activeHrCallback = hrCallback
            Log.i(TAG, "Heart Rate tracker started")
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start HR tracker: ${e.message}")
        }
    }

    fun flushHeartRate() {
        Log.i(TAG, "flushHeartRate() not directly supported by Health Services MeasureClient")
    }

    fun stopHeartRate() {
        activeHrCallback?.let { callback ->
            try {
                measureClient?.unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, callback)
            } catch (e: Exception) {
                Log.w(TAG, "unregisterMeasureCallbackAsync error: ${e.message}")
            }
            activeHrCallback = null
            Log.i(TAG, "Heart Rate tracker stopped")
        }
    }

    fun stopAll() {
        stopHeartRate()
        measureClient = null
        Log.i(TAG, "All sensors stopped, resources released")
    }
}
