package com.ss2ux.mplater

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animate
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.media3.common.Player
import kotlin.math.roundToInt
import androidx.media3.session.MediaController
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 재생 화면은 테마와 상관없이 어두운 그라데이션 위에 흰 글씨
private val PWhite = Color.White
private val PDim = Color(0x99FFFFFF)          // 비활성 아이콘/보조 글씨
private val LyricOtherColor = Color(0xFF9A9A9A)

@OptIn(ExperimentalAnimationApi::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    controller: MediaController?,
    album: Album?,
    track: Track?,
    title: String,
    artist: String,
    isPlaying: Boolean,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    subtitle: SubtitleResult?,
    subtitleStatus: String,
    onPlayAlbum: (Album, Int) -> Unit,
    onClose: () -> Unit,
    // 자막 한 줄 수정 저장 (줄 번호, 새 텍스트). null 이면 수정 기능 없음
    onEditCue: ((Int, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fullLyrics by rememberSaveable { mutableStateOf(false) }
    var showTrackList by rememberSaveable { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(track?.durationMs ?: 0L) }
    // 재생 바를 끄는 동안의 위치 (자막이 이 위치를 따라가도록). 끄지 않을 때는 null
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    // ---- 가운데 화면을 아래로 쓸어내리면 재생 화면이 내려가며 닫힘 ----
    var dragOffset by remember { mutableStateOf(0f) }       // 화면이 내려간 거리(px)
    var screenHeightPx by remember { mutableStateOf(1f) }
    val scope = rememberCoroutineScope()
    val closeNow by rememberUpdatedState(onClose)
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val settle: (Float) -> Unit = { velocityY ->
        settleJob[0]?.cancel()
        settleJob[0] = scope.launch {
            if (dragOffset > screenHeightPx * 0.22f || velocityY > 1500f) {
                // 충분히 내렸거나 빠르게 쓸었으면 끝까지 내려보내고 닫기
                animate(dragOffset, screenHeightPx, animationSpec = tween(220)) { v, _ -> dragOffset = v }
                closeNow()
                delay(450)
                dragOffset = 0f
            } else {
                // 덜 내렸으면 제자리로 복귀
                animate(dragOffset, 0f, animationSpec = spring()) { v, _ -> dragOffset = v }
            }
        }
    }
    val dragState = rememberDraggableState { d -> dragOffset = (dragOffset + d).coerceAtLeast(0f) }
    // 자막 목록 등 스크롤되는 영역은 맨 위에서 더 내리려 할 때부터 화면이 따라 내려감
    val dismissNested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (dragOffset > 0f && available.y < 0f) {
                    settleJob[0]?.cancel()
                    val new = (dragOffset + available.y).coerceAtLeast(0f)
                    val used = new - dragOffset
                    dragOffset = new
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.Drag && available.y > 0f) {
                    settleJob[0]?.cancel()
                    dragOffset += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffset > 0f) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    // 재생 위치를 200ms마다 읽기 (이 화면이 열려 있을 때만)
    LaunchedEffect(controller, track?.id) {
        val c = controller ?: return@LaunchedEffect
        while (true) {
            positionMs = c.currentPosition
            durationMs = if (c.duration > 0) c.duration else (track?.durationMs ?: 0L)
            delay(200)
        }
    }

    val cues = subtitle?.cues ?: emptyList()
    val idx = if (cues.isEmpty()) -1 else findCueIndex(cues, scrubMs ?: positionMs)
    // 다음 자막이 시작되기 전까지는 직전 줄의 강조를 그대로 유지 (첫 자막 전에는 강조 없음)
    val active = idx >= 0
    val onSeek: (Long) -> Unit = { ms -> controller?.seekTo(ms) }
    val onScrub: (Long?) -> Unit = { v ->
        // 손을 떼는 순간 자막이 이전 위치로 잠깐 되돌아가지 않도록 위치를 먼저 맞춤
        if (v == null) scrubMs?.let { positionMs = it }
        scrubMs = v
    }

    // ---- 앨범아트 + 대표색 그라데이션 ----
    val cover = rememberCover(album, track)
    val themeBase by produceState<Color?>(null, cover) {
        value = cover?.let { extractThemeColor(it) }
    }
    val topColor by animateColorAsState(
        targetValue = themeBase ?: Color(0xFF1F1F1F),
        animationSpec = tween(700),
        label = "playerBg"
    )

    // ---- 버튼 동작 ----
    val onPlayPause: () -> Unit = {
        val c = controller
        if (c != null) {
            if (c.isPlaying) c.pause() else c.play()
        }
    }
    val onPrev: () -> Unit = { controller?.seekToPreviousMediaItem() }
    val onNext: () -> Unit = { controller?.seekToNextMediaItem() }
    val onBack5: () -> Unit = {
        val c = controller
        if (c != null) c.seekTo((c.currentPosition - 5000L).coerceAtLeast(0L))
    }
    val onForward5: () -> Unit = {
        val c = controller
        if (c != null) {
            val target = c.currentPosition + 5000L
            val d = c.duration
            c.seekTo(if (d > 0) target.coerceAtMost(d) else target)
        }
    }
        val onAddPlaylist: () -> Unit = onAddToPlaylist
    val onOpenTrackList: () -> Unit = { showTrackList = true }

    // 가로 화면에서 쓰는 쓸어내리기 modifier (앨범아트, 제목/자막 영역에 붙임. 재생 바/컨트롤은 제외)
    val dismissModifier = Modifier
        .nestedScroll(dismissNested)
        .draggable(
            state = dragState,
            orientation = Orientation.Vertical,
            onDragStarted = { settleJob[0]?.cancel() },
            onDragStopped = { v -> settle(v) }
        )

    BackHandler {
        if (fullLyrics && !landscape) fullLyrics = false else onClose()
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { screenHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .graphicsLayer { translationY = dragOffset },
        color = Color.Black
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to topColor,
                        0.30f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.10f),
                        0.50f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.40f),
                        0.68f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.80f),
                        0.80f to Color.Black   // 화면 높이의 80% 지점부터 아래만 완전한 검정
                    )
                )
        ) {
            if (landscape) {
                // ---- 가로: 왼쪽 큰 앨범아트 / 오른쪽 자막 + 컨트롤 ----
                Row(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    BigArt(
                        cover, track?.title,
                        Modifier.fillMaxHeight().aspectRatio(1f).then(dismissModifier)
                    )
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp)
                    ) {
                        // 제목 + 자막 영역: 아래로 쓸어내리면 재생 화면이 닫힘
                        Column(modifier = Modifier.weight(1f).fillMaxWidth().then(dismissModifier)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PlayerIcon(Icons.Filled.KeyboardArrowDown, "닫기", size = 28.dp, onClick = onClose)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                        color = PWhite, maxLines = 1, softWrap = false,
                                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp)
                                    )
                                    Text(
                                        artist, fontSize = 11.sp, color = PDim,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (cues.isNotEmpty()) {
                                LyricsList(cues, idx, active, onSeek, Modifier.weight(1f).fillMaxWidth(), onEditCue)
                            } else {
                                Box(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(subtitleStatus, fontSize = 13.sp, color = PDim)
                                }
                            }
                        }
                        LandscapeControls(
                            controller, isPlaying, positionMs, durationMs,
                            onOpenTrackList,
                            onPrev, onBack5, onPlayPause, onForward5, onNext, onScrub
                        )
                    }
                }
            } else {
                // ---- 세로 ----
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PlayerIcon(Icons.Filled.KeyboardArrowDown, "닫기", size = 32.dp, onClick = onClose)
                        if (cues.isNotEmpty()) {
                            TextButton(onClick = { fullLyrics = !fullLyrics }) {
                                Text(if (fullLyrics) "앨범아트 보기" else "전체 자막", color = PWhite)
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = fullLyrics && cues.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .nestedScroll(dismissNested)
                            .draggable(
                                state = dragState,
                                orientation = Orientation.Vertical,
                                onDragStarted = { settleJob[0]?.cancel() },
                                onDragStopped = { v -> settle(v) }
                            ),
                        transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                        label = "lyricsMode"
                    ) { full ->
                        if (full) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    color = PWhite, maxLines = 1, softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().basicMarquee(
                                        iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                                    )
                                )
                                // 작가란 자리: 수정 방법 안내 (같은 높이 유지)
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(18.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (onEditCue != null) {
                                        Text("줄을 길게 누르면 수정할 수 있어요", fontSize = 11.sp, color = PDim)
                                    }
                                }
                                LyricsList(cues, idx, active, onSeek, Modifier.weight(1f).fillMaxWidth(), onEditCue)
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                BigArt(
                                    cover, track?.title,
                                    Modifier
                                        .fillMaxWidth(0.88f)
                                        .aspectRatio(1f)
                                        .clickable(enabled = cues.isNotEmpty()) { fullLyrics = true }
                                )
                                Text(
                                    title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                    color = PWhite, maxLines = 1, softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).basicMarquee(
                                        iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                                    )
                                )
                                // 작가란은 없애고 같은 높이의 빈 공간만 둠
                                Spacer(Modifier.height(20.dp))
                                MiniLyrics(
                                    cues, idx, active, subtitleStatus,
                                    Modifier.weight(1f).fillMaxWidth()
                                ) { fullLyrics = true }
                            }
                        }
                    }

                    PortraitControls(
                        controller, isPlaying, positionMs, durationMs,
                        liked,
                        onOpenTrackList, onToggleLike, onAddPlaylist,
                        onPrev, onBack5, onPlayPause, onForward5, onNext, onScrub
                    )
                }
            }
        }
    }

    if (showTrackList && album != null) {
        TrackListSheet(
            album = album,
            nowId = track?.id?.toString(),
            onPick = { t ->
                val c = controller
                var found = false
                if (c != null) {
                    for (i in 0 until c.mediaItemCount) {
                        if (c.getMediaItemAt(i).mediaId == t.id.toString()) {
                            c.seekTo(i, 0L)
                            c.play()
                            found = true
                            break
                        }
                    }
                }
                // 지금 재생 목록(예: 플레이리스트)에 없는 곡이면 이 앨범으로 바꿔서 그 곡부터 재생
                if (!found) {
                    val at = album.tracks.indexOfFirst { it.id == t.id }
                    if (at >= 0) onPlayAlbum(album, at)
                }
                showTrackList = false
            },
            onDismiss = { showTrackList = false }
        )
    }
}

