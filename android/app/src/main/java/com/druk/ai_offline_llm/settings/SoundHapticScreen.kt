@file:OptIn(ExperimentalMaterial3Api::class)

package com.druk.ai_offline_llm.settings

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
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.druk.ai_offline_llm.R
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.tts.SystemTtsVoiceOption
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
    val systemTtsRate by soundViewModel.systemTtsRate.collectAsStateWithLifecycle()
    val systemTtsPitch by soundViewModel.systemTtsPitch.collectAsStateWithLifecycle()
    val systemTtsVoiceGender by soundViewModel.systemTtsVoiceGender.collectAsStateWithLifecycle()
    val systemTtsVoiceName by soundViewModel.systemTtsVoiceName.collectAsStateWithLifecycle()
    val systemTtsNaturalTone by soundViewModel.systemTtsNaturalTone.collectAsStateWithLifecycle()
    val availableThaiVoices by soundViewModel.availableThaiVoices.collectAsStateWithLifecycle()
    val playbackState by soundViewModel.playbackState.collectAsStateWithLifecycle()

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
            text = "ใช้ระบบสังเคราะห์เสียงภาษาไทยมาตรฐานของเครื่อง (Android TTS)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        Spacer(Modifier.height(10.dp))

        // การ์ด 1: เลือกตัวเสียง (ชาย/หญิง) และแพ็กเสียงในเครื่อง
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RecordVoiceOver,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "เลือกตัวเสียง (ชาย / หญิง)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = { soundViewModel.refreshVoices() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "รีเฟรชรายการเสียง",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = systemTtsVoiceName == null && systemTtsVoiceGender == StoragePreferences.TTS_GENDER_AUTO,
                        onClick = { soundViewModel.setSystemTtsVoiceGender(StoragePreferences.TTS_GENDER_AUTO) },
                        label = { Text("อัตโนมัติ") }
                    )
                    FilterChip(
                        selected = systemTtsVoiceName == null && systemTtsVoiceGender == StoragePreferences.TTS_GENDER_FEMALE,
                        onClick = { soundViewModel.setSystemTtsVoiceGender(StoragePreferences.TTS_GENDER_FEMALE) },
                        label = { Text("เสียงหญิง") }
                    )
                    FilterChip(
                        selected = systemTtsVoiceName == null && systemTtsVoiceGender == StoragePreferences.TTS_GENDER_MALE,
                        onClick = { soundViewModel.setSystemTtsVoiceGender(StoragePreferences.TTS_GENDER_MALE) },
                        label = { Text("เสียงชาย") }
                    )
                }

                if (availableThaiVoices.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "แพ็กเสียงภาษาไทยที่พบในเครื่อง (${availableThaiVoices.size} เสียง)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    availableThaiVoices.forEach { voiceOpt ->
                        SystemVoiceRow(
                            option = voiceOpt,
                            selected = systemTtsVoiceName == voiceOpt.name,
                            onSelect = {
                                if (systemTtsVoiceName == voiceOpt.name) {
                                    soundViewModel.selectSystemTtsVoice(null)
                                } else {
                                    soundViewModel.selectSystemTtsVoice(voiceOpt.name)
                                }
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { soundViewModel.openSystemTtsSettings() },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "ติดตั้งแพ็กเสียงชาย/หญิงเพิ่มเติมในตั้งค่าเครื่อง",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // การ์ด 2: ปรับปรุงโทนเสียง และความเร็ว
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "ปรับปรุงโทนเสียง",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kotlin.math.abs(systemTtsPitch - 1.06f) < 0.02f,
                        onClick = { soundViewModel.setSystemTtsPitch(1.06f) },
                        label = { Text("นุ่มนวล") }
                    )
                    FilterChip(
                        selected = kotlin.math.abs(systemTtsPitch - 1.00f) < 0.02f,
                        onClick = { soundViewModel.setSystemTtsPitch(1.00f) },
                        label = { Text("มาตรฐาน") }
                    )
                    FilterChip(
                        selected = kotlin.math.abs(systemTtsPitch - 0.88f) < 0.02f,
                        onClick = { soundViewModel.setSystemTtsPitch(0.88f) },
                        label = { Text("ทุ้มต่ำ") }
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ระดับโทนเสียง (Pitch)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = String.format(Locale.US, "%.2fx", systemTtsPitch),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = systemTtsPitch,
                    onValueChange = { soundViewModel.setSystemTtsPitch(it) },
                    valueRange = 0.75f..1.25f,
                    steps = 9
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ความเร็วในการอ่านออกเสียง",
                        style = MaterialTheme.typography.bodyMedium,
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

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { soundViewModel.setSystemTtsNaturalTone(!systemTtsNaturalTone) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ปรับปรุงโทนเสียงให้อ่านเป็นธรรมชาติ",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "จัดจังหวะเว้นวรรคการหายใจและกรองสัญลักษณ์พิเศษก่อนอ่าน",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = systemTtsNaturalTone,
                        onCheckedChange = { soundViewModel.setSystemTtsNaturalTone(it) }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = { soundViewModel.toggleTestVoice() },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isPreviewActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
        ) {
            Icon(
                imageVector = if (isPreviewActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                contentDescription = null
            )
            Spacer(Modifier.width(8.dp))
            Text(if (isPreviewActive) "หยุดทดสอบเสียง" else "ทดสอบฟังเสียง")
        }

        playbackState.errorMessage?.let { err ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun SystemVoiceRow(
    option: SystemTtsVoiceOption,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = option.displayName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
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
