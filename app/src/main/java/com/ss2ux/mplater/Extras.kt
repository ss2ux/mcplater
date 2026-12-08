package com.ss2ux.mplater

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.sp

/** 검색 화면일 때 tab 값으로 쓰는 특수 번호 (0~4는 실제 탭) */
const val SEARCH_TAB = 99

/** 기본 탭 순서: 좋아요 / 앨범 / 장르 / 아티스트 / 앨범 아티스트 / 플레이리스트 */
val DEFAULT_TAB_ORDER = listOf(0, 1, 3, 2, 5, 4)

/** 저장된 탭 순서를 읽음. 값이 이상하면 기본 순서 */
fun loadTabOrder(prefs: SharedPreferences): List<Int> {
    val default = DEFAULT_TAB_ORDER
    val saved = prefs.getString("tabOrder", null) ?: return default
    val list = saved.split(',').mapNotNull { it.trim().toIntOrNull() }
    return if (list.size == default.size && list.toSet() == default.toSet()) list else default
}

fun saveTabOrder(prefs: SharedPreferences, order: List<Int>) {
    prefs.edit().putString("tabOrder", order.joinToString(",")).apply()
}

/** 폴더(앨범) 단위 검색: 폴더 이름 / 아티스트 / 앨범 아티스트 / 장르 / 곡 제목에 검색어가 들어 있으면 포함 */
fun searchAlbums(albums: List<Album>, query: String): List<Album> {
    val k = query.trim().lowercase()
    if (k.isEmpty()) return emptyList()
    return albums.filter { a ->
        a.name.lowercase().contains(k) ||
            a.artist.lowercase().contains(k) ||
            a.albumArtist.lowercase().contains(k) ||
            a.genre.lowercase().contains(k) ||
            a.artists.any { it.lowercase().contains(k) } ||
            a.tracks.any { it.title.lowercase().contains(k) }
    }.sortedWith(nameComparator<Album> { it.name })
}

/** 검색 결과 카드의 보조 문구: 곡 제목으로만 걸린 앨범은 "♪ 곡 제목"을 보여 주고, 나머지는 아티스트 */
fun searchSubtitle(a: Album, query: String): String {
    val k = query.trim().lowercase()
    if (k.isEmpty()) return a.artist
    val byAlbum = a.name.lowercase().contains(k) ||
        a.artist.lowercase().contains(k) ||
        a.albumArtist.lowercase().contains(k) ||
        a.genre.lowercase().contains(k) ||
        a.artists.any { it.lowercase().contains(k) }
    if (byAlbum) return a.artist
    val t = a.tracks.firstOrNull { it.title.lowercase().contains(k) } ?: return a.artist
    return "♪ " + t.title
}

/** 검색 입력줄 (열리면 바로 입력할 수 있게 포커스) */
@Composable
fun SearchBar(
    query: String,
    onChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focus.requestFocus()
        } catch (e: Exception) {
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onChange,
            singleLine = true,
            placeholder = { Text("폴더, 아티스트, 장르, 곡 제목 검색", fontSize = 13.sp) },
            modifier = Modifier.weight(1f).focusRequester(focus)
        )
        TextButton(onClick = onClose) { Text("닫기") }
    }
}

private fun swapped(order: List<Int>, a: Int, b: Int): List<Int> {
    val m = order.toMutableList()
    val t = m[a]
    m[a] = m[b]
    m[b] = t
    return m
}

/** 상위 탭 순서 변경 창 (▲▼로 이동, 바꾸는 즉시 저장) */
@Composable
fun TabOrderDialog(
    order: List<Int>,
    onChange: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("탭 순서 변경") },
        text = {
            Column {
                order.forEachIndexed { pos, id ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(TAB_TITLES[id], modifier = Modifier.weight(1f))
                        TextButton(
                            enabled = pos > 0,
                            onClick = { onChange(swapped(order, pos, pos - 1)) }
                        ) { Text("▲") }
                        TextButton(
                            enabled = pos < order.size - 1,
                            onClick = { onChange(swapped(order, pos, pos + 1)) }
                        ) { Text("▼") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("완료") }
        },
        dismissButton = {
            TextButton(onClick = { onChange(DEFAULT_TAB_ORDER) }) { Text("처음 순서로") }
        }
    )
}

/** 저장 중 생긴 오류를 prefs에 남긴다 (저장 상태 확인 창에서 보여 줌) */
fun logStoreError(context: android.content.Context, where: String, e: Throwable) {
    try {
        context.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .edit().putString("storeError", where + ": " + e.toString().take(300)).commit()
    } catch (t: Throwable) {
    }
}
