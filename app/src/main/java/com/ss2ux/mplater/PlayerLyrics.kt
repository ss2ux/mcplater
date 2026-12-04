package com.ss2ux.mplater

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.PaddingValues
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * 세로 화면의 앨범아트 아래 자막.
 * - 일반: 과거 1 · 현재 · 미래 몇 줄 (애니메이션)
 * - expanded(플레이어 최소화): 전체 자막 스크롤. 사용자 스크롤 중엔 강제 복귀 없음,
 *   스크롤 멈춘 뒤 5초 지나면 현재 자막으로 자동 스크롤.
 * scale: 설정 자막 크기 배율 (1.0 = 기본)
 */
@OptIn(ExperimentalAnimationApi::class, ExperimentalFoundationApi::class)
@Composable
fun MiniLyrics(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    status: String,
    modifier: Modifier,
    onClick: () -> Unit,
    scale: Float = 1.0f,
    expanded: Boolean = false,
    onSeek: ((Long) -> Unit)? = null
) {
    val timed = remember(cues) { cuesAreTimed(cues) }
    val s = scale.coerceIn(0.70f, 1.60f)
    Box(
        modifier = modifier.clickable(enabled = cues.isNotEmpty() && !expanded, onClick = onClick),
        contentAlignment = if (expanded) Alignment.TopCenter else Alignment.Center
    ) {
        if (cues.isEmpty()) {
            Text(status, fontSize = (13 * s).sp, color = PDim)
        } else if (expanded) {
            // 최소화 모드: 과거·현재·남은 자막 전부, 스크롤 가능
            ExpandedLyrics(
                cues = cues,
                idx = idx,
                active = active,
                timed = timed,
                scale = s,
                onSeek = onSeek
            )
        } else if (!timed) {
            // 평문 대본: 사용자가 직접 스크롤
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "시간 없는 대본 · 스크롤 / 탭하면 전체 보기",
                    fontSize = (11 * s).sp,
                    color = PDim,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                cues.forEach { cue ->
                    Text(
                        cue.text,
                        fontSize = (14 * s).sp,
                        color = LyricOtherColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    )
                }
            }
        } else {
            // 첫 자막 전에는 맨 처음 자막부터 보여줌 (강조는 하지 않음)
            val center = idx.coerceAtLeast(0)
            AnimatedContent(
                targetState = center,
                transitionSpec = {
                    (slideInVertically(tween(300)) { it / 4 } + fadeIn(tween(300))) togetherWith
                        (slideOutVertically(tween(300)) { -it / 4 } + fadeOut(tween(200)))
                },
                label = "miniLyrics"
            ) { c ->
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 일반 모드: 과거 1 · 현재 · 미래 4
                    for (i in (c - 1)..(c + 4)) {
                        val cue = cues.getOrNull(i)
                        val isCur = i == idx && active
                        Text(
                            cue?.text ?: " ",
                            fontSize = if (i == c) (17 * s).sp else (13 * s).sp,
                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCur) PWhite else LyricOtherColor,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 플레이어 최소화 시 전체 자막 목록 (스크롤 + 5초 대기 후 자동 복귀) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpandedLyrics(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    timed: Boolean,
    scale: Float,
    onSeek: ((Long) -> Unit)?
) {
    // 첫 화면: 과거 1줄이 맨 위, 그 다음이 현재, 아래로 미래 전부
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (idx - 1).coerceAtLeast(0)
    )
    // 사용자가 직접 스크롤/터치한 시각 — 그 뒤 5초간은 자동 스크롤 안 함
    val lastUserTouch = remember { longArrayOf(0L) }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { i ->
            if (i is DragInteraction) lastUserTouch[0] = SystemClock.elapsedRealtime()
        }
    }
    // 자막이 바뀌거나, 사용자가 스크롤을 멈춘 뒤 5초가 지나면
    // 과거 1줄만 위에 두고 현재 줄이 바로 아래에 오도록 복귀
    LaunchedEffect(idx, timed, active) {
        if (!timed || idx < 0) return@LaunchedEffect
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - lastUserTouch[0]
            if (elapsed < 5000L) {
                delay(5000L - elapsed + 50L)
                continue
            }
            // scrollOffset=0 → 과거 1줄이 뷰포트 맨 위. 더 많은 과거가 위에 쌓이지 않음
            listState.animateScrollToItem((idx - 1).coerceAtLeast(0), 0)
            break
        }
    }

    // 앨범아트 아래 ~ 미니바 위 공간을 전부 채움. 줄 수 제한 없음
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(cues) { i, cue ->
            val cur = timed && i == idx && active
            Text(
                cue.text,
                fontSize = if (cur) (18 * scale).sp else (15 * scale).sp,
                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                color = if (cur) PWhite else LyricOtherColor,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = cue.hasTime && onSeek != null) {
                        lastUserTouch[0] = SystemClock.elapsedRealtime()
                        onSeek?.invoke(cue.startMs)
                    }
                    .padding(vertical = 6.dp, horizontal = 4.dp)
            )
        }
    }
}

