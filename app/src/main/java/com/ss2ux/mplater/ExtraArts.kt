package com.ss2ux.mplater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * 앨범별 추가 이미지(최대 5장) 저장소.
 * - 파일: filesDir/extra_arts/<albumKey>/0.jpg ~ 4.jpg
 * - 메타: SharedPreferences "extra_arts" 에 앨범키별 "count" / "rep" (대표 인덱스, -1이면 내장 아트)
 */
class ExtraArtsStore private constructor(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("extra_arts", Context.MODE_PRIVATE)
    private val root = File(ctx.filesDir, "extra_arts").also { it.mkdirs() }

    /** 화면 갱신용 버전 (앨범키 → 버전) */
    private val versions = androidx.compose.runtime.mutableStateMapOf<String, Int>()

    fun versionOf(albumPath: String?): Int {
        if (albumPath == null) return 0
        return versions[keyOf(albumPath)] ?: 0
    }

    private fun bump(albumPath: String) {
        val k = keyOf(albumPath)
        versions[k] = (versions[k] ?: 0) + 1
    }

    fun keyOf(albumPath: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val dig = md.digest(albumPath.toByteArray(Charsets.UTF_8))
        return dig.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun dirOf(albumPath: String): File {
        val d = File(root, keyOf(albumPath))
        d.mkdirs()
        return d
    }

    fun count(albumPath: String): Int {
        return prefs.getInt("${keyOf(albumPath)}_count", 0).coerceIn(0, MAX)
    }

    /** 대표 인덱스. -1 = 내장 아트 사용, 0..count-1 = 추가 이미지 */
    fun repIndex(albumPath: String): Int {
        return prefs.getInt("${keyOf(albumPath)}_rep", -1)
    }

    fun setRepIndex(albumPath: String, index: Int) {
        val c = count(albumPath)
        val v = if (index < 0 || index >= c) -1 else index
        prefs.edit().putInt("${keyOf(albumPath)}_rep", v).apply()
        bump(albumPath)
        // 대표가 바뀌면 기존 메모리 캐시도 비움
        ArtCache.remove(albumPath)
        ArtRefresh.forceBump(albumPath)
    }

    fun fileOf(albumPath: String, index: Int): File? {
        if (index < 0 || index >= count(albumPath)) return null
        val f = File(dirOf(albumPath), "$index.jpg")
        return if (f.exists() && f.length() > 0) f else null
    }

    fun loadBitmap(albumPath: String, index: Int, maxSide: Int = 1500): Bitmap? {
        val f = fileOf(albumPath, index) ?: return null
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, opts)
            var sample = 1
            while (opts.outWidth / sample > maxSide * 2 || opts.outHeight / sample > maxSide * 2) {
                sample *= 2
            }
            val opts2 = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(f.absolutePath, opts2)
        } catch (_: Exception) {
            null
        }
    }

    /** 추가 이미지 목록 (0..count-1). 대표 여부 포함해서 UI에 쓸 수 있음 */
    fun list(albumPath: String): List<Int> = (0 until count(albumPath)).toList()

    /**
     * Bitmap을 1500x1500 JPEG로 저장하고 인덱스를 반환.
     * 이미 5장이면 null.
     */
    fun add(albumPath: String, bmp: Bitmap): Int? {
        val c = count(albumPath)
        if (c >= MAX) return null
        val dir = dirOf(albumPath)
        val target = File(dir, "$c.jpg")
        val scaled = if (bmp.width != TARGET || bmp.height != TARGET) {
            Bitmap.createScaledBitmap(bmp, TARGET, TARGET, true)
        } else bmp
        try {
            FileOutputStream(target).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            if (scaled !== bmp) scaled.recycle()
            prefs.edit().putInt("${keyOf(albumPath)}_count", c + 1).apply()
            bump(albumPath)
            return c
        } catch (_: Exception) {
            target.delete()
            return null
        }
    }

    fun remove(albumPath: String, index: Int) {
        val c = count(albumPath)
        if (index < 0 || index >= c) return
        val dir = dirOf(albumPath)
        // 해당 파일 삭제 후 뒤 파일들을 앞으로 당김
        File(dir, "$index.jpg").delete()
        for (i in index + 1 until c) {
            val from = File(dir, "$i.jpg")
            val to = File(dir, "${i - 1}.jpg")
            if (from.exists()) from.renameTo(to)
        }
        val newCount = c - 1
        var rep = repIndex(albumPath)
        if (rep == index) rep = -1
        else if (rep > index) rep -= 1
        prefs.edit()
            .putInt("${keyOf(albumPath)}_count", newCount)
            .putInt("${keyOf(albumPath)}_rep", rep)
            .apply()
        bump(albumPath)
        ArtCache.remove(albumPath)
        ArtRefresh.forceBump(albumPath)
    }

    /** 대표 추가 이미지가 있으면 그걸, 없으면 null (내장 아트 사용) */
    fun loadRepBitmap(albumPath: String, maxSide: Int = 400): Bitmap? {
        val rep = repIndex(albumPath)
        if (rep < 0) return null
        return loadBitmap(albumPath, rep, maxSide)
    }

    companion object {
        const val MAX = 5
        const val TARGET = 1500

        @Volatile
        private var instance: ExtraArtsStore? = null

        fun get(ctx: Context): ExtraArtsStore {
            return instance ?: synchronized(this) {
                instance ?: ExtraArtsStore(ctx.applicationContext).also { instance = it }
            }
        }
    }
}

