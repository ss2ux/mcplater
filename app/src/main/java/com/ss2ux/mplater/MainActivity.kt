package com.ss2ux.mplater

import android.Manifest
import android.content.ContentUris
import android.content.Context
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val trackNo: Int,
    val durationMs: Long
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
        MediaStore.Audio.Media.RELATIVE_PATH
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
                durationMs = c.getLong(iDur)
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
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var selectedPath by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableStateOf(0) }

    val permission = if (Build.VERSION.SDK_INT >= 33)
        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permTick++ }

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
                val rel = if (path.isEmpty()) "" else path.trimEnd('/') + "/"
                prefs.edit().putString("folder", rel).apply()
                folder = rel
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

        if (selected == null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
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
            LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
                items(selected.tracks, key = { it.id }) { t ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${t.trackNo % 1000}", color = Color.Gray,
                            modifier = Modifier.width(32.dp)
                        )
                        Text(
                            t.title, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(formatTime(t.durationMs), color = Color.Gray, fontSize = 12.sp)
                    }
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
