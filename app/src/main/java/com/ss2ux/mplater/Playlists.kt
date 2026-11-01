package com.ss2ux.mplater

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 담을 대상. track이 null이면 앨범(폴더) 통째로 */
data class AddTarget(val album: Album, val track: Track?)

/** 재생 목록에 들어갈 한 곡 (곡 + 그 곡이 속한 앨범) */
data class PlayEntry(val album: Album, val track: Track)

/** 플레이리스트의 한 줄. album/track이 null이면 파일이 사라진 항목, startIndex는 재생 목록에서 이 항목이 시작하는 위치 */
data class PlaylistRow(
    val item: PlaylistItemEntity,
    val album: Album?,
    val track: Track?,
    val startIndex: Int
)

class ResolvedPlaylist(val entries: List<PlayEntry>, val rows: List<PlaylistRow>)

/** 저장된 항목(키)을 실제 앨범/곡으로 풀어냄. 앨범 항목은 그 앨범의 모든 곡으로 펼쳐짐 */
fun resolvePlaylist(albums: List<Album>, items: List<PlaylistItemEntity>): ResolvedPlaylist {
    val byPath = HashMap<String, Album>()
    for (a in albums) byPath[a.path] = a
    val entries = ArrayList<PlayEntry>()
    val rows = ArrayList<PlaylistRow>()
    for (item in items) {
        if (item.kind == 1) {
            val album = byPath[item.itemKey]
            if (album == null) {
                rows.add(PlaylistRow(item, null, null, -1))
            } else {
                rows.add(PlaylistRow(item, album, null, entries.size))
                for (t in album.tracks) entries.add(PlayEntry(album, t))
            }
        } else {
            val key = item.itemKey
            val path = key.substring(0, key.lastIndexOf('/') + 1)
            val name = key.substring(path.length)
            val album = byPath[path]
            val track = album?.tracks?.firstOrNull { it.displayName == name }
            if (album == null || track == null) {
                rows.add(PlaylistRow(item, null, null, -1))
            } else {
                rows.add(PlaylistRow(item, album, track, entries.size))
                entries.add(PlayEntry(album, track))
            }
        }
    }
    return ResolvedPlaylist(entries, rows)
}

/**
 * 플레이리스트 저장소 (Room). 화면 상태를 먼저 바꾸고 DB에 저장함.
 * 곡 키 = 폴더경로 + 파일이름, 앨범 키 = 폴더경로 (좋아요와 같은 방식)
 */
class PlaylistStore(context: Context) {
    private val appCtx = context.applicationContext
    private val dao = PlaylistDb.get(context).dao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var playlists by mutableStateOf<List<PlaylistEntity>>(emptyList())
        private set
    var items by mutableStateOf<List<PlaylistItemEntity>>(emptyList())
        private set