@Composable
fun rememberExtraArtsStore(): ExtraArtsStore = ExtraArtsStore.get(LocalContext.current)

/** Uri에서 Bitmap 로드 (샘플링 포함) */
fun loadBitmapFromUri(ctx: Context, uri: Uri, maxSide: Int = 4096): Bitmap? {
    return try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
        var sample = 1
        while (opts.outWidth / sample > maxSide || opts.outHeight / sample > maxSide) {
            sample *= 2
        }
        val opts2 = BitmapFactory.Options().apply { inSampleSize = sample }
        ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts2)
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * 전체 이미지를 보여 주고, 사용자가 정사각(1500×1500) 구역을 직접 고르는 크롭 UI.
 * Canvas로 직접 그려서 표시 좌표와 크롭 좌표가 항상 일치한다.
 * - 시작: 이미지 전체가 보이도록 contain
 * - 핀치/드래그로 확대·이동
 * - 확인 시 뷰 전체가 가리키는 소스 영역을 잘라 1500×1500 저장
 */
@Composable
fun ImageCropDialog(
    source: Bitmap,
    onConfirm: (Bitmap) -> Unit,
    onDismiss: () -> Unit
) {
    val target = ExtraArtsStore.TARGET
    // userScale 1f = contain(전체 보임). 1 이상만 허용(축소로 빈 공간 생기는 것 방지)
    var userScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewPx by remember { mutableFloatStateOf(0f) }

    val imageBitmap = remember(source) { source.asImageBitmap() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .background(Color(0xFF1A1A1A), RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Text(
                "자를 구역 선택",
                fontSize = 18.sp,
                color = Color.White,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Text(
                "핀치로 확대·축소, 드래그로 위치를 맞춘 뒤 확인하세요.\n화면 안 전체가 ${target}×${target}으로 저장됩니다.",
                fontSize = 13.sp,
                color = Color(0xFFAAAAAA),
                modifier = Modifier.padding(bottom = 12.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(2.dp, Color.White, RoundedCornerShape(12.dp))
            ) {
                androidx.compose.foundation.Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                userScale = (userScale * zoom).coerceIn(1f, 10f)
                                offsetX += pan.x
                                offsetY += pan.y
                            }
                        }
                ) {
                    val vp = size.minDimension
                    if (vp > 0f) {
                        // side effect 없이 그리기용 로컬 계산
                        if (viewPx != vp) {
                            // viewPx 갱신은 아래 LaunchedEffect 대신 여기서는 읽기만
                        }
                        val baseScale = min(vp / source.width, vp / source.height)
                        val displayScale = baseScale * userScale
                        val scaledW = source.width * displayScale
                        val scaledH = source.height * displayScale
                        val left = (vp - scaledW) / 2f + offsetX
                        val top = (vp - scaledH) / 2f + offsetY

                        drawImage(
                            image = imageBitmap,
                            dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()),
                            dstSize = androidx.compose.ui.unit.IntSize(
                                scaledW.toInt().coerceAtLeast(1),
                                scaledH.toInt().coerceAtLeast(1)
                            )
                        )
                    }
                }

                // viewPx 를 레이아웃에서 갱신
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val px = with(density) { maxWidth.toPx() }
                    LaunchedEffect(px) { viewPx = px }
                }

                // 모서리 가이드
                val corner = Modifier.size(28.dp).border(3.dp, Color.White)
                Box(modifier = Modifier.align(Alignment.TopStart).then(corner))
                Box(modifier = Modifier.align(Alignment.TopEnd).then(corner))
                Box(modifier = Modifier.align(Alignment.BottomStart).then(corner))
                Box(modifier = Modifier.align(Alignment.BottomEnd).then(corner))
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("취소", color = Color(0xFFCCCCCC))
                }
                TextButton(onClick = {
                    val result = try {
                        cropFromView(
                            src = source,
                            viewPx = viewPx,
                            userScale = userScale,
                            offsetX = offsetX,
                            offsetY = offsetY,
                            target = target
                        )
                    } catch (_: Exception) {
                        centerCropSquare(source, target)
                    }
                    onConfirm(result)
                }) {
                    Text("확인", color = Color.White)
                }
            }
        }
    }
}

