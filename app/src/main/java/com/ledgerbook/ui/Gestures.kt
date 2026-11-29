package com.ledgerbook.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 横向滑动识别：手指向左滑一屏（dx 为负）触发 [onSwipeLeft]，向右滑触发 [onSwipeRight]。
 * 只有横向位移超过 touch slop 才开始算，纵向滚动和点击不受影响。
 */
@Composable
fun Modifier.horizontalSwipe(
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    enabled: Boolean = true
): Modifier {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 56.dp.toPx() }
    val leftCb by rememberUpdatedState(onSwipeLeft)
    val rightCb by rememberUpdatedState(onSwipeRight)
    val threshold = remember(thresholdPx) { thresholdPx }

    return this.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                when {
                    total <= -threshold -> leftCb()
                    total >= threshold -> rightCb()
                }
                total = 0f
            },
            onDragCancel = { total = 0f },
            onHorizontalDrag = { _, dragAmount -> total += dragAmount }
        )
    }
}
