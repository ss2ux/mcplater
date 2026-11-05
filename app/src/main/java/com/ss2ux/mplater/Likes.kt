package com.ss2ux.mplater

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

val LikeColor = Color(0xFFFF5C7A)

/** 집합에서 항목이 있으면 빼고, 없으면 넣은 새 집합 (선택 모드에서 사용) */
fun <T> Set<T>.toggled(x: T): Set<T> = if (x in this) this - x else this + x

/**
 * 좋아요 저장소 (Room). 화면에서는 trackKeys / albumKeys 상태를 읽고,
 * 토글하면 화면 상태를 먼저 바꾼 뒤 DB에 저장한다.
 * 곡 키 = 폴더경로 + 파일이름, 앨범 키 = 폴더경로 (MediaStore _ID는 재스캔 시 바뀔 수 있어 쓰지 않음)
 *
 * 주의: 여기의 삭제는 모두 "좋아요 표시"(DB 항목)만 지운다. 음악 파일은 절대 건드리지 않는다.
 */
class LikeStore(context: Context) {
    private val appCtx = context.applicationContext
    private val dao = AppDb.get(context).likeDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var trackKeys by mutableStateOf<Set<String>>(emptySet())
        private set
    var albumKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 좋아요를 누른 시각(ms). 정렬(등록 순)에 사용 */
    var trackTimes by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    var albumTimes by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** 화면이 만들어진 뒤(LaunchedEffect)에 호출. DB 읽기는 IO, 상태 변경은 메인에서 한다 */
    suspend fun load() {
        try {
            val t = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allTracks() }
            val a = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allAlbums() }
            trackKeys = trackKeys + t.map { it.trackKey }
            albumKeys = albumKeys + a.map { it.albumPath }
            // 로딩 중에 새로 누른 것(이미 들어 있는 시각)이 우선
            trackTimes = t.associate { it.trackKey to it.likedAt } + trackTimes
            albumTimes = a.associate { it.albumPath to it.likedAt } + albumTimes
        } catch (e: Exception) {
            logStoreError(appCtx, "like-load", e)
        }
    }

    fun trackKey(album: Album, track: Track): String = album.path + track.displayName

    fun isTrackLiked(album: Album, track: Track): Boolean = trackKey(album, track) in trackKeys

    fun isAlbumLiked(album: Album): Boolean = album.path in albumKeys

    fun toggleTrack(album: Album, track: Track) {
        val k = trackKey(album, track)
        val adding = k !in trackKeys
        val now = System.currentTimeMillis()
        trackKeys = if (adding) trackKeys + k else trackKeys - k
        trackTimes = if (adding) trackTimes + (k to now) else trackTimes - k
        scope.launch {
            try {
                if (adding) dao.insertTrack(LikedTrackEntity(k, now)) else dao.deleteTrack(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like2", e)
            }
        }
    }

    fun toggleAlbum(album: Album) {
        val k = album.path
        val adding = k !in albumKeys
        val now = System.currentTimeMillis()
        albumKeys = if (adding) albumKeys + k else albumKeys - k
        albumTimes = if (adding) albumTimes + (k to now) else albumTimes - k
        scope.launch {
            try {
                if (adding) dao.insertAlbum(LikedAlbumEntity(k, now)) else dao.deleteAlbum(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like3", e)
            }
        }
    }

    /** 좋아요한 곡 여러 개를 한 번에 해제 (DB 항목만 삭제) */
    fun removeTracks(keys: Set<String>) {
        if (keys.isEmpty()) return
        val list = keys.toList()
        trackKeys = trackKeys - list.toSet()
        trackTimes = trackTimes - list.toSet()
        scope.launch {
            try {
                for (k in list) dao.deleteTrack(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like-del-tracks", e)
            }
        }
    }

    /** 좋아요한 앨범 여러 개를 한 번에 해제 (DB 항목만 삭제) */
    fun removeAlbums(keys: Set<String>) {
        if (keys.isEmpty()) return
        val list = keys.toList()
        albumKeys = albumKeys - list.toSet()
        albumTimes = albumTimes - list.toSet()
        scope.launch {
            try {
                for (k in list) dao.deleteAlbum(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like-del-albums", e)
            }
        }
    }
}

private data class LikedEntry(val album: Album, val index: Int, val track: Track)

/** 좋아요 탭 정렬. 등록 순 = 좋아요를 누른 날짜(최근 것이 위), 최근 추가 순 = 음악 파일이 추가된 날짜 */
enum class LikedSort(val label: String) {
    ADDED("등록 순"), NAME("이름 순"), RELEASE("발매 순"), RECENT("최근 추가 순")
}

/** 선택 모드 상단 줄: "N개 선택 / 전체 선택(해제) / 삭제 / 취소" (좋아요·플레이리스트 공용) */
@Composable
fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalAppColors.current
    val pad = PaddingValues(horizontal = 8.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${count}개 선택", fontSize = 13.sp, color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onToggleAll, contentPadding = pad) {
            Text(if (allSelected) "선택 해제" else "전체 선택", fontSize = 13.sp, color = colors.accent)
        }
        TextButton(onClick = onDelete, enabled = count > 0, contentPadding = pad) {
            Text(
                "삭제", fontSize = 13.sp,
                color = if (count > 0) LikeColor else colors.textSecondary
            )
        }
        TextButton(onClick = onCancel, contentPadding = pad) {
            Text("취소", fontSize = 13.sp, color = colors.textSecondary)
        }
    }
}

/** 삭제 확인 창. 항상 "음악 파일은 삭제되지 않습니다"를 함께 보여줌 */
@Composable
fun ConfirmRemoveDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message + "\n(음악 파일은 삭제되지 않습니다)") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

