package com.ss2ux.mplater

import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var deviceCallback: AudioDeviceCallback? = null

    override fun onCreate() {
        super.onCreate()
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)  // 끊김(noisy) 시 ExoPlayer 기본 일시정지
            .build()
        session = MediaSession.Builder(this, player).build()

        if (Build.VERSION.SDK_INT >= 23) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    if (!addedDevices.any { isExternalSink(it) }) return
                    val prefs = getSharedPreferences("prefs", MODE_PRIVATE)
                    val resume = prefsBtResumeOnConnect(prefs)
                    val pause = prefsBtPauseOnChange(prefs)
                    when {
                        resume -> playIfReady()
                        pause -> pauseIfPlaying()
                    }
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                    if (!removedDevices.any { isExternalSink(it) }) return
                    val prefs = getSharedPreferences("prefs", MODE_PRIVATE)
                    if (prefsBtPauseOnChange(prefs)) {
                        pauseIfPlaying()
                    }
                }
            }
            deviceCallback = cb
            am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
        }
    }

    private fun isExternalSink(info: AudioDeviceInfo): Boolean {
        if (!info.isSink) return false
        return when (info.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
            else -> {
                if (Build.VERSION.SDK_INT >= 31) {
                    info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                } else false
            }
        }
    }

    private fun pauseIfPlaying() {
        val p = session?.player ?: return
        if (p.isPlaying || p.playWhenReady) {
            p.pause()
        }
    }

    private fun playIfReady() {
        val p = session?.player ?: return
        if (p.mediaItemCount > 0) {
            p.play()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady) {
            player?.pause()
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 23) {
            deviceCallback?.let { cb ->
                val am = getSystemService(AUDIO_SERVICE) as AudioManager
                am.unregisterAudioDeviceCallback(cb)
            }
            deviceCallback = null
        }
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
