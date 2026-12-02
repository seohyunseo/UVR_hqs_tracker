package com.uvr.watchsensor.presentation

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.uvr.watchsensor.network.WebSocketManager
import com.uvr.watchsensor.sensor.ActivityTracker
import com.uvr.watchsensor.sensor.AudioStreamer
import com.uvr.watchsensor.sensor.DataSource
import com.uvr.watchsensor.sensor.SensorRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val TAG = "MainViewModel"

// ����������������������������������������������������������������������������������������������������������������������������������������������������������
// State model
// ����������������������������������������������������������������������������������������������������������������������������������������������������������

enum class ConnectionStatus { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

data class AppUiState(
    val serverIp: String = "192.168.50.154",
    val serverPort: String = "8765",
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val statusMessage: String = "Not connected",
    val sourceToggles: Map<DataSource, Boolean> = DataSource.entries.associateWith { it != DataSource.ACTIVITY },
    val isStreaming: Boolean = false,
)

// ����������������������������������������������������������������������������������������������������������������������������������������������������������
// ViewModel
// ����������������������������������������������������������������������������������������������������������������������������������������������������������

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    // One Job per active data source
    private var hrJob: Job?       = null
    private var audioJob: Job?    = null
    private var activityJob: Job? = null

    // WakeLock keeps the CPU alive while streaming
    private var wakeLock: PowerManager.WakeLock? = null

    // ���� Permission state ������������������������������������������������������������������������������������������������������������

    private var bodySensorsGranted = false
    var onPermissionRequired: (() -> Unit)? = null

    fun onPermissionsResult(allGranted: Boolean) {
        Log.i(TAG, "onPermissionsResult: allGranted=$allGranted")
        bodySensorsGranted = allGranted
        if (!allGranted) {
            _uiState.update {
                it.copy(statusMessage = "Permissions required. Please allow all sensor permissions.")
            }
        }
    }

    // ���� Field setters ������������������������������������������������������������������������������������������������������������������

    fun setServerIp(ip: String)     = _uiState.update { it.copy(serverIp = ip) }
    fun setServerPort(port: String) = _uiState.update { it.copy(serverPort = port) }

    fun setSourceToggle(source: DataSource, enabled: Boolean) {
        if (source == DataSource.ACTIVITY) return // Activity toggle is locked
        _uiState.update { s -> s.copy(sourceToggles = s.sourceToggles + (source to enabled)) }
    }

    // kept for UI compat (interval picker removed but slot stays for nav)
    fun setIntervalSeconds(@Suppress("UNUSED_PARAMETER") seconds: Int) {}

    // ���� WebSocket connection ����������������������������������������������������������������������������������������������������

    fun connect() {
        val state = _uiState.value
        val port  = state.serverPort.toIntOrNull()
        if (port == null || state.serverIp.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Invalid IP or port") }
            return
        }
        Log.i(TAG, "connect() -> ws://${state.serverIp}:$port")
        _uiState.update { it.copy(connectionStatus = ConnectionStatus.CONNECTING, statusMessage = "Connecting...") }

        WebSocketManager.connect(
            ip    = state.serverIp,
            port  = port,
            onOpen = {
                Log.i(TAG, "WS onOpen")
                _uiState.update { it.copy(connectionStatus = ConnectionStatus.CONNECTED, statusMessage = "Connected") }
            },
            onError = { ex ->
                Log.e(TAG, "WS onError", ex)
                _uiState.update {
                    it.copy(connectionStatus = ConnectionStatus.ERROR, statusMessage = "Error: ${ex?.message ?: "unknown"}")
                }
            },
            onClose = { _, reason ->
                Log.i(TAG, "WS onClose: $reason")
                _uiState.update {
                    it.copy(connectionStatus = ConnectionStatus.DISCONNECTED, statusMessage = "Disconnected: $reason", isStreaming = false)
                }
                stopAllJobs()
            },
        )
    }

    fun disconnect() {
        stopAllJobs()
        WebSocketManager.disconnect()
        _uiState.update { it.copy(connectionStatus = ConnectionStatus.DISCONNECTED, statusMessage = "Disconnected") }
    }

    // ���� Streaming ��������������������������������������������������������������������������������������������������������������������������

    fun startStreaming() {
        val state   = _uiState.value
        val selected = state.sourceToggles.filter { it.value }.keys.toList()

        Log.i(TAG, "startStreaming() selected=${selected.map { it.name }}")

        if (selected.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Select at least one source") }
            return
        }
        if (!WebSocketManager.isConnected()) {
            _uiState.update { it.copy(statusMessage = "Not connected", connectionStatus = ConnectionStatus.DISCONNECTED) }
            return
        }
        if (!bodySensorsGranted) {
            onPermissionRequired?.invoke()
            return
        }

        // Check BODY_SENSORS_BACKGROUND on API 33+
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            selected.contains(DataSource.HEART_RATE)) {
            val bgOk = ContextCompat.checkSelfPermission(
                getApplication(), "android.permission.BODY_SENSORS_BACKGROUND"
            ) == PackageManager.PERMISSION_GRANTED
            if (!bgOk) {
                _uiState.update {
                    it.copy(statusMessage = "SDK requires Background Sensors.\nGo to Settings > Apps > WatchSensor > Permissions > Sensors > 'Allow all the time'.")
                }
                return
            }
        }

