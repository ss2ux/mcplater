package com.ss2ux.mplater

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Track(val title: String, val artist: String)
data class AlbumItem(val path: String, val name: String, val artist: String, val tracks: List<Track>)

// 선택한 폴더 경로 ("primary:Music" -> "Music/")
fun basePathOf(uri: Uri): String {
    val id = DocumentsContract.getTreeDocumentId(uri)
    val p = id.substringAfter(':', "").trim('/')
    return if (p.isEmpty()) "" else "$p/"
}

// 시스템 음악 색인(MediaStore)에서 선택한 폴더 안의 곡만 읽어 폴더(앨범) 단위로 묶는다
fun loadAlbums(ctx: Context, basePath: String): List<AlbumItem> {
    val rel = MediaStore.Audio.Media.RELATIVE_PATH
    val projection = arrayOf(
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DISPLAY_NAME,
        rel
    )
    val esc = basePath.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    val groups = LinkedHashMap<String, MutableList<Track>>()

    ctx.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        projection,
        "$rel LIKE ? ESCAPE '\\'",
        arrayOf("$esc%"),
        "$rel ASC, ${MediaStore.Audio.Media.TRACK} ASC, ${MediaStore.Audio.Media.DISPLAY_NAME} ASC"
    )?.use { c ->
        val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val iPath = c.getColumnIndexOrThrow(rel)
        while (c.moveToNext()) {
            val path = c.getString(iPath) ?: continue
            val file = c.getString(iName) ?: ""
            var title = c.getString(iTitle)
            if (title.isNullOrBlank() || title == "<unknown>") title = file.substringBeforeLast('.')
            var artist = c.getString(iArtist) ?: ""
            if (artist == "<unknown>") artist = ""
            groups.getOrPut(path) { mutableListOf() }.add(Track(title, artist))
        }
    }

    return groups.map { (path, tracks) ->
        val folderName = path.trimEnd('/').substringAfterLast('/')
        val artist = tracks.map { it.artist }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""
        AlbumItem(path, folderName.ifEmpty { "(최상위)" }, artist, tracks)
    }.sortedBy { it.name.lowercase() }
}

class MainActivity : ComponentActivity() {
    private val refresh = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { App(this, refresh.value) }
            }
        }
    }

    // 앱으로 돌아올 때마다 목록을 다시 읽는다 (새로 넣은 음원 반영)
    override fun onResume() {
        super.onResume()
        refresh.value++
    }
}

@Composable
fun App(ctx: Context, refresh: Int) {
    val prefs = remember { ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    var treeUri by remember {
        mutableStateOf(prefs.getString("treeUri", null)?.let { Uri.parse(it) })
    }
    var albums by remember { mutableStateOf<List<AlbumItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<String>()) }

    val perm = if (Build.VERSION.SDK_INT >= 33)
        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(perm) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            prefs.edit().putString("treeUri", uri.toString()).apply()
            treeUri = uri
            expanded = emptySet()
        }
    }

    LaunchedEffect(treeUri, granted, refresh) {
        val uri = treeUri ?: return@LaunchedEffect
        if (!granted) return@LaunchedEffect
        loading = true
        albums = withContext(Dispatchers.IO) {
            try { loadAlbums(ctx, basePathOf(uri)) } catch (e: Exception) { emptyList() }
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("자막 플레이어", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { picker.launch(null) }) { Text("음악 폴더 선택") }
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                !granted -> "음악 파일 접근 권한을 허용해 주세요"
                treeUri == null -> "폴더를 선택해 주세요"
                loading -> "불러오는 중..."
                else -> "앨범 ${albums.size}개 (${albums.sumOf { it.tracks.size }}곡)"
            }
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(albums, key = { it.path }) { a ->
                val open = a.path in expanded
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { expanded = if (open) expanded - a.path else expanded + a.path }
                        .padding(vertical = 8.dp)
                ) {
                    Text(a.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOf(a.artist, "${a.tracks.size}곡").filter { it.isNotEmpty() }.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (open) {
                    a.tracks.forEachIndexed { i, t ->
                        Text(
                            "${i + 1}. ${t.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
