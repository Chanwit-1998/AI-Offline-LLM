@file:OptIn(ExperimentalMaterial3Api::class)

package com.druk.ai_offline_llm.termux

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun TermuxTerminalSheet(
    initialCommand: String? = null,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { TermuxPreferences(context) }
    val shell = remember { TermuxShellSession() }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val output by shell.output.collectAsState()
    val isConnected by shell.isConnected.collectAsState()
    val isConnecting by shell.isConnecting.collectAsState()
    val errorMessage by shell.errorMessage.collectAsState()

    var commandInput by remember { mutableStateOf("") }
    val outputScrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        if (prefs.isConfigured() && prefs.autoConnect) {
            shell.connect(
                host = prefs.host,
                port = prefs.port,
                username = prefs.username,
                password = prefs.password,
                initialCommand = initialCommand,
            )
        }
    }

    LaunchedEffect(output) {
        outputScrollState.animateScrollTo(outputScrollState.maxValue)
    }

    DisposableEffect(Unit) {
        onDispose {
            shell.disconnect()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            shell.disconnect()
            onDismiss()
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Terminal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Termux Terminal (SSH)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val statusColor = when {
                            isConnected -> Color(0xFF22C55E)
                            isConnecting -> Color(0xFFF59E0B)
                            else -> Color(0xFFEF4444)
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        val statusText = when {
                            isConnected -> "เชื่อมต่อแล้ว (${prefs.username}@${prefs.host}:${prefs.port})"
                            isConnecting -> "กำลังเชื่อมต่อ..."
                            !prefs.isConfigured() -> "ยังไม่ได้ตั้งค่า SSH"
                            else -> "ไม่ได้เชื่อมต่อ"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { shell.clearOutput() }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "ล้างหน้าจอ")
                }
                IconButton(
                    onClick = {
                        if (prefs.isConfigured()) {
                            scope.launch {
                                shell.connect(
                                    host = prefs.host,
                                    port = prefs.port,
                                    username = prefs.username,
                                    password = prefs.password,
                                )
                            }
                        }
                    }
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "เชื่อมต่อใหม่")
                }
                IconButton(
                    onClick = {
                        shell.disconnect()
                        onDismiss()
                        onOpenSettings()
                    }
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "ตั้งค่า Termux")
                }
                IconButton(
                    onClick = {
                        shell.disconnect()
                        onDismiss()
                    }
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "ปิด")
                }
            }

            Spacer(Modifier.height(8.dp))

            if (!prefs.isConfigured()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "ยังไม่ได้ตั้งค่าบัญชี SSH ของ Termux",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "กรุณากรอก Host, Port (8022), Username และ Password ในหน้า ตั้งค่า > Termux ก่อนใช้งาน",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                shell.disconnect()
                                onDismiss()
                                onOpenSettings()
                            }
                        ) {
                            Text("ไปหน้าตั้งค่า Termux")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else {
                // Dark Terminal Console
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF0D1117),
                ) {
                    SelectionContainer {
                        Text(
                            text = output.ifEmpty {
                                errorMessage?.let { "Error: $it" }
                                    ?: "พร้อมรับคำสั่ง (กดปุ่ม Refresh เพื่อเชื่อมต่อหากยังไม่เชื่อม)"
                            },
                            color = Color(0xFFE6EDF3),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier
                                .verticalScroll(outputScrollState)
                                .padding(12.dp),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Quick commands
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("ls -la", "pwd", "git status", "whoami").forEach { quickCmd ->
                        AssistChip(
                            onClick = {
                                if (isConnected) shell.sendCommand(quickCmd)
                            },
                            label = { Text(quickCmd, fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                        )
                    }
                    TextButton(onClick = { shell.sendCtrlC() }) {
                        Text("Ctrl+C", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Command input bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("พิมพ์คำสั่ง Termux...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val cmd = commandInput.trim()
                                if (cmd.isNotEmpty() && isConnected) {
                                    shell.sendCommand(cmd)
                                    commandInput = ""
                                }
                            }
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        enabled = commandInput.isNotBlank() && isConnected,
                        onClick = {
                            val cmd = commandInput.trim()
                            if (cmd.isNotEmpty()) {
                                shell.sendCommand(cmd)
                                commandInput = ""
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "รันคำสั่ง")
                    }
                }
            }
        }
    }
}
