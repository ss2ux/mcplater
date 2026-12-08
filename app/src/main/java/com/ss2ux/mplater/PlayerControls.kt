package com.ss2ux.mplater

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** 아이콘 하나 (흰색 선형 아이콘, 눌림 영역 44dp) */
@Composable
internal fun PlayerIcon(
    icon: ImageVector,
    desc: String,
    tint: Color = PWhite,
    size: Dp = 24.dp,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(size))
    }
}

/** 하트: 좋아요 상태면 채워진 분홍 하트, 아니면 흰 선형 하트 */
@Composable
internal fun HeartIcon(liked: Boolean, size: Dp = 24.dp, onClick: () -> Unit) {
    PlayerIcon(
        icon = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
        desc = if (liked) "좋아요 해제" else "좋아요",
        tint = if (liked) LikeColor else PWhite,
        size = size,
        onClick = onClick
    )
}

/** 재생/일시정지: 같은 원형 버튼 안에서 아이콘만 바뀜 */
@Composable
internal fun PlayPauseButton(isPlaying: Boolean, diameter: Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(PWhite)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = if (isPlaying) "일시정지" else "재생",
            tint = Color.Black,
            modifier = Modifier.size(diameter * 0.55f)
        )
    }
}

@Composable
internal fun PlayerSlider(
    value: Float,
    max: Float,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value.coerceIn(0f, max),
        onValueChange = onChange,
        onValueChangeFinished = onFinish,
        valueRange = 0f..max,
        colors = SliderDefaults.colors(
            thumbColor = PWhite,
            activeTrackColor = PWhite,
            inactiveTrackColor = Color(0x44FFFFFF)
        ),
        modifier = modifier
    )
}

/** 5초 이동 버튼: 되감기는 Replay 아이콘, 앞으로 가기는 같은 아이콘을 좌우 반전해서 사용 (숫자 없음) */
@Composable
internal fun SkipFiveButton(forward: Boolean, size: Dp = 40.dp, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            Icons.Filled.Replay,
            contentDescription = if (forward) "5초 앞으로" else "5초 뒤로",
            tint = PWhite,
            modifier = Modifier
                .size(size)
                .graphicsLayer { scaleX = if (forward) -1f else 1f }
        )
    }
}


/**
 * 맨 아래 볼륨 바: 기기 미디어 볼륨(하드웨어 볼륨 버튼과 같은 값)을 조절.
 * 바의 아무 곳이나 눌러서 값이 점프하지 않도록, 동그라미(손잡이)를 길게 눌러 잡은 뒤에만
 * 좌우로 끌어서 움직인다. (잡히면 진동 + 동그라미가 조금 커짐)
 */
