package com.ss2ux.mplater

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class Cue(val startMs: Long, val endMs: Long, val text: String)

data class SubtitleResult(
    val fileName: String?,      // 찾은 자막 파일 이름 (없으면 null)
    val cues: List<Cue>,
    val error: String? = null   // 읽기 중 오류가 났을 때 메시지
)

/** 바이트 -> 문자열. UTF-8 엄격 검사에 실패하면 CP949(EUC-KR)로 다시 해석 */
fun decodeSubtitle(bytes: ByteArray): String {
    var b = bytes
    if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) {
        return String(b, 2, b.size - 2, Charsets.UTF_16LE)
    }
    if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) {
        return String(b, 2, b.size - 2, Charsets.UTF_16BE)
    }
    if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
        b = b.copyOfRange(3, b.size)
    }
    return try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(b)).toString()
    } catch (e: CharacterCodingException) {
        val cs = try {
            Charset.forName("x-windows-949")
        } catch (e2: Exception) {
            Charset.forName("EUC-KR")
        }
        String(b, cs)
    }
}

/** 파일 확장자에 따라 lrc / srt·vtt 파서를 선택 */
fun parseSubtitle(fileName: String, rawText: String): List<Cue> {
    val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
    return when (fileName.substringAfterLast('.').lowercase()) {
        "lrc" -> parseLrc(text)
        // .txt 는 내용을 보고 판단: 시간 정보가 있으면 자막, 없으면(그냥 글) 자막이 아님
        "txt" -> when {
            text.contains("-->") -> parseSrtVtt(text)
            lrcTimeRegex.containsMatchIn(text) -> parseLrc(text)
            else -> emptyList()
        }
        else -> parseSrtVtt(text)
    }
}

private val lrcTimeRegex = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]""")
private val lrcOffsetRegex = Regex("""^\[offset:\s*(-?\d+)\s*\]""", RegexOption.IGNORE_CASE)
private val lrcWordTagRegex = Regex("""<\d+:\d+(?:[.:]\d+)?>""")

private fun parseLrc(text: String): List<Cue> {
    var offset = 0L
    val raw = ArrayList<Pair<Long, String>>()
    for (line in text.split('\n')) {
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
            val frac = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val start = ((min * 60 + sec) * 1000 + frac - offset).coerceAtLeast(0L)
            raw.add(start to content)
        }
    }
    val sorted = raw.sortedBy { it.first }
    val cues = ArrayList<Cue>()
    for (i in sorted.indices) {
        val (start, content) = sorted[i]
        val end = if (i + 1 < sorted.size) sorted[i + 1].first else start + 5000
        if (content.isNotBlank()) cues.add(Cue(start, end, content))
    }
    return cues
}

private val blockSplitRegex = Regex("""\n[ \t]*\n""")
private val tagRegex = Regex("""<[^>]+>""")
private val assTagRegex = Regex("""\{\\[^}]*\}""")

private fun parseSrtVtt(text: String): List<Cue> {
    val cues = ArrayList<Cue>()
    for (block in text.trim('\uFEFF', '\n', ' ').split(blockSplitRegex)) {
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
        if (body.isNotEmpty()) cues.add(Cue(start, end, body))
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

/** 재생 위치(ms)에 해당하는 줄의 인덱스(이진 탐색). 첫 자막 전이면 -1 */
fun findCueIndex(cues: List<Cue>, positionMs: Long): Int {
    var lo = 0
    var hi = cues.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (cues[mid].startMs <= positionMs) {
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
 * .txt 는 안에 시간 정보(vtt/srt/lrc 형식)가 있을 때만 자막으로 인정한다.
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
                if (!isTxt && fallback == null) fallback = SubtitleResult(key, emptyList(), "파일을 열 수 없음")
                continue
            }
            if (isTxt && bytes.size > 2_000_000) continue   // 너무 큰 txt는 자막이 아닌 것으로 봄
            val cues = parseSubtitle(key, decodeSubtitle(bytes))
            if (cues.isNotEmpty()) return SubtitleResult(key, cues)
            if (!isTxt && fallback == null) fallback = SubtitleResult(key, cues)
        }
        fallback ?: SubtitleResult(null, emptyList())
    } catch (e: Throwable) {
        SubtitleResult(null, emptyList(), e.message ?: e.toString())
    }
}
