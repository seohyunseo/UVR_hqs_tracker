package com.uvr.watchsensor.sensor

/**
 * All data sources the user can toggle on the Streaming screen.
 *
 * - [HEART_RATE] — Google Health Services API (continuous HR in BPM)
 * - [AUDIO]      — Android AudioRecord (16 kHz 16-bit mono PCM, Base64-encoded)
 * - [ACTIVITY]   — ActivityRecognitionClient transition events (event-driven)
 */
enum class DataSource(
    /** Human-readable label shown in the UI. */
    val label: String
) {
    HEART_RATE("Heart Rate"),
    AUDIO     ("Audio"),
    ACTIVITY  ("Activity"),
}