/**
 * 뷰 변환 → 소스 좌표 역변환 후 정사각 크롭 → target 스케일.
 * Canvas 그릴 때와 동일한 수식 사용.
 */
private fun cropFromView(
    src: Bitmap,
    viewPx: Float,
    userScale: Float,
    offsetX: Float,
    offsetY: Float,
    target: Int
): Bitmap {
    if (viewPx <= 0f) return centerCropSquare(src, target)

    val baseScale = min(viewPx / src.width, viewPx / src.height)
    val displayScale = baseScale * userScale.coerceAtLeast(1f)

    val scaledW = src.width * displayScale
    val scaledH = src.height * displayScale
    val imgLeft = (viewPx - scaledW) / 2f + offsetX
    val imgTop = (viewPx - scaledH) / 2f + offsetY

    var srcX = (0f - imgLeft) / displayScale
    var srcY = (0f - imgTop) / displayScale
    var srcSize = viewPx / displayScale

    if (srcSize > src.width) srcSize = src.width.toFloat()
    if (srcSize > src.height) srcSize = src.height.toFloat()
    srcX = srcX.coerceIn(0f, (src.width - srcSize).coerceAtLeast(0f))
    srcY = srcY.coerceIn(0f, (src.height - srcSize).coerceAtLeast(0f))

    val x = srcX.toInt().coerceIn(0, max(0, src.width - 1))
    val y = srcY.toInt().coerceIn(0, max(0, src.height - 1))
    val side = srcSize.toInt().coerceIn(1, min(src.width - x, src.height - y))

    val squared = Bitmap.createBitmap(src, x, y, side, side)
    return if (side == target) squared
    else Bitmap.createScaledBitmap(squared, target, target, true).also {
        if (it !== squared) squared.recycle()
    }
}

fun centerCropSquare(src: Bitmap, target: Int): Bitmap {
    val side = minOf(src.width, src.height)
    val x = (src.width - side) / 2
    val y = (src.height - side) / 2
    val squared = Bitmap.createBitmap(src, x, y, side, side)
    return if (side == target) squared
    else Bitmap.createScaledBitmap(squared, target, target, true).also {
        if (it !== squared) squared.recycle()
    }
}

