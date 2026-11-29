package com.ledgerbook.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.time.YearMonth

/**
 * 月份换页：真正的两页对滑——旧页整屏滑出、新页整屏滑入，两页同时在场，
 * 所以不存在「内容瞬间替换」的闪帧；位移走 graphicsLayer，开销很低。
 * content 的第二个参数表示这一页是不是当前页（非当前页关掉手势，免得连滑两下跳两月）。
 */
@Composable
fun MonthPager(
    month: YearMonth,
    modifier: Modifier = Modifier,
    content: @Composable (YearMonth, Boolean) -> Unit
) {
    AnimatedContent(
        targetState = month,
        modifier = modifier,
        label = "month",
        transitionSpec = {
            val forward = targetState > initialState
            val duration = 300
            val easing = LinearOutSlowInEasing
            slideInHorizontally(tween(durationMillis = duration, easing = easing)) { w ->
                if (forward) w else -w
            } togetherWith slideOutHorizontally(tween(durationMillis = duration, easing = easing)) { w ->
                if (forward) -w else w
            }
        }
    ) { m ->
        Box(modifier = Modifier.fillMaxSize()) {
            content(m, m == month)
        }
    }
}
