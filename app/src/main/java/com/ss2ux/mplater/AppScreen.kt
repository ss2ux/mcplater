package com.ss2ux.mplater

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AppScreen(
    themeIdx: Int,
    onTheme: (Int) -> Unit,
    pendingOpenUri: android.net.Uri? = null,
    onPendingOpenConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    val focusManager = LocalFocusManager.current
    val prefs = remember { context.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    val likes = remember { LikeStore(context) }
    val playlists = remember { PlaylistStore(context) }
    LaunchedEffect(Unit) {
        likes.load()
        playlists.load()
    }
    var addTarget by remember { mutableStateOf<AddTarget?>(null) }
    var folder by remember { mutableStateOf(prefs.getString("folder", null)) }
    var treeUri by remember { mutableStateOf(prefs.getString("treeUri", null)) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    /** MediaStore 요약 (곡 수, max DATE_MODIFIED). 복귀 시 변경 여부 판별용 */
    var lastFingerprint by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var permTick by remember { mutableStateOf(0) }
    var lastCrash by remember { mutableStateOf(prefs.getString("lastCrash", null)) }
    var showSettings by remember { mutableStateOf(false) }
    var orderDialog by remember { mutableStateOf(false) }
    var statusDialog by remember { mutableStateOf(false) }
    // 취침 예약: 0=끔, 10~60분. deadlineMs=0 이면 비활성
    var sleepMinutes by remember { mutableStateOf(0) }
    var sleepDeadlineMs by remember { mutableStateOf(0L) }
    var sleepRemainingMs by remember { mutableStateOf(0L) }

    // ---- 목록 스크롤 위치 (상세 화면에 들어갔다 나와도 유지) ----
    val albumGridState = rememberLazyGridState()
    val artistGridState = rememberLazyGridState()
    val genreGridState = rememberLazyGridState()
    val likedGridState = rememberLazyGridState()
    val searchGridState = rememberLazyGridState()          // 검색 결과
    val groupGridState = rememberLazyGridState()           // 아티스트/장르 안의 앨범 목록
    val playlistHomeState = rememberLazyListState()        // 플레이리스트 목록
    val playlistDetailState = rememberLazyListState()      // 플레이리스트 상세
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }

    // ---- 화면 상태 ----
    // 탭 번호는 고정 (0좋아요 1앨범 2아티스트 3장르 4플레이리스트 5앨범아티스트), 화면에 보이는 순서만 tabOrder로 바뀜
    var tabOrder by remember { mutableStateOf(loadTabOrder(prefs)) }
    var tab by rememberSaveable { mutableStateOf(1) }     // SEARCH_TAB(99)이면 검색 화면
    var lastTab by rememberSaveable { mutableStateOf(1) } // 검색을 닫으면 돌아갈 탭
    var query by rememberSaveable { mutableStateOf("") }
    var selectedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    // 검색어가 바뀌거나 다른 아티스트/장르를 열면 맨 위부터 (상세 화면에 갔다 오면 위치 유지)
    LaunchedEffect(query) { searchGridState.scrollToItem(0) }
    LaunchedEffect(selectedArtist, tab) { groupGridState.scrollToItem(0) }

    // ---- 정렬 상태 (선택값은 저장해 두었다가 다음 실행에도 유지) ----
    var albumSortIdx by remember {
        mutableStateOf(prefs.getInt("albumSort", 1).coerceIn(0, AlbumSort.values().size - 1))
    }
    var artistSortIdx by remember {
        mutableStateOf(prefs.getInt("artistSort", 1).coerceIn(0, ArtistSort.values().size - 1))
    }
    var likedSortIdx by remember {
        mutableStateOf(prefs.getInt("likedSort", 0).coerceIn(0, LikedSort.values().size - 1))
    }
    var albumArtistSortIdx by remember {
        mutableStateOf(prefs.getInt("albumArtistSort", 1).coerceIn(0, ArtistSort.values().size - 1))
    }
    // 앨범 아티스트 / 장르: "A · B" 를 각각 표시 (기본 켜짐)
    var splitAlbumArtists by remember {
        mutableStateOf(prefsSplitAlbumArtists(prefs))
    }
    var genreSortIdx by remember {
        mutableStateOf(prefs.getInt("genreSort", 1).coerceIn(0, ArtistSort.values().size - 1))
    }

    // ---- 재생 상태 ----
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var nowTitle by remember { mutableStateOf<String?>(null) }
    var nowArtist by remember { mutableStateOf("") }
    var nowId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }

    // ---- 자막 상태 ----
    var subtitle by remember { mutableStateOf<SubtitleResult?>(null) }
    var subtitleStatus by remember { mutableStateOf("") }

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

    // 곡 목록(앨범이 섞여 있어도 됨)을 재생 목록으로 넣고 index번째부터 재생
    fun playEntries(entries: List<PlayEntry>, index: Int) {
        val c = controller ?: return
        if (entries.isEmpty()) return
        val items = entries.map { e ->
            MediaItem.Builder()
                .setMediaId(e.track.id.toString())
                .setUri(e.track.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(e.track.title)
                        .setArtist(e.track.artist.ifBlank { e.album.artist })
                        .setAlbumTitle(e.album.name)
                        .build()
                )
                .build()
        }
        c.setMediaItems(items, index.coerceIn(0, items.size - 1), 0L)
        c.prepare()
        c.play()
    }

    fun playAlbum(album: Album, index: Int) {
        playEntries(album.tracks.map { t -> PlayEntry(album, t) }, index)
    }

    /** 파일 앱에서 연 음원을 재생. MediaStore에 있으면 그 트랙으로, 없으면 Uri 직접 재생 */
    fun playExternalUri(uri: Uri) {
        val c = controller ?: return
        val ctx = context
        // MediaStore 에서 동일 Uri / id 검색
        var mediaId: String? = null
        var title = "외부 파일"
        var artist = ""
        try {
            val idStr = uri.lastPathSegment
            if (uri.authority?.contains("media") == true && idStr != null && idStr.all { it.isDigit() }) {
                mediaId = idStr
                ctx.contentResolver.query(
                    uri,
                    arrayOf(
                        MediaStore.Audio.Media.TITLE,
                        MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.DISPLAY_NAME
                    ),
                    null, null, null
                )?.use { cur ->
                    if (cur.moveToFirst()) {
                        title = cur.getString(0)?.takeIf { it.isNotBlank() }
                            ?: cur.getString(2)?.substringBeforeLast('.') ?: title
                        artist = cur.getString(1) ?: ""
                    }
                }
            } else {
                // content Uri 로 MediaStore 조회 시도
                ctx.contentResolver.query(
                    uri,
                    arrayOf(
                        MediaStore.Audio.Media._ID,
                        MediaStore.Audio.Media.TITLE,
                        MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.DISPLAY_NAME
                    ),
                    null, null, null
                )?.use { cur ->
                    if (cur.moveToFirst()) {
                        mediaId = cur.getLong(0).toString()
                        title = cur.getString(1)?.takeIf { it.isNotBlank() }
                            ?: cur.getString(3)?.substringBeforeLast('.') ?: title
                        artist = cur.getString(2) ?: ""
                    }
                }
            }
        } catch (_: Exception) {
        }
        if (mediaId == null) {
            // 라이브러리에 없는 파일: Uri 로 직접 재생
            mediaId = "ext:" + uri.toString().hashCode()
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
            if (!name.isNullOrBlank()) title = name
        }
        val item = MediaItem.Builder()
            .setMediaId(mediaId!!)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .build()
            )
            .build()
        c.setMediaItems(listOf(item), 0, 0L)
        c.prepare()
        c.play()
        showPlayer = true
    }

    // 파일 앱에서 연 Uri 처리
    LaunchedEffect(pendingOpenUri, controller) {
        val uri = pendingOpenUri
        if (uri != null && controller != null) {
            playExternalUri(uri)
            onPendingOpenConsumed()
        }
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
                // (읽기 + 쓰기: 자막 수정 저장에 필요. 쓰기가 안 되면 읽기만이라도 저장)
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (e2: Exception) {
                        Toast.makeText(context, "폴더 권한 저장 실패: ${e2.message}", Toast.LENGTH_LONG).show()
                    }
                }
                val rel = if (path.isEmpty()) "" else path.trimEnd('/') + "/"
                prefs.edit()
                    .putString("folder", rel)
                    .putString("treeUri", uri.toString())
                    .apply()
                folder = rel
                treeUri = uri.toString()
                selectedPath = null
                selectedArtist = null
            }
        }
    }

    LaunchedEffect(folder, permTick) {
        val f = folder
        if (f == null) return@LaunchedEffect
        val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permLauncher.launch(permission)
            return@LaunchedEffect
        }
        lastFingerprint = null   // 다른 폴더의 지문과 비교되지 않도록 로드가 끝날 때까지 비워 둠
        // 지문을 먼저 찍고 목록을 읽는다: 읽는 도중 변경이 생기면 다음 복귀 때 지문이 달라져 다시 읽게 됨
        val fp = withContext(Dispatchers.IO) { mediaStoreFingerprint(context, f) }
        albums = withContext(Dispatchers.IO) { queryAlbums(context, f) }
        lastFingerprint = fp
    }

    // ---- MediaStore 변경 자동 감지 ----
    // tageditor로 태그를 저장하거나(저장 후 MediaStore 갱신을 요청함), 새 파일이 등록되면 안드로이드가
    // 알려 준다. 그때만(여러 번 연달아 오면 0.4초 모아서 한 번) 목록을 다시 읽는다.
    // 앱이 화면에 없을 때는 compose가 멈춰 있어서, 돌아온 뒤에 한 번만 다시 읽게 된다.
    var mediaTick by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val handler = Handler(Looper.getMainLooper())
        val fire = Runnable { mediaTick++ }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(fire)
                handler.postDelayed(fire, 400)
            }
        }
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer
        )
        onDispose {
            handler.removeCallbacks(fire)
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
    LaunchedEffect(mediaTick) {
        val f = folder
        if (mediaTick == 0 || f == null) return@LaunchedEffect   // 처음 한 번은 위의 효과가 읽음
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        // fingerprint 동기화 (다음 복귀 시 불필요한 전체 조회 방지). 지문 먼저, 목록 나중
        val fp = withContext(Dispatchers.IO) { mediaStoreFingerprint(context, f) }
        albums = withContext(Dispatchers.IO) { queryAlbums(context, f) }
        lastFingerprint = fp
    }

    // ---- 복귀 시 가벼운 변경 여부만 확인 ----
    // 전체 queryAlbums 대신 count+max(DATE_MODIFIED)만 보고, 다를 때만 목록을 다시 읽는다.
    // ContentObserver가 백그라운드에서 놓친 변경(다른 앱이 MediaStore만 갱신한 경우 등)을 보완한다.
    // 자막은 메모장·자막다듬기 등 외부에서 고친 뒤 돌아왔을 때 현재 곡만 다시 읽어,
    // 다른 트랙을 갔다 오지 않아도 새 내용이 보이게 한다 (내용이 같으면 화면 상태는 그대로).
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect

        // 앨범 목록: 지문이 있을 때만 비교. 바뀌었으면 다시 읽기
        val f = folder
        val last = lastFingerprint
        if (f != null && last != null &&
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        ) {
            val fp = withContext(Dispatchers.IO) { mediaStoreFingerprint(context, f) }
            if (fp != last) {
                albums = withContext(Dispatchers.IO) { queryAlbums(context, f) }
                lastFingerprint = fp
            }
        }

        // 현재 곡 자막 다시 읽기 (외부 편집 반영). "찾는 중" 문구는 내지 않음
        val id = nowId
        val tu = treeUri
        if (id != null && tu != null) {
            val album = albums.firstOrNull { a -> a.tracks.any { it.id.toString() == id } }
            val track = album?.tracks?.firstOrNull { it.id.toString() == id }
            if (album != null && track != null) {
                val prev = subtitle
                val r = withContext(Dispatchers.IO) {
                    loadSubtitle(context, Uri.parse(tu), album.path, track.displayName)
                }
                val changed = prev == null ||
                    prev.fileName != r.fileName ||
                    prev.error != r.error ||
                    prev.docId != r.docId ||
                    prev.cues != r.cues
                if (changed) {
                    subtitle = r
                    subtitleStatus = when {
                        r.error != null -> "자막 읽기 오류: ${r.error}"
                        r.fileName == null -> "자막 없음 (${track.displayName})"
                        r.cues.isEmpty() -> "자막 파일 ${r.fileName} 은 찾았지만 0줄 (형식 확인 필요)"
                        !cuesAreTimed(r.cues) -> "대본 O: ${r.fileName} · ${r.cues.size}줄 (시간 없음 · 스크롤/시간 찍기)"
                        else -> "자막 O: ${r.fileName} · ${r.cues.size}줄"
                    }
                }
            }
        }
    }

    // ---- 현재 곡이 바뀌면 자막 파일 찾아서 읽기 ----
    val albumsReady = albums.isNotEmpty()
    LaunchedEffect(nowId, treeUri, albumsReady) {
        subtitle = null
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
            !cuesAreTimed(r.cues) -> "대본 O: ${r.fileName} · ${r.cues.size}줄 (시간 없음 · 스크롤/시간 찍기)"
            else -> "자막 O: ${r.fileName} · ${r.cues.size}줄"
        }
    }

    // 지금 재생 중인 앨범/곡 (재생 화면용)
    val nowAlbum = remember(nowId, albums) {
        albums.firstOrNull { a -> a.tracks.any { it.id.toString() == nowId } }
    }
    val nowTrack = remember(nowId, nowAlbum) {
        nowAlbum?.tracks?.firstOrNull { it.id.toString() == nowId }
    }
    // 지금 재생 중인 곡이 좋아요 상태인지 (좋아요 상태가 바뀌면 자동으로 다시 계산됨)
    val nowLiked = nowAlbum != null && nowTrack != null && likes.isTrackLiked(nowAlbum, nowTrack)

    // ---- 정렬된 목록 ----
    val sortedAlbums = remember(albums, albumSortIdx) {
        sortAlbums(albums, AlbumSort.values()[albumSortIdx])
    }
    val artistGroups = remember(albums, artistSortIdx) {
        sortArtists(groupArtists(albums, false), ArtistSort.values()[artistSortIdx])
    }
    val albumArtistGroups = remember(albums, albumArtistSortIdx, splitAlbumArtists) {
        sortArtists(
            groupArtists(albums, byAlbumArtist = true, splitAlbumArtists = splitAlbumArtists),
            ArtistSort.values()[albumArtistSortIdx]
        )
    }
    val genreGroups = remember(albums, genreSortIdx, splitAlbumArtists) {
        sortArtists(
            groupGenres(albums, splitGenres = splitAlbumArtists),
            ArtistSort.values()[genreSortIdx]
        )
    }

    // 선택한 폴더에서 목록에 없는 새 음악 파일을 찾아 안드로이드에 스캔을 요청하고 목록을 다시 읽음
    fun startRescan() {
        val tu = treeUri
        val f = folder
        if (tu == null || f == null) {
            Toast.makeText(context, "먼저 음악 폴더를 선택해 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        if (scanning) return
        scanning = true
        Toast.makeText(context, "새 음악을 찾는 중...", Toast.LENGTH_SHORT).show()
        scope.launch {
            val before = albums.sumOf { it.tracks.size }
            val known = HashSet<String>()
            for (a in albums) for (t in a.tracks) known.add(a.path + t.displayName)
            val r = withContext(Dispatchers.IO) { scanNewAudio(context, f, tu, known) }
            val fp = withContext(Dispatchers.IO) { mediaStoreFingerprint(context, f) }
            val fresh = withContext(Dispatchers.IO) { queryAlbums(context, f) }
            albums = fresh
            lastFingerprint = fp
            scanning = false
            val added = fresh.sumOf { it.tracks.size } - before
            val msg = when {
                r.error != null -> "새 음악 찾기 오류: ${r.error}"
                r.candidates == 0 -> "새로 찾을 음악 파일이 없습니다"
                added > 0 -> "새 곡 ${added}개를 찾았습니다"
                else -> "파일 ${r.candidates}개를 확인했지만 목록에 추가되지 않았습니다"
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    // 뒤로가기: 앨범 상세 -> (아티스트의 앨범 목록 ->) 탭 목록
    BackHandler(enabled = showSettings && !showPlayer) {
        showSettings = false
    }
    BackHandler(enabled = (selectedPath != null || selectedArtist != null) && !showPlayer && !showSettings) {
        if (selectedPath != null) selectedPath = null else selectedArtist = null
    }
    // 뒤로가기: 검색 화면 -> 원래 탭
    BackHandler(enabled = tab == SEARCH_TAB && selectedPath == null && !showPlayer) {
        focusManager.clearFocus()
        tab = lastTab
    }


    // ---- 취침 예약: deadline 까지 카운트다운 후 일시정지 ----
    LaunchedEffect(sleepDeadlineMs) {
        if (sleepDeadlineMs <= 0L) {
            sleepRemainingMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            val left = sleepDeadlineMs - System.currentTimeMillis()
            if (left <= 0L) {
                sleepRemainingMs = 0L
                sleepMinutes = 0
                sleepDeadlineMs = 0L
                controller?.pause()
                Toast.makeText(context, "취침 예약: 재생을 멈췄습니다", Toast.LENGTH_SHORT).show()
                break
            }
            sleepRemainingMs = left
            kotlinx.coroutines.delay(1000)
        }
    }

    // ---- 탭 좌우 스와이프: 앨범 상세/검색/아티스트 안쪽 화면이 아닌 "탭 목록" 화면에서만 ----
    val swipeEnabled = tab != SEARCH_TAB && selectedArtist == null && selectedPath == null && !showPlayer
    val swipeDensity = LocalDensity.current
    val swipeSum = remember { floatArrayOf(0f) }
    val swipeState = rememberDraggableState { d -> swipeSum[0] += d }
    val swipeModifier = Modifier.draggable(
        state = swipeState,
        orientation = Orientation.Horizontal,
        enabled = swipeEnabled,
        onDragStarted = { swipeSum[0] = 0f },
        onDragStopped = { velocity ->
            val threshold = with(swipeDensity) { 72.dp.toPx() }
            // 충분히 멀리 끌었거나, 빠르게 쓸었으면 이동. 왼쪽으로 밀면 다음 탭, 오른쪽으로 밀면 이전 탭
            val dir = when {
                abs(swipeSum[0]) >= threshold -> if (swipeSum[0] < 0f) 1 else -1
                abs(velocity) > 1200f -> if (velocity < 0f) 1 else -1
                else -> 0
            }
            if (dir != 0) {
                val cur = tabOrder.indexOf(tab)
                val next = cur + dir
                if (cur >= 0 && next in tabOrder.indices) {
                    tab = tabOrder[next]
                    selectedArtist = null
                    selectedPath = null
                }
            }
            swipeSum[0] = 0f
        }
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Own Music Player", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (tab != SEARCH_TAB) {
                            lastTab = tab
                            tab = SEARCH_TAB
                            selectedArtist = null
                            selectedPath = null
                        }
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = "검색", tint = colors.textPrimary)
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "설정", tint = colors.textPrimary)
                    }
                }
            }
            // 폴더 미선택 시에만 안내 문구 (폴더 정보는 설정 화면으로 이동)
            if (folder == null) {
                Text(
                    text = "먼저 음악 폴더를 선택해 주세요 (오른쪽 위 설정)",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            val crash = lastCrash
            if (crash != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.errorBox,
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

            if (tab == SEARCH_TAB) {
                SearchBar(
                    query = query,
                    onChange = { query = it },
                    onClose = {
                        focusManager.clearFocus()
                        selectedPath = null
                        tab = lastTab
                    }
                )
            } else {
                LibraryTabs(selected = tab, order = tabOrder) { newTab ->
                    tab = newTab
                    selectedArtist = null
                    selectedPath = null
                }
            }

            // ---- 본문: 화면이 바뀔 때 부드럽게 전환 ----
            AnimatedContent(
                targetState = Screen(tab, selectedArtist, selectedPath),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp).then(swipeModifier),
                transitionSpec = {
                    val from = initialState
                    val to = targetState
                    val tabOnly = from.artist == null && from.album == null &&
                        to.artist == null && to.album == null
                    val fi = tabOrder.indexOf(from.tab)
                    val ti = tabOrder.indexOf(to.tab)
                    if (tabOnly && fi >= 0 && ti >= 0 && fi != ti) {
                        // 탭끼리 이동: 탭 순서 방향대로 옆으로 밀려 들어옴 (스와이프/탭 누르기 모두)
                        val dir = if (ti > fi) AnimatedContentTransitionScope.SlideDirection.Left
                        else AnimatedContentTransitionScope.SlideDirection.Right
                        (slideIntoContainer(dir, tween(280)) + fadeIn(tween(280))) togetherWith
                            (slideOutOfContainer(dir, tween(280)) + fadeOut(tween(200)))
                    } else {
                        (fadeIn(tween(260, delayMillis = 90)) +
                            scaleIn(initialScale = 0.96f, animationSpec = tween(260, delayMillis = 90))) togetherWith
                            fadeOut(tween(90))
                    }
                },
                label = "screen"
            ) { s ->
                val detailAlbum = s.album?.let { p -> albums.firstOrNull { it.path == p } }
                val groups = when (s.tab) {
                    2 -> artistGroups
                    3 -> genreGroups
                    5 -> albumArtistGroups
                    else -> artistGroups
                }
                val openedGroup = s.artist?.let { n -> groups.firstOrNull { it.name == n } }

                when {
                    // 1) 앨범 상세 (어느 탭/검색에서 들어왔든 동일)
                    detailAlbum != null -> AlbumDetail(
                        album = detailAlbum,
                        nowId = nowId,
                        liked = likes.isAlbumLiked(detailAlbum),
                        onToggleLike = { likes.toggleAlbum(detailAlbum) },
                        onAddToPlaylist = { addTarget = AddTarget(detailAlbum, null) },
                        onPlay = { index ->
                            playAlbum(detailAlbum, index)
                            showPlayer = true   // 미니 플레이어가 아닌 전체 재생 화면으로
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    // 2) 검색 결과 (폴더 = 앨범 단위)
                    s.tab == SEARCH_TAB -> {
                        val results = remember(albums, query) { searchAlbums(albums, query) }
                        if (query.isBlank()) {
                            PlaceholderTab("폴더 이름, 아티스트, 장르, 곡 제목으로 검색해 보세요")
                        } else if (results.isEmpty()) {
                            PlaceholderTab("검색 결과가 없습니다")
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Text(
                                    "검색 결과 ${results.size}개", fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                AlbumGrid(
                                    albums = results,
                                    subtitle = { searchSubtitle(it, query) },
                                    onClick = {
                                        focusManager.clearFocus()
                                        selectedPath = it.path
                                    },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    state = searchGridState
                                )
                            }
                        }
                    }
                    // 3) 앨범 탭
                    s.tab == 1 -> Column(modifier = Modifier.fillMaxSize()) {
                        SortRow(
                            countText = "앨범 ${albums.size}개",
                            currentLabel = AlbumSort.values()[albumSortIdx].label,
                            options = AlbumSort.values().map { it.label },
                            onSelect = { i ->
                                albumSortIdx = i
                                prefs.edit().putInt("albumSort", i).apply()
                            }
                        )
                        AlbumGrid(
                            albums = sortedAlbums,
                            subtitle = { it.artist },
                            onClick = { selectedPath = it.path },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = albumGridState,
                            showIndex = AlbumSort.values()[albumSortIdx] == AlbumSort.NAME,
                            fadeKey = albumSortIdx
                        )
                    }
                    // 4) 아티스트 / 장르 / 앨범 아티스트 탭 - 한 묶음의 앨범 목록
                    (s.tab == 2 || s.tab == 3 || s.tab == 5) && openedGroup != null -> Column(modifier = Modifier.fillMaxSize()) {
                        val covers = rememberCoverStore()
                        var pickOpen by remember { mutableStateOf(false) }
                        val coverKey = when (s.tab) {
                            2 -> "artist"
                            3 -> "genre"
                            else -> "albumArtist"
                        } + ":" + openedGroup.name
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    openedGroup.name, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                                Text(
                                    "앨범 ${openedGroup.albums.size}개", fontSize = 12.sp,
                                    color = colors.textSecondary
                                )
                            }
                            TextButton(onClick = { pickOpen = true }) {
                                Text("대표 변경", fontSize = 13.sp)
                            }
                        }
                        AlbumGrid(
                            albums = openedGroup.albums,
                            subtitle = { if (it.year > 0) "${it.year}" else "" },
                            onClick = { selectedPath = it.path },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = groupGridState
                        )
                        if (pickOpen) {
                            CoverPickerDialog(
                                title = "\"${openedGroup.name}\" 대표 앨범아트",
                                albums = openedGroup.albums,
                                currentPath = (covers.pick(coverKey, openedGroup.albums)
                                    ?: openedGroup.albums.first()).path,
                                onPick = { a ->
                                    covers.set(coverKey, a.path)
                                    pickOpen = false
                                },
                                onReset = {
                                    covers.clear(coverKey)
                                    pickOpen = false
                                },
                                onDismiss = { pickOpen = false }
                            )
                        }
                    }
                    // 5) 아티스트 / 장르 / 앨범 아티스트 탭 - 목록
                    s.tab == 2 || s.tab == 3 || s.tab == 5 -> Column(modifier = Modifier.fillMaxSize()) {
                        val idx = when (s.tab) {
                            2 -> artistSortIdx
                            3 -> genreSortIdx
                            else -> albumArtistSortIdx
                        }
                        val countText = when (s.tab) {
                            2 -> "${groups.size}명"
                            3 -> "${groups.size}개"
                            else -> "${groups.size}명"
                        }
                        val coverPrefix = when (s.tab) {
                            2 -> "artist"
                            3 -> "genre"
                            else -> "albumArtist"
                        }
                        SortRow(
                            countText = countText,
                            currentLabel = ArtistSort.values()[idx].label,
                            options = ArtistSort.values().map { it.label },
                            onSelect = { i ->
                                when (s.tab) {
                                    2 -> {
                                        artistSortIdx = i
                                        prefs.edit().putInt("artistSort", i).apply()
                                    }
                                    3 -> {
                                        genreSortIdx = i
                                        prefs.edit().putInt("genreSort", i).apply()
                                    }
                                    else -> {
                                        albumArtistSortIdx = i
                                        prefs.edit().putInt("albumArtistSort", i).apply()
                                    }
                                }
                            }
                        )
                        ArtistGrid(
                            groups = groups,
                            onClick = { selectedArtist = it.name },
                            coverPrefix = coverPrefix,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = when (s.tab) {
                                2 -> artistGridState
                                3 -> genreGridState
                                else -> genreGridState
                            },
                            showIndex = ArtistSort.values()[idx] == ArtistSort.NAME,
                            fadeKey = idx
                        )
                    }
                    // 6) 좋아요 탭
                    s.tab == 0 -> LikedTab(
                        albums = albums,
                        likes = likes,
                        nowId = nowId,
                        onOpenAlbum = { selectedPath = it.path },
                        onPlayTrack = { a, i -> playAlbum(a, i) },
                        modifier = Modifier.fillMaxSize(),
                        state = likedGridState,
                        sortIdx = likedSortIdx,
                        onSortChange = { i ->
                            likedSortIdx = i
                            prefs.edit().putInt("likedSort", i).apply()
                        }
                    )
                    // 7) 플레이리스트 탭
                    else -> PlaylistTab(
                        albums = albums,
                        store = playlists,
                        nowId = nowId,
                        onPlay = { entries, i -> playEntries(entries, i) },
                        modifier = Modifier.fillMaxSize(),
                        homeState = playlistHomeState,
                        detailState = playlistDetailState
                    )
                }
            }

            // ---- 미니 플레이어 (아래에서 부드럽게 등장) ----
            AnimatedVisibility(
                visible = nowTitle != null,
                enter = slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) { it } + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) { it } + fadeOut(animationSpec = tween(180))
            ) {
                MiniPlayer(
                    title = nowTitle ?: "",
                    artist = nowArtist,
                    album = nowAlbum,
                    isPlaying = isPlaying,
                    controller = controller,
                    onOpen = { showPlayer = true }
                )
            }
        }

        // ---- 재생 화면 (아래에서 위로 부드럽게 올라옴) ----
        // spring 기반 슬라이드로 프레임 끊김을 줄이고, 페이드는 짧게 유지
        AnimatedVisibility(
            visible = showPlayer && nowTitle != null,
            modifier = Modifier.fillMaxSize(),
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { fullHeight -> fullHeight } + fadeIn(animationSpec = tween(180)),
            exit = slideOutVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) { fullHeight -> fullHeight } + fadeOut(animationSpec = tween(160))
        ) {
            PlayerScreen(
                controller = controller,
                album = nowAlbum,
                track = nowTrack,
                title = nowTitle ?: "",
                artist = nowArtist,
                isPlaying = isPlaying,
                liked = nowLiked,
                onToggleLike = {
                    val a = nowAlbum
                    val t = nowTrack
                    if (a != null && t != null) likes.toggleTrack(a, t)
                },
                onAddToPlaylist = {
                    val a = nowAlbum
                    val t = nowTrack
                    if (a != null && t != null) addTarget = AddTarget(a, t)
                },
                subtitle = subtitle,
                subtitleStatus = subtitleStatus,
                onPlayAlbum = { a, i -> playAlbum(a, i) },
                onClose = { showPlayer = false },
                onEditCue = onEditCue@{ index, newText ->
                    val cur = subtitle
                    val tu = treeUri
                    val cue = cur?.cues?.getOrNull(index)
                    if (cur == null || tu == null || cue == null) return@onEditCue
                    val editedTrackId = nowId
                    scope.launch {
                        val out = withContext(Dispatchers.IO) {
                            saveCueEdit(context, Uri.parse(tu), cur, cue, newText)
                        }
                        val saved = out.result
                        if (saved == null) {
                            Toast.makeText(context, out.error ?: "저장 실패", Toast.LENGTH_LONG).show()
                        } else {
                            // 그 사이 다른 곡으로 넘어갔다면 화면의 자막은 건드리지 않음
                            if (nowId == editedTrackId) {
                                subtitle = saved
                                subtitleStatus = "자막 O: ${saved.fileName} · ${saved.cues.size}줄"
                            }
                            Toast.makeText(context, out.note ?: "자막을 저장했어요", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onStampCue = onStampCue@{ index, timeMs ->
                    val cur = subtitle
                    val tu = treeUri
                    if (cur == null || tu == null) return@onStampCue
                    val editedTrackId = nowId
                    scope.launch {
                        val out = withContext(Dispatchers.IO) {
                            saveCueTimestamp(context, Uri.parse(tu), cur, index, timeMs)
                        }
                        val saved = out.result
                        if (saved == null) {
                            Toast.makeText(context, out.error ?: "시간 저장 실패", Toast.LENGTH_LONG).show()
                        } else {
                            if (nowId == editedTrackId) {
                                subtitle = saved
                                subtitleStatus = if (cuesAreTimed(saved.cues)) {
                                    "자막 O: ${saved.fileName} · ${saved.cues.size}줄"
                                } else {
                                    "대본 O: ${saved.fileName} · ${saved.cues.size}줄 (시간 찍는 중)"
                                }
                            }
                            Toast.makeText(context, out.note ?: "시간을 저장했어요", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }


        // ---- 설정 화면 ----
        if (showSettings) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colors.background
            ) {
                SettingsScreen(
                    folder = folder,
                    albumCount = albums.size,
                    themeIdx = themeIdx,
                    onTheme = onTheme,
                    scanning = scanning,
                    onSelectFolder = { folderLauncher.launch(null) },
                    onRescan = { startRescan() },
                    onOpenTabOrder = { orderDialog = true },
                    onOpenStatus = { statusDialog = true },
                    prefs = prefs,
                    sleepMinutes = sleepMinutes,
                    onSleepMinutes = { m ->
                        sleepMinutes = m
                        if (m <= 0) {
                            sleepDeadlineMs = 0L
                            sleepRemainingMs = 0L
                            Toast.makeText(context, "취침 예약을 껐습니다", Toast.LENGTH_SHORT).show()
                        } else {
                            sleepDeadlineMs = System.currentTimeMillis() + m * 60_000L
                            Toast.makeText(context, "${m}분 후 재생이 멈춥니다", Toast.LENGTH_SHORT).show()
                        }
                    },
                    sleepRemainingMs = sleepRemainingMs,
                    splitAlbumArtists = splitAlbumArtists,
                    onSplitAlbumArtists = { splitAlbumArtists = it },
                    onClose = { showSettings = false },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }

        // ---- 플레이리스트에 담기 창 (재생 화면 위에도 뜸) ----
        val target = addTarget
        if (target != null) {
            AddToPlaylistDialog(
                target = target,
                store = playlists,
                onDismiss = { addTarget = null }
            )
        }

        // ---- 탭 순서 변경 창 ----
        if (orderDialog) {
            TabOrderDialog(
                order = tabOrder,
                onChange = { newOrder ->
                    tabOrder = newOrder
                    saveTabOrder(prefs, newOrder)
                },
                onDismiss = { orderDialog = false }
            )
        }

        // ---- 저장 상태 확인 창 (좋아요/플레이리스트가 사라질 때 원인 확인용) ----
        if (statusDialog) {
            val info = try {
                context.packageManager.getPackageInfo(context.packageName, 0)
            } catch (e: Exception) {
                null
            }
            val fmt = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.KOREA)
            val firstInstall = if (info != null) fmt.format(java.util.Date(info.firstInstallTime)) else "알 수 없음"
            val lastUpdate = if (info != null) fmt.format(java.util.Date(info.lastUpdateTime)) else "알 수 없음"
            val likeDb = context.getDatabasePath("mplater.db")
            val plDb = context.getDatabasePath("playlists.db")
            val likeDbText = if (likeDb.exists()) "있음 (${likeDb.length()}바이트)" else "없음"
            val plDbText = if (plDb.exists()) "있음 (${plDb.length()}바이트)" else "없음"
            var dbRead by remember { mutableStateOf("읽는 중...") }
            LaunchedEffect(Unit) {
                dbRead = withContext(Dispatchers.IO) {
                    try {
                        val d1 = AppDb.get(context).likeDao()
                        val d2 = PlaylistDb.get(context).dao()
                        "곡 ${d1.allTrackKeys().size} · 앨범 ${d1.allAlbumKeys().size} · 플레이리스트 ${d2.allPlaylists().size}"
                    } catch (e: Throwable) {
                        "읽기 실패: $e"
                    }
                }
            }
            val storeError = prefs.getString("storeError", null) ?: "없음"
            val folderSaved = prefs.getString("folder", null) ?: "(없음)"
            AlertDialog(
                onDismissRequest = { statusDialog = false },
                title = { Text("저장 상태") },
                text = {
                    Text(
                        "앱 처음 설치: $firstInstall\n" +
                            "마지막 업데이트: $lastUpdate\n\n" +
                            "좋아요 저장 파일: $likeDbText\n" +
                            "플레이리스트 저장 파일: $plDbText\n\n" +
                            "좋아요 곡 ${likes.trackKeys.size}개 · 앨범 ${likes.albumKeys.size}개\n" +
                            "플레이리스트 ${playlists.playlists.size}개\n\n" +
                            "DB에서 직접 읽은 값: $dbRead\n" +
                            "저장된 음악 폴더: $folderSaved\n" +
                            "저장 오류 기록: $storeError",
                        fontSize = 14.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { statusDialog = false }) { Text("닫기") }
                }
            )
        }
    }
}