@Composable
internal fun VolumeBar(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val am = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    var grabbed by remember { mutableStateOf(false) }
    var widthPx by remember { mutableStateOf(0f) }

    // 하드웨어 볼륨 버튼으로 바꾼 값도 따라가기 (잡고 있을 때는 제외)
    LaunchedEffect(Unit) {
        while (true) {
            if (!grabbed) vol = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
            delay(300)
        }
    }

    val thumbR = with(density) { 10.dp.toPx() }
    val thumbRGrabbed = with(density) { 13.dp.toPx() }
    val trackH = with(density) { 4.dp.toPx() }
    val hitSlop = with(density) { 28.dp.toPx() }   // 동그라미 주변 이 정도 안쪽을 눌러야 잡을 수 있음

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.VolumeDown, "볼륨 작게", tint = PWhite, modifier = Modifier.size(iconSize))
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .padding(horizontal = 8.dp)
                .onSizeChanged { widthPx = it.width.toFloat() }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val left = thumbR
                        val right = (widthPx - thumbR).coerceAtLeast(left + 1f)
                        val thumbX = left + (right - left) * (vol / maxVol)
                        // 동그라미 근처가 아니면 무시 (바를 눌러도 아무 일 없음)
                        if (kotlin.math.abs(down.position.x - thumbX) > hitSlop) return@awaitEachGesture
                        // 길게 눌러야 잡힘. 그 전에 손가락이 움직이거나 떼면 취소
                        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        grabbed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val grabOffset = held.position.x - thumbX
                        try {
                            drag(held.id) { change ->
                                change.consume()
                                val center = change.position.x - grabOffset
                                val frac = ((center - left) / (right - left)).coerceIn(0f, 1f)
                                vol = frac * maxVol
                                try {
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, vol.roundToInt(), 0)
                                } catch (e: Exception) {
                                }
                            }
                        } finally {
                            grabbed = false
                        }
                    }
                }
        ) {
            val left = thumbR
            val right = (size.width - thumbR).coerceAtLeast(left + 1f)
            val cy = size.height / 2f
            val x = left + (right - left) * (vol.coerceIn(0f, maxVol.toFloat()) / maxVol)
            drawLine(
                color = Color(0x66FFFFFF),
                start = Offset(left, cy), end = Offset(right, cy),
                strokeWidth = trackH, cap = StrokeCap.Round
            )
            drawLine(
                color = VolumeBlue,
                start = Offset(left, cy), end = Offset(x, cy),
                strokeWidth = trackH, cap = StrokeCap.Round
            )
            drawCircle(
                color = PWhite,
                radius = if (grabbed) thumbRGrabbed else thumbR,
                center = Offset(x, cy)
            )
        }
        Icon(Icons.Filled.VolumeUp, "볼륨 크게", tint = PWhite, modifier = Modifier.size(iconSize))
    }
}

/** 세로 화면: 아이콘 줄 -> 재생 바 -> 컨트롤 줄 */
@Composable
internal fun PortraitControls(
    controller: MediaController?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    liked: Boolean,
    onTrackList: () -> Unit,
    onLike: () -> Unit,
    onAdd: () -> Unit,
    onMinimize: () -> Unit,
    onPrev: () -> Unit,
    onBack5: () -> Unit,
    onPlayPause: () -> Unit,
    onForward5: () -> Unit,
    onNext: () -> Unit,
    onScrub: (Long?) -> Unit
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        PlayerSlider(
            value = dragging ?: positionMs.toFloat(),
            max = max,
            onChange = { dragging = it; onScrub(it.toLong()) },
            onFinish = {
                val d = dragging
                if (d != null) controller?.seekTo(d.toLong())
                dragging = null
                onScrub(null)
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatTime(dragging?.toLong() ?: positionMs), fontSize = 12.sp, color = PDim)
            Text(formatTime(durationMs), fontSize = 12.sp, color = PDim)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 0.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Filled.SkipPrevious, "이전", size = 36.dp, onClick = onPrev)
            SkipFiveButton(forward = false, onClick = onBack5)
            PlayPauseButton(isPlaying, 64.dp, onPlayPause)
            SkipFiveButton(forward = true, onClick = onForward5)
            PlayerIcon(Icons.Filled.SkipNext, "다음", size = 36.dp, onClick = onNext)
        }
        // 재생목록 / 좋아요 / 플레이리스트 추가 / 내리기(최소화)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, start = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Filled.QueueMusic, "재생목록", onClick = onTrackList)
            HeartIcon(liked, onClick = onLike)
            PlayerIcon(Icons.Filled.Add, "플레이리스트에 추가", onClick = onAdd)
            PlayerIcon(Icons.Filled.KeyboardArrowDown, "내리기", onClick = onMinimize)
        }
    }
}

/**
 * 최소화된 하단 바: 얇은 재생 위치 바 + 드래그로 탐색(시간 팝업) + 오른쪽 올리기 화살표.
 * 바를 누른 채로 이동하면 해당 위치로 seek.
 */
