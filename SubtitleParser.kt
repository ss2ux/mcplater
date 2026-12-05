package com.ss2ux.mplater

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** startMs < 0 이면 시간 없음(평문 대본). srcIdx: 원본 줄/블록 번호 */
data class Cue(val startMs: Long, val endMs: Long, val text: String, val srcIdx: Int = -1) {
    val hasTime: Boolean get() = startMs >= 0
}

/** 시간이 하나라도 있으면 동기화 가능 */
fun cuesAreTimed(cues: List<Cue>): Boolean = cues.any { it.hasTime }

data class SubtitleResult(
    val fileName: String?,      // 찾은 자막 파일 이름 (없으면 null)
    val cues: List<Cue>,
    val error: String? = null,  // 읽기 중 오류가 났을 때 메시지
    val docId: String? = null   // 자막 파일의 documentId (수정 저장용)
)

/** 디코딩 결과 + 원래 인코딩 정보 (저장할 때 같은 인코딩/BOM으로 되돌리기 위함) */
class DecodedSubtitle(val text: String, val charset: Charset, val bom: ByteArray)

/** 바이트 -> 문자열. UTF-8 엄격 검사에 실패하면 CP949(EUC-KR)로 다시 해석 */
fun decodeSubtitle(bytes: ByteArray): String = decodeSubtitleEx(bytes).text

fun decodeSubtitleEx(bytes: ByteArray): DecodedSubtitle {
    var b = bytes
    if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) {
        return DecodedSubtitle(String(b, 2, b.size - 2, Charsets.UTF_16LE), Charsets.UTF_16LE, b.copyOfRange(0, 2))
    }
    if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) {
        return DecodedSubtitle(String(b, 2, b.size - 2, Charsets.UTF_16BE), Charsets.UTF_16BE, b.copyOfRange(0, 2))
    }
    var bom = ByteArray(0)
    if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
        bom = b.copyOfRange(0, 3)
        b = b.copyOfRange(3, b.size)
    }
    return try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        DecodedSubtitle(decoder.decode(ByteBuffer.wrap(b)).toString(), Charsets.UTF_8, bom)
    } catch (e: CharacterCodingException) {
        val cs = try {
            Charset.forName("x-windows-949")
        } catch (e2: Exception) {
            Charset.forName("EUC-KR")
        }
        DecodedSubtitle(String(b, cs), cs, ByteArray(0))
    }
}

/** 파일 확장자(와 내용)로 형식 판단: "lrc" / "srt" / "text"(평문·부분 시간) / null */
private fun subtitleKind(fileName: String, text: String): String? =
    when (fileName.substringAfterLast('.').lowercase()) {
        "lrc" -> "lrc"
        // .txt: 시간 있으면 srt/lrc, 없어도 평문 대본으로 읽음
        "txt" -> when {
            text.contains("-->") -> "srt"
            else -> "text"  // 순수 대본 또는 [mm:ss]가 섞인 줄
        }
        else -> "srt"
    }

private fun normalizeNewlines(raw: String): String = raw.replace("\r\n", "\n").replace('\r', '\n')

/** 파일 확장자에 따라 lrc / srt·vtt / 평문 파서를 선택 */
fun parseSubtitle(fileName: String, rawText: String): List<Cue> {
    val text = normalizeNewlines(rawText)
    return when (subtitleKind(fileName, text)) {
        "lrc" -> parseLrc(text)
        "srt" -> parseSrtVtt(text)
        "text" -> parseTextScript(text)
        else -> emptyList()
    }
}

/**
 * 평문 대본(+ 일부 줄만 LRC 시간이 있는 경우).
 * 빈 줄은 건너뛰고, 시간이 없는 줄은 startMs = -1.
 */
