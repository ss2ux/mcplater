package com.ss2ux.mplater

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** SharedPreferences 키 */
object PrefKeys {
    const val BT_PAUSE_ON_CHANGE = "btPauseOnChange"       // 외부기기 추가/제거 시 일시정지 (기본 true)
    const val BT_RESUME_ON_CONNECT = "btResumeOnConnect"   // 연결 시 이어서 재생 (기본 false)
    const val SLEEP_MINUTES = "sleepMinutes"               // 0=끔, 10~60
    const val ART_SLIDE_SEC = "artSlideSec"                // 앨범아트 자동 넘김 간격(초). 3,5,7,9,11 (기본 5)
    /** 장르·앨범 아티스트 탭에서 "A · B" 를 각각 표시 (기본 true). 끄면 맨 앞 이름만 */
    const val SPLIT_ALBUM_ARTISTS = "splitAlbumArtists"
    /** 자막 글자 크기 배율. 1.0 = 기본. 범위 0.70 ~ 1.60 */
    const val LYRIC_SCALE = "lyricScale"
}

fun prefsSplitAlbumArtists(prefs: SharedPreferences): Boolean =
    prefs.getBoolean(PrefKeys.SPLIT_ALBUM_ARTISTS, true)

fun prefsBtPauseOnChange(prefs: SharedPreferences): Boolean =
    prefs.getBoolean(PrefKeys.BT_PAUSE_ON_CHANGE, true)

fun prefsBtResumeOnConnect(prefs: SharedPreferences): Boolean =
    prefs.getBoolean(PrefKeys.BT_RESUME_ON_CONNECT, false)

/** 앨범아트 슬라이드 간격(초). 허용값 외면 5 */
fun prefsArtSlideSec(prefs: SharedPreferences): Int {
    val v = prefs.getInt(PrefKeys.ART_SLIDE_SEC, 5)
    return if (v in listOf(3, 5, 7, 9, 11)) v else 5
}

/** 자막 크기 배율. 0.70 ~ 1.60, 기본 1.0 */
fun prefsLyricScale(prefs: SharedPreferences): Float {
    val v = prefs.getFloat(PrefKeys.LYRIC_SCALE, 1.0f)
    return v.coerceIn(0.70f, 1.60f)
}

