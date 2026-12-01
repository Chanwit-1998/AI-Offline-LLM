package com.druk.ai_offline_llm.conversation

import android.net.Uri
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.druk.ai_offline_llm.R
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Messages(
    messages: List<Message>,
    scrollState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    bottomInset: Dp = 0.dp,
    hazeState: HazeState? = null,
    hazeStyle: HazeStyle = HazeStyle.Unspecified,
    isGenerating: Boolean = false,
    piningBottom: Boolean = false,
    onPiningBottomChange: (Boolean) -> Unit = {},
    sessionModelHint: Pair<String, String>? = null,
    onSessionModelHintClick: ((String) -> Unit)? = null,
    onSessionModelHintDismiss: (() -> Unit)? = null,
    onTokenCountClicked: (() -> Unit)? = null,
    visionModuleHint: String? = null,
    onVisionModuleHintClick: (() -> Unit)? = null,
    onImageClick: (Uri) -> Unit = {},
    onEditMessage: ((Message, String) -> Unit)? = null,
    onRegenerate: ((Message) -> Unit)? = null,
    onBranch: ((Message) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    Box(modifier = modifier.pointerInput(Unit) {
        detectTapGestures(onPress = {
            onPiningBottomChange(false)
        })
    }) {
        LazyColumn(
            state = scrollState,
            contentPadding = contentPadding,
            modifier = Modifier
                .fillMaxSize()
                .then(if (hazeState != null) Modifier.hazeSource(hazeState) else Modifier)
        ) {
            itemsIndexed(
                items = messages,
                key = { _, msg -> msg.id }
            ) { index, content ->
                val isLast = index == messages.lastIndex
                val isUser = content.author == "User"
                Message(
                    msg = content,
                    isUserMe = isUser,
                    showActions = !(isLast && isGenerating),
                    onTokenCountClicked = onTokenCountClicked,
                    onImageClick = onImageClick,
                    onEdit = if (isUser && !isGenerating && onEditMessage != null) {
                        { text -> onEditMessage(content, text) }
                    } else null,
                    onRegenerate = if (!isUser && isLast && !isGenerating && onRegenerate != null) {
                        { onRegenerate(content) }
                    } else null,
                    onBranch = if (!isUser && !isGenerating && onBranch != null) {
                        { onBranch(content) }
                    } else null,
                )
            }
            item {
                Spacer(modifier = Modifier.height(4.dp))
            }
        }

        if (messages.isEmpty()) {
            WhatsNewText(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(contentPadding)
            )
        }

        LaunchedEffect(piningBottom, scrollState.canScrollForward) {
            if (scrollState.canScrollForward && piningBottom) {
                scope.launch {
                    val totalItemsCount = scrollState.layoutInfo.totalItemsCount
                    scrollState.scrollToItem(totalItemsCount - 1)
                }
            }
        }

        if (sessionModelHint != null) {
            LaunchedEffect(sessionModelHint) {
                delay(3000)
                onSessionModelHintDismiss?.invoke()
            }
            val frosted = hazeState != null
            ExtendedFloatingActionButton(
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        modifier = Modifier.height(18.dp),
                        contentDescription = null
                    )
                },
                text = {
                    Text(text = stringResource(R.string.previously_used_model, sessionModelHint.first))
                },
                onClick = { onSessionModelHintClick?.invoke(sessionModelHint.second) },
                shape = CircleShape,
                containerColor = if (frosted) Color.Transparent else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                elevation = if (frosted) {
                    FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                } else {
                    FloatingActionButtonDefaults.elevation()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomInset)
                    .offset(x = 0.dp, y = (-32).dp)
                    .height(36.dp)
                    .then(
                        if (hazeState != null) {
                            Modifier.clip(CircleShape).hazeEffect(hazeState, hazeStyle)
                        } else Modifier
                    )
            )
        }

        if (visionModuleHint != null && sessionModelHint == null) {
            val frosted = hazeState != null
            ExtendedFloatingActionButton(
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        modifier = Modifier.height(18.dp),
                        contentDescription = null
                    )
                },
                text = {
                    Text(text = stringResource(R.string.vision_module_available))
                },
                onClick = { onVisionModuleHintClick?.invoke() },
                shape = CircleShape,
                containerColor = if (frosted) Color.Transparent else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                elevation = if (frosted) {
                    FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                } else {
                    FloatingActionButtonDefaults.elevation()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomInset)
                    .offset(x = 0.dp, y = (-32).dp)
                    .height(36.dp)
                    .then(
                        if (hazeState != null) {
                            Modifier.clip(CircleShape).hazeEffect(hazeState, hazeStyle)
                        } else Modifier
                    )
            )
        }
    }
}