    /** 화면이 만들어진 뒤(LaunchedEffect)에 호출. DB 읽기는 IO, 상태 변경은 메인에서 한다 */
    suspend fun load() {
        try {
            val p = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allPlaylists() }
            val i = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allItems() }
            playlists = (p + playlists).distinctBy { it.id }
            items = (i + items).distinctBy { Triple(it.playlistId, it.kind, it.itemKey) }
        } catch (e: Exception) {
            logStoreError(appCtx, "playlist-load", e)
        }
    }

    fun itemsOf(id: Long): List<PlaylistItemEntity> =
        items.filter { it.playlistId == id }
            .sortedWith(compareBy({ it.addedAt }, { it.itemKey }))

    fun create(name: String): Long {
        var id = System.currentTimeMillis()
        while (playlists.any { it.id == id }) id++
        val e = PlaylistEntity(id, name.trim().ifEmpty { "새 플레이리스트" }, id)
        playlists = playlists + e
        scope.launch {
            try {
                dao.insertPlaylist(e)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist2", ex)
            }
        }
        return id
    }

    fun rename(id: Long, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        playlists = playlists.map { if (it.id == id) it.copy(name = n) else it }
        scope.launch {
            try {
                dao.rename(id, n)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist3", ex)
            }
        }
    }

    fun delete(id: Long) {
        playlists = playlists.filter { it.id != id }
        items = items.filter { it.playlistId != id }
        scope.launch {
            try {
                dao.deleteItemsOf(id)
                dao.deletePlaylist(id)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist4", ex)
            }
        }
    }

    /** 이미 담겨 있으면 false */
    fun addTrack(playlistId: Long, album: Album, track: Track): Boolean =
        addItem(playlistId, 0, album.path + track.displayName)

    fun addAlbum(playlistId: Long, album: Album): Boolean =
        addItem(playlistId, 1, album.path)

    private fun addItem(playlistId: Long, kind: Int, key: String): Boolean {
        if (items.any { it.playlistId == playlistId && it.kind == kind && it.itemKey == key }) return false
        val e = PlaylistItemEntity(playlistId, kind, key, System.currentTimeMillis())
        items = items + e
        scope.launch {
            try {
                dao.insertItem(e)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist5", ex)
            }
        }
        return true
    }

    fun remove(item: PlaylistItemEntity) {
        items = items.filterNot { it == item }
        scope.launch {
            try {
                dao.deleteItem(item.playlistId, item.kind, item.itemKey)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist6", ex)
            }
        }
    }

    /** 플레이리스트 여러 개를 한 번에 삭제 (DB 항목만 삭제, 음악 파일은 건드리지 않음) */
    fun deleteMany(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val list = ids.toList()
        playlists = playlists.filter { it.id !in list }
        items = items.filter { it.playlistId !in list }
        scope.launch {
            try {
                for (id in list) {
                    dao.deleteItemsOf(id)
                    dao.deletePlaylist(id)
                }
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist-del-many", ex)
            }
        }
    }

    /** 플레이리스트 항목 여러 개를 한 번에 빼기 (DB 항목만 삭제, 음악 파일은 건드리지 않음) */
    fun removeMany(targets: List<PlaylistItemEntity>) {
        if (targets.isEmpty()) return
        val list = targets.toList()
        items = items.filterNot { it in list }
        scope.launch {
            try {
                for (t in list) dao.deleteItem(t.playlistId, t.kind, t.itemKey)
            } catch (ex: Exception) {
                logStoreError(appCtx, "playlist-remove-many", ex)
            }
        }
    }
}

// ------------------------------------------------------------------
// 화면
// ------------------------------------------------------------------

/** 대표 이미지: 담긴 첫 항목의 앨범아트 (비어 있으면 ♪ 바탕) */
@Composable
fun PlaylistArt(album: Album?, modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    if (album != null) {
        AlbumArt(album, modifier)
    } else {
        Box(
            modifier = modifier.clip(RoundedCornerShape(16.dp)).background(colors.placeholder),
            contentAlignment = Alignment.Center
        ) {
            Text("♪", fontSize = 28.sp, color = colors.textSecondary)
        }
    }
}

/** 플레이리스트의 대표 앨범: 내가 고른 앨범(담긴 앨범 중), 안 골랐으면 담긴 첫 항목의 앨범 */
@Composable
fun playlistCover(resolved: ResolvedPlaylist, id: Long): Album? {
    val covers = rememberCoverStore()
    val path = covers.pathOf("pl:$id")
    val chosen = if (path == null) null else resolved.rows.firstOrNull { it.album?.path == path }?.album
    return chosen ?: resolved.rows.firstOrNull { it.album != null }?.album
}

/** 플레이리스트 탭: 목록 화면 <-> 플레이리스트 상세 화면 (부드럽게 전환) */
@Composable
fun PlaylistTab(
    albums: List<Album>,
    store: PlaylistStore,
    nowId: String?,
    onPlay: (List<PlayEntry>, Int) -> Unit,
    modifier: Modifier = Modifier,
    homeState: LazyListState = rememberLazyListState(),     // 목록 화면 스크롤 위치
    detailState: LazyListState = rememberLazyListState()    // 상세 화면 스크롤 위치
) {
    var openedId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 다른 플레이리스트를 열거나 닫으면 상세 화면은 맨 위부터
    LaunchedEffect(openedId) { detailState.scrollToItem(0) }
    var createOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistEntity?>(null) }

    BackHandler(enabled = openedId != null) { openedId = null }

    Box(modifier = modifier) {
        Crossfade(
            targetState = openedId,
            animationSpec = tween(250),
            label = "playlistScreen"
        ) { id ->
            val pl = store.playlists.firstOrNull { it.id == id }
            if (pl == null) {
                PlaylistHome(
                    albums = albums,
                    store = store,
                    onOpen = { openedId = it },
                    onCreate = { createOpen = true },
                    onRename = { renameTarget = it },
                    onDelete = { deleteTarget = it },
                    state = homeState
                )
            } else {
                PlaylistDetail(
                    pl = pl,
                    albums = albums,
                    store = store,
                    nowId = nowId,
                    onPlay = onPlay,
                    onRename = { renameTarget = pl },
                    onDelete = { deleteTarget = pl },
                    state = detailState
                )
            }
        }
    }

    if (createOpen) {
        NameDialog(
            title = "새 플레이리스트",
            initial = "",
            confirmLabel = "만들기",
            onConfirm = { name ->
                createOpen = false
                openedId = store.create(name)
            },
            onDismiss = { createOpen = false }
        )
    }
    val rt = renameTarget
    if (rt != null) {
        NameDialog(
            title = "이름 변경",
            initial = rt.name,
            confirmLabel = "변경",
            onConfirm = { name ->
                store.rename(rt.id, name)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }
    val dt = deleteTarget
    if (dt != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("플레이리스트 삭제") },
            text = { Text("\"${dt.name}\"을(를) 삭제할까요?\n(음악 파일은 지워지지 않습니다)") },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(dt.id)
                    if (openedId == dt.id) openedId = null
                    deleteTarget = null
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("취소") }
            }
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text("이름") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

