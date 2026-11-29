package com.druk.ai_offline_llm.conversation

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

data class ExtractedHtml(val fileName: String, val html: String)

object HtmlPreviewExtractor {
    private val fileFence = Regex(
        """```\s*file(?:\s*:\s*|\s+path\s*=\s*)([^\n`]+\.html?)\s*\n([\s\S]*?)```""",
        RegexOption.IGNORE_CASE,
    )
    private val htmlFence = Regex(
        """```\s*html\s*\n([\s\S]*?)```""",
        RegexOption.IGNORE_CASE,
    )
    private val looseDoc = Regex(
        """(?is)(<!DOCTYPE\s+html|<html[\s>])([\s\S]*)</html>""",
    )

    fun extractAll(content: String): List<ExtractedHtml> {
        if (content.isBlank()) return emptyList()
        val out = LinkedHashMap<String, ExtractedHtml>()
        for (m in fileFence.findAll(content)) {
            val name = m.groupValues[1].trim().substringAfterLast('/').substringAfterLast('\\')
            val body = m.groupValues[2].trim()
            if (body.isNotEmpty() && name.isNotBlank()) out[name] = ExtractedHtml(name, body)
        }
        if (out.isEmpty()) {
            htmlFence.findAll(content).forEachIndexed { idx, m ->
                val body = m.groupValues[1].trim()
                if (body.isNotEmpty()) {
                    val name = if (idx == 0) "preview.html" else "preview_${idx + 1}.html"
                    out[name] = ExtractedHtml(name, body)
                }
            }
        }
        if (out.isEmpty()) {
            val m = looseDoc.find(content)
            if (m != null && m.value.trim().length > 40) {
                out["preview.html"] = ExtractedHtml("preview.html", m.value.trim())
            }
        }
        return out.values.toList()
    }
}

@Composable
fun HtmlPreviewCard(content: String, modifier: Modifier = Modifier) {
    val docs = remember(content) { HtmlPreviewExtractor.extractAll(content) }
    if (docs.isEmpty()) return
    var openDoc by remember { mutableStateOf<ExtractedHtml?>(null) }
    val timeLabel = remember {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault()).format(Date())
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        docs.forEach { doc ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(doc.fileName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(timeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = { openDoc = doc }) { Text("เปิด") }
                }
            }
        }
    }
    openDoc?.let { doc ->
        HtmlPreviewDialog(fileName = doc.fileName, html = doc.html, onDismiss = { openDoc = null })
    }
}

@Composable
private fun HtmlPreviewDialog(fileName: String, html: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "ปิด") }
                    Text(fileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = {
                        try {
                            val dir = File(context.cacheDir, "html_preview").apply { mkdirs() }
                            val f = File(dir, fileName.ifBlank { "preview.html" })
                            f.writeText(html, Charsets.UTF_8)
                            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "text/html")
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            })
                        } catch (_: Throwable) {}
                    }) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = null)
                        Text(" เบราว์เซอร์")
                    }
                }
                HtmlWebView(html = html, modifier = Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlWebView(html: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = false
                }
                loadDataWithBaseURL("https://local.preview/", html, "text/html", "UTF-8", null)
            }
        },
        update = { it.loadDataWithBaseURL("https://local.preview/", html, "text/html", "UTF-8", null) },
    )
}
