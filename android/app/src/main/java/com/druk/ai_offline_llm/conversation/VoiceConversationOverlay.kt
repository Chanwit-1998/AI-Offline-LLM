package com.druk.ai_offline_llm.conversation

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.druk.ai_offline_llm.R
import com.druk.ai_offline_llm.dictation.DictationState
import com.druk.ai_offline_llm.tts.SpeechManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import java.util.Locale

private const val VOICE_OVERLAY_SPEECH_KEY = "voice_conversation_overlay_reply"

private fun extractReadySpeechSegment(unspoken: String): Pair<String, Int>? {
    if (unspoken.isBlank()) return null
    val sentenceEnd = Regex("[.!?\\n]").find(unspoken)
    if (sentenceEnd != null && sentenceEnd.range.first >= 8) {
        val cut = sentenceEnd.range.last + 1
        return unspoken.substring(0, cut).trim() to cut
    }
    if (unspoken.length >= 90) {
        val spaceIdx = unspoken.lastIndexOf(' ', startIndex = 90)
        val cut = if (spaceIdx >= 35) spaceIdx + 1 else 90
        return unspoken.substring(0, cut).trim() to cut
    }
    return null
}

@Composable
fun VoiceConversationOverlay(
    visible: Boolean,
    isModelReady: Boolean,
    modelName: String?,
    isGenerating: Boolean,
    messages: List<Message>,
    micOn: Boolean,
    micRecording: StateFlow<Boolean>,
    micLevel: StateFlow<Float>,
    dictationState: DictationState,
    pendingTranscript: String?,
    onTranscriptConsumed: () -> Unit,
    supportsVision: Boolean,
    cameraAvailable: Boolean,
    attachedImageUri: Uri?,
    onAttachImage: () -> Unit,
    onTakePhoto: () -> Unit,
    onAttachDocument: () -> Unit,
    onClearImage: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onSendMessage: (String) -> Unit,
    onSendLiveMessage: ((String, Uri?) -> Unit)? = null,
    onCancelGeneration: () -> Unit,
    onSelectModelClicked: () -> Unit,
    onClose: () -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    val speechManager = remember(context) { SpeechManager.getInstance(context) }
    val speechState by speechManager.state.collectAsState()
    val isSpeaking = speechState.activeKey == VOICE_OVERLAY_SPEECH_KEY &&
        (speechState.isGenerating || speechState.isPlaying)

    var userMuted by remember { mutableStateOf(false) }
    var showCaptions by remember { mutableStateOf(true) }
    var aiVoiceEnabled by remember { mutableStateOf(true) }
    var awaitingReply by remember { mutableStateOf(false) }
    var wasGenerating by remember { mutableStateOf(false) }
    var wasSpeaking by remember { mutableStateOf(false) }
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var liveCameraEnabled by remember { mutableStateOf(false) }
    var spokenCharOffset by remember { mutableIntStateOf(0) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }

    val liveCameraController = remember { LiveCameraController() }
    val isRecording by micRecording.collectAsState()
    val currentLevel by micLevel.collectAsState()

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) liveCameraEnabled = true
    }

    DisposableEffect(Unit) {
        speechManager.refreshVoices()
        onDispose {
            liveCameraEnabled = false
            if (speechManager.state.value.activeKey == VOICE_OVERLAY_SPEECH_KEY) {
                speechManager.stop()
            }
        }
    }

    // 8) Session timer: 00:00:00 if no model selected, resets & starts counting when model is selected/switched
    val hasActiveModel = isModelReady && !modelName.isNullOrBlank()
    LaunchedEffect(visible, hasActiveModel, modelName) {
        elapsedSeconds = 0L
        if (visible && hasActiveModel) {
            while (isActive) {
                delay(1000L)
                elapsedSeconds++
            }
        }
    }

    LaunchedEffect(isSpeaking) {
        if (wasSpeaking && !isSpeaking) {
            if (visible && isModelReady && !userMuted && !isGenerating && !awaitingReply && !micOn) {
                delay(300L)
                if (visible && isModelReady && !userMuted && !isGenerating && !isSpeaking && !awaitingReply && !micOn) {
                    onStartListening()
                }
            }
        }
        wasSpeaking = isSpeaking
    }

    LaunchedEffect(visible, isModelReady) {
        if (visible && isModelReady && !userMuted && !isGenerating && !isSpeaking && !micOn) {
            delay(250L)
            onStartListening()
        }
    }

    LaunchedEffect(pendingTranscript, visible) {
        if (!visible) return@LaunchedEffect
        val text = pendingTranscript?.trim().orEmpty()
        if (text.isNotEmpty()) {
            onTranscriptConsumed()
            if (isModelReady) {
                spokenCharOffset = 0
                awaitingReply = true
                if (liveCameraEnabled && onSendLiveMessage != null) {
                    val liveUri = liveCameraController.captureFrameUri(context)
                    onSendLiveMessage(text, liveUri)
                } else {
                    onSendMessage(text)
                }
            }
        } else if (pendingTranscript != null) {
            onTranscriptConsumed()
        }
    }

    LaunchedEffect(micOn, isGenerating, isSpeaking, userMuted, isModelReady) {
        if (visible && isModelReady && !micOn && !isGenerating && !isSpeaking && !userMuted && !awaitingReply) {
            delay(550L)
            if (visible && isModelReady && !micOn && !isGenerating && !isSpeaking && !userMuted && !awaitingReply) {
                onStartListening()
            }
        }
    }

    val latestReplyRaw = messages.lastOrNull { it.author != "User" }?.content.orEmpty()
    LaunchedEffect(latestReplyRaw, isGenerating, awaitingReply, aiVoiceEnabled) {
        if (!awaitingReply || !aiVoiceEnabled) return@LaunchedEffect
        if (latestReplyRaw.contains("<think>") && !latestReplyRaw.contains("</think>")) return@LaunchedEffect
        val cleanFull = cleanTextForSpeech(latestReplyRaw)
        if (cleanFull.length <= spokenCharOffset) return@LaunchedEffect
        if (isGenerating) {
            while (true) {
                val rem = cleanFull.substring(spokenCharOffset)
                val seg = extractReadySpeechSegment(rem) ?: break
                val (sentence, consumed) = seg
                spokenCharOffset += consumed
                if (sentence.isNotBlank()) {
                    speechManager.enqueueStreamingSentence(VOICE_OVERLAY_SPEECH_KEY, sentence)
                }
            }
        }
    }

    LaunchedEffect(isGenerating) {
        if (wasGenerating && !isGenerating && awaitingReply) {
            awaitingReply = false
            val cleanFull = cleanTextForSpeech(latestReplyRaw)
            val tail = if (cleanFull.length > spokenCharOffset) {
                cleanFull.substring(spokenCharOffset).trim()
            } else {
                ""
            }
            spokenCharOffset = cleanFull.length
            if (aiVoiceEnabled && tail.isNotEmpty()) {
                speechManager.enqueueStreamingSentence(VOICE_OVERLAY_SPEECH_KEY, tail)
            } else if (!isSpeaking && !userMuted && isModelReady) {
                onStartListening()
            }
        }
        wasGenerating = isGenerating
    }

    val listeningText = (dictationState as? DictationState.Listening)?.text.orEmpty()
    val captionText = when {
        listeningText.isNotBlank() -> listeningText
        latestReplyRaw.isNotBlank() -> stripThinkTags(latestReplyRaw)
        else -> ""
    }
    val timerText = remember(elapsedSeconds) {
        val h = elapsedSeconds / 3600L
        val m = (elapsedSeconds % 3600L) / 60L
        val s = elapsedSeconds % 60L
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    // 10) Theme-aware background & colors (Light / Dark)
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 8) Model name (hidden if not selected) + Timer 00:00:00
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (hasActiveModel) {
                    Text(
                        text = modelName.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = timerText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = if (hasActiveModel) 4.dp else 0.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 9) AI text / Live Captions (CC) + optional Camera/Image preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (liveCameraEnabled && supportsVision && cameraAvailable) {
                        LiveCameraPreviewCard(
                            controller = liveCameraController,
                            onClose = { liveCameraEnabled = false },
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    } else if (attachedImageUri != null) {
                        Box(modifier = Modifier.padding(bottom = 12.dp)) {
                            AsyncImage(
                                model = attachedImageUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface)
                                    .clickable(onClick = onClearImage),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    if (showCaptions && captionText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 72.dp, max = 220.dp)
                        ) {
                            val scrollState = rememberScrollState()
                            LaunchedEffect(captionText) {
                                scrollState.animateScrollTo(scrollState.maxValue)
                            }
                            Text(
                                text = captionText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Start,
                                modifier = Modifier
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 2x3 Call-style Action Grid (Buttons 1–6)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Row 1: 1 (Mic), 2 (CC / Captions), 3 (AI Voice)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top
                ) {
                    val micActive = micOn || (isRecording && currentLevel > 0.01f)
                    CallActionButton(
                        icon = if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff,
                        label = if (micOn) "เปิดไมค์" else "ปิดไมค์",
                        isActive = micActive,
                        onClick = {
                            if (micOn) {
                                userMuted = true
                                onStopListening()
                            } else {
                                userMuted = false
                                if (isModelReady) onStartListening() else onSelectModelClicked()
                            }
                        }
                    )

                    CallActionButton(
                        icon = if (showCaptions) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaption,
                        label = "คำบรรยาย",
                        isActive = showCaptions,
                        onClick = { showCaptions = !showCaptions }
                    )

                    CallActionButton(
                        icon = if (aiVoiceEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                        label = "เสียงพูด AI",
                        isActive = aiVoiceEnabled,
                        onClick = {
                            val next = !aiVoiceEnabled
                            aiVoiceEnabled = next
                            if (!next) {
                                speechManager.stop()
                            }
                        }
                    )
                }

                // Row 2: 4 (Attach Image/File), 5 (Camera), 6 (Select/Switch Model)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top
                ) {
                    val density = LocalDensity.current
                    Box(contentAlignment = Alignment.TopCenter) {
                        CallActionButton(
                            icon = Icons.Filled.Add,
                            label = "แนบไฟล์",
                            isActive = attachedImageUri != null,
                            onClick = {
                                if (supportsVision) attachMenuExpanded = true else onAttachDocument()
                            }
                        )
                        if (attachMenuExpanded) {
                            val gapPx = with(density) { 12.dp.roundToPx() }
                            val pos = remember(gapPx) {
                                object : PopupPositionProvider {
                                    override fun calculatePosition(
                                        anchorBounds: IntRect,
                                        windowSize: IntSize,
                                        layoutDirection: LayoutDirection,
                                        popupContentSize: IntSize
                                    ) = IntOffset(
                                        anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                                        (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(0)
                                    )
                                }
                            }
                            Popup(
                                popupPositionProvider = pos,
                                onDismissRequest = { attachMenuExpanded = false },
                                properties = PopupProperties(focusable = true)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    shadowElevation = 6.dp
                                ) {
                                    Column(Modifier.width(IntrinsicSize.Max).padding(vertical = 6.dp)) {
                                        if (cameraAvailable) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.take_photo)) },
                                                leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) },
                                                onClick = { attachMenuExpanded = false; onTakePhoto() }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.choose_from_library)) },
                                            leadingIcon = { Icon(Icons.Outlined.Image, null) },
                                            onClick = { attachMenuExpanded = false; onAttachImage() }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.attach_document)) },
                                            leadingIcon = { Icon(Icons.Outlined.Description, null) },
                                            onClick = { attachMenuExpanded = false; onAttachDocument() }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val canUseCamera = supportsVision && cameraAvailable
                    CallActionButton(
                        icon = if (liveCameraEnabled) Icons.Filled.Videocam else Icons.Outlined.Videocam,
                        label = "กล้อง",
                        isActive = liveCameraEnabled,
                        enabled = canUseCamera,
                        onClick = {
                            if (!canUseCamera) return@CallActionButton
                            if (liveCameraEnabled) {
                                liveCameraEnabled = false
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) liveCameraEnabled = true
                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    )

                    CallActionButton(
                        icon = Icons.Filled.SwapHoriz,
                        label = "เลือกโมเดล",
                        isActive = hasActiveModel,
                        onClick = onSelectModelClicked
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // 7) Exit / End Live Chat button
            Surface(
                onClick = {
                    liveCameraEnabled = false
                    speechManager.stop()
                    if (isGenerating) onCancelGeneration()
                    onClose()
                },
                shape = CircleShape,
                color = Color(0xFFDC2626),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.CallEnd,
                        contentDescription = "ออกจากโหมดแชทสด",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CallActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val containerColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val iconTint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        isActive -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .alpha(if (enabled) 1f else 0.55f)
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = containerColor,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