private fun parseTextScript(text: String): List<Cue> {
    val cues = ArrayList<Cue>()
    val timed = ArrayList<Pair<Int, Long>>() // cue index, start
    for ((li, line) in text.split('\n').withIndex()) {
        val raw = line.trimEnd()
        if (raw.isBlank()) continue
        val l = raw.trim()
        if (l.startsWith("[") && !lrcTimeRegex.containsMatchIn(l) && l.contains(':') && !l.contains("]")) {
            // [ar:..] 같은 메타는 스킵
            if (Regex("""^\[[a-zA-Z]+:""").containsMatchIn(l)) continue
        }
        val matches = lrcTimeRegex.findAll(l).toList()
        if (matches.isNotEmpty()) {
            val content = l.substring(matches.last().range.last + 1)
                .replace(lrcWordTagRegex, "").trim()
            if (content.isBlank()) continue
            val m = matches.last()
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val frac = parseLrcFractionMs(m.groupValues[3])
            val start = ((min * 60 + sec) * 1000 + frac).coerceAtLeast(0L)
            timed.add(cues.size to start)
            cues.add(Cue(start, start + 5000, content, li))
        } else {
            // 순수 텍스트 줄
            if (l.startsWith("[") && l.endsWith("]") && !l.contains(" ")) continue // [ti:..] 등
            cues.add(Cue(-1L, -1L, l, li))
        }
    }
    // 시간 있는 줄의 endMs 보정
    val timedSorted = timed.sortedBy { it.second }
    for (i in timedSorted.indices) {
        val (ci, start) = timedSorted[i]
        val end = if (i + 1 < timedSorted.size) timedSorted[i + 1].second else start + 5000
        val c = cues[ci]
        cues[ci] = c.copy(endMs = end)
    }
    return cues
}

/** LRC 소수부 → ms. 1~2자리=센티초(×10), 3자리=밀리초 */
private fun parseLrcFractionMs(raw: String): Long {
    if (raw.isEmpty()) return 0L
    val digits = raw.filter { it.isDigit() }
    if (digits.isEmpty()) return 0L
    return when (digits.length) {
        1, 2 -> (digits.toLongOrNull() ?: 0L) * 10L   // centiseconds
        else -> digits.take(3).toLongOrNull() ?: 0L    // milliseconds
    }.coerceIn(0L, 999L)
}

private fun formatLrcTime(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    val m = t / 60000
    val s = (t % 60000) / 1000
    val frac = (t % 1000).toInt()
    // 밀리초 3자리로 저장해 찍기↔재생 왕복 오차를 줄임
    return "%02d:%02d.%03d".format(m, s, frac)
}

