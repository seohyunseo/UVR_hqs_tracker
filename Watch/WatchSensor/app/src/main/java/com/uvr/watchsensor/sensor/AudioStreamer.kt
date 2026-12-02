package com.uvr.watchsensor.sensor

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

private const val TAG = "AudioStreamer"

/**
 * Captures microphone audio and emits Base64-encoded 16-bit PCM chunks.
 *
 * Spec:
 *   - Sample rate : 16 000 Hz
 *   - Encoding    : PCM 16-bit signed, mono
 *   - Chunk size  : 20 ms  ->  16000 * 0.020 * 2 bytes = 640 bytes
 *
 * The 20 ms / 640-byte chunk size matches webrtcvad frame requirements exactly.
 * Each emitted String is a Base64 (no-wrap) encoded chunk.
 *
 * Usage:
 * ```kotlin
 * AudioStreamer.flow().collect { base64Chunk -> ... }
 * ```
 * Cancel the collecting coroutine to stop recording automatically.
 */
object AudioStreamer {

    private const val SAMPLE_RATE    = 16_000
    private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private const val AUDIO_FORMAT   = AudioFormat.ENCODING_PCM_16BIT
    // 20 ms at 16 kHz = 320 samples x 2 bytes = 640 bytes
    private const val FRAME_BYTES    = 640

    fun flow(): Flow<String> = flow {
        val minBufSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufSize    = maxOf(minBufSize, FRAME_BYTES * 4)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            bufSize,
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialise (state=${recorder.state})")
            recorder.release()
            return@flow
        }

        Log.i(TAG, "AudioRecord started -- bufSize=$bufSize FRAME_BYTES=$FRAME_BYTES")
        recorder.startRecording()

        try {
            val buffer = ByteArray(FRAME_BYTES)
            // currentCoroutineContext().isActive is the correct way to check
            // cancellation inside a flow {} builder (plain isActive is not in scope here).
            while (currentCoroutineContext().isActive) {
                val bytesRead = recorder.read(buffer, 0, FRAME_BYTES)
                if (bytesRead > 0) {
                    val b64 = Base64.encodeToString(buffer, 0, bytesRead, Base64.NO_WRAP)
                    emit(b64)
                } else {
                    Log.w(TAG, "AudioRecord.read returned $bytesRead")
                }
            }
        } finally {
            Log.i(TAG, "AudioRecord stopped")
            recorder.stop()
            recorder.release()
        }
    }.flowOn(Dispatchers.IO)
}
