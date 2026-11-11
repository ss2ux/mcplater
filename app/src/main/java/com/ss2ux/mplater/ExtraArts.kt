package com.ss2ux.mplater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.produceState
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
 * 앨범별 추가 이미지(최대 20장) 저장소.
 * - 파일: filesDir/extra_arts/<albumKey>/0.jpg ~ 19.jpg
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
     * 이미 MAX장이면 null.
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

    /** 추가 이미지 전부 삭제 (대표는 내장 아트로 복귀) */
    fun removeAll(albumPath: String) {
        val dir = dirOf(albumPath)
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit()
            .putInt("${keyOf(albumPath)}_count", 0)
            .putInt("${keyOf(albumPath)}_rep", -1)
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
        const val MAX = 20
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
 * 정사각(1500×1500) 구역 선택 크롭 UI.
 * - 세로로 긴 이미지: 가로가 프레임에 맞게 고정, 위·아래만 이동
 * - 가로로 긴 이미지: 세로가 프레임에 맞게 고정, 좌·우만 이동
 * - 정사각: 핀치 확대 + 자유 이동
 */
@Composable
fun ImageCropDialog(
    source: Bitmap,
    onConfirm: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
    /** 여러 장 연속 크롭 시 "2/5" 같은 안내 */
    progressLabel: String? = null
) {
    val target = ExtraArtsStore.TARGET
    val isPortrait = source.height > source.width
    val isLandscape = source.width > source.height

    var userScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewPx by remember { mutableFloatStateOf(0f) }
    var didInitCenter by remember { mutableStateOf(false) }

    val imageBitmap = remember(source) { source.asImageBitmap() }

    // 뷰 크기를 알면 가운데부터 시작 (세로=위아래 중앙, 가로=좌우 중앙)
    LaunchedEffect(viewPx, source.width, source.height) {
        if (viewPx > 0f && !didInitCenter) {
            if (isPortrait && source.width > 0) {
                val scaledH = source.height * (viewPx / source.width)
                offsetY = (viewPx - scaledH) / 2f
                offsetX = 0f
            } else if (isLandscape && source.height > 0) {
                val scaledW = source.width * (viewPx / source.height)
                offsetX = (viewPx - scaledW) / 2f
                offsetY = 0f
            }
            userScale = 1f
            didInitCenter = true
        }
    }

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
                if (progressLabel != null) "자를 구역 선택 ($progressLabel)" else "자를 구역 선택",
                fontSize = 18.sp,
                color = Color.White,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Text(
                when {
                    isPortrait ->
                        "세로 이미지는 가로가 앨범에 맞게 고정됩니다.\n위·아래로만 움직여 구간을 고르세요.\n화면 안이 ${target}×${target}으로 저장됩니다."
                    isLandscape ->
                        "가로 이미지는 세로가 앨범에 맞게 확대됩니다.\n좌·우로만 움직여 구간을 고르세요.\n화면 안이 ${target}×${target}으로 저장됩니다."
                    else ->
                        "핀치로 확대·축소, 드래그로 위치를 맞춘 뒤 확인하세요.\n화면 안 전체가 ${target}×${target}으로 저장됩니다."
                },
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
                        .pointerInput(isPortrait, isLandscape, source.width, source.height) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val vp = min(size.width, size.height).toFloat()
                                when {
                                    isPortrait && vp > 0f && source.width > 0 -> {
                                        // 가로 고정, 위아래만
                                        val scaledH = source.height * (vp / source.width)
                                        val minTop = vp - scaledH
                                        offsetY = (offsetY + pan.y).coerceIn(minTop, 0f)
                                        offsetX = 0f
                                        userScale = 1f
                                    }
                                    isLandscape && vp > 0f && source.height > 0 -> {
                                        // 세로 고정, 좌우만
                                        val scaledW = source.width * (vp / source.height)
                                        val minLeft = vp - scaledW
                                        offsetX = (offsetX + pan.x).coerceIn(minLeft, 0f)
                                        offsetY = 0f
                                        userScale = 1f
                                    }
                                    else -> {
                                        userScale = (userScale * zoom).coerceIn(1f, 10f)
                                        offsetX += pan.x
                                        offsetY += pan.y
                                    }
                                }
                            }
                        }
                ) {
                    val vp = size.minDimension
                    if (vp > 0f) {
                        val (displayScale, left, top) = cropDisplayParams(
                            srcW = source.width,
                            srcH = source.height,
                            viewPx = vp,
                            userScale = userScale,
                            offsetX = offsetX,
                            offsetY = offsetY,
                            portraitLock = isPortrait,
                            landscapeLock = isLandscape
                        )
                        val scaledW = source.width * displayScale
                        val scaledH = source.height * displayScale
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

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val px = with(density) { maxWidth.toPx() }
                    LaunchedEffect(px) { viewPx = px }
                }

                val corner = Modifier.size(28.dp).border(3.dp, Color.White)
                Box(modifier = Modifier.align(Alignment.TopStart).then(corner))
                Box(modifier = Modifier.align(Alignment.TopEnd).then(corner))
                Box(modifier = Modifier.align(Alignment.BottomStart).then(corner))
                Box(modifier = Modifier.align(Alignment.BottomEnd).then(corner))
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = {
                    // 처음 위치(가운데 정렬)로 되돌림
                    userScale = 1f
                    if (viewPx > 0f) {
                        if (isPortrait && source.width > 0) {
                            val scaledH = source.height * (viewPx / source.width)
                            offsetY = (viewPx - scaledH) / 2f
                            offsetX = 0f
                        } else if (isLandscape && source.height > 0) {
                            val scaledW = source.width * (viewPx / source.height)
                            offsetX = (viewPx - scaledW) / 2f
                            offsetY = 0f
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }) {
                    Text("처음 위치", color = Color(0xFFCCCCCC))
                }
                Row {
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
                                target = target,
                                portraitLock = isPortrait,
                                landscapeLock = isLandscape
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
}

/**
 * 표시용 스케일/위치.
 * portraitLock: 가로가 뷰에 딱 맞게 → 위·아래 패닝
 * landscapeLock: 세로가 뷰에 딱 맞게 → 좌·우 패닝
 */
private fun cropDisplayParams(
    srcW: Int,
    srcH: Int,
    viewPx: Float,
    userScale: Float,
    offsetX: Float,
    offsetY: Float,
    portraitLock: Boolean,
    landscapeLock: Boolean = false
): Triple<Float, Float, Float> {
    val displayScale: Float
    val left: Float
    val top: Float
    when {
        portraitLock && srcW > 0 -> {
            // 가로 꽉 참 → 세로는 프레임보다 김 → 위아래 패닝
            displayScale = viewPx / srcW
            val scaledH = srcH * displayScale
            left = 0f
            val minTop = viewPx - scaledH
            top = offsetY.coerceIn(minTop, 0f)
        }
        landscapeLock && srcH > 0 -> {
            // 세로 꽉 참 → 가로는 프레임보다 넓음 → 좌우 패닝
            displayScale = viewPx / srcH
            val scaledW = srcW * displayScale
            top = 0f
            val minLeft = viewPx - scaledW
            left = offsetX.coerceIn(minLeft, 0f)
        }
        else -> {
            val baseScale = min(viewPx / srcW, viewPx / srcH)
            displayScale = baseScale * userScale.coerceAtLeast(1f)
            val scaledW = srcW * displayScale
            val scaledH = srcH * displayScale
            left = (viewPx - scaledW) / 2f + offsetX
            top = (viewPx - scaledH) / 2f + offsetY
        }
    }
    return Triple(displayScale, left, top)
}

/** 뷰 변환 → 소스 좌표 역변환 후 정사각 크롭 → target 스케일 */
private fun cropFromView(
    src: Bitmap,
    viewPx: Float,
    userScale: Float,
    offsetX: Float,
    offsetY: Float,
    target: Int,
    portraitLock: Boolean,
    landscapeLock: Boolean = false
): Bitmap {
    if (viewPx <= 0f) return centerCropSquare(src, target)

    val (displayScale, imgLeft, imgTop) = cropDisplayParams(
        srcW = src.width,
        srcH = src.height,
        viewPx = viewPx,
        userScale = userScale,
        offsetX = offsetX,
        offsetY = offsetY,
        portraitLock = portraitLock,
        landscapeLock = landscapeLock
    )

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

/** 가로·세로 차이가 2% 이하면 정사각으로 취급 (EXIF/리사이즈 오차 흡수) */
private fun isAlmostSquare(w: Int, h: Int): Boolean {
    if (w <= 0 || h <= 0) return false
    val ratio = min(w, h).toFloat() / max(w, h).toFloat()
    return ratio >= 0.98f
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

    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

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
                                        .clickable { viewerIndex = index }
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
                    "이미지를 누르면 크게 보입니다. (좌우로 넘기기 / 다시 누르면 닫힘)\n큰 화면의 「대표로 설정」으로 대표 앨범아트를 지정합니다.",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            Row {
                if (count < ExtraArtsStore.MAX) {
                    TextButton(onClick = onRequestAdd) { Text("추가") }
                }
                if (count > 0) {
                    TextButton(onClick = { confirmDeleteAll = true }) {
                        Text("모두 삭제", color = Color(0xFFE53935))
                    }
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

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("모두 삭제") },
            text = { Text("추가 이미지 ${count}장을 모두 삭제할까요?\n삭제하면 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    store.removeAll(album.path)
                    version++
                    confirmDeleteAll = false
                    viewerIndex = null
                    Toast.makeText(ctx, "추가 이미지를 모두 삭제했어요", Toast.LENGTH_SHORT).show()
                }) { Text("삭제", color = Color(0xFFE53935)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text("취소") }
            }
        )
    }

    viewerIndex?.let { start ->
        if (count > 0) {
            ExtraArtViewer(
                album = album,
                store = store,
                count = count,
                rep = rep,
                startIndex = start.coerceIn(0, count - 1),
                onSetRep = { idx ->
                    store.setRepIndex(album.path, idx)
                    version++
                    Toast.makeText(ctx, "대표 앨범아트로 설정했어요", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { viewerIndex = null }
            )
        } else {
            viewerIndex = null
        }
    }
}

/** 추가 이미지 크게 보기: 좌우 스와이프로 다음/이전, 화면을 한 번 누르면 닫힘 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ExtraArtViewer(
    album: Album,
    store: ExtraArtsStore,
    count: Int,
    rep: Int,
    startIndex: Int,
    onSetRep: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val pagerState = rememberPagerState(initialPage = startIndex) { count }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xE6000000))
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val bmp by produceState<Bitmap?>(null, album.path, page) {
                    value = withContext(Dispatchers.IO) { store.loadBitmap(album.path, page, 1500) }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    bmp?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                    }
                }
            }

            Text(
                "${pagerState.currentPage + 1} / $count",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 40.dp)
            )

            val cur = pagerState.currentPage
            TextButton(
                onClick = { onSetRep(cur) },
                enabled = rep != cur,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp)
                    .background(Color(0x66FFFFFF), RoundedCornerShape(24.dp))
            ) {
                Text(
                    if (rep == cur) "현재 대표 앨범아트" else "대표로 설정",
                    color = Color.White
                )
            }
        }
    }
}

/**
 * 이미지 추가 플로우 (여러 장 한 번에 선택 가능).
 * 남은 슬롯만큼만 받아 두고, 크롭이 필요한 것은 순서대로 ImageCropDialog 표시.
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
    // 아직 처리하지 않은 비트맵 큐
    var queue by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var queueTotal by remember { mutableIntStateOf(0) }
    var savedCount by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(
        contract = LimitedImagePicker()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) {
            onFinished()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val remain = ExtraArtsStore.MAX - store.count(album.path)
            if (remain <= 0) {
                Toast.makeText(ctx, "최대 ${ExtraArtsStore.MAX}장까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
                onFinished()
                return@launch
            }
            val take = uris.take(remain)
            if (uris.size > remain) {
                Toast.makeText(
                    ctx,
                    "최대 ${ExtraArtsStore.MAX}장까지라 ${take.size}장만 가져옵니다",
                    Toast.LENGTH_SHORT
                ).show()
            }

            val needCrop = mutableListOf<Bitmap>()
            var direct = 0
            for (uri in take) {
                val bmp = withContext(Dispatchers.IO) { loadBitmapFromUri(ctx, uri, 4096) }
                if (bmp == null) continue
                // 정사각(또는 거의 정사각)이면 크롭 UI 없이 바로 저장
                // 한 변이 TARGET 이하여도, 더 커도 스케일만 해서 넣음
                val almostSquare = isAlmostSquare(bmp.width, bmp.height)
                if (almostSquare) {
                    val toSave = if (bmp.width == bmp.height) bmp
                    else centerCropSquare(bmp, minOf(bmp.width, bmp.height))
                    val ok = withContext(Dispatchers.IO) { store.add(album.path, toSave) }
                    if (toSave !== bmp) toSave.recycle()
                    bmp.recycle()
                    if (ok != null) direct++
                } else {
                    needCrop.add(bmp)
                }
            }
            savedCount = direct
            if (needCrop.isEmpty()) {
                if (direct > 0) {
                    Toast.makeText(ctx, "${direct}장을 추가했어요", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, "추가할 이미지를 읽지 못했습니다", Toast.LENGTH_SHORT).show()
                }
                onFinished()
            } else {
                queueTotal = needCrop.size
                queue = needCrop
            }
        }
    }

    LaunchedEffect(enabled) {
        if (enabled) {
            if (store.count(album.path) >= ExtraArtsStore.MAX) {
                Toast.makeText(ctx, "최대 ${ExtraArtsStore.MAX}장까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
                onFinished()
            } else {
                picker.launch(ExtraArtsStore.MAX - store.count(album.path))
            }
        }
    }

    val current = queue.firstOrNull()
    if (current != null) {
        val idx = queueTotal - queue.size + 1
        ImageCropDialog(
            source = current,
            progressLabel = if (queueTotal > 1) "$idx / $queueTotal" else null,
            onConfirm = { cropped ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { store.add(album.path, cropped) }
                    current.recycle()
                    if (cropped !== current) cropped.recycle()
                    if (ok != null) savedCount++
                    val rest = queue.drop(1)
                    if (rest.isEmpty()) {
                        queue = emptyList()
                        Toast.makeText(ctx, "${savedCount}장을 추가했어요", Toast.LENGTH_SHORT).show()
                        onFinished()
                    } else {
                        queue = rest
                    }
                }
            },
            onDismiss = {
                // 현재 것만 건너뛰고 다음으로, 남은 것도 취소하려면 큐 비우기
                current.recycle()
                val rest = queue.drop(1)
                // 나머지 비트맵 정리
                rest.forEach { it.recycle() }
                queue = emptyList()
                if (savedCount > 0) {
                    Toast.makeText(ctx, "${savedCount}장을 추가했어요", Toast.LENGTH_SHORT).show()
                }
                onFinished()
            }
        )
    }
}

/**
 * 남은 슬롯 수(maxItems)까지만 선택 가능한 이미지 선택기.
 * - 시스템 포토 피커의 EXTRA_PICK_IMAGES_MAX 로 선택 개수를 제한 (한도에 닿으면 더 이상 선택 불가)
 * - 1장만 남았으면 단일 선택, 포토 피커를 못 쓰는 기기는 시스템 기본 동작(이 경우 초과분은 호출부에서 자름)
 */
class LimitedImagePicker : ActivityResultContract<Int, List<Uri>>() {
    override fun createIntent(context: Context, input: Int): Intent {
        val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        val limit = runCatching { android.provider.MediaStore.getPickImagesMaxLimit() }
            .getOrDefault(100)
        val n = input.coerceIn(1, limit)
        return if (n <= 1) {
            ActivityResultContracts.PickVisualMedia().createIntent(context, req)
        } else {
            ActivityResultContracts.PickMultipleVisualMedia(n).createIntent(context, req)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != android.app.Activity.RESULT_OK || intent == null) return emptyList()
        val out = LinkedHashSet<Uri>()
        intent.clipData?.let { cd ->
            for (i in 0 until cd.itemCount) cd.getItemAt(i).uri?.let { out.add(it) }
        }
        intent.data?.let { out.add(it) }
        return out.toList()
    }
}
