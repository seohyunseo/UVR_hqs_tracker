package com.uvr.watchsensor.network

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "WebSocketManager"

/**
 * Singleton WebSocket client wrapper.
 *
 * Threading:
 *   Callbacks from Java-WebSocket arrive on its internal thread.
 *   [send] dispatches on [Dispatchers.IO] so it never blocks the caller.
 */
object WebSocketManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var client: WebSocketClient? = null
    private val _isConnected = AtomicBoolean(false)

    fun connect(
        ip: String,
        port: Int,
        onOpen: () -> Unit,
        onError: (ex: Exception?) -> Unit,
        onClose: (code: Int, reason: String) -> Unit,
    ) {
        // Tear down any previous session
        client?.close()

        val uri = URI("ws://$ip:$port")
        Log.i(TAG, "Connecting to $uri")

        client = object : WebSocketClient(uri) {
            override fun onOpen(handshake: ServerHandshake) {
                Log.i(TAG, "onOpen — handshake ${handshake.httpStatus}")
                _isConnected.set(true)
                sendRaw("""{"type":"watch_hello"}""")
                onOpen()
            }

            override fun onMessage(message: String) {
                Log.d(TAG, "Server msg (ignored): $message")
            }

            override fun onClose(code: Int, reason: String, remote: Boolean) {
                Log.i(TAG, "onClose code=$code reason='$reason' remote=$remote")
                _isConnected.set(false)
                client = null
                onClose(code, reason)
            }

            override fun onError(ex: Exception?) {
                Log.e(TAG, "onError", ex)
                _isConnected.set(false)
                onError(ex)
            }
        }

        scope.launch {
            try {
                client?.connectBlocking()
            } catch (e: Exception) {
                Log.e(TAG, "connectBlocking threw", e)
                _isConnected.set(false)
                onError(e)
            }
        }
    }

    fun send(json: String) {
        if (!_isConnected.get()) {
            Log.w(TAG, "send() dropped — socket not connected")
            return
        }
        scope.launch {
            try {
                client?.send(json)
                Log.d(TAG, "send() OK: ${json.take(120)}")
            } catch (e: Exception) {
                Log.e(TAG, "send() failed", e)
            }
        }
    }

    private fun sendRaw(json: String) {
        try { client?.send(json) }
        catch (e: Exception) { Log.e(TAG, "sendRaw failed", e) }
    }

    fun disconnect() {
        Log.i(TAG, "disconnect() called")
        _isConnected.set(false)
        scope.launch {
            try { client?.closeBlocking() }
            catch (e: Exception) { Log.w(TAG, "closeBlocking threw", e) }
            finally { client = null }
        }
    }

    fun isConnected(): Boolean = _isConnected.get()
}
