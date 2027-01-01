package com.ledgerbook.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VoiceState { IDLE, LISTENING, RECOGNIZING }

/** 语音录入的共享状态：底部栏长按触发，记账页监听并回填表单。 */
class VoiceController {
    var state by mutableStateOf(VoiceState.IDLE)
    var partial by mutableStateOf("")
    internal var onStart: (() -> Unit)? = null
    internal var onStop: (() -> Unit)? = null
    fun start() { onStart?.invoke() }
    fun stop() { onStop?.invoke() }
}

/** 底部五项：账单 / 统计 / 记一笔（中间大圆） / 搜索 / 设置。整条压得比较矮。 */
@Composable
fun LedgerBottomBar(
    selected: Int,
    voice: VoiceController = remember { VoiceController() },
    onSelect: (Int) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 3.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 系统手势条（小横线）会压在这条底下，用导航栏 inset 把内容顶上去
                .navigationBarsPadding()
                .height(54.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarItem("账单", "📄", selected == 0, Modifier.weight(1f)) { onSelect(0) }
            BarItem("统计", "📊", selected == 1, Modifier.weight(1f)) { onSelect(1) }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                AddCircle(selected == 2, voice) { onSelect(2) }
            }
            BarItem("搜索", "🔍", selected == 3, Modifier.weight(1f)) { onSelect(3) }
            BarItem("设置", "⚙️", selected == 4, Modifier.weight(1f)) { onSelect(4) }
        }
    }
}

@Composable
private fun BarItem(
    label: String,
    icon: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier.height(54.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(icon, fontSize = 17.sp)
        Text(
            text = label,
            fontSize = 10.sp,
            color = tint,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/**
 * 中间的「记一笔」大圆按钮，比两侧图标明显大一圈。
 * 在记账页时变成语音符号：长按开始识别，松手结束识别并回填。
 */
@Composable
private fun AddCircle(selected: Boolean, voice: VoiceController, onClick: () -> Unit) {
    var suppressTap by remember { mutableStateOf(false) }
    val gesture = if (selected) {
        Modifier.pointerInput(voice) {
            detectTapGestures(
                onPress = {
                    coroutineScope {
                        suppressTap = false
                        var started = false
                        val longPress = launch {
                            // 短于系统长按阈值，按住即录，手感更跟手
                            delay(180L)
                            started = true
                            suppressTap = true
                            voice.start()
                        }
                        tryAwaitRelease()
                        longPress.cancel()
                        if (started) voice.stop()
                    }
                },
                onTap = {
                    if (suppressTap) suppressTap = false else onClick()
                }
            )
        }
    } else {
        Modifier.clickable(onClick = onClick)
    }
    val onColor = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else Color(0xFFE8C071)
            )
            .then(gesture),
        contentAlignment = Alignment.Center
    ) {
        when {
            selected && voice.state == VoiceState.LISTENING -> RecordingIndicator(onColor)
            selected && voice.state == VoiceState.RECOGNIZING -> RecognizingIndicator(onColor)
            selected -> MicIcon(
                color = onColor,
                modifier = Modifier.size(24.dp)
            )
            else -> Text(
                text = "＋",
                fontSize = 24.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF6B4B1E)
            )
        }
    }
}

/** 录音中：圆内扩散的水波纹 + 话筒轻微呼吸。 */
@Composable
internal fun RecordingIndicator(color: Color, micSize: Dp = 24.dp) {
    val transition = rememberInfiniteTransition(label = "recording")
    val wave1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing)),
        label = "wave1"
    )
    val wave2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1200, delayMillis = 600, easing = FastOutSlowInEasing)
        ),
        label = "wave2"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            tween(500, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "breathe"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val minR = size.minDimension / 2f
        for (wave in floatArrayOf(wave1, wave2)) {
            drawCircle(
                color = color.copy(alpha = (1f - wave) * 0.32f),
                radius = minR * wave
            )
        }
    }
    MicIcon(
        color = color,
        modifier = Modifier
            .size(micSize)
            .graphicsLayer {
                scaleX = breathe
                scaleY = breathe
            }
    )
}

/** 识别中：转圈进度弧，告诉用户松手后还在处理。 */
@Composable
internal fun RecognizingIndicator(color: Color, indicatorSize: Dp = 26.dp) {
    val transition = rememberInfiniteTransition(label = "recognizing")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(820, easing = LinearEasing)),
        label = "spin"
    )
    Canvas(modifier = Modifier.size(indicatorSize)) {
        val stroke = indicatorSize * 0.1f
        val strokePx = stroke.toPx()
        drawArc(
            color = color.copy(alpha = 0.28f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 100f,
            useCenter = false,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
    }
}

/** 胶囊话筒 + U 形拾音环 + 底座，单色矢量，随主题着色。 */
@Composable
internal fun MicIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.1f
        // 话筒头：竖向胶囊
        val capW = w * 0.36f
        val capH = h * 0.58f
        drawRoundRect(
            color = color,
            topLeft = Offset((w - capW) / 2f, h * 0.08f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(capW / 2f)
        )
        // U 形拾音环
        val arcW = w * 0.68f
        val arcH = h * 0.46f
        val arcTop = h * 0.28f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset((w - arcW) / 2f, arcTop),
            size = Size(arcW, arcH),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        // 竖杆与底座
        val cx = w / 2f
        val arcBottom = arcTop + arcH
        drawLine(
            color = color,
            start = Offset(cx, arcBottom),
            end = Offset(cx, h * 0.92f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.22f, h * 0.92f),
            end = Offset(w * 0.78f, h * 0.92f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}
