package com.ledgerbook.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import java.time.YearMonth

/**
 * 单页换内容（记一笔页切收支用）：新 key 的内容一开始就摆在偏移位
 * （不会先按原位闪一帧），然后滑回原位。
 */
@Composable
fun SlideInOnChange(
    key: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val holder = remember { KeyHolder(key) }
    val dir = remember(key) { holder.direction(key) }
    val anim = remember(key) { Animatable(dir) }

    LaunchedEffect(key) {
        if (dir != 0f) anim.animateTo(0f, tween(durationMillis = 260, easing = LinearOutSlowInEasing))
    }

    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = anim.value * widthPx * 0.32f }
        ) {
            content()
        }
    }
}

/** 记录上一个 key，用来判断滑动方向（普通对象，不进快照，避免多一次重组）。 */
private class KeyHolder(var value: Any?) {
    fun direction(next: Any?): Float {
        val old = value
        value = next
        if (old == null || next == null || old === next || old::class != next::class) return 0f
        @Suppress("UNCHECKED_CAST")
        val cmp = (next as Comparable<Any>).compareTo(old)
        return when {
            cmp > 0 -> 1f
            cmp < 0 -> -1f
            else -> 0f
        }
    }
}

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
