package com.ledgerbook.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import com.ledgerbook.voice.ParsedVoice
import com.ledgerbook.voice.parseVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class AddDraft(val initial: Tx? = null) {
    val type = mutableIntStateOf(initial?.type ?: TYPE_EXPENSE)
    val amount = mutableStateOf(initial?.let { centsToInput(it.amountCents) } ?: "")
    val category = mutableStateOf(initial?.category ?: EXPENSE_CATEGORIES.first().name)
    val note = mutableStateOf(initial?.note ?: "")
    val day = mutableStateOf(initial?.day ?: todayString())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(
    repo: LedgerRepo,
    draft: AddDraft = remember { AddDraft() },
    voice: VoiceController = remember { VoiceController() },
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val initial = draft.initial
    var type by draft.type
    var amount by draft.amount
    var category by draft.category
    var note by draft.note
    var day by draft.day
    var showPicker by remember { mutableStateOf(false) }
    var customTick by remember { mutableIntStateOf(0) }
    // 是否正在写备注：此时数字键盘让位给系统输入法，备注输入行贴在输入法键盘上方
    var noteFocused by remember { mutableStateOf(false) }
    // 底部备注输入行的焦点控制器：点顶部入口后主动把焦点给它
    val noteFieldFocus = remember { FocusRequester() }
    LaunchedEffect(noteFocused) {
        if (noteFocused) {
            // 等输入行完成布局再抢焦点，否则 requestFocus 会落空
            delay(80)
            runCatching { noteFieldFocus.requestFocus() }
        }
    }
    val focusManager = LocalFocusManager.current
    val store = remember { CategoryStore(context) }
    val presets = if (type == TYPE_EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES

    // 预置 + 自定义，按用户排好的顺序；customTick 变化时重新拼一次
    val cats = remember(type, customTick) { store.merged(type, presets) }
    LaunchedEffect(type, customTick) {
        if (cats.none { it.name == category }) category = cats.first().name
    }
    // 这个分类上次记了多少，空金额时给个一键填入的提示，少按几下键盘
    // 放到 IO 线程查，别在切收支/选分类的那一帧卡住主线程
    val lastAmountState = produceState<Long?>(initialValue = null, type, category, customTick) {
        value = withContext(Dispatchers.IO) { repo.lastAmount(type, category) }
    }
    val lastAmount = lastAmountState.value

    // ---------- 语音记账：底部栏长按触发 -> 系统 SpeechRecognizer -> 本地规则解析 -> 回填表单 ----------
    val scope = rememberCoroutineScope()
    var voiceSession by remember { mutableIntStateOf(0) }
    // 本轮语音是否已收尾（回填/报错/超时），用于忽略迟到的回调，避免重复填入
    var voiceSettled by remember { mutableStateOf(false) }
    val speech = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else null
    }
    DisposableEffect(speech, voice) {
        onDispose {
            voiceSettled = true
            voice.onStart = null
            voice.onStop = null
            voice.state = VoiceState.IDLE
            voice.partial = ""
            runCatching { speech?.destroy() }
        }
    }

    var showSentence by remember { mutableStateOf(false) }
    fun applyParsed(parsed: ParsedVoice) {
        type = parsed.type
        amount = centsToInput(parsed.amountCents)
        day = parsed.day
        category = parsed.category
        note = parsed.note.take(40)
        focusManager.clearFocus()
        noteFocused = false
        Toast.makeText(context, "已填入，核对后点保存", Toast.LENGTH_SHORT).show()
    }
    if (showSentence) {
        SentenceDialog(store, onDismiss = { showSentence = false }) { parsed ->
            applyParsed(parsed)
            showSentence = false
        }
    }

    fun parseRaw(raw: String): ParsedVoice {
        val expenseCats = store.merged(TYPE_EXPENSE, EXPENSE_CATEGORIES).map { it.name }
        val incomeCats = store.merged(TYPE_INCOME, INCOME_CATEGORIES).map { it.name }
        return parseVoice(raw, expenseCats, incomeCats)
    }

    fun applyRaw(raw: String) {
        val parsed = parseRaw(raw)
        if (!parsed.amountFound) {
            Toast.makeText(context, "没听出金额：$raw", Toast.LENGTH_SHORT).show()
        } else {
            applyParsed(parsed)
        }
    }

    val applyVoice = rememberUpdatedState<(String) -> Unit> { raw -> applyRaw(raw) }

    val recognitionListener = remember(speech) {
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                if (voiceSettled) return
                voiceSettled = true
                voice.state = VoiceState.IDLE
                voice.partial = ""
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> Toast.makeText(context, "没听清，再说一次", Toast.LENGTH_SHORT).show()
                    SpeechRecognizer.ERROR_CLIENT -> {}
                    else -> Toast.makeText(context, "语音识别不可用（$error）", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onResults(results: Bundle?) {
                if (voiceSettled) return
                voiceSettled = true
                voice.state = VoiceState.IDLE
                voice.partial = ""
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    applyVoice.value(text)
                } else {
                    Toast.makeText(context, "没听清，再说一次", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) voice.partial = text
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    fun beginListening() {
        val r = speech
        if (r == null) {
            Toast.makeText(context, "当前设备没有语音识别服务", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        r.setRecognitionListener(recognitionListener)
        voiceSession += 1
        voiceSettled = false
        voice.state = VoiceState.LISTENING
        voice.partial = ""
        runCatching { r.startListening(intent) }
            .onFailure {
                voiceSettled = true
                voice.state = VoiceState.IDLE
                Toast.makeText(context, "启动语音识别失败", Toast.LENGTH_SHORT).show()
            }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            Toast.makeText(context, "已获得麦克风权限，请重新长按说话", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "需要麦克风权限才能语音记账", Toast.LENGTH_SHORT).show()
        }
    }

    fun startVoice() {
        focusManager.clearFocus()
        noteFocused = false
        if (voice.state != VoiceState.IDLE) return
        if (speech == null) {
            Toast.makeText(context, "当前设备没有语音识别服务", Toast.LENGTH_SHORT).show()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            beginListening()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun stopVoice() {
        if (voice.state != VoiceState.LISTENING) return
        // 松手立刻切到识别中动画，结果回调后回填并回到空闲
        voice.state = VoiceState.RECOGNIZING
        val snapshot = voice.partial
        val session = voiceSession
        runCatching { speech?.stopListening() }
            .onFailure {
                voiceSettled = true
                voice.state = VoiceState.IDLE
                voice.partial = ""
                return
            }
        // 已有能解析出金额的中间结果：立即回填，不等识别服务收尾
        if (snapshot.isNotBlank()) {
            val parsed = parseRaw(snapshot)
            if (parsed.amountFound) {
                voiceSettled = true
                voice.state = VoiceState.IDLE
                voice.partial = ""
                runCatching { speech?.cancel() }
                applyParsed(parsed)
                return
            }
        }
        // 没拿到可用中间结果时等最终结果，超时兜底，避免一直转圈
        scope.launch {
            delay(1800L)
            if (!voiceSettled && voiceSession == session && voice.state == VoiceState.RECOGNIZING) {
                voiceSettled = true
                val raw = voice.partial
                voice.state = VoiceState.IDLE
                voice.partial = ""
                runCatching { speech?.cancel() }
                if (raw.isNotBlank()) {
                    applyRaw(raw)
                } else {
                    Toast.makeText(context, "没听清，再说一次", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    SideEffect {
        voice.onStart = { startVoice() }
        voice.onStop = { stopVoice() }
    }

    fun pressKey(key: String) {
        amount = when (key) {
            "⌫" -> amount.dropLast(1)
            "." -> if (amount.contains(".")) amount else if (amount.isEmpty()) "0." else "$amount."
            else -> {
                val dot = amount.indexOf('.')
                if (dot >= 0 && amount.length - dot > 2) return
                if (dot < 0 && amount.length >= 9) return
                if (amount == "0") key else amount + key
            }
        }
    }

    fun clearDraft() {
        focusManager.clearFocus()
        noteFocused = false
        amount = ""
        note = ""
        // 只清金额 / 分类 / 备注，收支页和日期保持不变；分类回到当前收支的默认第一个
        val list = store.merged(type, if (type == TYPE_EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES)
        category = list.first().name
    }

    fun save() {
        val cents = parseCents(amount)
        if (cents <= 0L) {
            Toast.makeText(context, "金额还没填呢", Toast.LENGTH_SHORT).show()
            return
        }
        val tx = Tx(
            id = initial?.id ?: 0L,
            type = type,
            refunded = initial?.refunded == true && type == TYPE_EXPENSE,
            budgetExcluded = initial?.budgetExcluded == true && type == TYPE_EXPENSE,
            amountCents = cents,
            category = category,
            note = note.trim(),
            day = day
        )
        val ok = runCatching {
            if (initial == null) repo.insert(tx) else repo.update(tx)
        }.isSuccess
        if (ok) {
            // 收掉系统输入法，退出备注输入态，回到数字键盘
            focusManager.clearFocus()
            noteFocused = false
            if (initial == null) {
                // 留在本页继续记下一笔：金额和备注清空，分类 / 日期保持刚才的选择
                Toast.makeText(context, "已记一笔，接着记下一笔", Toast.LENGTH_SHORT).show()
                amount = ""
                note = ""
            } else {
                Toast.makeText(context, "已更新", Toast.LENGTH_SHORT).show()
            }
            onSaved()
        } else {
            Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            // 左右滑动切换收支：左滑到收入，右滑回支出
            .horizontalSwipe(
                onSwipeLeft = {
                    focusManager.clearFocus()
                    if (type == TYPE_EXPENSE) type = TYPE_INCOME
                },
                onSwipeRight = {
                    focusManager.clearFocus()
                    if (type == TYPE_INCOME) type = TYPE_EXPENSE
                }
            )
            // 系统输入法弹出时整页让到键盘上方（写备注时用）
            .imePadding()
    ) {
        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TypeTab("支出", type == TYPE_EXPENSE, Modifier.weight(1f)) {
                type = TYPE_EXPENSE
                focusManager.clearFocus()
            }
            TypeTab("收入", type == TYPE_INCOME, Modifier.weight(1f)) {
                type = TYPE_INCOME
                focusManager.clearFocus()
            }
            if (initial == null) {
                TextButton(
                    enabled = voice.state == VoiceState.IDLE,
                    onClick = {
                        focusManager.clearFocus()
                        noteFocused = false
                        showSentence = true
                    }
                ) { Text("一句话") }
            }
        }

        if (voice.state != VoiceState.IDLE) {
            Spacer(Modifier.height(6.dp))
            val status = when (voice.state) {
                VoiceState.RECOGNIZING ->
                    if (voice.partial.isBlank()) "正在识别…" else "正在识别：${voice.partial}"
                else ->
                    if (voice.partial.isBlank()) "正在听…" else "正在听：${voice.partial}"
            }
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)) {
                // 第一行左右对半：左金额，右备注入口（点击才聚焦，输入法上方填）
                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (type == TYPE_EXPENSE) "支出金额" else "收入金额",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "¥",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 4.dp, end = 4.dp)
                            )
                            Text(
                                text = amount.ifEmpty { "0" },
                                fontSize = 30.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                        if (amount.isEmpty() && lastAmount != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "上次 ${formatMoney(lastAmount)} · 点一下填入",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.clickable { amount = centsToInput(lastAmount) }
                            )
                        }
                    }
                    // 备注入口：平时只是占位文字，点击后在输入法键盘上方弹出输入行
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 14.dp)
                            .clickable { noteFocused = true }
                    ) {
                        Text(
                            text = "备注",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = note.ifBlank { "点一下写备注" },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (note.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // 第二行：日期选择上移到顶部卡片内
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PillButton("今天", day == todayString()) {
                        day = todayString()
                        focusManager.clearFocus()
                    }
                    PillButton("昨天", day == LocalDate.now().minusDays(1).toString()) {
                        day = LocalDate.now().minusDays(1).toString()
                        focusManager.clearFocus()
                    }
                    PillButton(dayLabel(day), day != todayString() && day != LocalDate.now().minusDays(1).toString()) {
                        focusManager.clearFocus()
                        showPicker = true
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            AnimatedContent(
                targetState = type,
                label = "type",
                transitionSpec = {
                    val forward = targetState > initialState
                    val spec = tween<IntOffset>(durationMillis = 260, easing = LinearOutSlowInEasing)
                    slideInHorizontally(spec) { w -> if (forward) w else -w } togetherWith
                        slideOutHorizontally(spec) { w -> if (forward) -w else w }
                }
            ) { t ->
                // 每一页自己算分类列表，切页时两页同时在场，不做瞬时替换
                val list = remember(t, customTick) {
                    store.merged(t, if (t == TYPE_EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(4.dp))
                    list.chunked(4).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { cat ->
                                CatCell(
                                    cat = cat,
                                    selected = cat.name == category,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    category = cat.name
                                    // 选完分类就收掉输入法，数字键盘立刻回来
                                    focusManager.clearFocus()
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
        }

        // 底部操作区：平时是自绘数字键盘；写备注时数字键盘让位，
        // 这里换成一个备注输入行（贴着输入法键盘上方）+ 完成 / 保存
        Column(modifier = Modifier.padding(bottom = 6.dp)) {
            if (noteFocused) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = note,
                            onValueChange = { if (it.length <= 40) note = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(noteFieldFocus),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                focusManager.clearFocus()
                                noteFocused = false
                            }),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (note.isEmpty()) {
                                        Text(
                                            text = "写点什么…",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        )
                                    }
                                    // 真正绘制输入内容的就是这行，缺了它框里永远是空的
                                    innerTextField()
                                }
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                focusManager.clearFocus()
                                noteFocused = false
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "完成",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            } else {
                listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf(".", "0", "⌫")
                ).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { key ->
                            KeyButton(key, Modifier.weight(1f)) { pressKey(key) }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(3f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { save() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (initial == null) "保存" else "保存修改",
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { clearDraft() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "清除",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (showPicker) {
        val initialMillis = runCatching {
            LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showPicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun TypeTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun CatCell(cat: Category, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = bg,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        tonalElevation = if (selected) 0.dp else 1.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(cat.emoji, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                cat.name,
                fontSize = 11.sp,
                color = fg,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PillButton(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun KeyButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

