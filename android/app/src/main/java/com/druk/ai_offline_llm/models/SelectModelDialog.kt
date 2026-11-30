package com.druk.ai_offline_llm.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.druk.ai_offline_llm.R
import com.druk.ai_offline_llm.conversation.OnlineApiPrefsStore
import com.druk.ai_offline_llm.conversation.OnlineProvider
import com.druk.ai_offline_llm.conversation.OnlineProviderConfig
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectModelDialog(
    models: List<ModelWithStatus>,
    currentModelFilename: String? = null,
    isModelLoaded: Boolean = false,
    onlineModeEnabled: Boolean = false,
    activeOnlineProvider: OnlineProvider = OnlineProvider.GEMINI,
    onOnlineModeChanged: (Boolean) -> Unit = {},
    onSaveOnlineConfig: (OnlineProviderConfig, Boolean) -> Unit = { _, _ -> },
    chatPaneStartOffset: Dp = 0.dp,
    hazeState: HazeState? = null,
    hazeStyle: HazeStyle = HazeStyle.Unspecified,
    onLoadModel: (ModelInfo) -> Unit,
    onUnloadModel: () -> Unit = {},
    onGenerationParams: () -> Unit = {},
    onBrowseModels: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val downloadedModels = models.filter { it.isDownloaded }
    var selectedSection by remember { mutableIntStateOf(if (onlineModeEnabled) 1 else 0) }
    var selectedFilter by remember { mutableIntStateOf(0) }

    val filteredModels = remember(downloadedModels, selectedFilter) {
        when (selectedFilter) {
            1 -> downloadedModels.filter { !it.model.isVision && !it.model.isImageGenerator }
            2 -> downloadedModels.filter { it.model.isVision }
            3 -> downloadedModels.filter { it.model.isImageGenerator }
            else -> downloadedModels
        }
    }

    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        focusManager.clearFocus()
        keyboard?.hide()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // หัวข้อหน้าต่างแบบเรียบกระชับ
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedSection == 0) "เลือกโมเดล AI" else "ตั้งค่า API ออนไลน์",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (selectedSection == 0) "พร้อมใช้งาน ${filteredModels.size} โมเดลในเครื่อง" else "เชื่อมต่อคลาวด์ AI 4 ผู้ให้บริการ",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    onClick = onDismissRequest,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "ปิด",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // แถบสลับโหมดแบบ Segmented Pill ทันสมัย
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ModeSegmentButton(
                        selected = selectedSection == 0,
                        icon = Icons.Outlined.PhoneAndroid,
                        label = "ออฟไลน์",
                        onClick = { selectedSection = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    ModeSegmentButton(
                        selected = selectedSection == 1,
                        icon = Icons.Outlined.Cloud,
                        label = if (onlineModeEnabled) "API ออนไลน์ • เปิด" else "API ออนไลน์",
                        onClick = { selectedSection = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (selectedSection == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ทั้งหมด", "แชท (LLM)", "Vision", "สร้างภาพ").forEachIndexed { idx, title ->
                        val active = selectedFilter == idx
                        Surface(
                            onClick = { selectedFilter = idx },
                            shape = CircleShape,
                            color = if (active) Color(0xFF111111) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            contentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 440.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredModels.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(R.string.no_downloaded_models),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        }
                    } else {
                        items(items = filteredModels, key = { it.model.filename }) { modelWithStatus ->
                            val isCurrent = !onlineModeEnabled && modelWithStatus.model.filename == currentModelFilename
                            ModelBottomSheetCard(
                                model = modelWithStatus.model,
                                vision = modelWithStatus.isMmprojDownloaded,
                                isCurrent = isCurrent,
                                onUnload = {
                                    onUnloadModel()
                                    onDismissRequest()
                                },
                                onClick = {
                                    onDismissRequest()
                                    if (onlineModeEnabled) onOnlineModeChanged(false)
                                    onLoadModel(modelWithStatus.model)
                                }
                            )
                        }
                    }
                }
            } else {
                OnlineApiConfigPanel(
                    onlineModeEnabled = onlineModeEnabled,
                    initialProvider = activeOnlineProvider,
                    loadConfigForProvider = { provider -> OnlineApiPrefsStore.getConfig(context, provider) },
                    onOnlineModeChanged = onOnlineModeChanged,
                    onSaveAndActivate = { config, activate ->
                        onSaveOnlineConfig(config, activate)
                        if (activate) onDismissRequest()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 470.dp)
                )
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
@Composable
private fun OnlineApiConfigPanel(
    onlineModeEnabled: Boolean,
    initialProvider: OnlineProvider,
    loadConfigForProvider: (OnlineProvider) -> OnlineProviderConfig,
    onOnlineModeChanged: (Boolean) -> Unit,
    onSaveAndActivate: (OnlineProviderConfig, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appContext = LocalContext.current
    var chosenProvider by remember { mutableStateOf(initialProvider) }
    val loadedCfg = remember(chosenProvider) { loadConfigForProvider(chosenProvider) }

    var apiKey by remember(chosenProvider) { mutableStateOf(loadedCfg.apiKey) }
    var modelName by remember(chosenProvider) { mutableStateOf(loadedCfg.model) }
    var baseUrl by remember(chosenProvider) { mutableStateOf(loadedCfg.baseUrl) }
    var showApiKey by remember { mutableStateOf(false) }
    var savedFeedback by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OnlineProvider.entries.forEach { provider ->
                val active = chosenProvider == provider
                Surface(
                    onClick = {
                        chosenProvider = provider
                        savedFeedback = null
                    },
                    shape = CircleShape,
                    color = if (active) Color(0xFF111111) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    contentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (onlineModeEnabled) "เปิดใช้งานโหมดออนไลน์อยู่" else "ปิดโหมดออนไลน์ (ใช้ออฟไลน์)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "สลับกลับไปใช้โมเดลในเครื่องได้ทันที",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = onlineModeEnabled, onCheckedChange = { onOnlineModeChanged(it) })
            }
        }

        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; savedFeedback = null },
            label = { Text("API Key (${chosenProvider.displayName})") },
            placeholder = { Text("วาง API Key ที่นี่") },
            singleLine = true,
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                IconButton(onClick = { showApiKey = !showApiKey }) {
                    Icon(
                        imageVector = if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = modelName,
            onValueChange = { modelName = it; savedFeedback = null },
            label = { Text("ชื่อโมเดล (Model ID)") },
            placeholder = { Text(chosenProvider.defaultModel) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chosenProvider.suggestedModels.forEach { suggestion ->
                AssistChip(
                    onClick = { modelName = suggestion; savedFeedback = null },
                    shape = CircleShape,
                    label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        var customSkill by remember(chosenProvider) {
            mutableStateOf(OnlineApiPrefsStore.getCustomSkill(appContext, chosenProvider))
        }

        OutlinedTextField(
            value = customSkill,
            onValueChange = {
                customSkill = it
                savedFeedback = null
                OnlineApiPrefsStore.setCustomSkill(appContext, chosenProvider, it)
            },
            label = { Text("ทักษะของ AI (Skill / บทบาทเฉพาะ)") },
            placeholder = { Text("เช่น เขียน Kotlin/Android, รีวิวหาบั๊ก, อ่าน Error Log") },
            minLines = 2,
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "ผู้เชี่ยวชาญ Kotlin & Android" to "เชี่ยวชาญ Kotlin, Jetpack Compose, Coroutines, ViewModel และแก้บั๊ก Android อย่างแม่นยำ",
                "นักรีวิวและหาบั๊กโค้ด" to "หา Root Cause, Edge cases, Race condition และ Memory leak แล้วเสนอวิธีแก้ที่ชัดเจน",
                "วิเคราะห์ Build & Error Log" to "สกัดสาเหตุหลักจาก Build/Compiler/Runtime log แบบตรงจุดไม่เดา"
            ).forEach { (chipTitle, skillPrompt) ->
                AssistChip(
                    onClick = {
                        customSkill = skillPrompt
                        savedFeedback = null
                        OnlineApiPrefsStore.setCustomSkill(appContext, chosenProvider, skillPrompt)
                    },
                    shape = CircleShape,
                    label = { Text(chipTitle, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; savedFeedback = null },
            label = { Text("Base URL") },
            placeholder = { Text(chosenProvider.defaultBaseUrl) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (savedFeedback != null) {
            Text(
                text = savedFeedback!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val cfg = OnlineProviderConfig(
                        provider = chosenProvider,
                        apiKey = apiKey.trim(),
                        baseUrl = baseUrl.trim().ifEmpty { chosenProvider.defaultBaseUrl },
                        model = modelName.trim().ifEmpty { chosenProvider.defaultModel },
                    )
                    onSaveAndActivate(cfg, false)
                    OnlineApiPrefsStore.setCustomSkill(appContext, chosenProvider, customSkill.trim())
                    savedFeedback = "บันทึกค่า ${chosenProvider.displayName} แล้ว"
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).height(44.dp)
            ) { Text("บันทึกคีย์") }

            Button(
                onClick = {
                    val cfg = OnlineProviderConfig(
                        provider = chosenProvider,
                        apiKey = apiKey.trim(),
                        baseUrl = baseUrl.trim().ifEmpty { chosenProvider.defaultBaseUrl },
                        model = modelName.trim().ifEmpty { chosenProvider.defaultModel },
                    )
                    OnlineApiPrefsStore.setCustomSkill(appContext, chosenProvider, customSkill.trim())
                    onSaveAndActivate(cfg, true)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF111111),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).height(44.dp)
            ) { Text("บันทึกและใช้งาน") }
        }
    }
}

@Composable
private fun ModelBottomSheetCard(
    model: ModelInfo,
    vision: Boolean,
    isCurrent: Boolean,
    onUnload: () -> Unit = {},
    onClick: () -> Unit
) {
    val borderStroke = if (isCurrent) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
    val containerColor = if (isCurrent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        color = containerColor,
        border = borderStroke,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (model.logoRes != 0) {
                    Image(
                        painter = painterResource(id = model.logoRes),
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = model.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isCurrent) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF1F6F3A).copy(alpha = 0.14f),
                                contentColor = Color(0xFF1F6F3A)
                            ) {
                                Text(
                                    text = "กำลังใช้งาน",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = model.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        if (model.isImageGenerator) {
                            SmallBadge(
                                text = "สร้างภาพ",
                                color = MaterialTheme.colorScheme.error,
                                icon = { Icon(Icons.Outlined.Image, null, Modifier.size(12.dp)) }
                            )
                        } else if (vision || model.isVision) {
                            SmallBadge(
                                text = "Vision",
                                color = Color(0xFF0288D1),
                                icon = { Icon(Icons.Outlined.Image, null, Modifier.size(12.dp)) }
                            )
                        } else {
                            SmallBadge(
                                text = "Chat",
                                color = MaterialTheme.colorScheme.primary,
                                icon = { Icon(Icons.Outlined.Chat, null, Modifier.size(12.dp)) }
                            )
                        }

                        if (model.supportsThinking) {
                            SmallBadge(
                                text = "Reasoning",
                                color = Color(0xFF7B1FA2),
                                icon = { Icon(Icons.Outlined.Lightbulb, null, Modifier.size(12.dp)) }
                            )
                        }

                        if (model.isCustom) {
                            SmallBadge(text = "Custom", color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }

            if (isCurrent) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onUnload,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.StopCircle,
                        contentDescription = "หยุดใช้งานโมเดล",
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "หยุดใช้งาน",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallBadge(
    text: String,
    color: Color,
    icon: (@Composable () -> Unit)? = null
) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.12f),
        contentColor = color
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(4.dp))
            }
            Text(text = text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
    }
}
