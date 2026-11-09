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
            .setHandleAudioBecomingNoisy(true)  // 유선/BT 끊김(noisy) 시 자동 일시정지
            .build()
        session = MediaSession.Builder(this, player).build()

        // 외부 출력 장치(블루투스 등) 추가·제거 시에도 자동 일시정지
        if (Build.VERSION.SDK_INT >= 23) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    if (addedDevices.any { isExternalSink(it) }) {
                        pauseIfPlaying()
                    }
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                    if (removedDevices.any { isExternalSink(it) }) {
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
                // API 31+ TYPE_BLE_HEADSET / SPEAKER 등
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // 최근 앱 목록에서 앱을 밀어 닫았을 때
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady) {
            // 재생 중이 아니면 완전히 종료
            player?.pause()
            stopSelf()
        }
        // 재생 중이면 그대로 계속 재생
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
