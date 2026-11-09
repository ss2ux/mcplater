package com.ss2ux.mplater

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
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


/** 앨범 제목/경로에서 RJ 코드(예: RJ123456) 추출 */
internal fun extractRjCode(album: Album?): String? {
    if (album == null) return null
    val candidates = listOf(album.name, album.path)
    val re = Regex("""[Rr][Jj]\d{5,}""")
    for (s in candidates) {
        val m = re.find(s)
        if (m != null) return m.value.uppercase()
    }
    return null
}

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
    var showRjButton by remember { mutableStateOf(false) }
    var showTrackList by rememberSaveable { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(track?.durationMs ?: 0L) }
    // 곡이 바뀌면 RJ 버튼 숨김
    LaunchedEffect(track?.id) { showRjButton = false }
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
                    // 상단 닫기 화살표 / 전체 자막 버튼 제거 — 아래로 쓸어내려 닫기
                    // 전체 자막은 미니 가사 영역 탭 또는 아래 버튼으로 전환
                    Spacer(Modifier.height(8.dp))
                    if (fullLyrics && cues.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { fullLyrics = false }) {
                                Text("앨범아트 보기", color = PWhite)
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
                                        .fillMaxWidth(0.96f)
                                        .aspectRatio(1f)
                                        .clickable {
                                            // 앨범아트 1회 탭 → RJ 복사 버튼 표시 토글
                                            val rj = extractRjCode(album)
                                            if (rj != null) {
                                                showRjButton = !showRjButton
                                            } else if (cues.isNotEmpty()) {
                                                fullLyrics = true
                                            }
                                        }
                                )
                                if (showRjButton) {
                                    val rj = extractRjCode(album)
                                    if (rj != null) {
                                        TextButton(
                                            onClick = {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("RJ", rj))
                                                Toast.makeText(context, "RJ 복사됨: $rj", Toast.LENGTH_SHORT).show()
                                                showRjButton = false
                                            }
                                        ) {
                                            Text("RJ 복사하기 ($rj)", color = PWhite, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Text(
                                    title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                    color = PWhite, maxLines = 1, softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = if (showRjButton) 4.dp else 12.dp).basicMarquee(
                                        iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                                    )
                                )
                                // 작가란은 없애고 같은 높이의 빈 공간만 둠
                                Spacer(Modifier.height(12.dp))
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
