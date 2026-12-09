package io.github.dawgydawgydawg.findmydroid

import android.app.NotificationManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * A loud, unmistakable siren on the ALARM stream at full volume, so it sounds even when the
 * phone is on silent or vibrate. With Do Not Disturb access it also gets through DND.
 * Flashes the torch and vibrates. Puts volume, DND and torch back afterwards.
 */
class Siren(private val ctx: Context) {
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val notifications = ctx.getSystemService(NotificationManager::class.java)
    private var track: AudioTrack? = null
    private var savedVolume = -1
    private var savedFilter = -1
    private var torchThread: HandlerThread? = null
    @Volatile var playing = false
        private set

    @Synchronized
    fun start() {
        if (playing) return
        playing = true
        raiseVolume()
        playTone()
        vibrate()
        flashTorch()
    }

    @Synchronized
    fun stop() {
        if (!playing) return
        playing = false
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        runCatching { ctx.getSystemService(VibratorManager::class.java).cancel() }
        torchThread?.quitSafely()
        torchThread = null
        setTorch(false)
        restoreVolume()
    }

    private fun raiseVolume() {
        runCatching {
            if (notifications.isNotificationPolicyAccessGranted) {
                savedFilter = notifications.currentInterruptionFilter
                notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }
        }
        runCatching {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
    }

    private fun restoreVolume() {
        runCatching { if (savedVolume >= 0) audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
        savedVolume = -1
        runCatching {
            @android.annotation.SuppressLint("WrongConstant") // savedFilter came from currentInterruptionFilter
            if (savedFilter > 0 && notifications.isNotificationPolicyAccessGranted) notifications.setInterruptionFilter(savedFilter)
        }
        savedFilter = -1
    }

    /** 1.2 s of rising-falling whoop, looped; hard-clipped sine so it carries through pockets and cushions */
    private fun playTone() {
        val rate = 44100
        val seconds = 1.2
        val n = (rate * seconds).toInt()
        val pcm = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / n
            val sweep = if (t < 0.5) t * 2 else (1 - t) * 2 // 0..1..0
            val freq = 650 + 1100 * sweep
            phase += 2 * PI * freq / rate
            val s = (sin(phase) * 1.6).coerceIn(-1.0, 1.0)
            pcm[i] = (s * Short.MAX_VALUE * 0.98).toInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(n * 2)
            .build()
        t.write(pcm, 0, n)
        t.setLoopPoints(0, n, -1)
        t.setVolume(AudioTrack.getMaxVolume())
        t.play()
        track = t
    }

    private fun vibrate() {
        runCatching {
            val v = ctx.getSystemService(VibratorManager::class.java)
            val pattern = VibrationEffect.createWaveform(longArrayOf(0, 700, 300), 0)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                v.vibrate(
                    android.os.CombinedVibration.createParallel(pattern),
                    android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM)
                )
            } else {
                // Android 12: VibrationAttributes.createForUsage doesn't exist yet
                @Suppress("DEPRECATION")
                v.defaultVibrator.vibrate(pattern, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            }
        }
    }

    private fun torchId(): String? = runCatching {
        val cm = ctx.getSystemService(CameraManager::class.java)
        cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()

    private fun setTorch(on: Boolean) {
        val id = torchId() ?: return
        runCatching { ctx.getSystemService(CameraManager::class.java).setTorchMode(id, on) }
    }

    private fun flashTorch() {
        if (torchId() == null) return
        val ht = HandlerThread("torch").also { it.start() }
        torchThread = ht
        val h = Handler(ht.looper)
        var on = false
        val blink = object : Runnable {
            override fun run() {
                if (!playing) return
                on = !on
                setTorch(on)
                h.postDelayed(this, if (on) 150 else 450)
            }
        }
        h.post(blink)
    }
}