@Composable
fun SettingsScreen(
    folder: String?,
    albumCount: Int,
    themeIdx: Int,
    onTheme: (Int) -> Unit,
    scanning: Boolean,
    onSelectFolder: () -> Unit,
    onRescan: () -> Unit,
    onOpenTabOrder: () -> Unit,
    onOpenStatus: () -> Unit,
    prefs: SharedPreferences,
    sleepMinutes: Int,
    onSleepMinutes: (Int) -> Unit,
    sleepRemainingMs: Long,
    splitAlbumArtists: Boolean,
    onSplitAlbumArtists: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    var btPause by remember {
        mutableStateOf(prefsBtPauseOnChange(prefs))
    }
    var btResume by remember {
        mutableStateOf(prefsBtResumeOnConnect(prefs))
    }

    BackHandler(onBack = onClose)

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "뒤로", tint = colors.textPrimary)
            }
            Text("설정", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            // ---- 음악 폴더 ----
            SectionTitle("음악 폴더")
            Text(
                text = when {
                    folder == null -> "폴더가 선택되지 않았습니다"
                    else -> "폴더: ${folder.ifEmpty { "(전체)" }} · 앨범 ${albumCount}개"
                },
                fontSize = 14.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
            SettingsRow(label = "폴더 선택", onClick = onSelectFolder)
            SettingsRow(
                label = if (scanning) "새 음악 찾는 중..." else "새 음악 찾기",
                enabled = !scanning,
                onClick = onRescan
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 테마 ----
            SectionTitle("테마")
            ThemeMode.values().forEachIndexed { i, m ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTheme(i) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = i == themeIdx, onClick = { onTheme(i) })
                    Text(m.label, color = colors.textPrimary)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 탭 ----
            SectionTitle("탭")
            SettingsRow(label = "탭 순서 변경", onClick = onOpenTabOrder)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 장르 · 앨범 아티스트 ----
            SectionTitle("장르 · 앨범 아티스트")
            SettingsSwitch(
                label = "여러 이름(·구분)을 각각 표시",
                checked = splitAlbumArtists,
                onChecked = { v ->
                    prefs.edit().putBoolean(PrefKeys.SPLIT_ALBUM_ARTISTS, v).apply()
                    onSplitAlbumArtists(v)
                }
            )
            Text(
                "켜면 태그의 「A · B」(중점으로 구분)를 장르·앨범 아티스트 목록에서 A와 B에 각각 넣습니다. 끄면 맨 앞 이름만 씁니다. 이름 안의 / 는 나누지 않습니다.",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp, top = 0.dp, end = 12.dp, bottom = 8.dp)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 블루투스 / 외부 기기 ----
            SectionTitle("블루투스 · 외부 기기")
            SettingsSwitch(
                label = "기기 추가/제거 시 일시정지",
                checked = btPause,
                onChecked = { v ->
                    btPause = v
                    prefs.edit().putBoolean(PrefKeys.BT_PAUSE_ON_CHANGE, v).apply()
                }
            )
            Text(
                "유선·블루투스 헤드셋 등이 연결되거나 끊길 때 재생을 멈춥니다.",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp, top = 0.dp, end = 12.dp, bottom = 8.dp)
            )
            SettingsSwitch(
                label = "연결 후 이어서 재생",
                checked = btResume,
                onChecked = { v ->
                    btResume = v
                    prefs.edit().putBoolean(PrefKeys.BT_RESUME_ON_CONNECT, v).apply()
                }
            )
            Text(
                "외부 기기가 연결되면 재생을 다시 시작합니다. (위 일시정지와 함께 켜면 연결 시에는 재생이 우선됩니다.)",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp, top = 0.dp, end = 12.dp, bottom = 4.dp)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 앨범아트 슬라이드 ----
            SectionTitle("앨범아트 슬라이드")
            var artSlideSec by remember { mutableStateOf(prefsArtSlideSec(prefs)) }
            Text(
                "전체 재생 화면에서 추가 이미지를 자동으로 넘길 때 간격입니다.",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
            )
            listOf(3, 5, 7, 9, 11).forEach { sec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            artSlideSec = sec
                            prefs.edit().putInt(PrefKeys.ART_SLIDE_SEC, sec).apply()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = artSlideSec == sec,
                        onClick = {
                            artSlideSec = sec
                            prefs.edit().putInt(PrefKeys.ART_SLIDE_SEC, sec).apply()
                        }
                    )
                    Text("${sec}초", color = colors.textPrimary)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 취침 예약 ----
            SectionTitle("취침 예약")
            if (sleepMinutes > 0 && sleepRemainingMs > 0) {
                val min = (sleepRemainingMs / 60000).toInt()
                val sec = ((sleepRemainingMs % 60000) / 1000).toInt()
                Text(
                    "남은 시간: %d:%02d".format(min, sec),
                    fontSize = 14.sp,
                    color = colors.accent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            val sleepOptions = listOf(0, 10, 20, 30, 40, 50, 60)
            sleepOptions.forEach { m ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSleepMinutes(m) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = sleepMinutes == m, onClick = { onSleepMinutes(m) })
                    Text(
                        if (m == 0) "끔" else "${m}분 후 정지",
                        color = colors.textPrimary
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 자막 크기 ----
            SectionTitle("자막 크기")
            var lyricScale by remember { mutableFloatStateOf(prefsLyricScale(prefs)) }
            Text(
                "재생 화면 자막 글자 크기입니다. 기본값 1.0",
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    String.format("%.2f", lyricScale),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Slider(
                    value = lyricScale,
                    onValueChange = { v ->
                        // 0.05 단위로 스냅
                        val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0.70f, 1.60f)
                        lyricScale = snapped
                        prefs.edit().putFloat(PrefKeys.LYRIC_SCALE, snapped).apply()
                    },
                    valueRange = 0.70f..1.60f,
                    steps = 17, // (1.60-0.70)/0.05 - 1 = 17
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        lyricScale = 1.0f
                        prefs.edit().putFloat(PrefKeys.LYRIC_SCALE, 1.0f).apply()
                    }
                ) {
                    Text("초기화", color = colors.accent)
                }
            }
            Text(
                "미리보기 · Aa 가나다",
                fontSize = (16f * lyricScale).sp,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.textSecondary.copy(alpha = 0.3f))

            // ---- 기타 ----
            SectionTitle("기타")
            SettingsRow(label = "저장 상태 확인", onClick = onOpenStatus)

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val colors = LocalAppColors.current
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = colors.textSecondary,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun SettingsRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label,
            modifier = Modifier.fillMaxWidth(),
            color = if (enabled) colors.textPrimary else colors.textSecondary
        )
    }
}

@Composable
private fun SettingsSwitch(
    label: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChecked(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
