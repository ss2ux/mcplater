package com.ss2ux.mplater

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.media3.session.MediaController
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 화면 전환 애니메이션의 기준이 되는 "현재 화면" 정보 */
data class Screen(val tab: Int, val artist: String?, val album: String?)

// 0좋아요 1앨범 2아티스트 3장르 4플레이리스트 5앨범아티스트
val TAB_TITLES = listOf("좋아요", "앨범", "아티스트", "장르", "플레이리스트", "앨범 아티스트")

/** 가로 스크롤 텍스트 탭. 선택된 탭은 크고 진하게 (부드럽게 변함) */
@Composable
fun LibraryTabs(
    selected: Int,
    order: List<Int> = TAB_TITLES.indices.toList(),
    onSelect: (Int) -> Unit
) {
    val colors = LocalAppColors.current
    val scroll = rememberScrollState()
    val tabX = remember { mutableMapOf<Int, Int>() }   // 탭 번호 -> 줄 안에서의 왼쪽 위치(px)
    // 스와이프 등으로 선택 탭이 바뀌면, 화면 밖이었던 탭도 보이도록 스크롤
    LaunchedEffect(selected) {
        delay(60)
        tabX[selected]?.let { scroll.animateScrollTo((it - 24).coerceAtLeast(0)) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
        verticalAlignment = Alignment.Bottom
    ) {
        order.forEach { i ->
            val title = TAB_TITLES[i]
            val sel = i == selected
            val size by animateFloatAsState(
                targetValue = if (sel) 26f else 18f,
                animationSpec = tween(250),
                label = "tabSize"
            )
            val color by animateColorAsState(
                targetValue = if (sel) colors.textPrimary else colors.textSecondary,
                animationSpec = tween(250),
                label = "tabColor"
            )
            Text(
                title,
                fontSize = size.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                color = color,
                maxLines = 1,
                modifier = Modifier
                    .onGloballyPositioned { tabX[i] = it.positionInParent().x.toInt() }
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelect(i) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

/** "이름 순 ▾" 형태의 정렬 버튼 */
@Composable
fun SortButton(currentLabel: String, options: List<String>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("$currentLabel ▾", fontSize = 13.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, label ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        onSelect(i)
                    }
                )
            }
        }
    }
}

/** 개수 표시(왼쪽) + 정렬 버튼(오른쪽) */
@Composable
fun SortRow(
    countText: String,
    currentLabel: String,
    options: List<String>,
    onSelect: (Int) -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(countText, fontSize = 12.sp, color = colors.textSecondary)
        SortButton(currentLabel, options, onSelect)
    }
}

/**
 * 정렬이 바뀌면(key가 바뀌면) 목록이 투명에서 부드럽게 나타나도록 하는 값.
 * 카드가 이동하는 애니메이션이 아니라 페이드라서 앨범아트가 겹치지 않음. 처음 열 때는 효과 없음.
 */
@Composable
private fun rememberFadeIn(key: Any?): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val first = remember { booleanArrayOf(true) }
    val anim = remember(key) { Animatable(if (first[0]) 1f else 0f) }
    first[0] = false
    LaunchedEffect(anim) {
        if (anim.value < 1f) anim.animateTo(1f, tween(280))
    }
    return anim
}

