package com.ss2ux.mplater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TrackItem(val name: String, val folder: String, val hasSubtitle: Boolean)

val AUDIO_EXT = setOf("mp3", "flac", "m4a", "wav", "ogg", "aac", "opus")
val SUB_EXT = listOf("vtt", "srt", "lrc")

// 폴더 하나를 "한 번의 질문"으로 읽는다 (이름, 종류를 한꺼번에 받음)
fun scan(
    ctx: Context,
    treeUri: Uri,
    docId: String,
    path: String,
    out: MutableList<TrackItem>,
    onProgress: (Int) -> Unit
) {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
    val fileNames = ArrayList<String>()
    val dirs = ArrayList<Pair<String, String>>() // 이름, 문서ID
    val names = HashSet<String>()

    ctx.contentResolver.query(
        childrenUri,
        arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        ),
        null, null, null
    )?.use { c ->
        while (c.moveToNext()) {
            val id = c.getString(0) ?: continue
            val name = c.getString(1) ?: continue
            val mime = c.getString(2)
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                dirs += name to id
            } else {
                fileNames += name
                names += name.lowercase()
            }
        }
    }

    for (n in fileNames) {
        if (n.substringAfterLast('.', "").lowercase() in AUDIO_EXT) {
            val lower = n.lowercase()
            val base = lower.substringBeforeLast('.')
            // "곡.mp3.vtt" 와 "곡.vtt" 두 형식 모두 확인
            val has = SUB_EXT.any { e -> "$lower.$e" in names || "$base.$e" in names }
            out += TrackItem(n, path, has)
        }
    }
    onProgress(out.size)

    for ((n, id) in dirs) {
        scan(ctx, treeUri, id, if (path.isEmpty()) n else "$path/$n", out, onProgress)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { App(this) }
            }
        }
    }
}

@Composable
fun App(ctx: Context) {
    val prefs = remember { ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    var treeUri by remember {
        mutableStateOf(prefs.getString("treeUri", null)?.let { Uri.parse(it) })
    }
    var tracks by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(0) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            prefs.edit().putString("treeUri", uri.toString()).apply()
            treeUri = uri
        }
    }

    LaunchedEffect(treeUri) {
        val uri = treeUri ?: return@LaunchedEffect
        loading = true
        found = 0
        tracks = withContext(Dispatchers.IO) {
            val list = ArrayList<TrackItem>()
            try {
                scan(ctx, uri, DocumentsContract.getTreeDocumentId(uri), "", list) { found = it }
            } catch (e: Exception) {
            }
            list.sortedWith(compareBy({ it.folder }, { it.name }))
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
                treeUri == null -> "폴더를 선택해 주세요"
                loading -> "찾는 중... 지금까지 ${found}곡"
                else -> "음악 ${tracks.size}곡 (자막 있음 ${tracks.count { it.hasSubtitle }}곡)"
            }
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(tracks) { t ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        t.folder.ifEmpty { "(최상위)" } + if (t.hasSubtitle) "  ·  자막 O" else "",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
