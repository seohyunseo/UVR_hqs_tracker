# Project Architecture: WatchSensor & Python Broker

This document provides a comprehensive overview of the system architecture, explaining how the Android Wear OS application (`WatchSensor`) interacts with the Python backend server. It also provides a guide for modifying the codebase—particularly if you wish to change the communication protocol from WebSockets to an alternative method.

---

## 1. System Overview & Data Flow

The system consists of three main components:
1. **Android Wear OS App (Watch):** Collects physiological data (Heart Rate, Activity States, Audio) and streams it continuously.
2. **Python Server (Broker):** Receives the stream, performs Voice Activity Detection (VAD) on the audio, and routes the data.
3. **Unity Client (or other consumers):** Connects to the Python server to receive the formatted JSON data in real-time.

### The Data Flow
```mermaid
graph LR
    A[Wear OS Watch] -->|JSON over WebSocket| B(Python Server)
    B -->|VAD Processing| B
    B -->|JSON over WebSocket| C[Unity Client]
    
    subgraph Data Types
    HR(Heart Rate)
    ACT(Activity: STILL/WALK)
    AUD(Audio PCM)
    end
```

---

## 2. Server Side (`server.py` & `vad_processor.py`)

The server is an asynchronous WebSocket broker written in Python. It is designed to be non-blocking and highly concurrent.

### `server.py`
- **Asynchronous Loop:** Uses `asyncio` and `websockets` to handle multiple clients concurrently without blocking.
- **Client Management:** Differentiates between the Watch (`watch_hello` handshake) and downstream clients (like Unity).
- **Message Routing:** 
  - `heart_rate` and `activity` messages are broadcast directly to Unity clients.
  - `audio` messages (Base64 encoded PCM) are intercepted and sent to the VAD processor.
- **Offloading Blocking Code:** VAD processing is CPU-bound. To prevent it from freezing the asynchronous WebSocket loop, `server.py` uses a `ThreadPoolExecutor` to run the VAD synchronously on a separate thread.

### `vad_processor.py`
- Wraps the `webrtcvad` library.
- Takes 20ms chunks of 16kHz, 16-bit Mono PCM audio.
- Truncates or pads the bytes precisely to what the WebRTC algorithm expects.
- Returns a simple `True` (speaking) or `False` (silence).

---

## 3. Android Wear OS App

The Android app is built using modern Jetpack Compose for Wear OS and Kotlin Coroutines.

- **`SensorRepository.kt`:** Manages the **Google Health Services API** to collect continuous Heart Rate data. It converts the data points into JSON payloads.
- **`ActivityTracker.kt`:** Uses **Google Play Services ActivityRecognitionClient** to detect granular user movements (`STILL`, `WALKING`, `RUNNING`) using an `ActivityTransitionRequest` and a BroadcastReceiver.
- **`AudioStreamer.kt` (implied):** Captures raw PCM audio from the microphone and encodes it into Base64 strings.
- **`SensorForegroundService.kt`:** Ensures the app remains alive and continues streaming even when the watch screen turns off or the user drops their wrist.

---

## 4. How to Manipulate the Code

If you want to customize the project—specifically replacing the WebSocket communication with another protocol (e.g., MQTT, UDP, or REST)—you will need to modify both the Server and the Android app.

### Modifying the Python Server (Changing Protocols)
To move away from WebSockets, you will primarily rewrite `server.py`. The core logic (JSON parsing and VAD processing) remains the same.

**Example: Switching to MQTT (using `paho-mqtt`)**
1. **Remove WebSockets:** Delete the `websockets` imports and the `asyncio` server setup.
2. **Setup MQTT Client:**
   ```python
   import paho.mqtt.client as mqtt

   def on_message(client, userdata, msg):
       parsed = json.loads(msg.payload)
       
       # Handle Watch Messages
       if parsed["type"] == "audio":
           # Run VAD and publish the result
           is_speaking = vad.process_chunk(parsed["pcm_b64"])
           client.publish("unity/vad", json.dumps({"is_speaking": is_speaking}))
           
       elif parsed["type"] in ["heart_rate", "activity"]:
           # Relay directly
           client.publish(f"unity/{parsed['type']}", msg.payload)

   client = mqtt.Client()
   client.on_message = on_message
   client.connect("localhost", 1883, 60)
   client.loop_forever()
   ```

**Example: Switching to raw UDP (for lowest latency)**
- Use Python's built-in `socket` library: `sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)`.
- Create a `while True:` loop to `sock.recvfrom(buffer_size)`.

### Modifying the Android App
To match the server changes, you must update the network client on the watch.

1. **Locate the Network Client:** Find the class managing the WebSocket connection (likely named `WebSocketClient` or inside the Foreground Service).
2. **Swap the Dependency:** 
   - *For MQTT:* Add the `org.eclipse.paho:org.eclipse.paho.client.mqttv3` dependency to `build.gradle.kts`.
   - *For UDP:* Use Kotlin's standard `java.net.DatagramSocket` or `java.nio.channels.DatagramChannel`.
3. **Update the Send Logic:** Replace `webSocket.send(json)` with the new protocol's publishing mechanism.
   ```kotlin
   // Example UDP Send
   val buffer = jsonString.toByteArray()
   val packet = DatagramPacket(buffer, buffer.size, serverAddress, serverPort)
   datagramSocket.send(packet)
   ```

> [!TIP]
> **Choosing a Protocol:**
> - **WebSockets (Current):** Great for reliable, bidirectional, text-based streaming over standard HTTP ports.
> - **MQTT:** Ideal for IoT devices. Uses a publish/subscribe model which naturally handles multiple Unity clients subscribing to the watch data.
> - **UDP:** Best if you are sending high-frequency data (like raw audio) where dropped packets are acceptable and low latency is the top priority.