/** 좋아요 탭: 좋아요한 앨범(카드) + 좋아요한 곡(목록). 상단 "선택" 또는 길게 눌러서 선택 모드 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LikedTab(
    albums: List<Album>,
    likes: LikeStore,
    nowId: String?,
    onOpenAlbum: (Album) -> Unit,
    onPlayTrack: (Album, Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    sortIdx: Int = 0,
    onSortChange: (Int) -> Unit = {}
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val sort = LikedSort.values()[sortIdx.coerceIn(0, LikedSort.values().size - 1)]
    val likedAlbums = remember(albums, likes.albumKeys, likes.albumTimes, sort) {
        val list = albums.filter { likes.isAlbumLiked(it) }
        when (sort) {
            LikedSort.ADDED -> list.sortedWith(
                compareByDescending<Album> { likes.albumTimes[it.path] ?: 0L }
                    .thenBy { it.name.lowercase() }
            )
            LikedSort.NAME -> list.sortedWith(nameComparator<Album> { it.name })
            LikedSort.RELEASE -> list.sortedWith(
                compareByDescending<Album> { it.releaseDate }.thenBy { it.name.lowercase() }
            )
            LikedSort.RECENT -> list.sortedWith(
                compareByDescending<Album> { it.addedAt }.thenBy { it.name.lowercase() }
            )
        }
    }
    val likedTracks = remember(albums, likes.trackKeys, likes.trackTimes, sort) {
        val list = ArrayList<LikedEntry>()
        for (a in albums) {
            a.tracks.forEachIndexed { i, t ->
                if (likes.isTrackLiked(a, t)) list.add(LikedEntry(a, i, t))
            }
        }
        when (sort) {
            LikedSort.ADDED -> list.sortedWith(
                compareByDescending<LikedEntry> { likes.trackTimes[likes.trackKey(it.album, it.track)] ?: 0L }
                    .thenBy { it.track.title.lowercase() }
            )
            LikedSort.NAME -> list.sortedWith(nameComparator<LikedEntry> { it.track.title })
            LikedSort.RELEASE -> list.sortedWith(
                compareByDescending<LikedEntry> { it.album.releaseDate }
                    .thenBy { it.album.name.lowercase() }.thenBy { it.index }
            )
            LikedSort.RECENT -> list.sortedWith(
                compareByDescending<LikedEntry> { it.album.addedAt }
                    .thenBy { it.album.name.lowercase() }.thenBy { it.index }
            )
        }
    }

    // ---- 선택 모드 상태 ----
    var selectMode by remember { mutableStateOf(false) }
    var selAlbums by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selTracks by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmOpen by remember { mutableStateOf(false) }

    val isEmpty = likedAlbums.isEmpty() && likedTracks.isEmpty()
    LaunchedEffect(isEmpty) {
        if (isEmpty) {
            selectMode = false
            selAlbums = emptySet()
            selTracks = emptySet()
            confirmOpen = false
        }
    }
    BackHandler(enabled = selectMode) {
        selectMode = false
        selAlbums = emptySet()
        selTracks = emptySet()
    }

    if (isEmpty) {
        PlaceholderTab(
            "아직 좋아요한 항목이 없습니다\n재생 화면의 하트 = 곡, 앨범 화면의 하트 = 앨범",
            modifier
        )
        return
    }

    val total = likedAlbums.size + likedTracks.size
    val selCount = selAlbums.size + selTracks.size
    val allSelected = total > 0 && selCount == total

    Column(modifier = modifier) {
        if (selectMode) {
            SelectionBar(
                count = selCount,
                allSelected = allSelected,
                onToggleAll = {
                    if (allSelected) {
                        selAlbums = emptySet()
                        selTracks = emptySet()
                    } else {
                        selAlbums = likedAlbums.map { it.path }.toSet()
                        selTracks = likedTracks.map { likes.trackKey(it.album, it.track) }.toSet()
                    }
                },
                onDelete = { confirmOpen = true },
                onCancel = {
                    selectMode = false
                    selAlbums = emptySet()
                    selTracks = emptySet()
                }
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SortButton(
                    currentLabel = sort.label,
                    options = LikedSort.values().map { it.label },
                    onSelect = { i ->
                        onSortChange(i)
                        scope.launch { state.scrollToItem(0) }   // 정렬을 바꾸면 맨 위부터
                    }
                )
                TextButton(
                    onClick = { selectMode = true },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text("선택", fontSize = 13.sp, color = colors.accent) }
            }
        }

        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(150.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (likedAlbums.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("앨범 ${likedAlbums.size}개", fontSize = 12.sp, color = colors.textSecondary)
                }
                items(likedAlbums, key = { "a:" + it.path }) { album ->
                    val sel = album.path in selAlbums
                    Column(
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (selectMode) selAlbums = selAlbums.toggled(album.path)
                                else onOpenAlbum(album)
                            },
                            onLongClick = {
                                if (!selectMode) {
                                    selectMode = true
                                    selAlbums = selAlbums + album.path
                                }
                            }
                        )
                    ) {
                        Box {
                            AlbumArt(
                                album,
                                Modifier.fillMaxWidth().aspectRatio(1f).alpha(if (sel) 0.5f else 1f)
                            )
                            if (selectMode) {
                                Checkbox(
                                    checked = sel,
                                    onCheckedChange = null,
                                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                )
                            }
                        }
                        Text(
                            album.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        Text(
                            album.artist, fontSize = 12.sp, color = colors.textSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (likedTracks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "곡 ${likedTracks.size}개", fontSize = 12.sp, color = colors.textSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(
                    likedTracks,
                    key = { "t:" + likes.trackKey(it.album, it.track) },
                    span = { GridItemSpan(maxLineSpan) }
                ) { e ->
                    val isCurrent = nowId == e.track.id.toString()
                    val tKey = likes.trackKey(e.album, e.track)
                    val sel = tKey in selTracks
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (selectMode) selTracks = selTracks.toggled(tKey)
                                    else onPlayTrack(e.album, e.index)
                                },
                                onLongClick = {
                                    if (!selectMode) {
                                        selectMode = true
                                        selTracks = selTracks + tKey
                                    }
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectMode) {
                            Checkbox(checked = sel, onCheckedChange = null)
                        }
                        Column(modifier = Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(
                                e.track.title,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurrent) colors.accent else colors.textPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                e.album.name, fontSize = 12.sp, color = colors.textSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!selectMode) {
                            IconButton(onClick = { likes.toggleTrack(e.album, e.track) }) {
                                Icon(
                                    Icons.Filled.Favorite,
                                    contentDescription = "좋아요 해제",
                                    tint = LikeColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmOpen) {
        val parts = ArrayList<String>()
        if (selAlbums.isNotEmpty()) parts.add("앨범 ${selAlbums.size}개")
        if (selTracks.isNotEmpty()) parts.add("곡 ${selTracks.size}개")
        ConfirmRemoveDialog(
            title = "좋아요 삭제",
            message = "선택한 ${parts.joinToString(", ")}를 좋아요 목록에서 지울까요?",
            confirmLabel = "삭제",
            onConfirm = {
                likes.removeAlbums(selAlbums)
                likes.removeTracks(selTracks)
                selAlbums = emptySet()
                selTracks = emptySet()
                selectMode = false
                confirmOpen = false
            },
            onDismiss = { confirmOpen = false }
        )
    }
}
