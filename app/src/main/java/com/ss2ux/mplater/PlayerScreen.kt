package com.ss2ux.mplater

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Size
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun PlayerScreen(
    controller: MediaController?,
    album: Album?,
    track: Track?,
    title: String,
    artist: String,
    isPlaying: Boolean,
    subtitle: SubtitleResult?,
    subtitleStatus: String,
    onClose: () -> Unit
) {
    val colors = LocalAppColors.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fullLyrics by rememberSaveable { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(track?.durationMs ?: 0L) }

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
    val idx = if (cues.isEmpty()) -1 else findCueIndex(cues, positionMs)
    // 다음 자막이 시작되기 전까지는 직전 줄의 강조를 그대로 유지 (첫 자막 전에는 강조 없음)
    val active = idx >= 0
    val onSeek: (Long) -> Unit = { ms -> controller?.seekTo(ms) }

    BackHandler {
        if (fullLyrics && !landscape) fullLyrics = false else onClose()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        if (landscape) {
            // ---- 가로: 왼쪽 큰 앨범아트 / 오른쪽 자막 + 컨트롤 (컨트롤은 압축형) ----
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                BigArt(album, track, Modifier.fillMaxHeight().aspectRatio(1f))
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "⌄", fontSize = 24.sp, color = colors.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onClose() }
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                artist, fontSize = 11.sp, color = colors.textSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (cues.isNotEmpty()) {
                        LyricsList(cues, idx, active, onSeek, Modifier.weight(1f).fillMaxWidth())
                    } else {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(subtitleStatus, fontSize = 13.sp, color = colors.textSecondary)
                        }
                    }
                    PlayerControls(controller, isPlaying, positionMs, durationMs, compact = true)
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
                    TextButton(onClick = onClose) {
                        Text("⌄", fontSize = 28.sp, color = colors.textPrimary)
                    }
                    if (cues.isNotEmpty()) {
                        TextButton(onClick = { fullLyrics = !fullLyrics }) {
                            Text(if (fullLyrics) "앨범아트 보기" else "전체 자막")
                        }
                    }
                }

                AnimatedContent(
                    targetState = fullLyrics && cues.isNotEmpty(),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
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
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                artist, fontSize = 12.sp, color = colors.textSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            LyricsList(cues, idx, active, onSeek, Modifier.weight(1f).fillMaxWidth())
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BigArt(
                                album, track,
                                Modifier
                                    .fillMaxWidth(0.88f)
                                    .aspectRatio(1f)
                                    .clickable(enabled = cues.isNotEmpty()) { fullLyrics = true }
                            )
                            Text(
                                title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
                            )
                            Text(
                                artist, fontSize = 14.sp, color = colors.textSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            MiniLyrics(
                                cues, idx, active, subtitleStatus,
                                Modifier.weight(1f).fillMaxWidth()
                            ) { fullLyrics = true }
                        }
                    }
                }
                PlayerControls(controller, isPlaying, positionMs, durationMs, compact = false)
            }
        }
    }
}