/** 추가 이미지 관리 다이얼로그 */
@Composable
fun ExtraArtsManageDialog(
    album: Album,
    store: ExtraArtsStore,
    onDismiss: () -> Unit,
    onRequestAdd: () -> Unit
) {
    val colors = LocalAppColors.current
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val count = remember(album.path, version, store.versionOf(album.path)) { store.count(album.path) }
    val rep = remember(album.path, version, store.versionOf(album.path)) { store.repIndex(album.path) }

    // 썸네일 로드
    var thumbs by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    LaunchedEffect(album.path, version, store.versionOf(album.path)) {
        thumbs = withContext(Dispatchers.IO) {
            (0 until store.count(album.path)).map { store.loadBitmap(album.path, it, 300) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("추가 이미지 (${count}/${ExtraArtsStore.MAX})") },
        text = {
            Column {
                if (count == 0) {
                    Text("추가된 이미지가 없습니다.", color = colors.textSecondary)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(96.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                    ) {
                        itemsIndexed(thumbs) { index, bmp ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.placeholder)
                                        .clickable {
                                            // 탭 = 대표로 설정
                                            store.setRepIndex(album.path, index)
                                            version++
                                            Toast.makeText(ctx, "대표 앨범아트로 설정했어요", Toast.LENGTH_SHORT).show()
                                        }
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    if (rep == index) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = "대표",
                                            tint = colors.accent,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(22.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            store.remove(album.path, index)
                                            version++
                                        },
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "삭제",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    if (rep == index) "대표" else "${index + 1}",
                                    fontSize = 11.sp,
                                    color = if (rep == index) colors.accent else colors.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "이미지를 누르면 대표 앨범아트로 지정됩니다.\n내장 아트로 되돌리려면 아래에서.",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            Row {
                if (count < ExtraArtsStore.MAX) {
                    TextButton(onClick = onRequestAdd) { Text("이미지 추가") }
                }
                if (rep >= 0) {
                    TextButton(onClick = {
                        store.setRepIndex(album.path, -1)
                        version++
                        Toast.makeText(ctx, "내장 아트를 사용합니다", Toast.LENGTH_SHORT).show()
                    }) { Text("내장 아트로") }
                }
                TextButton(onClick = onDismiss) { Text("닫기") }
            }
        }
    )
}

/**
 * 이미지 추가 플로우를 감싸는 헬퍼.
 * 메뉴에서 "이미지 추가"를 눌렀을 때 호출.
 */
@Composable
fun ExtraArtAddHandler(
    album: Album,
    store: ExtraArtsStore,
    enabled: Boolean,
    onFinished: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingCrop by remember { mutableStateOf<Bitmap?>(null) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) {
            onFinished()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { loadBitmapFromUri(ctx, uri, 4096) }
            if (bmp == null) {
                Toast.makeText(ctx, "이미지를 읽을 수 없습니다", Toast.LENGTH_SHORT).show()
                onFinished()
                return@launch
            }
            // 이미 정사각이고 1500 이하면 바로 저장, 아니면 크롭 UI
            if (bmp.width == bmp.height && bmp.width <= ExtraArtsStore.TARGET) {
                val ok = withContext(Dispatchers.IO) { store.add(album.path, bmp) }
                bmp.recycle()
                if (ok != null) {
                    Toast.makeText(ctx, "이미지를 추가했어요", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, "최대 ${ExtraArtsStore.MAX}장까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
                }
                onFinished()
            } else {
                pendingCrop = bmp
            }
        }
    }

    LaunchedEffect(enabled) {
        if (enabled) {
            if (store.count(album.path) >= ExtraArtsStore.MAX) {
                Toast.makeText(ctx, "최대 ${ExtraArtsStore.MAX}장까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
                onFinished()
            } else {
                picker.launch("image/*")
            }
        }
    }

    pendingCrop?.let { src ->
        ImageCropDialog(
            source = src,
            onConfirm = { cropped ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { store.add(album.path, cropped) }
                    src.recycle()
                    if (cropped !== src) cropped.recycle()
                    pendingCrop = null
                    if (ok != null) {
                        Toast.makeText(ctx, "이미지를 추가했어요", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "저장에 실패했습니다", Toast.LENGTH_SHORT).show()
                    }
                    onFinished()
                }
            },
            onDismiss = {
                src.recycle()
                pendingCrop = null
                onFinished()
            }
        )
    }
}
