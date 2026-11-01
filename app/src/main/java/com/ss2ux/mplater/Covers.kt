package com.ss2ux.mplater

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 대표 앨범아트 선택 저장소. "어느 그룹의 대표 = 어느 앨범(폴더경로)"만 기억함.
 * 키: 플레이리스트 = "pl:번호", 아티스트 = "artist:이름", 장르(앨범 아티스트) = "genre:이름"
 * 음악 파일이나 이미지 파일은 전혀 건드리지 않고, 설정 파일(SharedPreferences)에 글자만 저장함.
 */
class CoverStore private constructor(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("covers", Context.MODE_PRIVATE)

    /** 대표가 바뀔 때마다 올라가서 화면이 다시 읽게 함 */
    var version by mutableStateOf(0)
        private set

    fun pathOf(key: String): String? {
        val v = version
        return if (v >= 0) prefs.getString(key, null) else null
    }

    fun set(key: String, albumPath: String) {
        prefs.edit().putString(key, albumPath).apply()
        version++
    }

    fun clear(key: String) {
        prefs.edit().remove(key).apply()
        version++
    }

    /** 고른 대표 앨범이 목록에 있으면 그것, 없으면(안 골랐거나 사라졌으면) null */
    fun pick(key: String, albums: List<Album>): Album? {
        val p = pathOf(key) ?: return null
        return albums.firstOrNull { it.path == p }
    }

    companion object {
        @Volatile
        private var instance: CoverStore? = null

        fun get(ctx: Context): CoverStore {
            return instance ?: synchronized(this) {
                instance ?: CoverStore(ctx.applicationContext).also { instance = it }
            }
        }
    }
}

@Composable
fun rememberCoverStore(): CoverStore = CoverStore.get(LocalContext.current)

/** 대표 앨범 고르기 창: 속한 앨범들의 앨범아트를 보여주고 하나를 누르면 그것이 대표가 됨 */
@Composable
fun CoverPickerDialog(
    title: String,
    albums: List<Album>,
    currentPath: String?,
    onPick: (Album) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (albums.isEmpty()) {
                Text("고를 수 있는 앨범이 없습니다", color = colors.textSecondary)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(96.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                ) {
                    items(albums, key = { it.path }) { a ->
                        val selected = a.path == currentPath
                        Column(modifier = Modifier.clickable { onPick(a) }) {
                            Box {
                                AlbumArt(a, Modifier.fillMaxWidth().aspectRatio(1f))
                                if (selected) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "현재 대표",
                                        tint = colors.accent,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    )
                                }
                            }
                            Text(
                                a.name, fontSize = 11.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onReset) { Text("기본으로") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