/** 위: 큰 정사각 카드 가로 나열 / 아래: 작은 썸네일 전체 목록 */
@Composable
private fun PlaylistHome(
    albums: List<Album>,
    store: PlaylistStore,
    onOpen: (Long) -> Unit,
    onCreate: () -> Unit,
    onRename: (PlaylistEntity) -> Unit,
    onDelete: (PlaylistEntity) -> Unit,
    state: LazyListState
) {
    val colors = LocalAppColors.current
    val list = remember(store.playlists) { store.playlists.sortedByDescending { it.createdAt } }

    // ---- 선택 모드 상태 ----
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmOpen by remember { mutableStateOf(false) }
    val allSelected = list.isNotEmpty() && selected.size == list.size
    BackHandler(enabled = selectMode) {
        selectMode = false
        selected = emptySet()
    }

    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        item {
            if (selectMode) {
                SelectionBar(
                    count = selected.size,
                    allSelected = allSelected,
                    onToggleAll = {
                        selected = if (allSelected) emptySet() else list.map { it.id }.toSet()
                    },
                    onDelete = { confirmOpen = true },
                    onCancel = {
                        selectMode = false
                        selected = emptySet()
                    }
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("플레이리스트 ${list.size}개", fontSize = 12.sp, color = colors.textSecondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (list.isNotEmpty()) {
                            TextButton(
                                onClick = { selectMode = true },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text("선택", fontSize = 13.sp, color = colors.accent) }
                        }
                        TextButton(onClick = onCreate) { Text("＋ 새로 만들기", fontSize = 13.sp) }
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "플레이리스트가 없습니다\n[새로 만들기]로 만든 뒤\n재생 화면의 ＋ 또는 앨범 화면의 ＋로 담아 보세요",
                        color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.id }) { pl ->
                        PlaylistCard(
                            pl = pl, albums = albums, store = store,
                            selectMode = selectMode,
                            selected = pl.id in selected,
                            onLongClick = {
                                if (!selectMode) {
                                    selectMode = true
                                    selected = selected + pl.id
                                }
                            },
                            onOpen = {
                                if (selectMode) selected = selected.toggled(pl.id) else onOpen(pl.id)
                            }
                        )
                    }
                }
            }
            item {
                Text(
                    "전체 목록", fontSize = 12.sp, color = colors.textSecondary,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)
                )
            }
            items(list, key = { "row" + it.id }) { pl ->
                PlaylistListRow(
                    pl = pl, albums = albums, store = store,
                    selectMode = selectMode,
                    selected = pl.id in selected,
                    onLongClick = {
                        if (!selectMode) {
                            selectMode = true
                            selected = selected + pl.id
                        }
                    },
                    onOpen = {
                        if (selectMode) selected = selected.toggled(pl.id) else onOpen(pl.id)
                    },
                    onRename = { onRename(pl) },
                    onDelete = { onDelete(pl) }
                )
            }
        }
    }

    if (confirmOpen) {
        ConfirmRemoveDialog(
            title = "플레이리스트 삭제",
            message = "선택한 플레이리스트 ${selected.size}개를 삭제할까요?",
            confirmLabel = "삭제",
            onConfirm = {
                store.deleteMany(selected)
                selected = emptySet()
                selectMode = false
                confirmOpen = false
            },
            onDismiss = { confirmOpen = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistCard(
    pl: PlaylistEntity,
    albums: List<Album>,
    store: PlaylistStore,
    selectMode: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onOpen: () -> Unit
) {
    val colors = LocalAppColors.current
    val resolved = remember(albums, store.items, pl.id) {
        resolvePlaylist(albums, store.itemsOf(pl.id))
    }
    val cover = playlistCover(resolved, pl.id)
    Column(
        modifier = Modifier.width(150.dp)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
    ) {
        Box {
            PlaylistArt(
                cover,
                Modifier.fillMaxWidth().aspectRatio(1f).alpha(if (selected) 0.5f else 1f)
            )
            if (selectMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                )
            }
        }
        Text(
            pl.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        Text("${resolved.entries.size}곡", fontSize = 12.sp, color = colors.textSecondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistListRow(
    pl: PlaylistEntity,
    albums: List<Album>,
    store: PlaylistStore,
    selectMode: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalAppColors.current
    val resolved = remember(albums, store.items, pl.id) {
        resolvePlaylist(albums, store.itemsOf(pl.id))
    }
    val cover = playlistCover(resolved, pl.id)
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectMode) {
            Checkbox(checked = selected, onCheckedChange = null)
        }
        PlaylistArt(cover, Modifier.size(56.dp))
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                pl.name, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text("${resolved.entries.size}곡", fontSize = 12.sp, color = colors.textSecondary)
        }
        if (!selectMode) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "메뉴", tint = colors.textSecondary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("이름 변경") },
                        onClick = {
                            menuOpen = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("삭제") },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

/** 플레이리스트 상세: 가운데 큰 대표 이미지 + 이름 + 전체/셔플 재생 + 항목 목록 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistDetail(
    pl: PlaylistEntity,
    albums: List<Album>,
    store: PlaylistStore,
    nowId: String?,
    onPlay: (List<PlayEntry>, Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    state: LazyListState
) {
    val colors = LocalAppColors.current
    val resolved = remember(albums, store.items, pl.id) {
        resolvePlaylist(albums, store.itemsOf(pl.id))
    }
    val cover = playlistCover(resolved, pl.id)
    var menuOpen by remember { mutableStateOf(false) }
    var coverDialog by remember { mutableStateOf(false) }
    val covers = rememberCoverStore()

    // ---- 선택 모드 상태 (항목 키 = "kind:itemKey") ----
    var selectMode by remember { mutableStateOf(false) }
    var selKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmOpen by remember { mutableStateOf(false) }
    val allSelected = resolved.rows.isNotEmpty() && selKeys.size == resolved.rows.size
    BackHandler(enabled = selectMode) {
        selectMode = false
        selKeys = emptySet()
    }

    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PlaylistArt(
                        cover,
                        Modifier.fillMaxWidth(0.62f).widthIn(max = 260.dp).aspectRatio(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            pl.name,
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
                            "${resolved.entries.size}곡 · 항목 ${resolved.rows.size}개",
                            fontSize = 12.sp, color = colors.textSecondary
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "메뉴", tint = colors.textPrimary)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("이름 변경") },
                                onClick = {
                                    menuOpen = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("대표 앨범아트 변경") },
                                onClick = {
                                    menuOpen = false
                                    coverDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("삭제") },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
                if (selectMode) {
                    SelectionBar(
                        count = selKeys.size,
                        allSelected = allSelected,
                        onToggleAll = {
                            selKeys = if (allSelected) emptySet()
                            else resolved.rows.map { "${it.item.kind}:${it.item.itemKey}" }.toSet()
                        },
                        onDelete = { confirmOpen = true },
                        onCancel = {
                            selectMode = false
                            selKeys = emptySet()
                        }
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            if (resolved.entries.isNotEmpty()) onPlay(resolved.entries, 0)
                        }) { Text("▶ 전체 재생", color = colors.accent) }
                        TextButton(onClick = {
                            if (resolved.entries.isNotEmpty()) onPlay(resolved.entries.shuffled(), 0)
                        }) { Text("셔플 재생", color = colors.accent) }
                        Spacer(modifier = Modifier.weight(1f))
                        if (resolved.rows.isNotEmpty()) {
                            TextButton(
                                onClick = { selectMode = true },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text("선택", fontSize = 13.sp, color = colors.accent) }
                        }
                    }
                }
            }
        }
        if (resolved.rows.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "비어 있습니다\n재생 화면의 ＋ 또는 앨범 화면의 ＋로 담아 보세요",
                        color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                }
            }
        }
        items(resolved.rows, key = { "${it.item.kind}:${it.item.itemKey}" }) { r ->
            val alb = r.album
            val trk = r.track
            val isCurrent = trk != null && trk.id.toString() == nowId
            val title = when {
                r.item.kind == 1 -> alb?.name ?: "(찾을 수 없는 앨범)"
                else -> trk?.title ?: "(찾을 수 없는 곡)"
            }
            val sub = when {
                alb == null -> "삭제되었거나 선택한 폴더 밖으로 옮겨진 항목"
                r.item.kind == 1 -> "앨범 · ${alb.tracks.size}곡"
                else -> alb.name
            }
            val rowKey = "${r.item.kind}:${r.item.itemKey}"
            val rowSelected = rowKey in selKeys
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        enabled = selectMode || r.startIndex >= 0,
                        onClick = {
                            if (selectMode) selKeys = selKeys.toggled(rowKey)
                            else onPlay(resolved.entries, r.startIndex)
                        },
                        onLongClick = {
                            if (!selectMode) {
                                selectMode = true
                                selKeys = selKeys + rowKey
                            }
                        }
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectMode) {
                    Checkbox(checked = rowSelected, onCheckedChange = null)
                }
                PlaylistArt(alb, Modifier.size(48.dp))
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        title,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) colors.accent else colors.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        sub, fontSize = 12.sp, color = colors.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (!selectMode) {
                    IconButton(onClick = { store.remove(r.item) }) {
                        Icon(Icons.Filled.Close, contentDescription = "목록에서 빼기", tint = colors.textSecondary)
                    }
                }
            }
        }
    }

    if (confirmOpen) {
        ConfirmRemoveDialog(
            title = "목록에서 빼기",
            message = "선택한 항목 ${selKeys.size}개를 \"${pl.name}\"에서 뺄까요?",
            confirmLabel = "빼기",
            onConfirm = {
                val targets = resolved.rows
                    .filter { "${it.item.kind}:${it.item.itemKey}" in selKeys }
                    .map { it.item }
                store.removeMany(targets)
                selKeys = emptySet()
                selectMode = false
                confirmOpen = false
            },
            onDismiss = { confirmOpen = false }
        )
    }

    if (coverDialog) {
        val key = "pl:${pl.id}"
        // 이 플레이리스트에 담긴 앨범들 (곡으로 담은 것은 그 곡의 앨범)
        val candidates = resolved.rows.mapNotNull { it.album }.distinctBy { it.path }
        CoverPickerDialog(
            title = "대표 앨범아트 선택",
            albums = candidates,
            currentPath = cover?.path,
            onPick = { a ->
                covers.set(key, a.path)
                coverDialog = false
            },
            onReset = {
                covers.clear(key)
                coverDialog = false
            },
            onDismiss = { coverDialog = false }
        )
    }
}

/** "플레이리스트에 담기" 창: 기존 플레이리스트를 고르거나 새로 만들어서 담음 */
@Composable
fun AddToPlaylistDialog(
    target: AddTarget,
    store: PlaylistStore,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val t = target.track

    fun addTo(id: Long) {
        val ok = if (t != null) store.addTrack(id, target.album, t) else store.addAlbum(id, target.album)
        Toast.makeText(
            context, if (ok) "플레이리스트에 담았습니다" else "이미 담겨 있습니다", Toast.LENGTH_SHORT
        ).show()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("플레이리스트에 담기") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (t != null) "곡: ${t.title}" else "앨범: ${target.album.name}",
                    fontSize = 12.sp, color = colors.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                if (creating) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        placeholder = { Text("새 플레이리스트 이름") }
                    )
                } else {
                    for (pl in store.playlists.sortedByDescending { it.createdAt }) {
                        Text(
                            pl.name,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { addTo(pl.id) }
                                .padding(vertical = 12.dp)
                        )
                    }
                    Text(
                        "＋ 새 플레이리스트",
                        color = colors.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { creating = true }
                            .padding(vertical = 12.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (creating) {
                TextButton(onClick = { addTo(store.create(name)) }) { Text("만들고 담기") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
