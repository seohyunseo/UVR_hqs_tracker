package com.uvr.watchsensor.sensor

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionEvent
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

private const val TAG = "ActivityTracker"

/**
 * A snapshot of the user'\''s physical state, emitted when it changes.
 *
 * @param state     Human-readable state: "STILL", "WALKING", "RUNNING", "IN_VEHICLE", "ON_BICYCLE", "UNKNOWN"
 * @param entering  True when the user is ENTERING this state; false when EXITING.
 * @param timestamp Unix epoch milliseconds.
 */
data class ActivityPayload(
    val state: String,
    val entering: Boolean,
    val timestamp: Long,
)

/**
 * Registers activity-transition recognition with the OS and exposes events as a
 * [SharedFlow].  Uses [PendingIntent] + [ActivityTransitionReceiver] so that
 * transitions are delivered even when the screen is off.
 *
 * Usage:
 * ```kotlin
 * ActivityTracker.register(context)
 * ActivityTracker.flow.collect { payload -> ... }
 * // When done:
 * ActivityTracker.unregister(context)
 * ```
 */
object ActivityTracker {

    private val _flow = MutableSharedFlow<ActivityPayload>(replay = 0, extraBufferCapacity = 32)
    val flow: SharedFlow<ActivityPayload> = _flow.asSharedFlow()

    private var pendingIntent: PendingIntent? = null

    private val TRANSITIONS: List<ActivityTransition> = listOf(
        DetectedActivity.STILL,
        DetectedActivity.WALKING,
        DetectedActivity.RUNNING,
        DetectedActivity.IN_VEHICLE,
        DetectedActivity.ON_BICYCLE,
    ).flatMap { type ->
        listOf(
            ActivityTransition.Builder()
                .setActivityType(type)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build(),
            ActivityTransition.Builder()
                .setActivityType(type)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    fun register(context: Context) {
        if (pendingIntent != null) { Log.d(TAG, "Already registered"); return }

        // 1. Debugging: Explicitly verify runtime permission
        if (context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Failed to register transitions: ACTIVITY_RECOGNITION permission not granted")
            return
        }

        val intent = Intent(context, ActivityTransitionReceiver::class.java)
        // 2. Fix Silent Failure: Must use FLAG_MUTABLE for Activity Recognition 
        // on Android 12+ so the system can append the transition events as extras.
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        pendingIntent = pi

        val request = ActivityTransitionRequest(TRANSITIONS)
        ActivityRecognition.getClient(context)
            .requestActivityTransitionUpdates(request, pi)
            .addOnSuccessListener { Log.i(TAG, "Activity transitions registered successfully") }
            .addOnFailureListener { e -> Log.e(TAG, "Failed to register transitions: ${e.message}") }
    }

    fun unregister(context: Context) {
        val pi = pendingIntent ?: return
        ActivityRecognition.getClient(context)
            .removeActivityTransitionUpdates(pi)
            .addOnSuccessListener { Log.i(TAG, "Activity transitions unregistered") }
            .addOnFailureListener { e -> Log.e(TAG, "Failed to unregister transitions: ${e.message}") }
        pendingIntent = null
    }

    /** Called by [ActivityTransitionReceiver] for each transition event. */
    internal fun onTransitionEvent(event: ActivityTransitionEvent) {
        val state = when (event.activityType) {
            DetectedActivity.STILL      -> "STILL"
            DetectedActivity.WALKING    -> "WALKING"
            DetectedActivity.RUNNING    -> "RUNNING"
            DetectedActivity.IN_VEHICLE -> "IN_VEHICLE"
            DetectedActivity.ON_BICYCLE -> "ON_BICYCLE"
            else                        -> "UNKNOWN"
        }
        val entering = event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
        _flow.tryEmit(ActivityPayload(state = state, entering = entering, timestamp = System.currentTimeMillis()))
    }
}
