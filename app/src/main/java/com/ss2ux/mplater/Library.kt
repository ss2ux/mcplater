package com.ss2ux.mplater

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size

data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val trackNo: Int,
    val durationMs: Long,
    val displayName: String   // 파일 이름 (예: 곡.mp3) - 자막 파일 찾기에 사용
)

data class Album(
    val path: String,           // MediaStore RELATIVE_PATH (폴더 단위 = 앨범)
    val name: String,
    val artist: String,         // 가장 많은 곡의 아티스트 (앨범 목록 표기용)
    val albumArtist: String,    // 앨범 아티스트 태그 (없으면 "")
    val genre: String,          // 장르 태그 (없으면 "")
    val artists: List<String>,  // 이 앨범 곡들에 등장하는 모든 아티스트
    val year: Int,              // 발매 연도 (모르면 0)
    val releaseDate: Int,       // 발매일 yyyyMMdd (월일을 모르면 20250000 처럼 0 으로 채움, 모르면 0). 발매 순 정렬에 쓴다
    val addedAt: Long,          // 가장 최근 추가된 곡의 추가 시각(초)
    val tracks: List<Track>
)

/** 아티스트(또는 앨범 아티스트) 한 명과 그 앨범들. albums는 최신 앨범이 맨 앞 */
data class ArtistGroup(val name: String, val albums: List<Album>)

enum class AlbumSort(val label: String) {
    RELEASE("발매 순"), NAME("이름 순"), ARTIST("아티스트 순"), RECENT("최근 추가 순")
}

enum class ArtistSort(val label: String) {
    RECENT("최근 추가 순"), NAME("이름 순"), RELEASE("발매 순")
}

object ArtCache {
    private val cache = LruCache<String, Bitmap>(60)
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) { cache.put(key, bmp) }
    fun remove(key: String) { cache.remove(key) }
}

/**
 * 앨범 하나의 앨범아트만 다시 읽게 하는 장치.
 * 태그 편집기로 아트를 바꿔도 앱이 캐시(메모리/디스크)를 쓰고 있어 옛 그림이 남는데,
 * 길게 눌러 "앨범아트 갱신"을 고르면 그 앨범의 캐시만 지우고 화면(목록/상세/플레이어)이 새로 읽음.
 */
object ArtRefresh {
    private val versions = androidx.compose.runtime.mutableStateMapOf<String, Int>()

    /** 화면에서 읽어 두면, 해당 앨범이 갱신될 때 자동으로 다시 그려짐 */
    fun versionOf(path: String?): Int = if (path == null) 0 else (versions[path] ?: 0)

    /** 백그라운드에서 호출 (디스크 파일 삭제). 끝나면 버전을 올려 화면이 다시 읽게 함 */
    suspend fun refresh(context: Context, album: Album) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ArtDiskCache.invalidate(context, album.tracks.map { it.id })
            ArtCache.remove(album.path)
        }
        versions[album.path] = (versions[album.path] ?: 0) + 1
    }

    /** 캐시 파일은 그대로 두고 화면만 다시 그리게 할 때 (추가 이미지 대표 변경 등) */
    fun forceBump(path: String) {
        versions[path] = (versions[path] ?: 0) + 1
    }
}

private class Row(
    val track: Track,
    val year: Int,
    val added: Long,
    val modified: Long,
    val albumArtist: String,
    val genre: String
)

private fun mostCommon(list: List<String>): String? =
    list.filter { it.isNotBlank() }
        .groupingBy { it }.eachCount()
        .maxByOrNull { it.value }?.key


/**
 * 폴더 아래 오디오의 (곡 수, 가장 최근 DATE_MODIFIED)만 조회한다 (태그 등은 읽지 않아 가벼움).
 * 앱으로 돌아왔을 때 "목록을 다시 읽어야 하는지" 판별하는 지문으로 쓴다.
 * 곡이 추가/삭제되거나 파일(태그)이 수정되면 값이 달라진다.
 */
fun mediaStoreFingerprint(context: Context, folder: String): Pair<Int, Long> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DATE_MODIFIED
    )
    val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
    val args = arrayOf("$folder%")
    var count = 0
    var maxMod = 0L
    context.contentResolver.query(collection, cols, selection, args, null)?.use { c ->
        val iMod = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
        while (c.moveToNext()) {
            count++
            val m = c.getLong(iMod)
            if (m > maxMod) maxMod = m
        }
    }
    return Pair(count, maxMod)
}

