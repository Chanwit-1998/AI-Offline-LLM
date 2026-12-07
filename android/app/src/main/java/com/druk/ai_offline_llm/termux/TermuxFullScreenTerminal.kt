package com.druk.ai_offline_llm.termux

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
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
    val keyboardController = LocalSoftwareKeyboardController.current

    val snapshot by shell.snapshot.collectAsState()
    val isConnected by shell.isConnected.collectAsState()
    val isConnecting by shell.isConnecting.collectAsState()

    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val textMeasurer = rememberTextMeasurer()

    val termStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 15.sp,
        )
    }

    val charMetrics = remember(textMeasurer, termStyle) {
        val m = textMeasurer.measure("W", style = termStyle)
        m.size.width.coerceAtLeast(1) to m.size.height.coerceAtLeast(1)
    }

    // Sentinel character for capturing soft-keyboard keystrokes in real-time
    var keyCapture by remember { mutableStateOf(TextFieldValue(" ", selection = TextRange(1))) }

    fun sendTypedText(raw: String) {
        for (ch in raw) {
            when {
                ch == '\n' -> shell.sendRaw("\r")
                ctrlActive && ch.lowercaseChar() in 'a'..'z' -> {
                    val ctrlCode = (ch.lowercaseChar().code - 'a'.code + 1).toChar()
                    shell.sendRaw(ctrlCode.toString())
                    ctrlActive = false
                }
                altActive -> {
                    shell.sendRaw("\u001B$ch")
                    altActive = false
                }
                else -> shell.sendRaw(ch.toString())
            }
        }
    }

    LaunchedEffect(Unit) {
        if (prefs.isConfigured()) {
            shell.connect(
                host = prefs.host,
                port = prefs.port,
                username = prefs.username,
                password = prefs.password,
                initialCommand = initialCommand,
            )
        }
    }

    LaunchedEffect(snapshot.revision, snapshot.lines.size) {
        if (snapshot.lines.isNotEmpty()) {
            listState.scrollToItem(snapshot.lines.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            shell.disconnect()
        }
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
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    }
            ) {
                val availWidthPx = constraints.maxWidth
                val availHeightPx = constraints.maxHeight
                val calcCols = (availWidthPx / charMetrics.first).coerceIn(24, 200)
                val calcRows = (availHeightPx / charMetrics.second).coerceIn(12, 100)

                LaunchedEffect(calcCols, calcRows) {
                    shell.resizePty(calcCols, calcRows)
                }

                // Invisible 1px TextField to capture soft-keyboard input byte-by-byte
                BasicTextField(
                    value = keyCapture,
                    onValueChange = { newVal ->
                        val t = newVal.text
                        if (t.isEmpty()) {
                            shell.sendRaw("\u007F") // Backspace
                        } else if (t.length > 1) {
                            sendTypedText(t.substring(1))
                        }
                        keyCapture = TextFieldValue(" ", selection = TextRange(1))
                    },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Default,
                    ),
                    modifier = Modifier
                        .size(1.dp)
                        .alpha(0f)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                when (event.key) {
                                    Key.Backspace -> {
                                        shell.sendRaw("\u007F")
                                        true
                                    }
                                    Key.Enter -> {
                                        shell.sendRaw("\r")
                                        true
                                    }
                                    Key.Tab -> {
                                        shell.sendRaw("\t")
                                        true
                                    }
                                    Key.Escape -> {
                                        shell.sendRaw("\u001B")
                                        true
                                    }
                                    Key.DirectionUp -> {
                                        shell.sendRaw("\u001B[A")
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        shell.sendRaw("\u001B[B")
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        shell.sendRaw("\u001B[C")
                                        true
                                    }
                                    Key.DirectionLeft -> {
                                        shell.sendRaw("\u001B[D")
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        }
                )

                if (!prefs.isConfigured()) {
                    Text(
                        text = "ยังไม่ได้ตั้งค่า SSH ของ Termux\nกดปุ่ม ≡ ด้านล่างแล้วเลือก \"ตั้งค่า SSH\" เพื่อเชื่อมต่อ (${prefs.host}:${prefs.port})",
                        color = Color(0xFF9CA3AF),
                        style = termStyle,
                        modifier = Modifier.padding(8.dp)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        items(snapshot.lines) { line ->
                            Text(
                                text = line,
                                style = termStyle,
                                softWrap = false,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Subtle connection status + close button at top-right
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
                                if (prefs.isConfigured()) {
                                    scope.launch {
                                        shell.disconnect()
                                        shell.connect(
                                            host = prefs.host,
                                            port = prefs.port,
                                            username = prefs.username,
                                            password = prefs.password,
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

            // Termux Extra-Keys Bar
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
                        shell.sendRaw("\u001B")
                    }
                    ExtraKeyButton("≡", modifier = Modifier.weight(1f)) {
                        showMenu = true
                    }
                    ExtraKeyButton("↕", modifier = Modifier.weight(1f)) {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    }
                    ExtraKeyButton("HOME", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[H")
                    }
                    ExtraKeyButton("↑", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[A")
                    }
                    ExtraKeyButton("END", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[F")
                    }
                    ExtraKeyButton("PGUP", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[5~")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    ExtraKeyButton("⇥", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\t")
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
                        shell.sendRaw("\u001B[D")
                    }
                    ExtraKeyButton("↓", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[B")
                    }
                    ExtraKeyButton("→", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[C")
                    }
                    ExtraKeyButton("PGDN", modifier = Modifier.weight(1f)) {
                        shell.sendRaw("\u001B[6~")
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
