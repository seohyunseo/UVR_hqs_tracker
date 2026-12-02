"""
server.py -- Async WebSocket Broker
--------------------------------------
Routes three message types from the Galaxy Watch to Unity clients:

  Watch -> Server                        Server -> Unity
  ----------------------------------------  --------------------------------------
  {"type":"heart_rate", "bpm":72, ...}   -> forwarded as-is
  {"type":"activity",   "state":"WALKING"} -> forwarded as-is
  {"type":"audio",      "pcm_b64":"..."}  -> VAD -> {"type":"vad","is_speaking":bool}

Any non-Watch client message is broadcast to all other clients (Unity behaviour).

Usage:
    pip install websockets webrtcvad
    python server.py
"""

from __future__ import annotations

import asyncio
import json
import logging
from concurrent.futures import ThreadPoolExecutor

import websockets
from websockets.asyncio.server import ServerConnection

from vad_processor import VadProcessor

# ---------------------------------------------------------------------------
# Logging
# ---------------------------------------------------------------------------
logging.basicConfig(
    level=logging.INFO,
    format="[%(asctime)s] %(levelname)s - %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S",
)
logger = logging.getLogger(__name__)

# ---------------------------------------------------------------------------
# Configuration
# ---------------------------------------------------------------------------
HOST = "0.0.0.0"
PORT = 8765

# ---------------------------------------------------------------------------
# Global state
# ---------------------------------------------------------------------------
CONNECTED_CLIENTS: dict[ServerConnection, str] = {}
WATCH_CLIENTS: set[ServerConnection] = set()

# Single VAD processor (stateless per call, safe to share).
vad = VadProcessor(aggressiveness=2)

# Sentinel value -- neither True nor False so the very first VAD result
# always triggers a send regardless of its value.
_UNSET = object()
_vad_state: object = _UNSET   # tracks last is_speaking value sent to Unity

# Thread pool for synchronous VAD processing (never blocks the event loop).
_executor = ThreadPoolExecutor(max_workers=2, thread_name_prefix="vad")


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

async def broadcast_to_unity(message: str, exclude: ServerConnection | None = None) -> None:
    """Send *message* to every non-Watch client, except *exclude*.
    Logs the payload at INFO level so outgoing traffic is always visible.
    """
    disconnected: list[ServerConnection] = []
    recipients = 0

    for client in list(CONNECTED_CLIENTS):
        if client is exclude or client in WATCH_CLIENTS:
            continue
        try:
            await client.send(message)
            recipients += 1
        except websockets.exceptions.ConnectionClosed:
            disconnected.append(client)

    if recipients > 0:
        logger.info("--> Unity (%d client(s)): %s", recipients, message)

    for client in disconnected:
        label = CONNECTED_CLIENTS.pop(client, "unknown")
        logger.warning("Stale Unity connection removed: %s", label)


async def process_audio_and_relay(pcm_b64: str, timestamp: int) -> None:
    """Run VAD off the event loop thread; relay to Unity ONLY on state change."""
    global _vad_state

    loop = asyncio.get_running_loop()
    try:
        is_speaking: bool = await loop.run_in_executor(
            _executor, vad.process_chunk, pcm_b64
        )
    except Exception as exc:
        logger.warning("VAD error: %s", exc)
        return

    # Edge trigger: skip if state has not changed since last send
    if is_speaking is _vad_state:
        return

    _vad_state = is_speaking
    logger.info("[VAD] state changed -> is_speaking=%s", is_speaking)

    vad_msg = json.dumps({
        "type":        "vad",
        "is_speaking": is_speaking,
        "timestamp":   timestamp,
    })
    await broadcast_to_unity(vad_msg)


# ---------------------------------------------------------------------------
# Per-connection handler
# ---------------------------------------------------------------------------

async def handler(websocket: ServerConnection) -> None:
    remote_addr  = websocket.remote_address
    client_label = f"{remote_addr[0]}:{remote_addr[1]}"
    path         = websocket.request.path if hasattr(websocket, "request") else "/"

    CONNECTED_CLIENTS[websocket] = client_label
    logger.info("CONNECTED  | %s | path='%s' | total=%d", client_label, path, len(CONNECTED_CLIENTS))

    try:
        async for raw_message in websocket:
            parsed: dict | None = None
            try:
                parsed = json.loads(raw_message)
            except (json.JSONDecodeError, TypeError):
                pass

            # Watch hello handshake
            if parsed and parsed.get("type") == "watch_hello":
                WATCH_CLIENTS.add(websocket)
                logger.info("Watch identified: %s | total_watches=%d", client_label, len(WATCH_CLIENTS))
                continue

            # Messages from the Watch
            if websocket in WATCH_CLIENTS:
                if not parsed:
                    logger.debug("[WATCH] %s | non-JSON (%d bytes) ignored", client_label, len(raw_message))
                    continue

                msg_type  = parsed.get("type", "")
                timestamp = parsed.get("timestamp", 0)

                if msg_type == "heart_rate":
                    bpm = parsed.get("bpm", 0)
                    logger.info("[HR]  bpm=%-3s ts=%s", bpm, timestamp)
                    await broadcast_to_unity(raw_message)

                elif msg_type == "activity":
                    state    = parsed.get("state", "?")
                    entering = parsed.get("entering", True)
                    logger.info("[ACT] state=%s entering=%s ts=%s", state, entering, timestamp)
                    await broadcast_to_unity(raw_message)

                elif msg_type == "audio":
                    pcm_b64 = parsed.get("pcm_b64", "")
                    if pcm_b64:
                        asyncio.ensure_future(process_audio_and_relay(pcm_b64, timestamp))
                    else:
                        logger.warning("[AUDIO] empty pcm_b64 from %s", client_label)

                else:
                    logger.debug("[WATCH] %s | unknown type=%s", client_label, msg_type)

                continue  # never fall through to broadcast below

            # Messages from Unity / other clients -- broadcast to others
            logger.debug("Relay from %s: %s", client_label, parsed or f"({len(raw_message)} bytes)")
            await broadcast_to_unity(raw_message, exclude=websocket)

    except websockets.exceptions.ConnectionClosedOK:
        logger.info("Graceful disconnect: %s", client_label)
    except websockets.exceptions.ConnectionClosedError as exc:
        logger.warning("Error disconnect: %s | %s", client_label, exc)
    except Exception as exc:
        logger.error("Unexpected error for %s: %s", client_label, exc, exc_info=True)
    finally:
        CONNECTED_CLIENTS.pop(websocket, None)
        WATCH_CLIENTS.discard(websocket)
        logger.info("DISCONNECTED | %s | total=%d", client_label, len(CONNECTED_CLIENTS))


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------

async def main() -> None:
    logger.info("Starting WebSocket broker on ws://%s:%d", HOST, PORT)
    async with websockets.serve(
        handler,
        HOST,
        PORT,
        ping_interval=20,
        ping_timeout=10,
        max_size=2 * 1024 * 1024,  # 2 MB -- sufficient for Base64 audio chunks
        compression=None,
    ):
        logger.info("Server ready. Waiting for connections...  (Ctrl+C to stop)")
        await asyncio.Future()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        logger.info("Server shut down by user.")
