package com.ss2ux.mplater

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * 좋아요 저장소 (Room). 화면에서는 trackKeys / albumKeys 상태를 읽고,
 * 토글하면 화면 상태를 먼저 바꾼 뒤 DB에 저장한다.
 * 곡 키 = 폴더경로 + 파일이름, 앨범 키 = 폴더경로 (MediaStore _ID는 재스캔 시 바뀔 수 있어 쓰지 않음)
 */
class LikeStore(context: Context) {
    private val appCtx = context.applicationContext
    private val dao = AppDb.get(context).likeDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var trackKeys by mutableStateOf<Set<String>>(emptySet())
        private set
    var albumKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 화면이 만들어진 뒤(LaunchedEffect)에 호출. DB 읽기는 IO, 상태 변경은 메인에서 한다 */
    suspend fun load() {
        try {
            val t = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allTrackKeys().toSet() }
            val a = kotlinx.coroutines.withContext(Dispatchers.IO) { dao.allAlbumKeys().toSet() }
            trackKeys = trackKeys + t
            albumKeys = albumKeys + a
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
        trackKeys = if (adding) trackKeys + k else trackKeys - k
        scope.launch {
            try {
                if (adding) dao.insertTrack(LikedTrackEntity(k)) else dao.deleteTrack(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like2", e)
            }
        }
    }

    fun toggleAlbum(album: Album) {
        val k = album.path
        val adding = k !in albumKeys
        albumKeys = if (adding) albumKeys + k else albumKeys - k
        scope.launch {
            try {
                if (adding) dao.insertAlbum(LikedAlbumEntity(k)) else dao.deleteAlbum(k)
            } catch (e: Exception) {
                logStoreError(appCtx, "like3", e)
            }
        }
    }
}

private data class LikedEntry(val album: Album, val index: Int, val track: Track)

/** 좋아요 탭: 좋아요한 앨범(카드) + 좋아요한 곡(목록) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LikedTab(
    albums: List<Album>,
    likes: LikeStore,
    nowId: String?,
    onOpenAlbum: (Album) -> Unit,
    onPlayTrack: (Album, Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState()
) {
    val colors = LocalAppColors.current
    val likedAlbums = remember(albums, likes.albumKeys) {
        albums.filter { likes.isAlbumLiked(it) }
    }
    val likedTracks = remember(albums, likes.trackKeys) {
        val list = ArrayList<LikedEntry>()
        for (a in albums) {
            a.tracks.forEachIndexed { i, t ->
                if (likes.isTrackLiked(a, t)) list.add(LikedEntry(a, i, t))
            }
        }
        list
    }

    if (likedAlbums.isEmpty() && likedTracks.isEmpty()) {
        PlaceholderTab(
            "아직 좋아요한 항목이 없습니다\n재생 화면의 하트 = 곡, 앨범 화면의 하트 = 앨범",
            modifier
        )
        return
    }

    LazyVerticalGrid(
        state = state,
        columns = GridCells.Adaptive(150.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        if (likedAlbums.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("앨범 ${likedAlbums.size}개", fontSize = 12.sp, color = colors.textSecondary)
            }
            items(likedAlbums, key = { "a:" + it.path }) { album ->
                Column(modifier = Modifier.clickable { onOpenAlbum(album) }) {
                    AlbumArt(album, Modifier.fillMaxWidth().aspectRatio(1f))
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(e.album, e.index) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
