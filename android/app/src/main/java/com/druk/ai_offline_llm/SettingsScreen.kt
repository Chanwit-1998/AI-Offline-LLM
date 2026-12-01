package com.druk.ai_offline_llm

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class SettingsUiState(
    val languageLabel: String = "ไทย",
    val appearanceLabel: String = "ระบบ",
    val primaryAudioLanguageLabel: String = "ใช้ภาษาของแอป",
    val versionLabel: String = "2.10.0(302)"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState = SettingsUiState(),
    onBackClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onDataControlClick: () -> Unit = {},
    onLanguageClick: () -> Unit = {},
    onAppearanceClick: () -> Unit = {},
    onFontSizeClick: () -> Unit = {},
    onPersonalizationClick: () -> Unit = {},
    onPrimaryLanguageClick: () -> Unit = {},
    onVoicePlaybackClick: () -> Unit = {},
    onCheckUpdateClick: () -> Unit = {},
    onTermsClick: () -> Unit = {},
    onHelpFeedbackClick: () -> Unit = {},
    onLogoutClick: () -> Unit = {}
) {
    val bgColor = Color(0xFFF6F7F9)
    val cardColor = Color(0xFFFFFFFF)
    val sectionTitleColor = Color(0xFF8E939E)
    val primaryTextColor = Color(0xFF1F2328)
    val valueTextColor = Color(0xFF9EA4B0)
    val dividerColor = Color(0xFFF0F1F5)

    Scaffold(
        containerColor = bgColor,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = bgColor,
                    titleContentColor = primaryTextColor,
                    navigationIconContentColor = primaryTextColor
                ),
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "ย้อนกลับ"
                        )
                    }
                },
                title = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "การตั้งค่า",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 17.sp
                            )
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                SettingsSection(
                    title = "โปรไฟล์",
                    titleColor = sectionTitleColor,
                    cardColor = cardColor,
                    dividerColor = dividerColor
                ) {
                    SettingsRowItem(
                        icon = Icons.Outlined.PersonOutline,
                        title = "การตั้งค่าบัญชี",
                        titleColor = primaryTextColor,
                        onClick = onAccountClick
                    )
                    SettingsRowItem(
                        icon = Icons.Outlined.Storage,
                        title = "การควบคุมข้อมูล",
                        titleColor = primaryTextColor,
                        onClick = onDataControlClick
                    )
                }
            }

            item {
                SettingsSection(
                    title = "แอป",
                    titleColor = sectionTitleColor,
                    cardColor = cardColor,
                    dividerColor = dividerColor
                ) {
                    SettingsRowItem(
                        icon = Icons.Outlined.Language,
                        title = "ภาษา",
                        value = uiState.languageLabel,
                        titleColor = primaryTextColor,
                        valueColor = valueTextColor,
                        onClick = onLanguageClick
                    )
                    SettingsRowItem(
                        icon = Icons.Outlined.WbSunny,
                        title = "ลักษณะที่ปรากฏ",
                        value = uiState.appearanceLabel,
                        titleColor = primaryTextColor,
                        valueColor = valueTextColor,
                        onClick = onAppearanceClick
                    )
                    SettingsRowItem(
                        icon = Icons.Outlined.FormatSize,
                        title = "ขนาดตัวอักษร",
                        titleColor = primaryTextColor,
                        onClick = onFontSizeClick
                    )
                    SettingsRowItem(
                        icon = Icons.Outlined.StarOutline,
                        title = "การปรับแต่งเฉพาะบุคคล",
                        titleColor = primaryTextColor,
                        onClick = onPersonalizationClick
                    )
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsSection(
                        title = "Audio",
                        titleColor = sectionTitleColor,
                        cardColor = cardColor,
                        dividerColor = dividerColor
                    ) {
                        SettingsRowItem(
                            icon = Icons.Outlined.Mic,
                            title = "ภาษาหลัก",
                            value = uiState.primaryAudioLanguageLabel,
                            titleColor = primaryTextColor,
                            valueColor = valueTextColor,
                            onClick = onPrimaryLanguageClick
                        )
                        SettingsRowItem(
                            icon = Icons.Outlined.VolumeUp,
                            title = "เสียงอ่าน",
                            titleColor = primaryTextColor,
                            onClick = onVoicePlaybackClick
                        )
                    }
                    Text(
                        text = "เลือกภาษาหลักที่คุณใช้สำหรับการป้อนเสียงเพื่อให้ได้ผลการจดจำที่ดีขึ้น",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = sectionTitleColor,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)
                    )
                }
            }

            item {
                SettingsSection(
                    title = "เกี่ยวกับ",
                    titleColor = sectionTitleColor,
                    cardColor = cardColor,
                    dividerColor = dividerColor
                ) {
                    SettingsRowItem(
                        icon = Icons.Outlined.Info,
                        title = "ตรวจสอบการอัปเดต",
                        value = uiState.versionLabel,
                        titleColor = primaryTextColor,
                        valueColor = valueTextColor,
                        onClick = onCheckUpdateClick
                    )
                    SettingsRowItem(
                        icon = Icons.Outlined.Description,
                        title = "ข้อตกลงการใช้บริการ",
                        titleColor = primaryTextColor,
                        onClick = onTermsClick
                    )
                }
            }

            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onHelpFeedbackClick),
                    shape = RoundedCornerShape(16.dp),
                    color = cardColor
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = null,
                            tint = primaryTextColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "ความช่วยเหลือและข้อเสนอแนะ",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = primaryTextColor,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = valueTextColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onLogoutClick),
                    shape = RoundedCornerShape(16.dp),
                    color = cardColor
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = null,
                            tint = primaryTextColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "ออกจากระบบ",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = primaryTextColor
                        )
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "สร้างโดย AI เพื่อใช้อ้างอิงเท่านั้น ใช้งานตามกฎหมาย",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = valueTextColor,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    titleColor: Color,
    cardColor: Color,
    dividerColor: Color,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            ),
            color = titleColor,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = cardColor
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val items = mutableListOf<@Composable () -> Unit>()
                // Render children with dividers between items via slot wrapper
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    value: String? = null,
    titleColor: Color,
    valueColor: Color = Color(0xFF9EA4B0),
    showDivider: Boolean = true,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = titleColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = titleColor,
                modifier = Modifier.weight(1f)
            )
            if (!value.isNullOrEmpty()) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = valueColor,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = valueColor,
                modifier = Modifier.size(20.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                thickness = 0.75.dp,
                color = Color(0xFFF0F1F5)
            )
        }
    }
}
