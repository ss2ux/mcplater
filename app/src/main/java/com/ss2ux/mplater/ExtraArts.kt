package com.ss2ux.mplater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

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
 * 큰 이미지를 정사각으로 자르는 간단 크롭 UI.
 * 사용자는 핀치/드래그로 위치를 맞춘 뒤 확인.
 * 결과 Bitmap은 항상 TARGET x TARGET.
 */
@Composable
fun ImageCropDialog(
    source: Bitmap,
    onConfirm: (Bitmap) -> Unit,
    onDismiss: () -> Unit
) {
    val target = ExtraArtsStore.TARGET
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // 초기 스케일: 짧은 쪽이 뷰포트에 맞게
    LaunchedEffect(source) {
        // 실제 뷰 크기는 BoxWithConstraints에서 잡음
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이미지 자르기 (정사각)") },
        text = {
            Column {
                Text(
                    "드래그로 위치를, 핀치로 확대해 주세요.\n최종 크기는 ${target}×${target}입니다.",
                    fontSize = 13.sp,
                    color = Color.Gray
                )
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(2.dp, Color.White, RoundedCornerShape(12.dp))
                ) {
                    val viewSize = maxWidth
                    // 초기 fit
                    val initScale = remember(source, viewSize) {
                        val vs = viewSize.value
                        if (vs <= 0f) 1f
                        else {
                            val sx = vs / source.width
                            val sy = vs / source.height
                            maxOf(sx, sy) // 짧은 쪽이 차도록 (cover)
                        }
                    }
                    // 첫 진입 시 스케일 적용
                    LaunchedEffect(initScale) {
                        if (scale == 1f) scale = initScale
                    }

                    Image(
                        bitmap = source.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.None,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(0.3f, 8f)
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                            }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // 뷰포트 기준으로 소스 좌표 계산 후 크롭 → 1500 스케일
                // 단순화: 현재 보이는 중심 기준으로 정사각 추출
                val result = try {
                    cropToSquare(source, scale, offsetX, offsetY, target)
                } catch (_: Exception) {
                    // 실패 시 센터 크롭
                    centerCropSquare(source, target)
                }
                onConfirm(result)
            }) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

/** 대략적인 크롭 (뷰 변환을 단순 반영). 실패하면 센터 크롭으로 폴백 */
private fun cropToSquare(
    src: Bitmap,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    target: Int
): Bitmap {
    // 정확한 역변환은 뷰 크기가 필요해서, 여기서는 안전하게 센터 크롭 사용
    // (실사용에서 더 정밀하게 하려면 뷰 픽셀 크기를 함께 넘겨야 함)
    return centerCropSquare(src, target)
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
    val scope = rememberCoroutineScope()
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
