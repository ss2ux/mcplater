package com.ss2ux.mplater

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 현재 곡의 내장 아트를 큰 해상도로 로드 (없으면 앨범 대표 아트). 추가 이미지 대표가 있으면 그걸 우선. */
@Composable
internal fun rememberCover(album: Album?, track: Track?): Bitmap? {
    val context = LocalContext.current
    val artVer = ArtRefresh.versionOf(album?.path)   // 앨범아트 갱신 시 다시 읽기
    val extraVer = album?.path?.let { ExtraArtsStore.get(context).versionOf(it) } ?: 0
    val bmp by produceState<Bitmap?>(null, track?.id, artVer, extraVer) {
        value = withContext(Dispatchers.IO) {
            var b: Bitmap? = null
            // 추가 이미지 대표가 있으면 우선 (플레이어 큰 아트도 동일)
            if (album != null) {
                b = ExtraArtsStore.get(context).loadRepBitmap(album.path, 1000)
            }
            if (b == null && track != null) {
                b = ArtDiskCache.thumb(context, track.id, track.uri, 1000)
            }
            if (b == null && album != null) b = loadArt(context, album)
            b
        }
    }
    return bmp
}

/** 앨범아트에서 대표색을 뽑아 "검정과 어울리게" 어둡게 가공 */
internal suspend fun extractThemeColor(bmp: Bitmap): Color? = withContext(Dispatchers.Default) {
    try {
        val small = Bitmap.createScaledBitmap(bmp, 96, 96, true)
        val p = Palette.from(small).maximumColorCount(16).generate()
        val sw = p.darkMutedSwatch ?: p.mutedSwatch ?: p.dominantSwatch ?: p.vibrantSwatch
        if (sw == null) {
            null
        } else {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(sw.rgb, hsl)
            // 배경 그라데이션이 화면 전체에서 보이도록 채도·명도를 조금 살림
            hsl[1] = (hsl[1] * 1.15f).coerceIn(0.25f, 0.78f)
            hsl[2] = hsl[2].coerceIn(0.28f, 0.48f)
            Color(ColorUtils.HSLToColor(hsl))
        }
    } catch (e: Throwable) {
        null
    }
}

/** 재생 화면용 큰 앨범아트 */
@Composable
fun BigArt(bmp: Bitmap?, description: String?, modifier: Modifier = Modifier) {
    Box(
        // 살짝만 둥근 사각형 (이전 28dp 보다 샤프)
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = bmp,
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(400),
            label = "bigArt"
        ) { b ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (b != null) {
                    Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = description,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("♪", fontSize = 64.sp, color = PDim)
                }
            }
        }
    }
}
