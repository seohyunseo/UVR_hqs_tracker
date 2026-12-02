package com.uvr.watchsensor.sensor

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log

private const val TAG = "SensorFgService"

/**
 * Stub -- no longer used.
 *
 * Streaming is now handled entirely within MainViewModel/viewModelScope.
 * This class is kept so the AndroidManifest entry does not cause a build error.
 */
class SensorForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.w(TAG, "SensorForegroundService started but is a stub -- stopping self")
        stopSelf()
        return START_NOT_STICKY
    }
}