/** 이 앨범의 앨범아트 캐시만 지우고 새로 읽게 함 (태그 편집기로 아트를 바꾼 뒤 사용) */
internal fun refreshAlbumArt(
    scope: kotlinx.coroutines.CoroutineScope,
    context: android.content.Context,
    album: Album
) {
    scope.launch {
        ArtRefresh.refresh(context, album)
        android.widget.Toast.makeText(context, "앨범아트를 갱신했어요", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** 앨범 카드 그리드 (정렬이 바뀌면 카드가 부드럽게 자리를 옮김) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumGrid(
    albums: List<Album>,
    subtitle: (Album) -> String,
    onClick: (Album) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    showIndex: Boolean = false,  // 이름 순일 때만 true로 넘김 (인덱스 바 표시)
    fadeKey: Any? = null         // 정렬 값 등. 바뀌면 목록이 부드럽게 나타남
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val fade = rememberFadeIn(fadeKey)
    val ctx = LocalContext.current
    val extraStore = rememberExtraArtsStore()
    var menuPath by remember { mutableStateOf<String?>(null) }   // 길게 눌러 메뉴가 열린 앨범
    var manageAlbum by remember { mutableStateOf<Album?>(null) }
    var addForAlbum by remember { mutableStateOf<Album?>(null) }
    val firstIdx = remember(albums, showIndex) {
        if (showIndex) firstIndexByLabel(albums.map { it.name }) else LinkedHashMap<String, Int>()
    }
    IndexScaffold(
        labels = firstIdx.keys.toList(),
        onSelect = { l ->
            val i = firstIdx[l]
            if (i != null) scope.launch { state.scrollToItem(i) }
        },
        modifier = modifier,
        listState = state,
        labelAt = { i -> if (showIndex) albums.getOrNull(i)?.let { indexLabel(it.name) } ?: "" else "" }
    ) {
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(150.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(end = 14.dp),
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }
        ) {
            items(albums, key = { it.path }) { album ->
                Column(
                    modifier = Modifier
                        .combinedClickable(
                            onClick = { onClick(album) },
                            onLongClick = { menuPath = album.path }
                        )
                ) {
                    AlbumArt(album, Modifier.fillMaxWidth().aspectRatio(1f))
                    DropdownMenu(
                        expanded = menuPath == album.path,
                        onDismissRequest = { menuPath = null }
                    ) {
                        DropdownMenuItem(
                            text = { Text("앨범아트 갱신") },
                            onClick = {
                                menuPath = null
                                refreshAlbumArt(scope, ctx, album)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("이미지 추가") },
                            onClick = {
                                menuPath = null
                                addForAlbum = album
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("추가 이미지 관리") },
                            onClick = {
                                menuPath = null
                                manageAlbum = album
                            }
                        )
                    }
                    Text(
                        album.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Text(
                        subtitle(album), fontSize = 12.sp, color = colors.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    manageAlbum?.let { a ->
        ExtraArtsManageDialog(
            album = a,
            store = extraStore,
            onDismiss = { manageAlbum = null },
            onRequestAdd = {
                manageAlbum = null
                addForAlbum = a
            }
        )
    }
    addForAlbum?.let { a ->
        ExtraArtAddHandler(
            album = a,
            store = extraStore,
            enabled = true,
            onFinished = { addForAlbum = null }
        )
    }
}

/** 아티스트 카드 그리드: 대표 이미지는 가장 최신 앨범, 앨범 단위로만 표기 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistGrid(
    groups: List<ArtistGroup>,
    onClick: (ArtistGroup) -> Unit,
    coverPrefix: String,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    showIndex: Boolean = false,  // 이름 순일 때만 true로 넘김 (인덱스 바 표시)
    fadeKey: Any? = null         // 정렬 값 등. 바뀌면 목록이 부드럽게 나타남
) {
    val colors = LocalAppColors.current
    val fade = rememberFadeIn(fadeKey)
    val covers = rememberCoverStore()
    val scope = rememberCoroutineScope()
    var pickGroup by remember { mutableStateOf<ArtistGroup?>(null) }
    val firstIdx = remember(groups, showIndex) {
        if (showIndex) firstIndexByLabel(groups.map { it.name }) else LinkedHashMap<String, Int>()
    }
    IndexScaffold(
        labels = firstIdx.keys.toList(),
        onSelect = { l ->
            val i = firstIdx[l]
            if (i != null) scope.launch { state.scrollToItem(i) }
        },
        modifier = modifier,
        listState = state,
        labelAt = { i -> if (showIndex) groups.getOrNull(i)?.let { indexLabel(it.name) } ?: "" else "" }
    ) {
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(150.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(end = 14.dp),
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }
        ) {
            items(groups, key = { it.name }) { g ->
                // 대표 앨범: 내가 고른 앨범, 안 골랐으면 가장 최신 앨범. 길게 누르면 고르기 창
                val rep = covers.pick("$coverPrefix:${g.name}", g.albums) ?: g.albums.first()
                Column(
                    modifier = Modifier.combinedClickable(
                        onClick = { onClick(g) },
                        onLongClick = { pickGroup = g }
                    )
                ) {
                    AlbumArt(rep, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(
                        g.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Text(
                        "앨범 ${g.albums.size}개", fontSize = 12.sp, color = colors.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val pg = pickGroup
    if (pg != null) {
        val key = "$coverPrefix:${pg.name}"
        CoverPickerDialog(
            title = "\"${pg.name}\" 대표 앨범아트",
            albums = pg.albums,
            currentPath = (covers.pick(key, pg.albums) ?: pg.albums.first()).path,
            onPick = { a ->
                covers.set(key, a.path)
                pickGroup = null
            },
            onReset = {
                covers.clear(key)
                pickGroup = null
            },
            onDismiss = { pickGroup = null }
        )
    }
}


/** 앨범 제목/경로에서 RJ 코드(예: RJ123456) 추출 */
fun extractRjCode(album: Album?): String? {
    if (album == null) return null
    val candidates = listOf(album.name, album.path)
    val re = Regex("""[Rr][Jj]\d{5,}""")
    for (s in candidates) {
        val m = re.find(s)
        if (m != null) return m.value.uppercase()
    }
    return null
}

/**
 * 앨범 상세: 가운데 큰 앨범아트 + 아래에 앨범명/아티스트(길면 흘러감) + 하트(앨범 좋아요) + ＋(플레이리스트에 담기),
 * 그 아래 곡 목록. 머리 부분은 곡 목록과 함께 스크롤됨.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumDetail(
    album: Album,
    nowId: String?,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val extraStore = rememberExtraArtsStore()
    var artMenu by remember { mutableStateOf(false) }
    var showRjButton by remember { mutableStateOf(false) }
    var manageAlbum by remember { mutableStateOf(false) }
    var addForAlbum by remember { mutableStateOf(false) }
    // 다른 앨범으로 바뀌면 RJ 버튼 숨김
    LaunchedEffect(album.path) { showRjButton = false }
    val rjCode = remember(album.path, album.name) { extractRjCode(album) }
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // 1회 탭: RJ 있으면 복사 버튼 표시 / 길게 누르면 메뉴
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .widthIn(max = 260.dp)
                            .aspectRatio(1f)
                            .combinedClickable(
                                onClick = {
                                    if (rjCode != null) showRjButton = !showRjButton
                                },
                                onLongClick = { artMenu = true }
                            )
                    ) {
                        AlbumArt(album, Modifier.fillMaxSize())
                        DropdownMenu(expanded = artMenu, onDismissRequest = { artMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("앨범아트 갱신") },
                                onClick = {
                                    artMenu = false
                                    refreshAlbumArt(scope, ctx, album)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("이미지 추가") },
                                onClick = {
                                    artMenu = false
                                    addForAlbum = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("추가 이미지 관리") },
                                onClick = {
                                    artMenu = false
                                    manageAlbum = true
                                }
                            )
                        }
                    }
                }
                if (showRjButton && rjCode != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        TextButton(
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("RJ", rjCode))
                                Toast.makeText(ctx, "RJ 복사됨: $rjCode", Toast.LENGTH_SHORT).show()
                                showRjButton = false
                            }
                        ) {
                            Text(
                                "RJ 복사하기 ($rjCode)",
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            album.name,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                delayMillis = 1500,
                                velocity = 40.dp
                            )
                        )
                        Text(
                            album.artist,
                            color = colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                delayMillis = 1500,
                                velocity = 40.dp
                            )
                        )
                        val yearText = if (album.year > 0) "${album.year} · " else ""
                        Text(
                            "$yearText${album.tracks.size}곡",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onToggleLike) {
                        Icon(
                            imageVector = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (liked) "앨범 좋아요 해제" else "앨범 좋아요",
                            tint = if (liked) LikeColor else colors.textPrimary
                        )
                    }
                    IconButton(onClick = onAddToPlaylist) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "앨범을 플레이리스트에 담기",
                            tint = colors.textPrimary
                        )
                    }
                }
            }
        }
        items(album.tracks.size) { index ->
            val t = album.tracks[index]
            val isCurrent = nowId == t.id.toString()
            val color by animateColorAsState(
                targetValue = if (isCurrent) colors.accent else colors.textPrimary,
                animationSpec = tween(250),
                label = "trackColor"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlay(index) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${t.trackNo % 1000}", color = colors.textSecondary,
                    modifier = Modifier.width(32.dp)
                )
                Text(
                    t.title, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = color
                )
                Text(formatTime(t.durationMs), color = colors.textSecondary, fontSize = 12.sp)
            }
        }
    }

    if (manageAlbum) {
        ExtraArtsManageDialog(
            album = album,
            store = extraStore,
            onDismiss = { manageAlbum = false },
            onRequestAdd = {
                manageAlbum = false
                addForAlbum = true
            }
        )
    }
    if (addForAlbum) {
        ExtraArtAddHandler(
            album = album,
            store = extraStore,
            enabled = true,
            onFinished = { addForAlbum = false }
        )
    }
}

@Composable
fun PlaceholderTab(text: String, modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** 앨범아트에서 알약을 채울 색 두 가지(왼쪽 색, 오른쪽 색)를 뽑음. 어두운 테마는 짙게, 밝은 테마는 연하게 */
private suspend fun miniFillColors(bmp: Bitmap?, dark: Boolean): Pair<Color, Color>? =
    withContext(Dispatchers.Default) {
        if (bmp == null) return@withContext null
        try {
            val small = Bitmap.createScaledBitmap(bmp, 64, 64, true)
            val p = Palette.from(small).maximumColorCount(16).generate()
            val a = p.darkMutedSwatch ?: p.mutedSwatch ?: p.dominantSwatch ?: p.vibrantSwatch
            val b = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch ?: a
            if (a == null || b == null) null
            else Pair(miniTone(a.rgb, dark), miniTone(b.rgb, dark))
        } catch (e: Throwable) {
            null
        }
    }

private fun miniTone(rgb: Int, dark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rgb, hsl)
    hsl[1] = hsl[1].coerceAtMost(0.75f)
    hsl[2] = if (dark) hsl[2].coerceIn(0.26f, 0.42f) else hsl[2].coerceIn(0.74f, 0.86f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * 하단 알약 모양 미니 플레이어 (눌러서 재생 화면 열기).
 * 왼쪽 원형 앨범아트, 제목/아티스트(길면 흘러감), 이전/재생·일시정지/다음.
 * 재생 진행은 알약 안쪽이 앨범 색 그라데이션으로 왼쪽에서 오른쪽으로 차오르는 방식.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayer(
    title: String,
    artist: String,
    album: Album?,
    isPlaying: Boolean,
    controller: MediaController?,
    onOpen: () -> Unit
) {
    val colors = LocalAppColors.current

    // 재생 진행률 (재생 중에는 0.25초마다 갱신)
    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(controller, isPlaying, title) {
        val c = controller ?: return@LaunchedEffect
        while (true) {
            val d = c.duration
            progress = if (d > 0) (c.currentPosition.toFloat() / d.toFloat()).coerceIn(0f, 1f) else 0f
            if (!isPlaying) break
            delay(250)
        }
    }
    val shownProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(250, easing = LinearEasing),
        label = "miniProgress"
    )

    // 앨범아트에서 뽑은 색 두 가지(왼쪽 -> 오른쪽 그라데이션). 곡이 바뀌면 부드럽게 변함
    val context = LocalContext.current
    val dark = colors.dark
    val fillPair by produceState<Pair<Color, Color>?>(null, album?.path, dark) {
        val a = album
        value = if (a == null) null
        else withContext(Dispatchers.IO) { miniFillColors(loadArt(context, a), dark) }
    }
    val fallback = colors.accent.copy(alpha = 0.35f)
    val fillA by animateColorAsState(fillPair?.first ?: fallback, tween(500), label = "miniFillA")
    val fillB by animateColorAsState(fillPair?.second ?: fallback, tween(500), label = "miniFillB")

    Surface(
        shape = CircleShape,
        color = colors.surface,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .height(64.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable { onOpen() }
                .drawWithContent {
                    // 재생한 만큼 왼쪽부터 앨범 색이 차오름 (알약 모양으로 이미 잘려 있음)
                    val w = size.width * shownProgress
                    if (w > 1f) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                listOf(fillA, fillB), startX = 0f, endX = size.width
                            ),
                            size = Size(w, size.height)
                        )
                    }
                    drawContent()
                }
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 원형 앨범아트
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(colors.placeholder),
                contentAlignment = Alignment.Center
            ) {
                if (album != null) {
                    AlbumArt(album, Modifier.fillMaxSize())
                } else {
                    Text("♪", fontSize = 20.sp, color = colors.textSecondary)
                }
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
            ) {
                Text(
                    title, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                    )
                )
                Text(
                    artist, fontSize = 12.sp, color = colors.textSecondary,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE, delayMillis = 1500, velocity = 40.dp
                    )
                )
            }
            IconButton(
                onClick = { controller?.seekToPreviousMediaItem() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "이전", tint = colors.textPrimary)
            }
            IconButton(
                onClick = {
                    val c = controller ?: return@IconButton
                    if (c.isPlaying) c.pause() else c.play()
                },
                modifier = Modifier.size(44.dp)
            ) {
                Crossfade(targetState = isPlaying, animationSpec = tween(150), label = "miniPlayPause") { playing ->
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "일시정지" else "재생",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            IconButton(
                onClick = { controller?.seekToNextMediaItem() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Filled.SkipNext, contentDescription = "다음", tint = colors.textPrimary)
            }
        }
    }
}

@Composable
fun AlbumArt(album: Album, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    // 앨범이 바뀌면(예: 대표 앨범을 다른 것으로 고름) 이전 이미지를 버리고 새 앨범의 이미지를 다시 읽음
    val artVer = ArtRefresh.versionOf(album.path)   // "앨범아트 갱신"을 누르면 올라감
    val extraVer = ExtraArtsStore.get(context).versionOf(album.path)
    var bmp by remember(album.path, artVer, extraVer) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(album.path, artVer, extraVer) {
        bmp = withContext(Dispatchers.IO) { loadArt(context, album) }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).background(colors.placeholder),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = album.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("♪", fontSize = 36.sp, color = colors.textSecondary)
        }
    }
}