/** 세로 화면의 앨범아트 아래 자막: 현재 줄 + 앞뒤 2줄. 누르면 전체 자막. 줄이 바뀔 때 부드럽게 위로 밀림 */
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
    val colors = LocalAppColors.current
    Box(
        modifier = modifier.clickable(enabled = cues.isNotEmpty(), onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (cues.isEmpty()) {
            Text(status, fontSize = 13.sp, color = colors.textSecondary)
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    for (i in (c - 2)..(c + 2)) {
                        val cue = cues.getOrNull(i)
                        val isCur = i == idx && active
                        Text(
                            cue?.text ?: " ",
                            fontSize = if (i == c) 17.sp else 13.sp,
                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCur) colors.lyricCurrent else colors.lyricOther,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 전체 자막 목록. 현재 줄 강조 + 자동 스크롤(현재 줄을 위쪽 35% 지점에), 줄을 누르면 그 시점으로 이동 */
@Composable
fun LyricsList(
    cues: List<Cue>,
    idx: Int,
    active: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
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
            val lineColor by animateColorAsState(
                targetValue = if (cur) colors.lyricCurrent else colors.lyricOther,
                animationSpec = tween(300),
                label = "lyricColor"
            )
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
                    .clickable {
                        lastUserTouch[0] = SystemClock.elapsedRealtime()
                        onSeek(cue.startMs)
                    }
                    .padding(vertical = 10.dp, horizontal = 4.dp)
            )
        }
    }
}

/** 재생 바 + 이전/재생/다음. compact = true(가로 화면)이면 높이를 최소로 줄인 배치 */
@Composable
fun PlayerControls(
    controller: MediaController?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    compact: Boolean
) {
    val colors = LocalAppColors.current
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    val curText = formatTime(dragging?.toLong() ?: positionMs)
    val totalText = formatTime(durationMs)

    if (compact) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(curText, fontSize = 11.sp, color = colors.textSecondary)
                Slider(
                    value = (dragging ?: positionMs.toFloat()).coerceIn(0f, max),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        val d = dragging
                        if (d != null) controller?.seekTo(d.toLong())
                        dragging = null
                    },
                    valueRange = 0f..max,
                    modifier = Modifier.weight(1f).height(32.dp).padding(horizontal = 8.dp)
                )
                Text(totalText, fontSize = 11.sp, color = colors.textSecondary)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pad = PaddingValues(horizontal = 20.dp, vertical = 0.dp)
                TextButton(
                    onClick = { controller?.seekToPreviousMediaItem() },
                    contentPadding = pad,
                    modifier = Modifier.height(40.dp)
                ) { Text("⏮", fontSize = 22.sp) }
                TextButton(
                    onClick = {
                        val c = controller ?: return@TextButton
                        if (c.isPlaying) c.pause() else c.play()
                    },
                    contentPadding = pad,
                    modifier = Modifier.height(40.dp)
                ) { Text(if (isPlaying) "⏸" else "▶", fontSize = 26.sp) }
                TextButton(
                    onClick = { controller?.seekToNextMediaItem() },
                    contentPadding = pad,
                    modifier = Modifier.height(40.dp)
                ) { Text("⏭", fontSize = 22.sp) }
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = (dragging ?: positionMs.toFloat()).coerceIn(0f, max),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    val d = dragging
                    if (d != null) controller?.seekTo(d.toLong())
                    dragging = null
                },
                valueRange = 0f..max
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(curText, fontSize = 12.sp, color = colors.textSecondary)
                Text(totalText, fontSize = 12.sp, color = colors.textSecondary)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                    Text("⏮", fontSize = 28.sp)
                }
                TextButton(onClick = {
                    val c = controller ?: return@TextButton
                    if (c.isPlaying) c.pause() else c.play()
                }) { Text(if (isPlaying) "⏸" else "▶", fontSize = 36.sp) }
                TextButton(onClick = { controller?.seekToNextMediaItem() }) {
                    Text("⏭", fontSize = 28.sp)
                }
            }
        }
    }
}

/** 재생 화면용 큰 앨범아트 (현재 곡의 내장 아트를 큰 해상도로 로드) */
@Composable
fun BigArt(album: Album?, track: Track?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    val bmp by produceState<Bitmap?>(null, track?.id) {
        value = withContext(Dispatchers.IO) {
            var b: Bitmap? = null
            if (track != null) {
                b = try {
                    context.contentResolver.loadThumbnail(track.uri, Size(1000, 1000), null)
                } catch (e: Exception) {
                    null
                }
            }
            if (b == null && album != null) b = loadArt(context, album)
            b
        }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(28.dp)).background(colors.placeholder),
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
                        contentDescription = track?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("♪", fontSize = 64.sp, color = colors.textSecondary)
                }
            }
        }
    }
}
