package com.ss2ux.mplater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * 앨범별 추가 이미지(최대 20장) 저장소.
 * - 파일: filesDir/extra_arts/<albumKey>/0.jpg ~ 19.jpg
 * - 메타: SharedPreferences "extra_arts" 에 앨범키별 "count" / "rep" (대표 인덱스, -1이면 내장 아트)
 *   / "names" (이미지별 원본 파일 이름 JSON 배열 — 같은 이름 중복 추가 방지용, 모르면 "")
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

    private fun namesKey(albumPath: String) = "${keyOf(albumPath)}_names"

    private fun namesJson(names: List<String>): String = JSONArray(names).toString()

    /**
     * 추가 이미지별 원본 파일 이름 (소문자). 이름을 모르는 이미지(예전에 추가한 것)는 "".
     * 항상 count 와 같은 길이로 돌려줌.
     */
    fun namesOf(albumPath: String): List<String> {
        val c = count(albumPath)
        val list = ArrayList<String>()
        val raw = prefs.getString(namesKey(albumPath), null)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) list.add(arr.optString(i, ""))
            } catch (_: Exception) {
            }
        }
        while (list.size < c) list.add("")
        return if (list.size > c) list.subList(0, c).toList() else list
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
    fun add(albumPath: String, bmp: Bitmap, name: String = ""): Int? {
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
            val names = namesOf(albumPath).toMutableList()  // count 올리기 전에 읽어야 길이가 c 로 맞음
            names.add(name)
            prefs.edit()
                .putInt("${keyOf(albumPath)}_count", c + 1)
                .putString(namesKey(albumPath), namesJson(names))
                .apply()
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
        val names = namesOf(albumPath).toMutableList()
        if (index < names.size) names.removeAt(index)
        prefs.edit()
            .putInt("${keyOf(albumPath)}_count", newCount)
            .putInt("${keyOf(albumPath)}_rep", rep)
            .putString(namesKey(albumPath), namesJson(names))
            .apply()
        bump(albumPath)
        ArtCache.remove(albumPath)
        ArtRefresh.forceBump(albumPath)
    }

    /**
     * 순서 변경. newOrder[새 위치] = 기존 인덱스 (0..count-1 을 한 번씩 포함해야 함).
     * 파일 이름 / 파일명 목록 / 대표 인덱스를 함께 옮긴다. 성공하면 true.
     */
    fun reorder(albumPath: String, newOrder: List<Int>): Boolean {
        val c = count(albumPath)
        if (newOrder.size != c || newOrder.toSet() != (0 until c).toSet()) return false
        if (newOrder.withIndex().all { it.index == it.value }) return true
        val dir = dirOf(albumPath)
        // 겹침 방지: 먼저 전부 임시 이름으로 바꾼 뒤 새 자리로 옮김
        for (i in 0 until c) {
            File(dir, "$i.jpg").renameTo(File(dir, "tmp_$i.jpg"))
        }
        var ok = true
        for (newPos in 0 until c) {
            val from = File(dir, "tmp_${newOrder[newPos]}.jpg")
            if (!from.renameTo(File(dir, "$newPos.jpg"))) ok = false
        }
        if (!ok) {
            // 매우 드문 실패: 남은 임시 파일을 비어 있는 원래 자리로 돌려놓고 중단
            for (i in 0 until c) {
                val t = File(dir, "tmp_$i.jpg")
                val orig = File(dir, "$i.jpg")
                if (t.exists() && !orig.exists()) t.renameTo(orig)
            }
            bump(albumPath)
            ArtCache.remove(albumPath)
            ArtRefresh.forceBump(albumPath)
            return false
        }
        val oldRep = repIndex(albumPath)
        val newRep = if (oldRep in 0 until c) newOrder.indexOf(oldRep) else -1
        val oldNames = namesOf(albumPath)
        val newNames = newOrder.map { oldNames[it] }
        prefs.edit()
            .putInt("${keyOf(albumPath)}_rep", newRep)
            .putString(namesKey(albumPath), namesJson(newNames))
            .apply()
        bump(albumPath)
        ArtCache.remove(albumPath)
        ArtRefresh.forceBump(albumPath)
        return true
    }

    /** 추가 이미지 전부 삭제 (대표는 내장 아트로 복귀) */
    fun removeAll(albumPath: String) {
        val dir = dirOf(albumPath)
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit()
            .putInt("${keyOf(albumPath)}_count", 0)
            .putInt("${keyOf(albumPath)}_rep", -1)
            .remove(namesKey(albumPath))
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

/** 선택한 파일의 이름(소문자, 확장자 포함). 알 수 없으면 "" — 비교에서 제외됨 */
fun displayNameOf(ctx: Context, uri: Uri): String {
    var name: String? = null
    try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) name = c.getString(i)
            }
        }
    } catch (_: Exception) {
    }
    if (name.isNullOrBlank()) name = uri.lastPathSegment?.substringAfterLast('/')
    return name?.trim()?.lowercase() ?: ""
}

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

