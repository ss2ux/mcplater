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
import androidx.compose.runtime.mutableIntStateOf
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
    onEditCue: ((Int, String) -> Unit)? = null,
    // 전체 자막에서 줄 탭으로 현재 재생 시각 타임스탬프 저장
    onStampCue: ((Int, Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fullLyrics by rememberSaveable { mutableStateOf(false) }
    var stampMode by rememberSaveable { mutableStateOf(false) }
    var showTrackList by rememberSaveable { mutableStateOf(false) }
    /** 하단 플레이어를 얇은 바로 최소화했는지 */
    var playerMinimized by rememberSaveable { mutableStateOf(false) }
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

    // 재생 위치를 자주 읽기 (시간 찍기·자막 동기 오차 축소)
    // 화면이 올라오는 애니메이션이 끝난 뒤부터 폴링을 시작해 전환 프레임 드랍을 줄임
    LaunchedEffect(controller, track?.id) {
        val c = controller ?: return@LaunchedEffect
        delay(280) // enter spring 대략 끝나는 시점
        while (true) {
            val pos = c.currentPosition
            val dur = if (c.duration > 0) c.duration else (track?.durationMs ?: 0L)
            // 값이 실제로 바뀔 때만 state 갱신 → 불필요한 리컴포지션 감소
            if (pos != positionMs) positionMs = pos
            if (dur != durationMs) durationMs = dur
            delay(80)
        }
    }

    val cues = subtitle?.cues ?: emptyList()
    val idx = if (cues.isEmpty()) -1 else findCueIndex(cues, scrubMs ?: positionMs)
    // 다음 자막이 시작되기 전까지는 직전 줄의 강조를 그대로 유지 (첫 자막 전에는 강조 없음)
    val active = idx >= 0
    // 줄 탭 seek 후 즉시 UI 위치도 맞춤 (다음 폴링까지 이전 줄이 남는 현상 방지)
    val onSeek: (Long) -> Unit = { ms ->
        val target = ms.coerceAtLeast(0L)
        controller?.seekTo(target)
        positionMs = target
        scrubMs = null
    }
    val onScrub: (Long?) -> Unit = { v ->
        // 손을 떼는 순간 자막이 이전 위치로 잠깐 되돌아가지 않도록 위치를 먼저 맞춤
        if (v == null) scrubMs?.let { positionMs = it }
        scrubMs = v
    }
    // 시간 찍기: 스크럽 중이면 스크럽 위치, 아니면 컨트롤러 실시간 위치 (폴링 지연 제거)
    fun stampNowMs(): Long = scrubMs ?: (controller?.currentPosition ?: positionMs)

    // ---- 앨범아트 + 대표색 그라데이션 ----
    val cover = rememberCover(album, track)
    val extraStore = rememberExtraArtsStore()
    val extraVer = album?.path?.let { extraStore.versionOf(it) } ?: 0
    // 추가 이미지가 있으면 그 목록으로 사이클, 없으면 단일 cover
    val cycleImages by produceState<List<Bitmap>>(emptyList(), album?.path, extraVer, track?.id) {
        value = withContext(Dispatchers.IO) {
            val path = album?.path ?: return@withContext emptyList()
            val count = extraStore.count(path)
            if (count <= 0) emptyList()
            else (0 until count).mapNotNull { extraStore.loadBitmap(path, it, 1000) }
        }
    }
    var imageIndex by remember(album?.path) { mutableIntStateOf(0) }
    // 대표 인덱스로 시작
    LaunchedEffect(album?.path, extraVer, cycleImages.size) {
        if (album != null && cycleImages.isNotEmpty()) {
            val rep = extraStore.repIndex(album.path)
            imageIndex = if (rep in cycleImages.indices) rep else 0
        } else {
            imageIndex = 0
        }
    }
    val displayCover: Bitmap? = if (cycleImages.isNotEmpty()) {
        cycleImages.getOrNull(imageIndex.coerceIn(0, cycleImages.lastIndex))
    } else cover

    // 슬라이드쇼 (간격은 설정에서 3/5/7/9/11초, 기본 5초)
    val prefs = remember { context.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    val slideSec = prefsArtSlideSec(prefs)
    // 자막 크기 배율 (설정에서 변경, 화면 재진입 시 반영)
    val lyricScale = prefsLyricScale(prefs)
    var showSlideControls by remember { mutableStateOf(false) }
    var slidePlaying by remember { mutableStateOf(false) }
    LaunchedEffect(slidePlaying, imageIndex, cycleImages.size, slideSec) {
        if (!slidePlaying || cycleImages.size <= 1) return@LaunchedEffect
        while (slidePlaying) {
            delay(slideSec * 1000L)
            if (slidePlaying && cycleImages.isNotEmpty()) {
                imageIndex = (imageIndex + 1) % cycleImages.size
            }
        }
    }
    // 컨트롤 오버레이: 짧게 보여 주고 바로 숨김 (재생 중에도 1.2초 후 숨김)
    LaunchedEffect(showSlideControls, slidePlaying) {
        if (showSlideControls) {
            delay(1200)
            showSlideControls = false
        }
    }

    val themeBase by produceState<Color?>(null, displayCover) {
        value = displayCover?.let { extractThemeColor(it) }
    }
    val topColor by animateColorAsState(
        targetValue = themeBase ?: Color(0xFF1F1F1F),
        animationSpec = tween(700),
        label = "playerBg"
    )

    fun onArtTap() {
        if (cycleImages.size > 1) {
            imageIndex = (imageIndex + 1) % cycleImages.size
            showSlideControls = true
        } else if (cycleImages.size == 1) {
            showSlideControls = true
        } else {
            // 추가 이미지 없으면 기존처럼 전체 자막
            if (cues.isNotEmpty()) fullLyrics = true
        }
    }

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
        when {
            playerMinimized && !landscape -> playerMinimized = false
            fullLyrics && !landscape -> fullLyrics = false
            else -> onClose()
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { screenHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            // translationY + 레이어 분리로 드래그/전환 시 GPU가 전체 트리를 다시 그리지 않게
            .graphicsLayer {
                translationY = dragOffset
                // 전환·드래그 중 스크롤/자막 등 하위 콘텐츠를 한 레이어로 묶어 프레임 안정성 향상
                clip = false
            },
        color = Color.Black
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    // 앨범아트 추출색 → 검정. 화면 전체에서 색이 보이도록 세게
                    Brush.verticalGradient(
                        0.00f to topColor,
                        0.18f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.15f),
                        0.40f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.35f),
                        0.62f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.55f),
                        0.82f to androidx.compose.ui.graphics.lerp(topColor, Color.Black, 0.78f),
                        1.00f to Color.Black
                    )
                )
        ) {
            if (landscape) {
                // ---- 가로: 왼쪽 큰 앨범아트 / 오른쪽 자막 + 컨트롤 ----
                Row(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Box(modifier = Modifier.fillMaxHeight().aspectRatio(1f).then(dismissModifier)) {
                        BigArt(
                            displayCover, track?.title,
                            Modifier
                                .fillMaxSize()
                                .clickable { onArtTap() }
                        )
                        if (showSlideControls && cycleImages.isNotEmpty()) {
                            SlideShowOverlay(
                                playing = slidePlaying,
                                index = imageIndex,
                                total = cycleImages.size,
                                onToggle = { slidePlaying = !slidePlaying; showSlideControls = true },
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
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
                                LyricsList(
                                    cues, idx, active, onSeek,
                                    Modifier.weight(1f).fillMaxWidth(),
                                    onEditCue,
                                    scale = lyricScale
                                )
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
                    // 상단 닫기 화살표 / 전체 자막 버튼 제거 — 아래로 쓸어내려 닫기
                    // 전체 자막은 미니 가사 영역 탭 또는 아래 버튼으로 전환
                    Spacer(Modifier.height(8.dp))
                    if (fullLyrics && cues.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { fullLyrics = false; stampMode = false }) {
                                Text("앨범아트 보기", color = PWhite)
                            }
                            if (onStampCue != null) {
                                TextButton(onClick = { stampMode = !stampMode }) {
                                    Text(
                                        if (stampMode) "찍기 중 · 끄기" else "시간 찍기",
                                        color = if (stampMode) Color(0xFF8ECAFF) else PWhite
                                    )
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = when {
                            playerMinimized -> 2
                            fullLyrics && cues.isNotEmpty() -> 1
                            else -> 0
                        },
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
                    ) { mode ->
                        when (mode) {
                            1 -> {
                                // 전체 자막 편집 모드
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
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            when {
                                                stampMode -> "탭=시간 찍기 · 찍힌 줄 길게=시간 삭제"
                                                onEditCue != null -> "길게 누르면 글 수정 · 우측에서 시간 찍기"
                                                else -> ""
                                            },
                                            fontSize = 11.sp,
                                            color = PDim
                                        )
                                    }
                                    LyricsList(
                                        cues = cues,
                                        idx = idx,
                                        active = active,
                                        onSeek = onSeek,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        onEdit = onEditCue,
                                        stampMode = stampMode,
                                        onStamp = if (onStampCue != null) {
                                            { i -> onStampCue(i, stampNowMs()) }
                                        } else null,
                                        onClearStamp = if (onStampCue != null) {
                                            { i -> onStampCue(i, -1L) }
                                        } else null,
                                        scale = lyricScale
                                    )
                                }
                            }
                            2 -> {
                                // 플레이어 최소화: 앨범아트 유지, 트랙명 없음.
                                // 아트 아래 ~ 미니바 위 공간을 전부 자막(과거1+현재+전체 뒷줄)에 사용
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    ) {
                                        BigArt(
                                            displayCover, track?.title,
                                            Modifier
                                                .fillMaxSize()
                                                .clickable { onArtTap() }
                                        )
                                        if (showSlideControls && cycleImages.isNotEmpty()) {
                                            SlideShowOverlay(
                                                playing = slidePlaying,
                                                index = imageIndex,
                                                total = cycleImages.size,
                                                onToggle = { slidePlaying = !slidePlaying; showSlideControls = true },
                                                modifier = Modifier.align(Alignment.Center)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    MiniLyrics(
                                        cues = cues,
                                        idx = idx,
                                        active = active,
                                        status = subtitleStatus,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        onClick = { },
                                        scale = lyricScale,
                                        expanded = true,
                                        onSeek = onSeek
                                    )
                                }
                            }
                            else -> {
                                // 기본: 앨범아트 + 미니 가사
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    ) {
                                        BigArt(
                                            displayCover, track?.title,
                                            Modifier
                                                .fillMaxSize()
                                                .clickable { onArtTap() }
                                        )
                                        if (showSlideControls && cycleImages.isNotEmpty()) {
                                            SlideShowOverlay(
                                                playing = slidePlaying,
                                                index = imageIndex,
                                                total = cycleImages.size,
                                                onToggle = { slidePlaying = !slidePlaying; showSlideControls = true },
                                                modifier = Modifier.align(Alignment.Center)
                                            )
                                        }
                                    }
                                    Text(
                                        title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                        color = PWhite, maxLines = 1, softWrap = false,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).basicMarquee(
                                            iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                                        )
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    MiniLyrics(
                                        cues, idx, active, subtitleStatus,
                                        Modifier.weight(1f).fillMaxWidth(),
                                        onClick = { fullLyrics = true },
                                        scale = lyricScale
                                    )
                                }
                            }
                        }
                    }

                    if (playerMinimized) {
                        MinimizedPlayerBar(
                            controller = controller,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onExpand = { playerMinimized = false },
                            onScrub = onScrub
                        )
                    } else {
                        PortraitControls(
                            controller, isPlaying, positionMs, durationMs,
                            liked,
                            onOpenTrackList, onToggleLike, onAddPlaylist,
                            onMinimize = {
                                playerMinimized = true
                                fullLyrics = false
                                stampMode = false
                            },
                            onPrev, onBack5, onPlayPause, onForward5, onNext, onScrub
                        )
                    }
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

/** 앨범아트 위 슬라이드쇼 재생/일시정지 오버레이 */
@Composable
private fun SlideShowOverlay(
    playing: Boolean,
    index: Int,
    total: Int,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0x66000000), RoundedCornerShape(20.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(onClick = onToggle) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "슬라이드 멈춤" else "슬라이드 재생",
                tint = Color.White,
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            "${index + 1} / $total",
            color = Color.White,
            fontSize = 13.sp
        )
    }
}

// ------------------------------------------------------------------
// 컨트롤
