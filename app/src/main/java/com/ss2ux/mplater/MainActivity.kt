package com.ss2ux.mplater

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    val path: String,
    val name: String,
    val artist: String,
    val tracks: List<Track>
)

object ArtCache {
    private val cache = LruCache<String, Bitmap>(60)
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) { cache.put(key, bmp) }
}

fun queryAlbums(context: Context, folder: String): List<Album> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.RELATIVE_PATH,
        MediaStore.Audio.Media.DISPLAY_NAME
    )
    val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
    val args = arrayOf("$folder%")
    val groups = LinkedHashMap<String, MutableList<Track>>()
    context.contentResolver.query(collection, projection, selection, args, null)?.use { c ->
        val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
        val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val iPath = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
        val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        while (c.moveToNext()) {
            val id = c.getLong(iId)
            val path = c.getString(iPath) ?: continue
            val artist = c.getString(iArtist)?.takeIf { it != "<unknown>" } ?: ""
            val track = Track(
                id = id,
                uri = ContentUris.withAppendedId(collection, id),
                title = c.getString(iTitle) ?: "(제목 없음)",
                artist = artist,
                trackNo = c.getInt(iTrack),
                durationMs = c.getLong(iDur),
                displayName = c.getString(iName) ?: ""
            )
            groups.getOrPut(path) { mutableListOf() }.add(track)
        }
    }
    return groups.map { (path, list) ->
        val sorted = list.sortedWith(compareBy<Track> { it.trackNo }.thenBy { it.title })
        val artist = sorted.map { it.artist }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "알 수 없는 아티스트"
        Album(
            path = path,
            name = path.trimEnd('/').substringAfterLast('/'),
            artist = artist,
            tracks = sorted
        )
    }.sortedBy { it.name.lowercase() }
}

fun loadArt(context: Context, album: Album): Bitmap? {
    ArtCache.get(album.path)?.let { return it }
    for (t in album.tracks.take(3)) {
        try {
            val bmp = context.contentResolver.loadThumbnail(t.uri, Size(400, 400), null)
            ArtCache.put(album.path, bmp)
            return bmp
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

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 앱이 죽으면 오류 내용을 저장해 두었다가 다음 실행 때 화면에 보여줌
        val crashPrefs = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                crashPrefs.edit()
                    .putString("lastCrash", android.util.Log.getStackTraceString(e).take(3500))
                    .commit()
            } catch (ignored: Throwable) {
            }
            oldHandler?.uncaughtException(t, e)
        }
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppScreen(resumeTick)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}

