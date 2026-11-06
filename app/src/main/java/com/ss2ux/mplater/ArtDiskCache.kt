package com.ss2ux.mplater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Size
import java.io.File
import java.io.FileOutputStream

/**
 * 앨범아트(썸네일) 디스크 캐시.
 *  - 위치: 앱 캐시 폴더(cacheDir/art). 앱 정보의 "캐시 삭제"로 비울 수 있음.
 *  - 용량: 최대 1GB. 넘으면 가장 오래 안 쓴 파일부터 지워서 900MB까지 줄임.
 *  - "내장 아트 없음"도 빈 파일로 기억해서(24시간) 매번 곡 파일을 열어 보지 않게 함.
 * 백그라운드 스레드에서 호출할 것.
 */
object ArtDiskCache {
    private const val MAX_BYTES = 1024L * 1024 * 1024
    private const val TRIM_TO_BYTES = 900L * 1024 * 1024
    private const val NONE_TTL_MS = 24L * 60 * 60 * 1000

    private val lock = Any()
    private var dir: File? = null
    private var approxBytes = -1L

    private fun dir(ctx: Context): File = synchronized(lock) {
        dir ?: File(ctx.applicationContext.cacheDir, "art").also {
            it.mkdirs()
            dir = it
        }
    }

    /** 곡의 내장 아트를 size 크기로 가져옴. 캐시에 있으면 그걸 쓰고, 없으면 곡 파일에서 읽어 저장. 아트가 없으면 null */
    fun thumb(ctx: Context, trackId: Long, uri: Uri, size: Int): Bitmap? {
        val d = dir(ctx)
        val file = File(d, "t${trackId}_$size")
        val none = File(d, "t${trackId}_$size.none")

        if (file.exists() && file.length() > 0) {
            val bmp = try { BitmapFactory.decodeFile(file.absolutePath) } catch (e: Exception) { null }
            if (bmp != null) {
                file.setLastModified(System.currentTimeMillis())   // 최근 사용 표시 (LRU)
                return bmp
            }
            file.delete()   // 깨진 파일
        }
        if (none.exists()) {
            if (System.currentTimeMillis() - none.lastModified() < NONE_TTL_MS) return null
            none.delete()
        }

        val bmp = try {
            ctx.contentResolver.loadThumbnail(uri, Size(size, size), null)
        } catch (e: Exception) {
            null
        }
        if (bmp == null) {
            try { none.createNewFile() } catch (e: Exception) { }
            return null
        }
        save(file, bmp)
        return bmp
    }

    /** 해당 곡들의 캐시(모든 크기, "아트 없음" 표시 포함)를 지움. 다음에 보일 때 곡 파일에서 새로 읽음 */
    fun invalidate(ctx: Context, trackIds: List<Long>) {
        val d = dir(ctx)
        val prefixes = trackIds.map { "t${it}_" }.toHashSet()
        val files = d.listFiles() ?: return
        var removed = 0L
        for (f in files) {
            val n = f.name
            val us = n.indexOf('_')
            if (us > 0 && n.substring(0, us + 1) in prefixes) {
                val len = f.length()
                if (f.delete()) removed += len
            }
        }
        synchronized(lock) { if (approxBytes >= 0) approxBytes = (approxBytes - removed).coerceAtLeast(0) }
    }

    private fun save(file: File, bmp: Bitmap) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use { out ->
                if (bmp.hasAlpha()) bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                else bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (!tmp.renameTo(file)) { tmp.delete(); return }
            addAndTrim(file.length())
        } catch (e: Exception) {
            // 저장 실패해도 화면에는 영향 없음
        }
    }

    private fun addAndTrim(added: Long) = synchronized(lock) {
        val d = dir ?: return@synchronized
        if (approxBytes < 0) approxBytes = (d.listFiles() ?: emptyArray()).sumOf { it.length() }
        else approxBytes += added
        if (approxBytes <= MAX_BYTES) return@synchronized

        val files = (d.listFiles() ?: emptyArray()).sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= TRIM_TO_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
        approxBytes = total
    }
}