        stopAllJobs()
        acquireWakeLock()
        _uiState.update { it.copy(isStreaming = true, statusMessage = "Starting...") }

        // ���� Heart Rate ����������������������������������������������������������������������������������������������������������������
        if (selected.contains(DataSource.HEART_RATE)) {
            SensorRepository.initialize(
                context = getApplication(),
                onReady = {
                    Log.i(TAG, "SDK ready -> starting HR tracker")
                    SensorRepository.startHeartRate()
                    hrJob = viewModelScope.launch {
                        SensorRepository.flow.collect { payload ->
                            if (!WebSocketManager.isConnected()) return@collect
                            val json = JSONObject().apply {
                                put("type",      "heart_rate")
                                put("bpm",       payload.bpm)
                                put("status",    payload.status)
                                put("timestamp", payload.timestamp)
                            }.toString()
                            Log.i(TAG, "Sending HR: $json")
                            WebSocketManager.send(json)
                            _uiState.update { it.copy(statusMessage = "HR: ${payload.bpm} bpm") }
                        }
                    }
                },
                onError = { errorMsg ->
                    Log.e(TAG, "SDK onError: $errorMsg")
                    releaseWakeLock()
                    val code = Regex("errorCode=(\\d+)").find(errorMsg)?.groupValues?.get(1)?.toIntOrNull()
                    val hint = when (code) {
                        1 -> "Body Sensors denied.\nGo to watch Settings > Privacy > Body sensors."
                        2 -> "Samsung Health not found. Open Samsung Health on watch."
                        3 -> "Watch OS too old for this SDK."
                        4 -> "Sensor not supported on this device."
                        else -> errorMsg
                    }
                    _uiState.update { it.copy(isStreaming = false, statusMessage = "SDK error: $hint") }
                },
            )
        }

        // ���� Audio ��������������������������������������������������������������������������������������������������������������������������
        if (selected.contains(DataSource.AUDIO)) {
            val audioPermOk = ContextCompat.checkSelfPermission(
                getApplication(), android.Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (!audioPermOk) {
                Log.w(TAG, "RECORD_AUDIO not granted")
                _uiState.update { it.copy(statusMessage = "Microphone permission required") }
            } else {
                audioJob = viewModelScope.launch {
                    var chunkCount = 0L
                    AudioStreamer.flow().collect { base64Chunk ->
                        if (!WebSocketManager.isConnected()) return@collect
                        chunkCount++
                        val json = JSONObject().apply {
                            put("type",      "audio")
                            put("pcm_b64",   base64Chunk)
                            put("timestamp", System.currentTimeMillis())
                        }.toString()
                        WebSocketManager.send(json)
                        if (chunkCount % 50 == 0L) {
                            Log.i(TAG, "Audio chunk #$chunkCount sent")
                        }
                    }
                }
            }
        }

        // ���� Activity ��������������������������������������������������������������������������������������������������������������������
        if (selected.contains(DataSource.ACTIVITY)) {
            ActivityTracker.register(getApplication())
            activityJob = viewModelScope.launch {
                ActivityTracker.flow.collect { payload ->
                    if (!WebSocketManager.isConnected()) return@collect
                    val json = JSONObject().apply {
                        put("type",      "activity")
                        put("state",     payload.state)
                        put("entering",  payload.entering)
                        put("timestamp", payload.timestamp)
                    }.toString()
                    Log.i(TAG, "Sending Activity: $json")
                    WebSocketManager.send(json)
                    val dir = if (payload.entering) "entered" else "exited"
                    _uiState.update { it.copy(statusMessage = "Activity: ${dir} ${payload.state}") }
                }
            }
        }
    }

    fun stopStreaming() {
        Log.i(TAG, "stopStreaming() called by user")
        stopAllJobs()
        _uiState.update { it.copy(isStreaming = false, statusMessage = "Streaming stopped") }
    }

    private fun stopAllJobs() {
        hrJob?.cancel();       hrJob       = null
        audioJob?.cancel();    audioJob    = null
        activityJob?.cancel(); activityJob = null
        SensorRepository.stopAll()
        ActivityTracker.unregister(getApplication())
        releaseWakeLock()
    }

    fun quit(finishAction: () -> Unit) {
        stopAllJobs()
        WebSocketManager.disconnect()
        viewModelScope.launch { finishAction() }
    }

    override fun onCleared() {
        super.onCleared()
        stopAllJobs()
        WebSocketManager.disconnect()
    }

    // ���� WakeLock ����������������������������������������������������������������������������������������������������������������������������

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getApplication<Application>().getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WatchSensor::Streaming")
            .also { it.acquire(2 * 60 * 60 * 1000L) }
        Log.d(TAG, "WakeLock acquired")
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        Log.d(TAG, "WakeLock released")
    }
}