// ------------------------------------------------------------------
// 컨트롤
// ------------------------------------------------------------------

/** 아이콘 하나 (흰색 선형 아이콘, 눌림 영역 44dp) */
@Composable
private fun PlayerIcon(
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
private fun HeartIcon(liked: Boolean, size: Dp = 24.dp, onClick: () -> Unit) {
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
private fun PlayPauseButton(isPlaying: Boolean, diameter: Dp, onClick: () -> Unit) {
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
private fun PlayerSlider(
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
private fun SkipFiveButton(forward: Boolean, size: Dp = 40.dp, onClick: () -> Unit) {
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

private val VolumeBlue = Color(0xFF4DA6F0)

/**
 * 맨 아래 볼륨 바: 기기 미디어 볼륨(하드웨어 볼륨 버튼과 같은 값)을 조절.
 * 바의 아무 곳이나 눌러서 값이 점프하지 않도록, 동그라미(손잡이)를 길게 눌러 잡은 뒤에만
 * 좌우로 끌어서 움직인다. (잡히면 진동 + 동그라미가 조금 커짐)
 */
@Composable
private fun VolumeBar(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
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
private fun PortraitControls(
    controller: MediaController?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    liked: Boolean,
    onTrackList: () -> Unit,
    onLike: () -> Unit,
    onAdd: () -> Unit,
    onPrev: () -> Unit,
    onBack5: () -> Unit,
    onPlayPause: () -> Unit,
    onForward5: () -> Unit,
    onNext: () -> Unit,
    onScrub: (Long?) -> Unit
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        // 재생 바 바로 위: 트랙리스트 / 좋아요 / 플레이리스트에 추가
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerIcon(Icons.Filled.QueueMusic, "트랙리스트", onClick = onTrackList)
            HeartIcon(liked, onClick = onLike)
            PlayerIcon(Icons.Filled.Add, "플레이리스트에 추가", onClick = onAdd)
        }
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
            PlayPauseButton(isPlaying, 68.dp, onPlayPause)
            SkipFiveButton(forward = true, onClick = onForward5)
            PlayerIcon(Icons.Filled.SkipNext, "다음", size = 36.dp, onClick = onNext)
        }
        VolumeBar(modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp))
    }
}

/** 가로 화면: 높이를 최소로 (재생 바 한 줄 + 아이콘 한 줄, 볼륨/좋아요/플레이리스트 추가는 없음) */
@Composable
private fun LandscapeControls(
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

// ------------------------------------------------------------------
// 트랙리스트 시트
// ------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackListSheet(
    album: Album,
    nowId: String?,
    onPick: (Track) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E1E)
    ) {
        Text(
            album.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PWhite,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
        )
        Text(
            "${album.artist} · ${album.tracks.size}곡", fontSize = 12.sp, color = PDim,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(album.tracks.size) { index ->
                val t = album.tracks[index]
                val isCurrent = nowId == t.id.toString()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(t) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${t.trackNo % 1000}", color = PDim, fontSize = 13.sp,
                        modifier = Modifier.size(width = 32.dp, height = 20.dp)
                    )
                    Text(
                        t.title, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) PWhite else LyricOtherColor
                    )
                    Text(formatTime(t.durationMs), color = PDim, fontSize = 12.sp)
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// 자막
// ------------------------------------------------------------------

/** 세로 화면의 앨범아트 아래 자막: 현재 줄 + 위 1줄 + 아래 3줄. 누르면 전체 자막. 줄이 바뀔 때 부드럽게 위로 밀림 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun MiniLyrics(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    status: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier.clickable(enabled = cues.isNotEmpty(), onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (cues.isEmpty()) {
            Text(status, fontSize = 13.sp, color = PDim)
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
                    for (i in (c - 1)..(c + 3)) {
                        val cue = cues.getOrNull(i)
                        val isCur = i == idx && active
                        Text(
                            cue?.text ?: " ",
                            fontSize = if (i == c) 17.sp else 13.sp,
                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCur) PWhite else LyricOtherColor,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 자막 한 줄 수정 창 */
@Composable
private fun CueEditDialog(cue: Cue, onSave: (String) -> Unit, onDismiss: () -> Unit) {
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
 * 전체 자막 목록. 현재 줄 강조 + 자동 스크롤(현재 줄을 위쪽 35% 지점에),
 * 줄을 누르면 그 시점으로 이동, 줄을 길게 누르면 텍스트 수정 (onEdit 이 있을 때)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LyricsList(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onEdit: ((Int, String) -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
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
    LaunchedEffect(idx) {
        if (idx < 0) return@LaunchedEffect
        if (SystemClock.elapsedRealtime() - lastUserTouch[0] < 4000L) return@LaunchedEffect
        // 목록 높이의 35%만큼 위에 여유를 두고 현재 줄을 맞춤 (낮은 화면에서도 잘리지 않게)
        val vh = listState.layoutInfo.viewportSize.height
        listState.animateScrollToItem(idx, -(vh * 0.35f).toInt())
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 24.dp)
    ) {
        itemsIndexed(cues) { i, cue ->
            val cur = i == idx && active
            val lineColor = if (cur) PWhite else LyricOtherColor
            val lineSize by animateFloatAsState(
                targetValue = if (cur) 18f else 16f,
                animationSpec = tween(300),
                label = "lyricSize"
            )
            Text(
                cue.text,
                fontSize = lineSize.sp,
                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                color = lineColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            lastUserTouch[0] = SystemClock.elapsedRealtime()
                            onSeek(cue.startMs)
                        },
                        onLongClick = if (onEdit != null) {
                            {
                                lastUserTouch[0] = SystemClock.elapsedRealtime()
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                editIdx = i
                            }
                        } else null
                    )
                    .padding(vertical = 10.dp, horizontal = 4.dp)
            )
        }
    }
}

// ------------------------------------------------------------------
// 앨범아트 / 대표색
// ------------------------------------------------------------------

/** 현재 곡의 내장 아트를 큰 해상도로 로드 (없으면 앨범 대표 아트) */
@Composable
private fun rememberCover(album: Album?, track: Track?): Bitmap? {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, track?.id) {
        value = withContext(Dispatchers.IO) {
            var b: Bitmap? = null
            if (track != null) {
                b = ArtDiskCache.thumb(context, track.id, track.uri, 1000)
            }
            if (b == null && album != null) b = loadArt(context, album)
            b
        }
    }
    return bmp
}

