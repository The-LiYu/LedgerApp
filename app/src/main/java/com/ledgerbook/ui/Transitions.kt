package com.ledgerbook.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs

/**
 * key 变化时让内容从一侧滑进来（页码/类型切换用）：
 * 新 key 比旧 key 大 -> 从右边进入；小 -> 从左边进入。
 * 位移 22% 屏宽 + 轻微淡入，260ms 缓动，够柔和不拖沓。
 */
@Composable
fun SlideInOnChange(
    key: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var prev by remember { mutableStateOf(key) }
    val anim = remember { Animatable(0f) }

    LaunchedEffect(key) {
        val old = prev
        prev = key
        if (old == null || key == null || old == key) return@LaunchedEffect
        val dir = if (key is Comparable<*> && old::class == key::class) {
            @Suppress("UNCHECKED_CAST")
            val cmp = (key as Comparable<Any>).compareTo(old)
            if (cmp > 0) 1f else if (cmp < 0) -1f else 0f
        } else 0f
        if (dir == 0f) return@LaunchedEffect
        anim.snapTo(dir)
        anim.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
    }

    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth.toFloat()
        val p = anim.value
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = p * widthPx * 0.22f
                    alpha = 1f - abs(p) * 0.35f
                }
        ) {
            content()
        }
    }
}