/** 자막 한 줄 수정 창 */
@Composable
internal fun CueEditDialog(cue: Cue, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var tf by remember(cue) { mutableStateOf(TextFieldValue(cue.text, TextRange(cue.text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(cue) {
        delay(150)
        runCatching { focus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E1E),
        title = { Text("자막 수정 · ${formatTime(cue.startMs)}", color = PWhite, fontSize = 16.sp) },
        text = {
            OutlinedTextField(
                value = tf,
                onValueChange = { tf = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = TextStyle(color = PWhite, fontSize = 16.sp),
                minLines = 2,
                maxLines = 8,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = PWhite,
                    unfocusedTextColor = PWhite,
                    cursorColor = PWhite,
                    focusedBorderColor = PWhite,
                    unfocusedBorderColor = PDim
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(tf.text) },
                enabled = tf.text.isNotBlank() && tf.text != cue.text
            ) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = PDim) }
        }
    )
}

/**
 * 전체 자막 목록.
 * - 시간 있음: 현재 줄 강조 + 자동 스크롤, 탭=seek (stampMode 면 타임스탬프 찍기)
 * - 시간 없음: 자유 스크롤, stampMode 에서 탭=현재 재생 시각 찍기
 * - 길게 누르기: 일반=글 수정 / 스탬프 모드=타임스탬프 삭제
 * scale: 설정 자막 크기 배율
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LyricsList(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onEdit: ((Int, String) -> Unit)? = null,
    stampMode: Boolean = false,
    onStamp: ((Int) -> Unit)? = null,
    /** 타임스탬프 삭제 (줄 인덱스) */
    onClearStamp: ((Int) -> Unit)? = null,
    scale: Float = 1.0f
) {
    val s = scale.coerceIn(0.70f, 1.60f)
    val haptic = LocalHapticFeedback.current
    val timed = remember(cues) { cuesAreTimed(cues) }
    var editIdx by remember { mutableStateOf(-1) }
    val editing = cues.getOrNull(editIdx)
    if (editing != null && onEdit != null) {
        CueEditDialog(
            cue = editing,
            onSave = { text ->
                onEdit(editIdx, text)
                editIdx = -1
            },
            onDismiss = { editIdx = -1 }
        )
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (idx - 2).coerceAtLeast(0)
    )
    // 사용자가 직접 스크롤/터치한 시각 (그 뒤 4초간은 자동 스크롤을 멈춤)
    val lastUserTouch = remember { longArrayOf(0L) }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { i ->
            if (i is DragInteraction) lastUserTouch[0] = SystemClock.elapsedRealtime()
        }
    }
    LaunchedEffect(idx, timed, stampMode) {
        if (!timed || stampMode) return@LaunchedEffect
        if (idx < 0) return@LaunchedEffect
        if (SystemClock.elapsedRealtime() - lastUserTouch[0] < 4000L) return@LaunchedEffect
        val vh = listState.layoutInfo.viewportSize.height
        listState.animateScrollToItem(idx, -(vh * 0.35f).toInt())
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 24.dp)
    ) {
        itemsIndexed(cues) { i, cue ->
            val cur = timed && i == idx && active
            val lineColor = when {
                cur -> PWhite
                stampMode && cue.hasTime -> Color(0xFF8ECAFF)
                else -> LyricOtherColor
            }
            val lineSize by animateFloatAsState(
                targetValue = if (cur) 18f * s else 16f * s,
                animationSpec = tween(300),
                label = "lyricSize"
            )
            val timeHint = if (stampMode) {
                if (cue.hasTime) "  ·  ${formatTime(cue.startMs)}" else "  ·  미설정"
            } else ""
            Text(
                cue.text + timeHint,
                fontSize = lineSize.sp,
                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                color = lineColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            lastUserTouch[0] = SystemClock.elapsedRealtime()
                            if (stampMode && onStamp != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStamp(i)
                            } else if (cue.hasTime) {
                                onSeek(cue.startMs)
                            }
                        },
                        onLongClick = {
                            lastUserTouch[0] = SystemClock.elapsedRealtime()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            when {
                                // 스탬프 모드: 시간 삭제만 (글 수정 불가)
                                stampMode && cue.hasTime && onClearStamp != null -> onClearStamp(i)
                                // 일반 전체 자막: 글 수정만 (시간 삭제 없음)
                                !stampMode && onEdit != null -> editIdx = i
                            }
                        }
                    )
                    .padding(vertical = 10.dp, horizontal = 4.dp)
            )
        }
    }
}