/** 앨범아트에서 대표색을 뽑아 "검정과 어울리게" 어둡게 가공 */
private suspend fun extractThemeColor(bmp: Bitmap): Color? = withContext(Dispatchers.Default) {
    try {
        val small = Bitmap.createScaledBitmap(bmp, 96, 96, true)
        val p = Palette.from(small).maximumColorCount(16).generate()
        val sw = p.darkMutedSwatch ?: p.mutedSwatch ?: p.dominantSwatch ?: p.vibrantSwatch
        if (sw == null) {
            null
        } else {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(sw.rgb, hsl)
            hsl[1] = hsl[1].coerceAtMost(0.70f)
            hsl[2] = hsl[2].coerceIn(0.20f, 0.38f)   // 예전 0.14~0.30: 너무 어두워 검정과 구분이 안 됐음
            Color(ColorUtils.HSLToColor(hsl))
        }
    } catch (e: Throwable) {
        null
    }
}

/** 재생 화면용 큰 앨범아트 */
@Composable
fun BigArt(bmp: Bitmap?, description: String?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(28.dp)).background(Color(0x33FFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = bmp,
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(400),
            label = "bigArt"
        ) { b ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (b != null) {
                    Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = description,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("♪", fontSize = 64.sp, color = PDim)
                }
            }
        }
    }
}
