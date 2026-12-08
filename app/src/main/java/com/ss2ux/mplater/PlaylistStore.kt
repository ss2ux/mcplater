package com.ss2ux.mplater

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