private val lrcTimeRegex = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]""")
private val lrcOffsetRegex = Regex("""^\[offset:\s*(-?\d+)\s*\]""", RegexOption.IGNORE_CASE)
private val lrcWordTagRegex = Regex("""<\d+:\d+(?:[.:]\d+)?>""")

private fun parseLrc(text: String): List<Cue> {
    var offset = 0L
    val raw = ArrayList<Triple<Long, String, Int>>()
    for ((li, line) in text.split('\n').withIndex()) {
        val l = line.trim()
        if (l.isEmpty()) continue
        val offMatch = lrcOffsetRegex.find(l)
        if (offMatch != null) {
            offset = offMatch.groupValues[1].toLongOrNull() ?: 0L
            continue
        }
        val matches = lrcTimeRegex.findAll(l).toList()
        if (matches.isEmpty()) continue  // [ar:..], [ti:..] 같은 정보 줄은 무시
        val content = l.substring(matches.last().range.last + 1)
            .replace(lrcWordTagRegex, "").trim()
        for (m in matches) {
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val frac = parseLrcFractionMs(m.groupValues[3])
            // 기존과 동일: 파일 [offset:] 값을 태그 시각에서 빼서 재생 위치로 씀
            val start = ((min * 60 + sec) * 1000 + frac - offset).coerceAtLeast(0L)
            raw.add(Triple(start, content, li))
        }
    }
    val sorted = raw.sortedBy { it.first }
    val cues = ArrayList<Cue>()
    for (i in sorted.indices) {
        val (start, content, li) = sorted[i]
        val end = if (i + 1 < sorted.size) sorted[i + 1].first else start + 5000
        if (content.isNotBlank()) cues.add(Cue(start, end, content, li))
    }
    return cues
}

private val blockSplitRegex = Regex("""\n[ \t]*\n""")
private val tagRegex = Regex("""<[^>]+>""")
private val assTagRegex = Regex("""\{\\[^}]*\}""")

private val trimChars = charArrayOf('\uFEFF', '\n', ' ')

/** 앞뒤 공백/BOM을 뺀 구간 [시작, 끝) */
private fun trimBounds(text: String): Pair<Int, Int> {
    var s = 0
    var e = text.length
    while (s < e && text[s] in trimChars) s++
    while (e > s && text[e - 1] in trimChars) e--
    return s to e
}

/** 빈 줄로 나뉜 블록들의 [시작, 끝) 위치 */
private fun blockRanges(core: String): List<Pair<Int, Int>> {
    val out = ArrayList<Pair<Int, Int>>()
    var pos = 0
    for (m in blockSplitRegex.findAll(core)) {
        out.add(pos to m.range.first)
        pos = m.range.last + 1
    }
    out.add(pos to core.length)
    return out
}

private fun parseSrtVtt(text: String): List<Cue> {
    val cues = ArrayList<Cue>()
    val (ts, te) = trimBounds(text)
    val core = text.substring(ts, te)
    for ((bi, range) in blockRanges(core).withIndex()) {
        val block = core.substring(range.first, range.second)
        val lines = block.split('\n')
        if (lines.isEmpty()) continue
        val first = lines[0].trim()
        if (first.startsWith("NOTE") || first.startsWith("STYLE") || first.startsWith("REGION")) continue
        val idx = lines.indexOfFirst { it.contains("-->") }
        if (idx < 0) continue
        val parts = lines[idx].split("-->")
        if (parts.size < 2) continue
        val start = parseTimestamp(parts[0].trim()) ?: continue
        val end = parseTimestamp(parts[1].trim().substringBefore(' ')) ?: continue
        val body = lines.drop(idx + 1).joinToString("\n")
            .replace(tagRegex, "")
            .replace(assTagRegex, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
        if (body.isNotEmpty()) cues.add(Cue(start, end, body, bi))
    }
    return cues.sortedBy { it.startMs }
}

/** "01:02:03,456" / "02:03.456" / "00:00:03.5" 형태를 밀리초로 */
private fun parseTimestamp(s: String): Long? {
    val p = s.replace(',', '.').split(':')
    if (p.size !in 2..3) return null
    return try {
        val h = if (p.size == 3) p[0].toLong() else 0L
        val m = p[p.size - 2].toLong()
        val secParts = p.last().split('.')
        val sec = secParts[0].toLong()
        val ms = if (secParts.size > 1) secParts[1].padEnd(3, '0').take(3).toLong() else 0L
        ((h * 60 + m) * 60 + sec) * 1000 + ms
    } catch (e: NumberFormatException) {
        null
    }
}

/** 재생 위치(ms)에 해당하는 줄의 인덱스(이진 탐색). 시간 없는 대본이면 -1 */
fun findCueIndex(cues: List<Cue>, positionMs: Long): Int {
    if (!cuesAreTimed(cues)) return -1
    // 시간 없는 줄이 섞여 있으면 시간 있는 줄만 대상
    var lo = 0
    var hi = cues.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val start = cues[mid].startMs
        if (start < 0) {
            // 이진 탐색 깨지지 않게 앞쪽 미시간 줄은 스킵 방향으로
            if (mid + 1 <= hi && cues[mid + 1].startMs >= 0 && cues[mid + 1].startMs <= positionMs) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
            continue
        }
        if (start <= positionMs) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/** 파일 이름 비교용: 한글 자모 분리(NFD) 차이를 없애고(NFC) 소문자로 */
private fun normName(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC).lowercase()

/**
 * 곡이 있는 폴더(albumPath = MediaStore RELATIVE_PATH, 예: "Music/앨범1/") 한 곳만 읽어
 * 같은 이름의 자막을 찾아 파싱한다. 백그라운드 스레드에서 호출할 것.
 * 찾는 이름(앞에서부터 우선): lrc -> vtt -> srt -> txt (각각 곡.mp3.확장자 / 곡.확장자)
 *   ("곡.mp3"는 곡 파일의 전체 이름이라 mp3, wav, flac, m4a 등 모든 확장자에 똑같이 적용됨)
 * .txt 는 시간 없어도 같은 이름이면 평문 대본으로 읽는다.
 */
fun loadSubtitle(
    context: Context,
    treeUri: Uri,
    albumPath: String,
    displayName: String
): SubtitleResult {
    return try {
        val dirDocId = "primary:" + albumPath.trimEnd('/')
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
        val files = HashMap<String, String>() // 정규화한 소문자 파일명 -> documentId
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val docId = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                files[normName(name)] = docId
            }
        }

        val base = displayName.substringBeforeLast('.', displayName)
        val candidates = ArrayList<String>()
        for (ext in listOf("lrc", "vtt", "srt", "txt")) {
            candidates.add(normName("$displayName.$ext"))  // 곡.mp3.vtt, 곡.wav.vtt, 곡.mp3.txt ...
            candidates.add(normName("$base.$ext"))         // 곡.vtt, 곡.txt ...
        }

        var fallback: SubtitleResult? = null
        for (key in candidates.distinct()) {
            val docId = files[key] ?: continue
            val isTxt = key.endsWith(".txt")
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val bytes = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            if (bytes == null) {
                if (!isTxt && fallback == null) fallback = SubtitleResult(key, emptyList(), "파일을 열 수 없음", docId)
                continue
            }
            if (isTxt && bytes.size > 2_000_000) continue   // 너무 큰 txt는 자막이 아닌 것으로 봄
            val cues = parseSubtitle(key, decodeSubtitle(bytes))
            if (cues.isNotEmpty()) return SubtitleResult(key, cues, null, docId)
            if (fallback == null) fallback = SubtitleResult(key, cues, null, docId)
        }
        fallback ?: SubtitleResult(null, emptyList())
    } catch (e: Throwable) {
        SubtitleResult(null, emptyList(), e.message ?: e.toString())
    }
}

// ------------------------------------------------------------------
// 자막 수정 저장
// ------------------------------------------------------------------

data class SaveEditResult(
    val result: SubtitleResult?,   // 저장 후 다시 읽은 자막 (실패하면 null)
    val error: String?,            // 실패 사유
    val note: String? = null       // 성공했지만 알려줄 내용 (예: 인코딩이 바뀜)
)

/** srt/vtt: 수정할 줄의 본문 부분만 바꿔 끼움. 시간·번호·다른 줄은 원본 그대로 유지 */
private fun patchSrtVtt(isVtt: Boolean, text: String, cue: Cue, newBody: String): String? {
    val (ts, te) = trimBounds(text)
    val core = text.substring(ts, te)
    val r = blockRanges(core).getOrNull(cue.srcIdx) ?: return null
    val block = core.substring(r.first, r.second)
    var off = 0
    var bodyStart = -1
    for (line in block.split('\n')) {
        if (line.contains("-->")) {
            bodyStart = off + line.length + 1
            break
        }
        off += line.length + 1
    }
    if (bodyStart < 0 || bodyStart > block.length) return null
    val body = if (isVtt) newBody.replace("&", "&amp;").replace("<", "&lt;") else newBody
    return text.substring(0, ts) +
        core.substring(0, r.first + bodyStart) + body + core.substring(r.second) +
        text.substring(te)
}

/** lrc: 해당 줄에서 시간 태그 뒤의 글만 교체 */
private fun patchLrc(text: String, cue: Cue, newBody: String): String? {
    val lines = text.split('\n').toMutableList()
    val line = lines.getOrNull(cue.srcIdx) ?: return null
    val m = lrcTimeRegex.findAll(line).lastOrNull() ?: return null
    val rest = line.substring(m.range.last + 1)
    val lead = rest.takeWhile { it == ' ' || it == '\t' }
    lines[cue.srcIdx] = line.substring(0, m.range.last + 1) + lead + newBody.replace("\n", " ")
    return lines.joinToString("\n")
}

/** 원래 인코딩/BOM으로 되돌려 인코딩. 원래 인코딩으로 표현 못 하는 글자가 있으면 UTF-8로 저장 */
private fun encodeSubtitle(text: String, d: DecodedSubtitle): Pair<ByteArray, String?> {
    var cs = d.charset
    var bom = d.bom
    var note: String? = null
    var bytes = text.toByteArray(cs)
    val isUnicode = cs == Charsets.UTF_8 || cs == Charsets.UTF_16LE || cs == Charsets.UTF_16BE
    if (!isUnicode && String(bytes, cs) != text) {
        cs = Charsets.UTF_8
        bom = ByteArray(0)
        bytes = text.toByteArray(cs)
        note = "원래 인코딩에 없는 글자가 있어 UTF-8로 저장했어요"
    }
    return (bom + bytes) to note
}

/**
 * 자막 한 줄의 텍스트를 바꿔 원본 파일에 저장하고, 다시 읽은 결과를 돌려준다.
 * 백그라운드 스레드에서 호출할 것. 저장 직전에 파일을 다시 읽어, 앱 밖에서 바뀌었으면 중단한다.
 */
fun saveCueEdit(
    context: Context,
    treeUri: Uri,
    sub: SubtitleResult,
    cue: Cue,
    newText: String
): SaveEditResult {
    val docId = sub.docId
    val name = sub.fileName
    if (docId == null || name == null) return SaveEditResult(null, "수정할 자막 파일을 찾지 못했어요")
    // 줄 안의 빈 줄은 srt/vtt 에서 블록이 쪼개지므로 제거
    val cleaned = newText.split('\n').map { it.trimEnd() }.filter { it.isNotBlank() }
        .joinToString("\n").trim()
    if (cleaned.isEmpty()) return SaveEditResult(null, "빈 내용으로는 저장할 수 없어요")
    return try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return SaveEditResult(null, "자막 파일을 열 수 없어요")
        val dec = decodeSubtitleEx(bytes)
        val crlf = dec.text.contains("\r\n")
        val normalized = normalizeNewlines(dec.text)
        val kind = subtitleKind(name, normalized)
            ?: return SaveEditResult(null, "자막 형식을 알 수 없어요")
        val current = when (kind) {
            "lrc" -> parseLrc(normalized)
            "text" -> parseTextScript(normalized)
            else -> parseSrtVtt(normalized)
        }
        current.firstOrNull { it.srcIdx == cue.srcIdx && it.startMs == cue.startMs && it.text == cue.text }
            ?: return SaveEditResult(null, "자막 파일이 앱 밖에서 바뀐 것 같아요. 곡을 다시 선택해 주세요")
        val patched = when (kind) {
            "lrc" -> patchLrc(normalized, cue, cleaned)
            "text" -> patchPlainLine(normalized, cue, cleaned)
            else -> patchSrtVtt(name.endsWith(".vtt"), normalized, cue, cleaned)
        } ?: return SaveEditResult(null, "수정할 위치를 찾지 못했어요")
        val out = if (crlf) patched.replace("\n", "\r\n") else patched
        val (outBytes, note) = encodeSubtitle(out, dec)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(outBytes) }
            ?: return SaveEditResult(null, "자막 파일에 쓸 수 없어요")
        val newCues = parseSubtitle(name, patched)
        SaveEditResult(SubtitleResult(name, newCues, null, docId), null, note)
    } catch (e: SecurityException) {
        SaveEditResult(null, "저장 권한이 없어요. [폴더 선택]을 한 번 다시 해 주세요")
    } catch (e: Throwable) {
        SaveEditResult(null, "저장 실패: ${e.message ?: e.toString()}")
    }
}

/** 평문 대본: srcIdx 줄의 본문만 교체 (앞 시간 태그가 있으면 유지) */
private fun patchPlainLine(text: String, cue: Cue, newBody: String): String? {
    val lines = text.split('\n').toMutableList()
    val line = lines.getOrNull(cue.srcIdx) ?: return null
    val matches = lrcTimeRegex.findAll(line).toList()
    lines[cue.srcIdx] = if (matches.isNotEmpty()) {
        val m = matches.last()
        line.substring(0, m.range.last + 1) + " " + newBody.replace("\n", " ")
    } else {
        newBody.replace("\n", " ")
    }
    return lines.joinToString("\n")
}

/**
 * 전체 자막 화면에서 줄 클릭으로 현재 재생 시각을 타임스탬프로 찍음.
 * 평문/부분 시간 대본은 LRC 형식 줄로 다시 써서 저장한다.
 */
fun saveCueTimestamp(
    context: Context,
    treeUri: Uri,
    sub: SubtitleResult,
    cueIndex: Int,
    timeMs: Long
): SaveEditResult {
    val docId = sub.docId
    val name = sub.fileName
    if (docId == null || name == null) return SaveEditResult(null, "수정할 자막 파일을 찾지 못했어요")
    if (cueIndex !in sub.cues.indices) return SaveEditResult(null, "줄 번호가 올바르지 않아요")
    return try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return SaveEditResult(null, "자막 파일을 열 수 없어요")
        val dec = decodeSubtitleEx(bytes)
        val crlf = dec.text.contains("\r\n")
        val normalized = normalizeNewlines(dec.text)
        val kind = subtitleKind(name, normalized) ?: "text"
        // .lrc 의 [offset:] 은 로드 시 태그에서 빼므로, 저장할 때는 플레이어 시각 + offset 로 써야 왕복이 맞음
        val lrcOffset = if (kind == "lrc") readLrcOffsetMs(normalized) else 0L
        val cues = sub.cues.toMutableList()
        val old = cues[cueIndex]
        val clear = timeMs < 0L
        if (clear) {
            cues[cueIndex] = old.copy(startMs = -1L, endMs = -1L)
        } else {
            val t = timeMs.coerceAtLeast(0L)
            cues[cueIndex] = old.copy(startMs = t, endMs = t + 5000)
        }

        // 삭제/평문·lrc 는 줄 단위 재작성. srt/vtt 에 시간만 넣을 때는 블록 패치
        val patched = when {
            clear -> rewriteAsLrcLines(normalized, cues, writeOffsetMs = lrcOffset)
            kind == "srt" -> patchSrtVttTime(
                name.endsWith(".vtt"),
                normalized,
                old,
                timeMs.coerceAtLeast(0L)
            ) ?: rewriteAsLrcLines(normalized, cues, writeOffsetMs = lrcOffset)
            else -> rewriteAsLrcLines(normalized, cues, writeOffsetMs = lrcOffset)
        }
        val out = if (crlf) patched.replace("\n", "\r\n") else patched
        val (outBytes, note) = encodeSubtitle(out, dec)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(outBytes) }
            ?: return SaveEditResult(null, "자막 파일에 쓸 수 없어요")
        val newCues = parseSubtitle(name, patched)
        SaveEditResult(
            SubtitleResult(name, newCues, null, docId),
            null,
            note ?: if (clear) "타임스탬프 삭제" else "시간 ${formatLrcTime(timeMs.coerceAtLeast(0L))} 저장"
        )
    } catch (e: SecurityException) {
        SaveEditResult(null, "저장 권한이 없어요. [폴더 선택]을 한 번 다시 해 주세요")
    } catch (e: Throwable) {
        SaveEditResult(null, "저장 실패: ${e.message ?: e.toString()}")
    }
}

/** 파일에 적힌 [offset:±ms] (없으면 0). parseLrc 와 동일한 부호 규칙 */
private fun readLrcOffsetMs(text: String): Long {
    for (line in text.split('\n')) {
        val m = lrcOffsetRegex.find(line.trim()) ?: continue
        return m.groupValues[1].toLongOrNull() ?: 0L
    }
    return 0L
}

/**
 * 원본 줄 구조를 유지한 채, 각 cue 의 시간에 맞춰 LRC 태그 부여.
 * writeOffsetMs: 파일에 쓸 때 더할 값 (.lrc [offset:] 이 로드 시 빠지므로 저장 때 다시 더함)
 */
private fun rewriteAsLrcLines(original: String, cues: List<Cue>, writeOffsetMs: Long = 0L): String {
    val lines = original.split('\n').toMutableList()
    for (c in cues) {
        if (c.srcIdx !in lines.indices) continue
        val body = c.text.replace("\n", " ")
        lines[c.srcIdx] = if (c.hasTime) {
            "[${formatLrcTime((c.startMs + writeOffsetMs).coerceAtLeast(0L))}]$body"
        } else body
    }
    return lines.joinToString("\n")
}

/** srt/vtt 블록의 시작 시각만 바꿈 */
private fun patchSrtVttTime(isVtt: Boolean, text: String, cue: Cue, newStartMs: Long): String? {
    val (ts, te) = trimBounds(text)
    val core = text.substring(ts, te)
    val r = blockRanges(core).getOrNull(cue.srcIdx) ?: return null
    val block = core.substring(r.first, r.second)
    val lines = block.split('\n').toMutableList()
    val ti = lines.indexOfFirst { it.contains("-->") }
    if (ti < 0) return null
    val arrow = lines[ti]
    val endPart = arrow.substringAfter("-->", "").trim().substringBefore(' ').trim()
    val startStr = formatSrtTime(newStartMs, isVtt)
    val endStr = if (endPart.isNotEmpty()) endPart else formatSrtTime(newStartMs + 5000, isVtt)
    lines[ti] = "$startStr --> $endStr"
    val newBlock = lines.joinToString("\n")
    return text.substring(0, ts) +
        core.substring(0, r.first) + newBlock + core.substring(r.second) +
        text.substring(te)
}

private fun formatSrtTime(ms: Long, vtt: Boolean): String {
    val t = ms.coerceAtLeast(0L)
    val h = t / 3600000
    val m = (t % 3600000) / 60000
    val s = (t % 60000) / 1000
    val frac = t % 1000
    val sep = if (vtt) '.' else ','
    return "%02d:%02d:%02d%c%03d".format(h, m, s, sep, frac)
}