@Composable
internal fun MinimizedPlayerBar(
    controller: MediaController?,
    positionMs: Long,
    durationMs: Long,
    onExpand: () -> Unit,
    onScrub: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var widthPx by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf(0f) }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    val frac = if (dragging) dragFrac else (positionMs.toFloat() / max).coerceIn(0f, 1f)
    val showMs = if (dragging) (dragFrac * max).toLong() else positionMs
    val trackH = with(density) { 3.dp.toPx() }
    val thumbR = with(density) { 6.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 드래그 중 시간 팝업
        if (dragging) {
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .background(Color(0xEE222222), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(formatTime(showMs), color = PWhite, fontSize = 14.sp)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .padding(start = 12.dp, end = 4.dp)
                    .onSizeChanged { widthPx = it.width.toFloat() }
                    .pointerInput(durationMs) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (widthPx <= 0f) return@awaitEachGesture
                            val left = thumbR
                            val right = (widthPx - thumbR).coerceAtLeast(left + 1f)
                            fun fracOf(x: Float) = ((x - left) / (right - left)).coerceIn(0f, 1f)
                            dragging = true
                            dragFrac = fracOf(down.position.x)
                            onScrub((dragFrac * max).toLong())
                            try {
                                drag(down.id) { change ->
                                    change.consume()
                                    dragFrac = fracOf(change.position.x)
                                    onScrub((dragFrac * max).toLong())
                                }
                            } finally {
                                controller?.seekTo((dragFrac * max).toLong())
                                dragging = false
                                onScrub(null)
                            }
                        }
                    }
            ) {
                val left = thumbR
                val right = (size.width - thumbR).coerceAtLeast(left + 1f)
                val cy = size.height / 2f
                val x = left + (right - left) * frac
                drawLine(
                    color = Color(0x44FFFFFF),
                    start = Offset(left, cy), end = Offset(right, cy),
                    strokeWidth = trackH, cap = StrokeCap.Round
                )
                drawLine(
                    color = PWhite,
                    start = Offset(left, cy), end = Offset(x, cy),
                    strokeWidth = trackH, cap = StrokeCap.Round
                )
                drawCircle(color = PWhite, radius = thumbR, center = Offset(x, cy))
            }
            IconButton(onClick = onExpand, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.KeyboardArrowUp,
                    contentDescription = "올리기",
                    tint = PWhite,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

/** 가로 화면: 높이를 최소로 (재생 바 한 줄 + 아이콘 한 줄, 볼륨/좋아요/플레이리스트 추가는 없음) */
@Composable
internal fun LandscapeControls(
    controller: MediaController?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTrackList: () -> Unit,
    onPrev: () -> Unit,
    onBack5: () -> Unit,
    onPlayPause: () -> Unit,
    onForward5: () -> Unit,
    onNext: () -> Unit,
    onScrub: (Long?) -> Unit
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(formatTime(dragging?.toLong() ?: positionMs), fontSize = 11.sp, color = PDim)
            PlayerSlider(
                value = dragging ?: positionMs.toFloat(),
                max = max,
                onChange = { dragging = it; onScrub(it.toLong()) },
                onFinish = {
                    val d = dragging
                    if (d != null) controller?.seekTo(d.toLong())
                    dragging = null
                    onScrub(null)
                },
                modifier = Modifier.weight(1f).height(32.dp).padding(horizontal = 8.dp)
            )
            Text(formatTime(durationMs), fontSize = 11.sp, color = PDim)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Filled.QueueMusic, "트랙리스트", size = 22.dp, onClick = onTrackList)
            PlayerIcon(Icons.Filled.SkipPrevious, "이전", size = 28.dp, onClick = onPrev)
            SkipFiveButton(forward = false, size = 28.dp, onClick = onBack5)
            PlayPauseButton(isPlaying, 46.dp, onPlayPause)
            SkipFiveButton(forward = true, size = 28.dp, onClick = onForward5)
            PlayerIcon(Icons.Filled.SkipNext, "다음", size = 28.dp, onClick = onNext)
        }
    }
}
