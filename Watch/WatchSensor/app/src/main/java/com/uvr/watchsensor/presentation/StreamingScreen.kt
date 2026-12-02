package com.uvr.watchsensor.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import com.uvr.watchsensor.sensor.DataSource
import com.uvr.watchsensor.presentation.theme.WatchSensorTheme

/**
 * Screen 2 ? data source selection and streaming controls.
 *
 * Sources displayed: Heart Rate, Audio, Activity.
 * The interval picker has been removed; each source streams at its own natural rate.
 */
@Composable
fun StreamingScreen(
    uiState: AppUiState,
    onSensorToggle: (DataSource, Boolean) -> Unit,
    onIntervalDecrease: () -> Unit,    // kept for nav compat; unused
    onIntervalIncrease: () -> Unit,    // kept for nav compat; unused
    onSend: () -> Unit,
    onStop: () -> Unit,
    onQuit: () -> Unit,
) {
    WatchSensorTheme {
        val listState = rememberScalingLazyListState()

        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colors.background),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 式式 Title 式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式
            item {
                Text(
                    text = "Data Sources",
                    style = MaterialTheme.typography.title3,
                    color = MaterialTheme.colors.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 式式 Source toggle chips 式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式
            DataSource.entries.forEach { source ->
                item(key = source.name) {
                    val checked = uiState.sourceToggles[source] == true
                    ToggleChip(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp),
                        checked = checked,
                        enabled = source != DataSource.ACTIVITY,
                        onCheckedChange = { onSensorToggle(source, it) },
                        label = {
                            Text(
                                text = source.label,
                                fontSize = 13.sp,
                                maxLines = 1,
                                color = Color.White,
                            )
                        },
                        toggleControl = {
                            Icon(
                                imageVector = ToggleChipDefaults.checkboxIcon(checked),
                                contentDescription = if (checked) "On" else "Off",
                                tint = Color.White,
                            )
                        },
                        colors = ToggleChipDefaults.toggleChipColors(
                            checkedStartBackgroundColor   = MaterialTheme.colors.primaryVariant,
                            checkedEndBackgroundColor     = MaterialTheme.colors.primary,
                            checkedContentColor           = Color.White,
                            checkedToggleControlColor     = Color.White,
                            uncheckedStartBackgroundColor = Color(0xFF2E2E2E),
                            uncheckedEndBackgroundColor   = Color(0xFF3A3A3A),
                            uncheckedContentColor         = Color.White,
                            uncheckedToggleControlColor   = Color(0xFFAAAAAA),
                        ),
                    )
                }
            }

            // 式式 Action buttons 式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式
            item { Spacer(Modifier.height(8.dp)) }

            // Send
            item {
                Button(
                    onClick = onSend,
                    modifier = Modifier.fillMaxWidth(0.75f).height(36.dp),
                    enabled = !uiState.isStreaming,
                    colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.primary),
                ) {
                    Text("Send", fontSize = 13.sp)
                }
            }

            // Stop
            item {
                Button(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth(0.75f).height(36.dp),
                    enabled = uiState.isStreaming,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color.DarkGray),
                ) {
                    Text("Stop", fontSize = 13.sp)
                }
            }

            // Quit
            item {
                Button(
                    onClick = onQuit,
                    modifier = Modifier.fillMaxWidth(0.75f).height(36.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFF5C2222)),
                ) {
                    Text("Quit", fontSize = 13.sp)
                }
            }

            // 式式 Status line 式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式式
            item {
                Text(
                    text = uiState.statusMessage,
                    style = MaterialTheme.typography.caption3,
                    color = if (uiState.isStreaming) Color(0xFF66BB6A)
                            else MaterialTheme.colors.onSurface.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
        }
    }
}