fun queryAlbums(context: Context, folder: String): List<Album> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    // ALBUM_ARTIST / GENRE 열은 Android 11(API 30)부터 있음
    val hasAlbumArtist = Build.VERSION.SDK_INT >= 30
    val hasGenre = Build.VERSION.SDK_INT >= 30
    val cols = mutableListOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.RELATIVE_PATH,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DATE_MODIFIED
    )
    if (hasAlbumArtist) cols.add(MediaStore.Audio.Media.ALBUM_ARTIST)
    if (hasGenre) cols.add(MediaStore.Audio.Media.GENRE)

    val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
    val args = arrayOf("$folder%")
    val groups = LinkedHashMap<String, MutableList<Row>>()
    context.contentResolver.query(collection, cols.toTypedArray(), selection, args, null)?.use { c ->
        val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
        val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val iPath = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
        val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val iMod = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
        val iAA = if (hasAlbumArtist) c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST) else -1
        val iGenre = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
        while (c.moveToNext()) {
            val id = c.getLong(iId)
            val path = c.getString(iPath) ?: continue
            val artist = c.getString(iArtist)?.takeIf { it != "<unknown>" } ?: ""
            val albumArtist = if (iAA >= 0) {
                c.getString(iAA)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: ""
            } else ""
            val genre = if (iGenre >= 0) {
                c.getString(iGenre)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: ""
            } else ""
            var year = c.getInt(iYear)
            if (year > 9999) year /= 10000   // 20180301 같은 형태 대비
            if (year < 0) year = 0
            val track = Track(
                id = id,
                uri = ContentUris.withAppendedId(collection, id),
                title = c.getString(iTitle) ?: "(제목 없음)",
                artist = artist,
                trackNo = c.getInt(iTrack),
                durationMs = c.getLong(iDur),
                displayName = c.getString(iName) ?: ""
            )
            groups.getOrPut(path) { mutableListOf() }
                .add(Row(track, year, c.getLong(iAdded), c.getLong(iMod), albumArtist, genre))
        }
    }
    // MediaStore 의 YEAR 는 연도만 있어서, 월/일은 태그(TDRC 등)에서 직접 읽는다 (곡 id+수정시각으로 저장해 두고 재사용)
    val dateReader = ReleaseDateReader(context)
    val result = groups.map { (path, rows) ->
        val sorted = rows.sortedWith(compareBy<Row>({ it.track.trackNo }, { it.track.title }))
        val tracks = sorted.map { it.track }
        val artist = mostCommon(tracks.map { it.artist }) ?: "알 수 없는 아티스트"
        // 앨범 아티스트는 태그에 있을 때만. 없으면 곡 아티스트로 채우지 않음 (앨범 아티스트 탭 혼동 방지)
        val albumArtist = mostCommon(rows.map { it.albumArtist }) ?: ""
        val genre = mostCommon(rows.map { it.genre }) ?: ""
        val artists = tracks.map { it.artist }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { listOf(artist) }
        // 앨범 발매일: 월/일까지 있는 곡을 찾을 때까지만 읽는다 (보통 첫 곡 하나). 못 찾으면 MediaStore 연도로 대신한다
        var releaseDate = 0
        for (r in sorted) {
            val d = dateReader.get(r.track.id, r.modified, r.track.uri)
            if (d > releaseDate) releaseDate = d
            if (d % 10000 != 0 && d % 100 != 0) break
        }
        val mediaYear = rows.maxOf { it.year }
        if (releaseDate == 0 && mediaYear > 0) releaseDate = mediaYear * 10000
        Album(
            path = path,
            name = path.trimEnd('/').substringAfterLast('/'),
            artist = artist,
            albumArtist = albumArtist,
            genre = genre,
            artists = artists,
            year = if (releaseDate > 0) releaseDate / 10000 else mediaYear,
            releaseDate = releaseDate,
            addedAt = rows.maxOf { it.added },
            tracks = tracks
        )
    }.sortedBy { it.name.lowercase() }
    dateReader.save()
    return result
}

// ---------------- 정렬 / 그룹 ----------------

fun sortAlbums(albums: List<Album>, sort: AlbumSort): List<Album> = when (sort) {
    AlbumSort.NAME -> albums.sortedWith(nameComparator<Album> { it.name })
    AlbumSort.RELEASE -> albums.sortedWith(
        compareByDescending<Album> { it.releaseDate }.thenBy { it.name.lowercase() }
    )
    AlbumSort.ARTIST -> albums.sortedWith(
        compareBy<Album> { it.artist.lowercase() }.thenBy { it.name.lowercase() }
    )
    AlbumSort.RECENT -> albums.sortedWith(
        compareByDescending<Album> { it.addedAt }.thenBy { it.name.lowercase() }
    )
}

