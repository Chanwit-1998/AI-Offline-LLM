package com.druk.ai_offline_llm.code.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.druk.ai_offline_llm.code.model.CodeTimelineItem
import com.druk.ai_offline_llm.code.viewmodel.CodeAgentViewModel
import com.druk.ai_offline_llm.conversation.HtmlPreviewCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeAgentScreen(
    viewModel: CodeAgentViewModel,
    onOpenDrawer: () -> Unit,
    onBackToChat: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "โฟลเดอร์โปรเจค"
            viewModel.setWorkspaceFolder(uri, name)
        }
    }

    uiState.htmlPreviewMarkdown?.let { previewMarkdown ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissHtmlPreview() },
            title = { Text("HTML Preview") },
            text = { HtmlPreviewCard(content = previewMarkdown) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissHtmlPreview() }) {
                    Text("ปิด")
                }
            }
        )
    }

    Scaffold(
        containerColor = Color(0xFFFAF9F5),
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color(0xFFFAF9F5)
                ),
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "เมนู")
                    }
                },
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Code", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            text = uiState.workspaceName,
                            fontSize = 11.sp,
                            color = Color(0xFF7A756E)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onBackToChat) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "กลับไปที่แชท"
                        )
                    }
                    IconButton(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "เลือกโฟลเดอร์โปรเจค")
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .background(Color(0xFFFAF9F5))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("สั่งสร้างโค้ด แก้บั๊ก หรือเพิ่มฟีเจอร์...", fontSize = 14.sp) },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4
                    )
                    FilledIconButton(
                        onClick = {
                            val msg = inputText
                            inputText = ""
                            viewModel.sendPrompt(msg)
                        },
                        enabled = !uiState.isRunning && inputText.isNotBlank(),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFF1F1E1D)
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "ส่งคำสั่ง",
                            tint = Color.White
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

            }
        }
    ) { innerPadding ->
        if (uiState.items.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Code,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = Color(0xFF1F1E1D)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Code Workspace",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "พาร์ทเนอร์เขียนโค้ดแบบเอเจนต์ที่ทำงานในโค้ดเบสของคุณโดยตรง\nค้นหาไฟล์ อ่านโค้ด สร้างฟีเจอร์ และแก้บั๊กพร้อมดู Diff",
                    fontSize = 14.sp,
                    color = Color(0xFF5C5852),
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { folderPickerLauncher.launch(null) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F1E1D)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("เลือกโฟลเดอร์โปรเจค")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(uiState.items, key = { it.id }) { item ->
                    when (item) {
                        is CodeTimelineItem.UserPrompt -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color(0xFFEDEAE4)
                                ) {
                                    Text(
                                        text = item.text,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                        is CodeTimelineItem.AssistantThought -> {
                            Text(
                                text = item.text,
                                fontSize = 14.sp,
                                color = Color(0xFF2B2927),
                                lineHeight = 20.sp
                            )
                        }
                        is CodeTimelineItem.GrepStep -> GrepStepCard(item)
                        is CodeTimelineItem.ReadStep -> ReadStepCard(item)
                        is CodeTimelineItem.EditDiffStep -> EditDiffStepCard(
                            item = item,
                            onApply = { viewModel.applyEditStep(item.id) },
                            onReject = { viewModel.rejectEditStep(item.id) },
                            onOpenHtmlPreview = if (
                                item.filePath.endsWith(".html", true) ||
                                item.filePath.endsWith(".htm", true)
                            ) {
                                { viewModel.openHtmlPreviewFor(item.filePath, item.updatedContent) }
                            } else null
                        )
                        is CodeTimelineItem.ErrorNotice -> {
                            Text(
                                text = item.message,
                                color = Color(0xFFB3261E),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
