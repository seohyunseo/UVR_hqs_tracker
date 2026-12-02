"""
vad_processor.py
-----------------
Voice Activity Detection (VAD) using webrtcvad.
All public methods are synchronous (CPU-bound). Call via run_in_executor().

Audio spec matching AudioStreamer on the watch:
  Sample rate: 16000 Hz, 16-bit signed PCM, mono, 20 ms frames (640 bytes)
"""

from __future__ import annotations
import base64
import logging

logger = logging.getLogger(__name__)

try:
    import webrtcvad
    _VAD_AVAILABLE = True
except ImportError:
    webrtcvad = None
    _VAD_AVAILABLE = False
    logger.warning(
        "webrtcvad not installed. VAD always returns False. "
        "Run: pip install webrtcvad"
    )


class VadProcessor:
    """
    Decode a Base64 PCM chunk and determine whether speech is present.

    Args:
        aggressiveness: 0-3; higher = more aggressive non-speech filtering.
        sample_rate: 8000, 16000, or 32000 Hz.
        frame_ms: 10, 20, or 30 ms frame duration.
    """

    def __init__(
        self,
        aggressiveness: int = 2,
        sample_rate: int = 16_000,
        frame_ms: int = 20,
    ) -> None:
        if aggressiveness not in range(4):
            raise ValueError("aggressiveness must be 0-3")
        if sample_rate not in (8_000, 16_000, 32_000):
            raise ValueError("sample_rate must be 8000, 16000, or 32000")
        if frame_ms not in (10, 20, 30):
            raise ValueError("frame_ms must be 10, 20, or 30")

        self._sample_rate    = sample_rate
        self._expected_bytes = int(sample_rate * frame_ms / 1000) * 2

        if _VAD_AVAILABLE:
            self._vad = webrtcvad.Vad(aggressiveness)
            logger.info(
                "VadProcessor ready: aggressiveness=%d rate=%d frame_ms=%d expected_bytes=%d",
                aggressiveness, sample_rate, frame_ms, self._expected_bytes,
            )
        else:
            self._vad = None

    def process_chunk(self, base64_pcm: str) -> bool:
        """
        Decode Base64 PCM and return True if speech is detected.

        Args:
            base64_pcm: Base64-encoded (no-wrap) bytes produced by AudioStreamer.

        Returns:
            True if speech detected, False if silence or VAD unavailable.
        """
        if self._vad is None:
            return False

        try:
            pcm_bytes = base64.b64decode(base64_pcm)
        except Exception as exc:
            logger.warning("VAD: base64 decode failed: %s", exc)
            return False

        # Pad or truncate to exact frame size webrtcvad expects.
        if len(pcm_bytes) != self._expected_bytes:
            logger.debug(
                "VAD: frame size %d != expected %d; adjusting",
                len(pcm_bytes), self._expected_bytes,
            )
            if len(pcm_bytes) < self._expected_bytes:
                pcm_bytes += b"\x00" * (self._expected_bytes - len(pcm_bytes))
            else:
                pcm_bytes = pcm_bytes[:self._expected_bytes]

        try:
            result = self._vad.is_speech(pcm_bytes, self._sample_rate)
            logger.debug("VAD: is_speech=%s", result)
            return result
        except Exception as exc:
            logger.warning("VAD: is_speech() raised: %s", exc)
            return False
