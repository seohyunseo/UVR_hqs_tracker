package com.uvr.watchsensor.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.uvr.watchsensor.presentation.theme.WatchSensorTheme

// ─────────────────────────────────────────────────────────────────────────────
// Connection Screen
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Screen 1 — WebSocket connection setup.
 *
 * Issue 3 fix: IP and Port fields use *local* mutableState that is seeded
 * once from the ViewModel via LaunchedEffect.  The ViewModel is only notified
 * when the user finishes editing (onDone / focus-loss), not on every keystroke.
 * This avoids the recomposition-loop that caused glitchy typing on WearOS.
 */
@Composable
fun ConnectionScreen(
    uiState: AppUiState,
    onIpChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    WatchSensorTheme {
        val listState = rememberScalingLazyListState()
        val focusManager = LocalFocusManager.current

        // Local text state — decoupled from StateFlow to prevent typing glitches
        var ipLocal   by remember { mutableStateOf(uiState.serverIp) }
        var portLocal by remember { mutableStateOf(uiState.serverPort) }

        // Seed local state only once from the ViewModel (not on every recompose)
        LaunchedEffect(Unit) {
            ipLocal   = uiState.serverIp
            portLocal = uiState.serverPort
        }

        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colors.background),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // ── Title ─────────────────────────────────────────────────────────
            item {
                Text(
                    text = "WatchSensor",
                    style = MaterialTheme.typography.title2,
                    color = MaterialTheme.colors.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ── IP field ──────────────────────────────────────────────────────
            item {
                LabeledField(
                    label = "Server IP",
                    value = ipLocal,
                    onValueChange = { ipLocal = it },
                    onCommit = {
                        onIpChange(ipLocal)
                        focusManager.clearFocus()
                    },
                    keyboardType = KeyboardType.Decimal,
                )
            }

            // ── Port field ────────────────────────────────────────────────────
            item {
                LabeledField(
                    label = "Port",
                    value = portLocal,
                    onValueChange = { portLocal = it },
                    onCommit = {
                        onPortChange(portLocal)
                        focusManager.clearFocus()
                    },
                    keyboardType = KeyboardType.Number,
                )
            }

            // ── Connect button ────────────────────────────────────────────────
            item {
                Button(
                    onClick = {
                        // Commit any pending edits before connecting
                        onIpChange(ipLocal)
                        onPortChange(portLocal)
                        focusManager.clearFocus()
                        onConnect()
                    },
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(36.dp),
                    enabled = uiState.connectionStatus != ConnectionStatus.CONNECTING,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = MaterialTheme.colors.primary,
                    ),
                ) {
                    Text("Connect", fontSize = 13.sp)
                }
            }

            // ── Disconnect button ─────────────────────────────────────────────
            item {
                Button(
                    onClick = onDisconnect,
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(36.dp),
                    enabled = uiState.connectionStatus == ConnectionStatus.CONNECTED,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = Color(0xFF424242),
                        disabledBackgroundColor = Color(0xFF2A2A2A),
                    ),
                ) {
                    Text(
                        "Disconnect",
                        fontSize = 13.sp,
                        color = Color.White,
                    )
                }
            }

            // ── Status text ───────────────────────────────────────────────────
            item {
                Text(
                    text = uiState.statusMessage,
                    style = MaterialTheme.typography.caption2,
                    color = statusColor(uiState.connectionStatus),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Shared helpers
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Labelled text input for WearOS.
 *
 * Issue 3 fix: [value]/[onValueChange] are the *local* state, completely
 * decoupled from the ViewModel's StateFlow.  [onCommit] is called when
 * the user presses Done or taps Connect — that is the only point where the
 * ViewModel state is updated.
 */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit = {},
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val fieldShape = RoundedCornerShape(6.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.caption2,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(3.dp))
        // Keep full TextFieldValue (text + selection + composition) locally so the
        // IME composing text is displayed live instead of only after Enter.
        var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
        if (tfv.text != value) {
            tfv = TextFieldValue(value, TextRange(value.length))
        }
        BasicTextField(
            value = tfv,
            onValueChange = {
                tfv = it
                if (it.text != value) onValueChange(it.text)
            },
            singleLine = true,
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 14.sp,
                textAlign = TextAlign.Start,
            ),
            cursorBrush = SolidColor(MaterialTheme.colors.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onCommit() },
            ),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF2C2C2C), fieldShape)
                        .border(1.dp, Color(0xFF555555), fieldShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = label,
                            style = TextStyle(
                                color = Color.White.copy(alpha = 0.3f),
                                fontSize = 14.sp,
                            ),
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/** Map [ConnectionStatus] to a display colour. */
@Composable
fun statusColor(status: ConnectionStatus): Color = when (status) {
    ConnectionStatus.CONNECTED    -> Color(0xFF66BB6A)
    ConnectionStatus.CONNECTING   -> Color(0xFFFFCA28)
    ConnectionStatus.ERROR        -> Color(0xFFEF5350)
    ConnectionStatus.DISCONNECTED -> Color.White.copy(alpha = 0.5f)
}
