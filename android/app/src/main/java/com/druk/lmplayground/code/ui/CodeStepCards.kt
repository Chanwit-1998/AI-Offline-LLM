package com.druk.ai_offline_llm.code.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.druk.ai_offline_llm.code.model.CodeTimelineItem
import com.druk.ai_offline_llm.code.model.DiffType
import com.druk.ai_offline_llm.code.model.EditStatus

@Composable
fun GrepStepCard(item: CodeTimelineItem.GrepStep) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFF8F7F4),
        border = BorderStroke(1.dp, Color(0xFFE5E2DC))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Grep ",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Color(0xFF1F1E1D)
                )
                Text(
                    text = item.pattern,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = Color(0xFF5C5852)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${item.totalMatches} จุด",
                    fontSize = 12.sp,
                    color = Color(0xFF7A756E)
                )
            }
            if (item.matchedFiles.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.matchedFiles.take(4).joinToString(" • "),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFF6B665F)
                )
            }
        }
    }
}

@Composable
fun ReadStepCard(item: CodeTimelineItem.ReadStep) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFF8F7F4),
        border = BorderStroke(1.dp, Color(0xFFE5E2DC))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Read ",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = Color(0xFF1F1E1D)
            )
            Text(
                text = item.filePath,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = Color(0xFF4A4742),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${item.lineCount} บรรทัด",
                fontSize = 12.sp,
                color = Color(0xFF7A756E)
            )
        }
    }
}

@Composable
fun EditDiffStepCard(
    item: CodeTimelineItem.EditDiffStep,
    onApply: () -> Unit,
    onReject: () -> Unit,
    onOpenHtmlPreview: (() -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    val horizontalScroll = rememberScrollState()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFE2DFD9))
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF8F7F4))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Edit ",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Color(0xFF1F1E1D)
                )
                Text(
                    text = item.filePath,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = Color(0xFF3E3B37),
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(item.updatedContent)) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("Copy", fontSize = 12.sp)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(horizontalScroll)
                    .padding(vertical = 6.dp)
            ) {
                item.diffLines.take(40).forEach { line ->
                    val bgColor = when (line.type) {
                        DiffType.ADDED -> Color(0xFFEAF7EE)
                        DiffType.REMOVED -> Color(0xFFFDECEC)
                        DiffType.CONTEXT -> Color.Transparent
                    }
                    val prefix = when (line.type) {
                        DiffType.ADDED -> "+${line.lineNumber}"
                        DiffType.REMOVED -> "-${line.lineNumber}"
                        DiffType.CONTEXT -> " ${line.lineNumber}"
                    }
                    val textColor = when (line.type) {
                        DiffType.ADDED -> Color(0xFF156B34)
                        DiffType.REMOVED -> Color(0xFF9E2626)
                        DiffType.CONTEXT -> Color(0xFF4F4C47)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bgColor)
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = prefix.padEnd(5),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFF8C877E)
                        )
                        Text(
                            text = line.content,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = textColor
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    EditStatus.PENDING -> {
                        Button(
                            onClick = onApply,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F1E1D)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("บันทึกไฟล์ (Apply)", fontSize = 12.sp, color = Color.White)
                        }
                        OutlinedButton(
                            onClick = onReject,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("ยกเลิก", fontSize = 12.sp)
                        }
                    }
                    EditStatus.APPLIED -> {
                        Text(
                            text = "✓ บันทึกการแก้ไขลงไฟล์แล้ว",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF156B34)
                        )
                    }
                    EditStatus.REJECTED -> {
                        Text(
                            text = "✕ ยกเลิกการแก้ไขนี้แล้ว",
                            fontSize = 12.sp,
                            color = Color(0xFF7A756E)
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (onOpenHtmlPreview != null) {
                    TextButton(onClick = onOpenHtmlPreview) {
                        Text("พรีวิว HTML", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
