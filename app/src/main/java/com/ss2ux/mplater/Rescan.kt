package com.ss2ux.mplater

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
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

/**
 * 선택한 폴더 안에서 MediaStore에 아직 없는 오디오 파일을 찾아 안드로이드에 스캔을 요청한다.
 * known = 이미 목록에 있는 곡의 키 집합 (앨범 RELATIVE_PATH + 파일 이름)
 * 시간이 걸리므로 반드시 백그라운드(IO)에서 호출할 것.
 */
fun scanNewAudio(context: Context, treeUriStr: String, known: Set<String>): RescanResult {
    try {
        val tree = Uri.parse(treeUriStr)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val base = Environment.getExternalStorageDirectory().absolutePath
        val paths = ArrayList<String>()
        val stack = ArrayList<String>()
        stack.add(rootId)
        while (stack.isNotEmpty()) {
            val dirId = stack.removeAt(stack.size - 1)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        stack.add(id)
                    } else {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val isAudio = mime.startsWith("audio/") || ext in AUDIO_EXT
                        if (isAudio) {
                            val rel = id.substringAfter(':', "")
                            if (rel.isNotEmpty() && rel !in known) {
                                paths.add(base + "/" + rel)
                            }
                        }
                    }
                }
            }
        }
        if (paths.isEmpty()) return RescanResult(0, null)

        val latch = CountDownLatch(paths.size)
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
            latch.countDown()
        }
        latch.await(90, TimeUnit.SECONDS)
        return RescanResult(paths.size, null)
    } catch (e: Throwable) {
        return RescanResult(0, e.message ?: e.javaClass.simpleName)
    }
}
