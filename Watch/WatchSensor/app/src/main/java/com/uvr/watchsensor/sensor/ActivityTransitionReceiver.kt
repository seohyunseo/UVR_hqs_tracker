package com.uvr.watchsensor.sensor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.ActivityTransitionResult

private const val TAG = "ActivityTransitionRcvr"

/**
 * Receives [ActivityTransitionResult] intents broadcast by the OS and forwards
 * them to [ActivityTracker].
 *
 * Must be registered in AndroidManifest.xml:
 * ```xml
 * <receiver android:name=".sensor.ActivityTransitionReceiver"
 *           android:exported="false" />
 * ```
 */
class ActivityTransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) {
            Log.w(TAG, "onReceive: intent has no ActivityTransitionResult")
            return
        }
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        for (event in result.transitionEvents) {
            Log.i(TAG, "Transition: activity=${event.activityType} transition=${event.transitionType}")
            ActivityTracker.onTransitionEvent(event)
        }
    }
}
