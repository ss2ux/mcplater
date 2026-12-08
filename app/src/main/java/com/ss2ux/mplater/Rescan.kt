package com.ss2ux.mplater

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * candidates: 선택한 폴더에서 목록에 없는 오디오 파일 수 (스캔을 요청한 파일 수)
 * error: 중간에 오류가 났으면 메시지
 */
data class RescanResult(val candidates: Int, val error: String?)

private val AUDIO_EXT = setOf(
    "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "m4b", "mka"
)

private fun isAudioName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in AUDIO_EXT

/**
 * 빠른 방법: 파일 경로로 폴더를 직접 훑는다 (SAF보다 훨씬 빠름).
 * 반환: (목록에 없는 새 파일의 전체 경로, 폴더 안에서 본 오디오 파일 총수). 폴더를 못 읽으면 null.
 */
private fun collectByFile(folderRel: String, known: Set<String>): Pair<List<String>, Int>? {
    val base = Environment.getExternalStorageDirectory()
    val root = if (folderRel.isEmpty()) base else File(base, folderRel)
    if (root.listFiles() == null) return null
    val basePrefix = base.absolutePath + "/"
    val fresh = ArrayList<String>()
    var total = 0
    val stack = ArrayList<File>()
    stack.add(root)
    while (stack.isNotEmpty()) {
        val dir = stack.removeAt(stack.size - 1)
        val list = dir.listFiles() ?: continue
        for (f in list) {
            if (f.isDirectory) {
                // 숨김 폴더(.thumbnails 등)와 Android 폴더는 건너뜀
                if (!f.name.startsWith(".") && f.name != "Android") stack.add(f)
            } else if (isAudioName(f.name)) {
                total++
                val rel = f.absolutePath.removePrefix(basePrefix)
                if (rel !in known) fresh.add(f.absolutePath)
            }
        }
    }
    return Pair(fresh, total)
}

/** 느린 방법(예비): 폴더 접근 권한(SAF)으로 훑는다. 파일 방식이 안 될 때만 사용 */
private fun collectBySaf(context: Context, treeUriStr: String, known: Set<String>): List<String> {
    val tree = Uri.parse(treeUriStr)
    val rootId = DocumentsContract.getTreeDocumentId(tree)
    val base = Environment.getExternalStorageDirectory().absolutePath
    val paths = ArrayList<String>()
    val stack = ArrayList<String>()
    stack.add(rootId)
    val cols = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE
    )
    while (stack.isNotEmpty()) {
        val dirId = stack.removeAt(stack.size - 1)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        context.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) stack.add(id)
                } else if (mime.startsWith("audio/") || isAudioName(name)) {
                    val rel = id.substringAfter(':', "")
                    if (rel.isNotEmpty() && rel !in known) paths.add(base + "/" + rel)
                }
            }
        }
    }
    return paths
}

/**
 * 선택한 폴더 안에서 MediaStore에 아직 없는 오디오 파일을 찾아 안드로이드에 스캔을 요청한다.
 * known = 이미 목록에 있는 곡의 키 집합 (앨범 RELATIVE_PATH + 파일 이름)
 * 시간이 걸릴 수 있으므로 반드시 백그라운드(IO)에서 호출할 것.
 */
fun scanNewAudio(
    context: Context,
    folderRel: String,
    treeUriStr: String,
    known: Set<String>
): RescanResult {
    try {
        var paths: List<String>? = null
        val quick = collectByFile(folderRel, known)
        // 파일 방식이 성공했고 (이미 아는 곡이 있는데 하나도 못 본 경우가 아니면) 그 결과를 사용
        if (quick != null && !(quick.second == 0 && known.isNotEmpty())) {
            paths = quick.first
        }
        if (paths == null) paths = collectBySaf(context, treeUriStr, known)
        if (paths.isEmpty()) return RescanResult(0, null)

        val latch = CountDownLatch(paths.size)
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
            latch.countDown()
        }
        latch.await(30, TimeUnit.SECONDS)
        return RescanResult(paths.size, null)
    } catch (e: Throwable) {
        return RescanResult(0, e.message ?: e.javaClass.simpleName)
    }
}
