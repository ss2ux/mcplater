package com.ss2ux.mplater

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

// ---------------- 초성 / 글자 구분 ----------------

private const val CHOSUNG_ALL = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
private const val CHOSUNG_MERGED = "ㄱㄱㄴㄷㄷㄹㅁㅂㅂㅅㅅㅇㅈㅈㅊㅋㅌㅍㅎ"  // 쌍자음은 ㄱ ㄷ ㅂ ㅅ ㅈ에 합침

/** 인덱스 바에 나오는 글자의 전체 순서: ㄱ~ㅎ → A~Z → # */
val INDEX_ORDER: List<String> =
    "ㄱㄴㄷㄹㅁㅂㅅㅇㅈㅊㅋㅌㅍㅎ".map { it.toString() } +
            ('A'..'Z').map { it.toString() } +
            listOf("#")

/** 이름의 첫 글자를 인덱스 글자로 바꿈 (한글=초성, 영문=대문자, 나머지=#) */
fun indexLabel(name: String): String {
    val c = name.trim().firstOrNull() ?: return "#"
    if (c in '\uAC00'..'\uD7A3') {
        val i = (c - '\uAC00') / 588
        return CHOSUNG_MERGED[i].toString()
    }
    val j = CHOSUNG_ALL.indexOf(c)
    if (j >= 0) return CHOSUNG_MERGED[j].toString()
    val u = c.uppercaseChar()
    if (u in 'A'..'Z') return u.toString()
    return "#"
}

private fun labelOrder(label: String): Int {
    val i = INDEX_ORDER.indexOf(label)
    return if (i >= 0) i else INDEX_ORDER.size
}

/** 이름 순 정렬 기준: 한글(ㄱ~ㅎ) → 영문(A~Z) → 기타(#) */
fun <T> nameComparator(nameOf: (T) -> String): Comparator<T> =
    compareBy<T>({ labelOrder(indexLabel(nameOf(it))) }, { nameOf(it).trim().lowercase() })

/** 이름 목록(이미 이름 순으로 정렬됨)에서 글자별 첫 항목의 위치 */
fun firstIndexByLabel(names: List<String>): LinkedHashMap<String, Int> {
    val map = LinkedHashMap<String, Int>()
    names.forEachIndexed { i, n ->
        val l = indexLabel(n)
        if (!map.containsKey(l)) map[l] = i
    }
    return map
}

// ---------------- 화면 부품 ----------------

/**
 * content(목록) 위에 오른쪽 가장자리 인덱스 바와, 누르는 동안 보이는 글자 풍선을 겹쳐 그림.
 * labels가 4개 미만이면 인덱스 바를 그리지 않음.
 */
@Composable
fun IndexScaffold(
    labels: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = LocalAppColors.current
    var active by remember { mutableStateOf<String?>(null) }
    var lastActive by remember { mutableStateOf("") }
    Box(modifier = modifier) {
        content()
        if (labels.size >= 4) {
            IndexStrip(
                labels = labels,
                active = active,
                onActive = { l ->
                    active = l
                    if (l != null) lastActive = l
                },
                onSelect = onSelect,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
            AnimatedVisibility(
                visible = active != null,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(250)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.surface.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        lastActive,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }
            }
        }
    }
}

/** 눈에 덜 띄는 얇은 글자 줄. 누르거나 위아래로 끌면 해당 글자로 이동 */
@Composable
private fun IndexStrip(
    labels: List<String>,
    active: String?,
    onActive: (String?) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val density = LocalDensity.current
    var heightPx by remember { mutableStateOf(0) }
    val minSlotPx = with(density) { 12.dp.toPx() }

    // 화면이 낮아 글자가 겹치면 일부 글자를 건너뛰고 표시
    val shown = remember(labels, heightPx) {
        val fit = if (heightPx > 0) (heightPx / minSlotPx).toInt().coerceAtLeast(2) else labels.size
        if (labels.size <= fit) labels
        else {
            val step = ceil(labels.size.toDouble() / fit).toInt()
            labels.filterIndexed { i, _ -> i % step == 0 }
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 12.dp)
            .width(22.dp)
            .onSizeChanged { heightPx = it.height }
            .pointerInput(shown) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last: String? = null
                    fun pick(y: Float) {
                        if (shown.isEmpty()) return
                        val h = size.height.toFloat()
                        if (h <= 0f) return
                        val i = ((y / h) * shown.size).toInt().coerceIn(0, shown.size - 1)
                        val l = shown[i]
                        if (l != last) {
                            last = l
                            onActive(l)
                            onSelect(l)
                        }
                    }
                    pick(down.position.y)
                    down.consume()
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull()
                        if (change != null) {
                            pick(change.position.y)
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    onActive(null)
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        shown.forEach { l ->
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val on = l == active
                Text(
                    l,
                    fontSize = 9.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f)
                )
            }
        }
    }
}