/**
 * 태그 에디터와 같은 구분자 " · "(중점)로만 여러 이름을 나눈다.
 * 이름에 '/' 가 들어 있어도 한 이름으로 취급한다.
 */
fun splitNameList(s: String): List<String> {
    if (s.isBlank()) return emptyList()
    if (!s.contains('·')) return listOf(s.trim()).filter { it.isNotEmpty() }
    return s.split(Regex("\\s*·\\s*"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}

/**
 * byAlbumArtist = false: 곡 아티스트 기준 (한 앨범이 여러 아티스트 아래에 나올 수 있음)
 * byAlbumArtist = true : 앨범 아티스트 기준
 * splitAlbumArtists = true 면 "A · B" 를 A·B 각각에 앨범을 넣고,
 * false 면 가장 앞 이름 하나만 쓴다.
 */
fun groupArtists(
    albums: List<Album>,
    byAlbumArtist: Boolean,
    splitAlbumArtists: Boolean = true
): List<ArtistGroup> {
    val map = LinkedHashMap<String, MutableList<Album>>()
    for (a in albums) {
        val keys = if (byAlbumArtist) {
            val parts = splitNameList(a.albumArtist)
            when {
                // 앨범 아티스트 태그만 사용. 없으면 곡 아티스트로 대체하지 않음
                parts.isEmpty() -> listOf("앨범 아티스트 없음")
                splitAlbumArtists -> parts
                else -> listOf(parts.first())
            }
        } else a.artists
        for (k in keys) map.getOrPut(k) { mutableListOf() }.add(a)
    }
    return map.map { (name, list) ->
        ArtistGroup(
            name,
            list.sortedWith(
                compareByDescending<Album> { it.releaseDate }.thenByDescending { it.addedAt }
            )
        )
    }
}

/**
 * 실제 장르 태그(TCON / MediaStore GENRE) 기준 그룹.
 * 빈 장르는 "장르 없음"으로 묶는다. "A · B" 형태면 각각에 넣는다.
 */
fun groupGenres(
    albums: List<Album>,
    splitGenres: Boolean = true
): List<ArtistGroup> {
    val map = LinkedHashMap<String, MutableList<Album>>()
    for (a in albums) {
        val parts = splitNameList(a.genre)
        val keys = when {
            parts.isEmpty() -> listOf("장르 없음")
            splitGenres -> parts
            else -> listOf(parts.first())
        }
        for (k in keys) map.getOrPut(k) { mutableListOf() }.add(a)
    }
    return map.map { (name, list) ->
        ArtistGroup(
            name,
            list.sortedWith(
                compareByDescending<Album> { it.releaseDate }.thenByDescending { it.addedAt }
            )
        )
    }
}

fun sortArtists(groups: List<ArtistGroup>, sort: ArtistSort): List<ArtistGroup> = when (sort) {
    ArtistSort.RECENT -> groups.sortedWith(
        compareByDescending<ArtistGroup> { g -> g.albums.maxOf { it.addedAt } }
            .thenBy { it.name.lowercase() }
    )
    ArtistSort.NAME -> groups.sortedWith(nameComparator<ArtistGroup> { it.name })
    ArtistSort.RELEASE -> groups.sortedWith(
        compareByDescending<ArtistGroup> { g -> g.albums.maxOf { it.releaseDate } }
            .thenBy { it.name.lowercase() }
    )
}

// ---------------- 앨범아트 / 유틸 ----------------

fun loadArt(context: Context, album: Album): Bitmap? {
    ArtCache.get(album.path)?.let { return it }
    // 사용자가 지정한 대표 추가 이미지가 있으면 우선
    try {
        val extra = ExtraArtsStore.get(context).loadRepBitmap(album.path, 400)
        if (extra != null) {
            ArtCache.put(album.path, extra)
            return extra
        }
    } catch (_: Exception) { }
    for (t in album.tracks.take(3)) {
        try {
            val bmp = ArtDiskCache.thumb(context, t.id, t.uri, 400)
            if (bmp != null) {
                ArtCache.put(album.path, bmp)
                return bmp
            }
        } catch (e: Exception) {
            // 이 곡에는 내장 아트가 없음 -> 다음 곡 시도
        }
    }
    return null
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