@Composable
fun AppScreen(resumeTick: Int) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    var folder by remember { mutableStateOf(prefs.getString("folder", null)) }
    var treeUri by remember { mutableStateOf(prefs.getString("treeUri", null)) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var selectedPath by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableStateOf(0) }
    var lastCrash by remember { mutableStateOf(prefs.getString("lastCrash", null)) }

    // ---- 재생 상태 ----
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var nowTitle by remember { mutableStateOf<String?>(null) }
    var nowArtist by remember { mutableStateOf("") }
    var nowId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }

    // ---- 자막 상태 (3-1: 확인용) ----
    var subtitle by remember { mutableStateOf<SubtitleResult?>(null) }
    var subtitleStatus by remember { mutableStateOf("") }
    var positionMs by remember { mutableStateOf(0L) }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                nowTitle = player.mediaMetadata.title?.toString()
                nowArtist = player.mediaMetadata.artist?.toString() ?: ""
                nowId = player.currentMediaItem?.mediaId
                isPlaying = player.isPlaying
            }
        }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                c.addListener(listener)
                controller = c
                nowTitle = c.mediaMetadata.title?.toString()
                nowArtist = c.mediaMetadata.artist?.toString() ?: ""
                nowId = c.currentMediaItem?.mediaId
                isPlaying = c.isPlaying
            } catch (e: Exception) {
                Toast.makeText(context, "재생 서비스 연결 실패: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            controller?.removeListener(listener)
            MediaController.releaseFuture(future)
            controller = null
        }
    }

    fun playAlbum(album: Album, index: Int) {
        val c = controller ?: return
        val items = album.tracks.map { t ->
            MediaItem.Builder()
                .setMediaId(t.id.toString())
                .setUri(t.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(t.title)
                        .setArtist(t.artist.ifBlank { album.artist })
                        .setAlbumTitle(album.name)
                        .build()
                )
                .build()
        }
        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    // ---- 권한 ----
    val permission = if (Build.VERSION.SDK_INT >= 33)
        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permTick++ }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val volume = docId.substringBefore(':')
            val path = docId.substringAfter(':', "")
            if (volume != "primary") {
                Toast.makeText(context, "내부 저장소의 폴더만 지원합니다", Toast.LENGTH_LONG).show()
            } else {
                // 자막 파일을 읽을 수 있도록 폴더 접근 권한을 영구 저장
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    Toast.makeText(context, "폴더 권한 저장 실패: ${e.message}", Toast.LENGTH_LONG).show()
                }
                val rel = if (path.isEmpty()) "" else path.trimEnd('/') + "/"
                prefs.edit()
                    .putString("folder", rel)
                    .putString("treeUri", uri.toString())
                    .apply()
                folder = rel
                treeUri = uri.toString()
                selectedPath = null
            }
        }
    }

    LaunchedEffect(folder, resumeTick, permTick) {
        val f = folder
        if (f == null) return@LaunchedEffect
        val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permLauncher.launch(permission)
            return@LaunchedEffect
        }
        albums = withContext(Dispatchers.IO) { queryAlbums(context, f) }
    }

    // ---- 현재 곡이 바뀌면 자막 파일 찾아서 읽기 ----
    val albumsReady = albums.isNotEmpty()
    LaunchedEffect(nowId, treeUri, albumsReady) {
        subtitle = null
        positionMs = 0L
        val id = nowId
        if (id == null) {
            subtitleStatus = ""
            return@LaunchedEffect
        }
        val album = albums.firstOrNull { a -> a.tracks.any { it.id.toString() == id } }
        val track = album?.tracks?.firstOrNull { it.id.toString() == id }
        if (album == null || track == null) {
            subtitleStatus = "곡 정보를 찾는 중..."
            return@LaunchedEffect
        }
        val tu = treeUri
        if (tu == null) {
            subtitleStatus = "자막을 읽으려면 [폴더 선택]을 한 번 다시 해 주세요"
            return@LaunchedEffect
        }
        subtitleStatus = "자막 찾는 중..."
        val r = withContext(Dispatchers.IO) {
            loadSubtitle(context, Uri.parse(tu), album.path, track.displayName)
        }
        subtitle = r
        subtitleStatus = when {
            r.error != null -> "자막 읽기 오류: ${r.error}"
            r.fileName == null -> "자막 없음 (${track.displayName})"
            r.cues.isEmpty() -> "자막 파일 ${r.fileName} 은 찾았지만 0줄 (형식 확인 필요)"
            else -> "자막 O: ${r.fileName} · ${r.cues.size}줄"
        }
    }

    // ---- 재생 위치 읽기 (200ms마다) ----
    LaunchedEffect(subtitle, controller) {
        val c = controller ?: return@LaunchedEffect
        val cues = subtitle?.cues
        if (cues.isNullOrEmpty()) return@LaunchedEffect
        while (true) {
            positionMs = c.currentPosition
            delay(200)
        }
    }

    val selected = albums.firstOrNull { it.path == selectedPath }
    BackHandler(enabled = selected != null) { selectedPath = null }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("자막 플레이어", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Button(onClick = { folderLauncher.launch(null) }) { Text("폴더 선택") }
        }
        Text(
            text = when {
                folder == null -> "먼저 음악 폴더를 선택해 주세요"
                else -> "폴더: ${folder!!.ifEmpty { "(전체)" }} · 앨범 ${albums.size}개"
            },
            fontSize = 12.sp,
            color = Color.Gray,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        val crash = lastCrash
        if (crash != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFFFEBEE),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("직전 강제종료 로그 (길게 눌러 복사)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    SelectionContainer {
                        Text(crash.take(1500), fontSize = 10.sp)
                    }
                    TextButton(onClick = {
                        prefs.edit().remove("lastCrash").apply()
                        lastCrash = null
                    }) { Text("닫기") }
                }
            }
        }

        if (selected == null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                items(albums, key = { it.path }) { album ->
                    Column(modifier = Modifier.clickable { selectedPath = album.path }) {
                        AlbumArt(album, Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(
                            album.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        Text(
                            album.artist, fontSize = 12.sp, color = Color.Gray,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(selected, Modifier.width(110.dp).aspectRatio(1f))
                Column(modifier = Modifier.padding(start = 16.dp)) {
                    Text(selected.name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(selected.artist, color = Color.Gray)
                    Text("${selected.tracks.size}곡", color = Color.Gray, fontSize = 12.sp)
                }
            }
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp)) {
                items(selected.tracks.size) { index ->
                    val t = selected.tracks[index]
                    val isCurrent = nowId == t.id.toString()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playAlbum(selected, index) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${t.trackNo % 1000}", color = Color.Gray,
                            modifier = Modifier.width(32.dp)
                        )
                        Text(
                            t.title, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) Color(0xFF1565C0) else Color.Unspecified
                        )
                        Text(formatTime(t.durationMs), color = Color.Gray, fontSize = 12.sp)
                    }
                }
            }
        }

        // ---- 자막 확인용 임시 패널 (3-2에서 재생 화면으로 대체) ----
        if (nowTitle != null) {
            val cues = subtitle?.cues ?: emptyList()
            val idx = if (cues.isEmpty()) -1 else findCueIndex(cues, positionMs)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFF5F5F5),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(subtitleStatus, fontSize = 11.sp, color = Color.Gray)
                    if (idx >= 0) {
                        for (i in (idx - 1)..(idx + 2)) {
                            val cue = cues.getOrNull(i) ?: continue
                            Text(
                                cue.text,
                                fontSize = if (i == idx) 16.sp else 13.sp,
                                fontWeight = if (i == idx) FontWeight.Bold else FontWeight.Normal,
                                color = if (i == idx) Color(0xFF1565C0) else Color.Gray,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    } else if (cues.isNotEmpty()) {
                        Text("(첫 자막 전)", fontSize = 13.sp, color = Color.Gray)
                    }
                }
            }
        }

        // ---- 미니 플레이어 ----
        if (nowTitle != null) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFFEDEDED),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            nowTitle ?: "", fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            nowArtist, fontSize = 12.sp, color = Color.Gray,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { controller?.seekToPreviousMediaItem() }) { Text("⏮") }
                    TextButton(onClick = {
                        val c = controller ?: return@TextButton
                        if (c.isPlaying) c.pause() else c.play()
                    }) { Text(if (isPlaying) "⏸" else "▶") }
                    TextButton(onClick = { controller?.seekToNextMediaItem() }) { Text("⏭") }
                }
            }
        }
    }
}

@Composable
fun AlbumArt(album: Album, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(ArtCache.get(album.path), album.path) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { loadArt(context, album) }
        }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFFDDDDDD)),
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
            Text("♪", fontSize = 36.sp, color = Color.Gray)
        }
    }
}
