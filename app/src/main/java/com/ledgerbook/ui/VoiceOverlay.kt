package com.ledgerbook.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 覆盖整个主界面的语音浮窗：录音中显示水波纹，松手后显示识别转圈。 */
@Composable
fun VoiceOverlay(voice: VoiceController, modifier: Modifier = Modifier) {
    val visible = voice.state != VoiceState.IDLE
    // 退场动画期间 state 已回到 IDLE，保留最后一次非空闲状态与文本，避免内容闪空
    var lastState by remember { mutableStateOf(VoiceState.LISTENING) }
    var lastPartial by remember { mutableStateOf("") }
    if (visible) {
        lastState = voice.state
        lastPartial = voice.partial
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)) + scaleIn(
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            initialScale = 0.88f
        ),
        exit = fadeOut(tween(160)) + scaleOut(
            animationSpec = tween(180, easing = FastOutSlowInEasing),
            targetScale = 0.92f
        ),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f)),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 12.dp
            ) {
                val onPrimary = MaterialTheme.colorScheme.onPrimary
                Column(
                    modifier = Modifier
                        .widthIn(min = 230.dp, max = 290.dp)
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        if (lastState == VoiceState.RECOGNIZING) {
                            RecognizingIndicator(onPrimary, indicatorSize = 44.dp)
                        } else {
                            RecordingIndicator(onPrimary, micSize = 34.dp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = if (lastState == VoiceState.RECOGNIZING) "正在识别" else "正在录音",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (lastPartial.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = lastPartial,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (lastState == VoiceState.RECOGNIZING) "马上填入表单" else "松开结束，自动填入",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
