@file:OptIn(ExperimentalMaterial3Api::class)

package com.druk.ai_offline_llm.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.druk.ai_offline_llm.R
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.tts.ReferenceVoiceItem
import java.util.Locale

@Composable
fun SoundHapticScreen(
    soundEnabled: Boolean,
    hapticEnabled: Boolean,
    onSoundChanged: (Boolean) -> Unit,
    onHapticChanged: (Boolean) -> Unit,
    onBackClick: () -> Unit,
    soundViewModel: SoundHapticViewModel = viewModel(),
) {
    DisposableEffect(Unit) {
        onDispose {
            soundViewModel.stopTestVoice()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sound_and_haptic)) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        SoundHapticContent(
            soundEnabled = soundEnabled,
            hapticEnabled = hapticEnabled,
            onSoundChanged = onSoundChanged,
            onHapticChanged = onHapticChanged,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            soundViewModel = soundViewModel,
        )
    }
}

@Composable
fun SoundHapticContent(
    soundEnabled: Boolean,
    hapticEnabled: Boolean,
    onSoundChanged: (Boolean) -> Unit,
    onHapticChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    soundViewModel: SoundHapticViewModel = viewModel(),
) {
    val context = LocalContext.current
    val ttsEngineMode by soundViewModel.ttsEngineMode.collectAsStateWithLifecycle()
    val systemTtsRate by soundViewModel.systemTtsRate.collectAsStateWithLifecycle()
    val f5NfeSteps by soundViewModel.f5NfeSteps.collectAsStateWithLifecycle()
    val f5FolderPath by soundViewModel.f5FolderDisplayPath.collectAsStateWithLifecycle()
    val f5ModelReady by soundViewModel.f5ModelReady.collectAsStateWithLifecycle()
    val f5Voices by soundViewModel.f5Voices.collectAsStateWithLifecycle()
    val f5SelectedVoice by soundViewModel.f5SelectedVoice.collectAsStateWithLifecycle()
    val isImportingF5 by soundViewModel.isImportingF5.collectAsStateWithLifecycle()
    val importStatusText by soundViewModel.importStatusText.collectAsStateWithLifecycle()
    val statusMessage by soundViewModel.statusMessage.collectAsStateWithLifecycle()
    val playbackState by soundViewModel.playbackState.collectAsStateWithLifecycle()

    val f5FolderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            soundViewModel.onF5FolderSelected(uri)
        }
    }

    val isPreviewActive = playbackState.activeKey == "settings_voice_preview" &&
        (playbackState.isGenerating || playbackState.isPlaying)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp)
    ) {
        ToggleRow(
            icon = Icons.Outlined.VolumeUp,
            title = stringResource(R.string.sound_on_completion_title),
            description = stringResource(R.string.sound_on_completion_desc),
            checked = soundEnabled,
            onCheckedChange = onSoundChanged,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        ToggleRow(
            icon = Icons.Outlined.Vibration,
            title = stringResource(R.string.haptic_on_generation_title),
            description = stringResource(R.string.haptic_on_generation_desc),
            checked = hapticEnabled,
            onCheckedChange = onHapticChanged,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

        Spacer(Modifier.height(16.dp))

        Text(
            text = "ระบบเสียงพูด / อ่านออกเสียงข้อความ AI",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Text(
            text = "เลือกระบบสังเคราะห์เสียงสำหรับปุ่มลำโพงใต้ข้อความ AI สามารถสลับใช้งานได้ทันที",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        Spacer(Modifier.height(8.dp))

        EngineOptionCard(
            selected = ttsEngineMode == StoragePreferences.TTS_ENGINE_SYSTEM,
            icon = Icons.Outlined.RecordVoiceOver,
            title = "1. ระบบเสียงมาตรฐานของเครื่อง (Android TTS)",
            subtitle = "ตอบสนองทันที ไม่กิน RAM เพิ่ม ใช้เสียงพูดภาษาไทยของระบบ Android",
            onClick = { soundViewModel.setTtsEngineMode(StoragePreferences.TTS_ENGINE_SYSTEM) },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(10.dp))

        EngineOptionCard(
            selected = ttsEngineMode == StoragePreferences.TTS_ENGINE_F5,
            icon = Icons.Outlined.GraphicEq,
            title = "2. ระบบโคลนเสียง AI (F5-TTS ONNX)",
            subtitle = "เลียนแบบน้ำเสียงจากไฟล์เสียงต้นแบบ (.wav + .txt) แบบออฟไลน์",
            onClick = { soundViewModel.setTtsEngineMode(StoragePreferences.TTS_ENGINE_F5) },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(14.dp))

        if (ttsEngineMode == StoragePreferences.TTS_ENGINE_SYSTEM) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ความเร็วในการอ่านออกเสียง",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", systemTtsRate),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = systemTtsRate,
                        onValueChange = { soundViewModel.setSystemTtsRate(it) },
                        valueRange = 0.7f..1.5f,
                        steps = 7
                    )
                }
            }
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "โฟลเดอร์โมเดล F5-TTS",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = f5FolderPath,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { f5FolderPickerLauncher.launch(null) },
                            enabled = !isImportingF5,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "เปลี่ยนโฟลเดอร์",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (f5ModelReady) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                            contentDescription = null,
                            tint = if (f5ModelReady) Color(0xFF16A34A) else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (f5ModelReady) {
                                "สถานะโมเดล: พร้อมใช้งาน (ติดตั้งไฟล์ ONNX ในเครื่องแล้ว)"
                            } else {
                                "เลือกโฟลเดอร์ที่มี F5_Voice.zip และไฟล์เสียงต้นแบบ (.wav + .txt)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (f5ModelReady) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (isImportingF5) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        importStatusText?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    statusMessage?.let { msg ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "เลือกเสียงต้นแบบสำหรับโคลนเสียง",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "สแกนคู่ไฟล์ .wav และ .txt จากโฟลเดอร์ที่เลือก",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { soundViewModel.refreshF5State() }) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "รีเฟรชรายการเสียง"
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    if (f5Voices.isEmpty()) {
                        Text(
                            text = "ยังไม่พบไฟล์เสียงต้นแบบ กรุณาวางไฟล์เช่น MyVoice_01.wav คู่กับ MyVoice_01.txt ในโฟลเดอร์ แล้วกดปุ่มรีเฟรช",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        f5Voices.forEach { voice ->
                            VoiceChoiceRow(
                                item = voice,
                                selected = voice.baseName == f5SelectedVoice,
                                onSelect = { soundViewModel.selectF5Voice(voice.baseName) }
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "ความละเอียดในการสร้างเสียง (NFE Steps)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(8 to "เร็ว (8)", 16 to "สมดุล (16)", 24 to "คมชัด (24)").forEach { (stepVal, label) ->
                            FilterChip(
                                selected = f5NfeSteps == stepVal,
                                onClick = { soundViewModel.setF5NfeSteps(stepVal) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = { soundViewModel.toggleTestVoice() },
            enabled = !isImportingF5,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isPreviewActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
        ) {
            if (playbackState.activeKey == "settings_voice_preview" && playbackState.isGenerating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(playbackState.progressText ?: "กำลังสังเคราะห์เสียงโคลน F5-TTS...")
            } else {
                Icon(
                    imageVector = if (isPreviewActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(if (isPreviewActive) "หยุดทดสอบเสียง" else "ทดสอบฟังเสียงที่เลือก")
            }
        }

        playbackState.progressText?.let { prog ->
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "สถานะล่าสุด: $prog",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        playbackState.errorMessage?.let { err ->
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "ข้อผิดพลาด: $err",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun EngineOptionCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            RadioButton(selected = selected, onClick = onClick)
        }
    }
}

@Composable
private fun VoiceChoiceRow(
    item: ReferenceVoiceItem,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onSelect)
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.baseName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "สคริปต์: \"${item.scriptText}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    }
}
