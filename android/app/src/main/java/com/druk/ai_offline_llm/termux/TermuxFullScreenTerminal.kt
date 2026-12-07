package com.druk.ai_offline_llm.termux

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

@Composable
fun TermuxFullScreenTerminal(
    initialCommand: String? = null,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { TermuxPreferences(context) }
    val shell = remember { TermuxShellSession() }
    val scope = rememberCoroutineScope()

    val output by shell.output.collectAsState()
    val isConnected by shell.isConnected.collectAsState()
    val isConnecting by shell.isConnecting.collectAsState()
    val errorMessage by shell.errorMessage.collectAsState()

    var inputField by remember { mutableStateOf(TextFieldValue("")) }
    val commandHistory = remember { mutableStateListOf<String>() }
    var historyIndex by remember { mutableStateOf(-1) }
    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (prefs.isConfigured) {
            shell.connect(
                host = prefs.sshHost,
                port = prefs.sshPort,
                username = prefs.sshUser,
                password = prefs.sshPassword,
                initialCommand = initialCommand,
            )
        }
    }

    LaunchedEffect(output) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    DisposableEffect(Unit) {
        onDispose {
            shell.disconnect()
        }
    }

    fun submitCurrentCommand() {
        val cmd = inputField.text
        if (cmd.isNotBlank()) {
            commandHistory.add(0, cmd)
            historyIndex = -1
        }
        shell.sendCommand(cmd)
        inputField = TextFieldValue("")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(onBack = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .systemBarsPadding()
                .imePadding()
        ) {
            // Terminal output + inline prompt area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        focusRequester.requestFocus()
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    if (!prefs.isConfigured) {
                        Text(
                            text = "ยังไม่ได้ตั้งค่า SSH ของ Termux\nกดปุ่ม ≡ ด้านล่างแล้วเลือก \"ตั้งค่า SSH\" เพื่อเชื่อมต่อ (${prefs.sshHost}:${prefs.sshPort})",
                            color = Color(0xFF9CA3AF),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    } else if (errorMessage != null) {
                        Text(
                            text = "[SSH Error] $errorMessage",
                            color = Color(0xFFEF4444),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    if (output.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = output,
                                color = Color(0xFFE6EDF3),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    // Active ~ $ prompt line
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "~ $ ",
                            color = Color(0xFF4ADE80),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        BasicTextField(
                            value = inputField,
                            onValueChange = { newValue ->
                                if (ctrlActive && newValue.text.length > inputField.text.length) {
                                    val lastChar = newValue.text.lastOrNull()?.lowercaseChar()
                                    if (lastChar == 'c') {
                                        shell.sendCtrlC()
                                        inputField = TextFieldValue("")
                                        ctrlActive = false
                                        return@BasicTextField
                                    } else if (lastChar == 'l') {
                                        shell.clearOutput()
                                        ctrlActive = false
                                        return@BasicTextField
                                    }
                                    ctrlActive = false
                                }
                                inputField = newValue
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            textStyle = TextStyle(
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(Color.White),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = { submitCurrentCommand() }
                            )
                        )
                    }
                }

                // Subtle connection status indicator + menu at top-right
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isConnected -> Color(0xFF22C55E)
                                        isConnecting -> Color(0xFFF59E0B)
                                        else -> Color(0xFFEF4444)
                                    }
                                )
                        )
                        Text(
                            text = "✕",
                            color = Color(0xFF9CA3AF),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .clickable { onDismiss() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = Color(0xFF1F242D)
                    ) {
                        DropdownMenuItem(
                            text = { Text("เชื่อมต่อใหม่ (Reconnect)", color = Color.White) },
                            onClick = {
                                showMenu = false
                                if (prefs.isConfigured) {
                                    scope.launch {
                                        shell.disconnect()
                                        shell.connect(
                                            host = prefs.sshHost,
                                            port = prefs.sshPort,
                                            username = prefs.sshUser,
                                            password = prefs.sshPassword,
                                        )
                                    }
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("ล้างหน้าจอ (Clear)", color = Color.White) },
                            onClick = {
                                showMenu = false
                                shell.clearOutput()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("ตั้งค่า SSH", color = Color.White) },
                            onClick = {
                                showMenu = false
                                onDismiss()
                                onOpenSettings()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("ปิดหน้าจอ Termux", color = Color(0xFFF87171)) },
                            onClick = {
                                showMenu = false
                                onDismiss()
                            }
                        )
                    }
                }
            }

            // Termux Extra-Keys Bar (2 rows matching standard Termux layout)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .padding(vertical = 4.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    ExtraKeyButton("ESC", modifier = Modifier.weight(1f)) {
                        ctrlActive = false
                        altActive = false
                        inputField = TextFieldValue("")
                    }
                    ExtraKeyButton("≡", modifier = Modifier.weight(1f)) {
                        showMenu = true
                    }
                    ExtraKeyButton("↕", modifier = Modifier.weight(1f)) {
                        scope.launch { scrollState.animateScrollTo(scrollState.maxValue) }
                    }
                    ExtraKeyButton("HOME", modifier = Modifier.weight(1f)) {
                        inputField = inputField.copy(selection = TextRange(0))
                    }
                    ExtraKeyButton("↑", modifier = Modifier.weight(1f)) {
                        if (commandHistory.isNotEmpty()) {
                            val nextIdx = (historyIndex + 1).coerceAtMost(commandHistory.lastIndex)
                            historyIndex = nextIdx
                            val hist = commandHistory[nextIdx]
                            inputField = TextFieldValue(hist, selection = TextRange(hist.length))
                        }
                    }
                    ExtraKeyButton("END", modifier = Modifier.weight(1f)) {
                        inputField = inputField.copy(selection = TextRange(inputField.text.length))
                    }
                    ExtraKeyButton("PGUP", modifier = Modifier.weight(1f)) {
                        scope.launch {
                            scrollState.animateScrollTo((scrollState.value - 400).coerceAtLeast(0))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    ExtraKeyButton("⇥", modifier = Modifier.weight(1f)) {
                        val pos = inputField.selection.start.coerceIn(0, inputField.text.length)
                        val updated = inputField.text.substring(0, pos) + "  " + inputField.text.substring(pos)
                        inputField = TextFieldValue(updated, selection = TextRange(pos + 2))
                    }
                    ExtraKeyButton(
                        label = "CTRL",
                        active = ctrlActive,
                        modifier = Modifier.weight(1f)
                    ) {
                        ctrlActive = !ctrlActive
                    }
                    ExtraKeyButton(
                        label = "ALT",
                        active = altActive,
                        modifier = Modifier.weight(1f)
                    ) {
                        altActive = !altActive
                    }
                    ExtraKeyButton("←", modifier = Modifier.weight(1f)) {
                        val pos = (inputField.selection.start - 1).coerceAtLeast(0)
                        inputField = inputField.copy(selection = TextRange(pos))
                    }
                    ExtraKeyButton("↓", modifier = Modifier.weight(1f)) {
                        if (historyIndex > 0) {
                            historyIndex -= 1
                            val hist = commandHistory[historyIndex]
                            inputField = TextFieldValue(hist, selection = TextRange(hist.length))
                        } else {
                            historyIndex = -1
                            inputField = TextFieldValue("")
                        }
                    }
                    ExtraKeyButton("→", modifier = Modifier.weight(1f)) {
                        val pos = (inputField.selection.start + 1).coerceAtMost(inputField.text.length)
                        inputField = inputField.copy(selection = TextRange(pos))
                    }
                    ExtraKeyButton("PGDN", modifier = Modifier.weight(1f)) {
                        scope.launch {
                            scrollState.animateScrollTo((scrollState.value + 400).coerceAtMost(scrollState.maxValue))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraKeyButton(
    label: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFF4ADE80) else Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