/** 관리 창 썸네일 한 칸. id = 드래그 중에도 변하지 않는 키, src = 드래그 시작 때의 디스크 인덱스 */
private data class ThumbItem(val id: Int, val src: Int, val bmp: Bitmap?)

/** 추가 이미지 관리 다이얼로그 (썸네일을 길게 누른 채 끌어서 순서 변경) */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ExtraArtsManageDialog(
    album: Album,
    store: ExtraArtsStore,
    onDismiss: () -> Unit,
    onRequestAdd: () -> Unit
) {
    val colors = LocalAppColors.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var version by remember { mutableIntStateOf(0) }
    val count = remember(album.path, version, store.versionOf(album.path)) { store.count(album.path) }
    val rep = remember(album.path, version, store.versionOf(album.path)) { store.repIndex(album.path) }

    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    // 썸네일: 드래그 중에는 이 목록의 순서를 바로 바꿔 보여 주고, 손을 떼면 저장
    val items = remember { mutableStateListOf<ThumbItem>() }
    val idGen = remember { intArrayOf(0) }
    LaunchedEffect(album.path, version, store.versionOf(album.path)) {
        val loaded = withContext(Dispatchers.IO) {
            (0 until store.count(album.path)).map { store.loadBitmap(album.path, it, 300) }
        }
        // 장수가 같으면(순서만 바뀐 경우) 키를 유지해서 깜빡임 없이 갱신
        val sameShape = loaded.size == items.size
        val fresh = loaded.mapIndexed { i, b ->
            ThumbItem(if (sameShape) items[i].id else idGen[0]++, i, b)
        }
        items.clear()
        items.addAll(fresh)
    }

    // ---- 드래그 정렬 상태 ----
    val gridState = rememberLazyGridState()
    var dragId by remember { mutableStateOf<Int?>(null) }
    var dragPointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var autoScroll by remember { mutableFloatStateOf(0f) }
    val lastDragEnd = remember { longArrayOf(0L) }

    fun cellAt(p: Offset): androidx.compose.foundation.lazy.grid.LazyGridItemInfo? =
        gridState.layoutInfo.visibleItemsInfo.firstOrNull {
            p.x >= it.offset.x && p.x < it.offset.x + it.size.width &&
                p.y >= it.offset.y && p.y < it.offset.y + it.size.height
        }

    /** 손가락이 다른 칸 위에 있으면 끌고 있는 이미지를 그 자리로 옮김 */
    fun trySwap() {
        val id = dragId ?: return
        val toId = cellAt(dragPointer)?.key as? Int ?: return
        if (toId == id) return
        val from = items.indexOfFirst { it.id == id }
        val to = items.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0) return
        items.add(to, items.removeAt(from))
    }

    fun finishDrag() {
        if (dragId == null) return
        dragId = null
        autoScroll = 0f
        lastDragEnd[0] = SystemClock.uptimeMillis()
        val order = items.map { it.src }
        if (order.withIndex().any { it.index != it.value }) {
            if (store.reorder(album.path, order)) {
                for (i in items.indices) items[i] = items[i].copy(src = i)
            } else {
                Toast.makeText(ctx, "순서를 저장하지 못했어요", Toast.LENGTH_SHORT).show()
            }
            version++
        }
    }

    /** 끌기 직후에 같이 들어오는 탭(열기/삭제)은 무시 */
    fun tapAllowed(): Boolean =
        dragId == null && SystemClock.uptimeMillis() - lastDragEnd[0] > 400

    // 가장자리에 가져가면 자동 스크롤
    LaunchedEffect(dragId) {
        if (dragId == null) return@LaunchedEffect
        while (true) {
            val d = autoScroll
            if (d != 0f) {
                gridState.dispatchRawDelta(d)
                trySwap()
            }
            delay(16)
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
                        state = gridState,
                        columns = GridCells.Adaptive(96.dp),
                        userScrollEnabled = dragId == null,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .pointerInput(album.path) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { pos ->
                                        val hit = cellAt(pos)
                                        val key = hit?.key as? Int
                                        if (hit != null && key != null) {
                                            dragId = key
                                            dragPointer = pos
                                            grab = pos - Offset(hit.offset.x.toFloat(), hit.offset.y.toFloat())
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        if (dragId != null) {
                                            change.consume()
                                            dragPointer = change.position
                                            val edge = 56.dp.toPx()
                                            val h = size.height.toFloat()
                                            val y = change.position.y
                                            autoScroll = when {
                                                y < edge -> -((edge - y) / edge) * 24f
                                                y > h - edge -> ((y - (h - edge)) / edge) * 24f
                                                else -> 0f
                                            }
                                            trySwap()
                                        }
                                    },
                                    onDragEnd = { finishDrag() },
                                    onDragCancel = { finishDrag() }
                                )
                            }
                    ) {
                        itemsIndexed(items, key = { _, t -> t.id }) { index, item ->
                            val isDragging = dragId == item.id
                            val isRep = item.src == rep
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = (if (isDragging) Modifier.zIndex(1f) else Modifier.animateItemPlacement())
                                    .graphicsLayer {
                                        if (isDragging) {
                                            // 칸 위치와 상관없이 손가락을 따라다니게 함
                                            val info = gridState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == item.id }
                                            if (info != null) {
                                                translationX = dragPointer.x - grab.x - info.offset.x
                                                translationY = dragPointer.y - grab.y - info.offset.y
                                            }
                                            scaleX = 1.08f
                                            scaleY = 1.08f
                                            alpha = 0.92f
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.placeholder)
                                        .clickable { if (tapAllowed()) viewerIndex = index }
                                ) {
                                    if (item.bmp != null) {
                                        Image(
                                            bitmap = item.bmp.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    if (isRep) {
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
                                            if (tapAllowed()) {
                                                store.remove(album.path, index)
                                                version++
                                            }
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
                                    if (isRep) "대표" else "${index + 1}",
                                    fontSize = 11.sp,
                                    color = if (isRep) colors.accent else colors.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "이미지를 누르면 크게 보입니다. (좌우로 넘기기 / 다시 누르면 닫힘)\n이미지를 길게 누른 채 끌면 순서를 바꿀 수 있어요.\n큰 화면의 「대표로 설정」으로 대표 앨범아트를 지정합니다.",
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

/** 크롭 대기 중인 이미지 (name = 원본 파일 이름) */
private class PendingArt(val bmp: Bitmap, val name: String)

/**
 * 이미지 추가 플로우 (여러 장 한 번에 선택 가능).
 * - 같은 이름이 있어도 추가 가능. 중복이 있으면 확인 후 진행.
 * - 남은 슬롯만큼만 받아 두고, 크롭이 필요한 것은 순서대로 ImageCropDialog 표시.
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
    var queue by remember { mutableStateOf<List<PendingArt>>(emptyList()) }
    var queueTotal by remember { mutableIntStateOf(0) }
    var savedCount by remember { mutableIntStateOf(0) }
    // 중복 확인 대기: 선택한 URI+이름 목록 (null이면 다이얼로그 없음)
    var pendingConfirm by remember { mutableStateOf<List<Pair<Uri, String>>?>(null) }
    var pendingDupCount by remember { mutableIntStateOf(0) }

    fun processUris(items: List<Pair<Uri, String>>) {
        scope.launch {
            val remain = ExtraArtsStore.MAX - store.count(album.path)
            if (remain <= 0) {
                Toast.makeText(ctx, "최대 ${ExtraArtsStore.MAX}장까지 추가할 수 있습니다", Toast.LENGTH_SHORT).show()
                onFinished()
                return@launch
            }
            if (items.size > remain) {
                Toast.makeText(
                    ctx,
                    "${items.size}장을 선택했지만 남은 칸은 ${remain}장입니다.\n${remain}장 이하로 다시 선택해 주세요 (추가된 이미지 없음)",
                    Toast.LENGTH_LONG
                ).show()
                onFinished()
                return@launch
            }

            val needCrop = mutableListOf<PendingArt>()
            var direct = 0
            for ((uri, name) in items) {
                val bmp = withContext(Dispatchers.IO) { loadBitmapFromUri(ctx, uri, 4096) }
                if (bmp == null) continue
                val almostSquare = isAlmostSquare(bmp.width, bmp.height)
                if (almostSquare) {
                    val toSave = if (bmp.width == bmp.height) bmp
                    else centerCropSquare(bmp, minOf(bmp.width, bmp.height))
                    val ok = withContext(Dispatchers.IO) { store.add(album.path, toSave, name) }
                    if (toSave !== bmp) toSave.recycle()
                    bmp.recycle()
                    if (ok != null) direct++
                } else {
                    needCrop.add(PendingArt(bmp, name))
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

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) {
            onFinished()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            // 이름만 모음 (중복도 그대로 포함)
            val existing = store.namesOf(album.path).filter { it.isNotEmpty() }.toMutableSet()
            val items = mutableListOf<Pair<Uri, String>>()
            var dup = 0
            withContext(Dispatchers.IO) {
                val batchSeen = mutableSetOf<String>()
                for (uri in uris) {
                    val name = displayNameOf(ctx, uri)
                    items.add(uri to name)
                    if (name.isNotEmpty()) {
                        // 이미 추가된 이름, 또는 이번 선택 안에서의 중복
                        if (name in existing || !batchSeen.add(name)) dup++
                    }
                }
            }
            if (dup > 0) {
                pendingDupCount = dup
                pendingConfirm = items
            } else {
                processUris(items)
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

    // 중복 이름 확인
    val confirmItems = pendingConfirm
    if (confirmItems != null) {
        AlertDialog(
            onDismissRequest = {
                pendingConfirm = null
                onFinished()
            },
            title = { Text("중복된 이름") },
            text = {
                Text(
                    if (pendingDupCount == 1) "중복된 이름이 있어요. 추가할까요?"
                    else "중복된 이름이 ${pendingDupCount}장 있어요. 추가할까요?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val list = confirmItems
                    pendingConfirm = null
                    processUris(list)
                }) { Text("추가") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingConfirm = null
                    onFinished()
                }) { Text("취소") }
            }
        )
    }

    val current = queue.firstOrNull()
    if (current != null) {
        val idx = queueTotal - queue.size + 1
        ImageCropDialog(
            source = current.bmp,
            progressLabel = if (queueTotal > 1) "$idx / $queueTotal" else null,
            onConfirm = { cropped ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { store.add(album.path, cropped, current.name) }
                    current.bmp.recycle()
                    if (cropped !== current.bmp) cropped.recycle()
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
                current.bmp.recycle()
                val rest = queue.drop(1)
                rest.forEach { it.bmp.recycle() }
                queue = emptyList()
                if (savedCount > 0) {
                    Toast.makeText(ctx, "${savedCount}장을 추가했어요", Toast.LENGTH_SHORT).show()
                }
                onFinished()
            }
        )
    }
}
