package com.spiritua.tessera.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Son de l'appel : mode communication, focus audio, haut-parleur, sonnerie (appel entrant) et
 * tonalité de retour d'appel (appel sortant). Aucun enregistrement : le son ne quitte le micro que
 * vers WebRTC (chiffré SRTP), et la lecture interdit la capture par d'autres applis.
 */
class CallAudio(context: Context) {
    private val app = context.applicationContext
    private val am: AudioManager? = app.getSystemService(AudioManager::class.java)
    private var previousMode = AudioManager.MODE_NORMAL
    private var focus: AudioFocusRequest? = null
    private var ringtone: Ringtone? = null
    private var vibrating = false
    private var ringback: ToneGenerator? = null

    /** Attributs de lecture de l'appel : voix, capture par d'autres applis interdite (Android 10+). */
    val playbackAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE) }
        .build()

    fun start(speaker: Boolean) {
        val am = am ?: return
        previousMode = am.mode
        runCatching { am.mode = AudioManager.MODE_IN_COMMUNICATION }
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(playbackAttributes)
            .build()
        focus = req
        runCatching { am.requestAudioFocus(req) }
        setSpeaker(speaker)
    }

    fun setSpeaker(on: Boolean) {
        val am = am ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (on) {
                    am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        ?.let { am.setCommunicationDevice(it) }
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = on
            }
        }
    }

    fun stop() {
        stopRinging()
        stopRingback()
        val am = am ?: return
        setSpeaker(false)
        focus?.let { f -> runCatching { am.abandonAudioFocusRequest(f) } }
        focus = null
        runCatching { am.mode = previousMode }
    }

    /** Sonnerie de l'appareil (respecte le mode silencieux) et vibration. */
    fun startRinging() {
        stopRinging()
        val am = am
        val silent = am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!silent) {
            runCatching {
                val r = RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                if (r != null) {
                    r.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) r.isLooping = true
                    r.play()
                    ringtone = r
                }
            }
        }
        if (am == null || am.ringerMode != AudioManager.RINGER_MODE_SILENT) {
            runCatching {
                @Suppress("DEPRECATION")
                val v = app.getSystemService(Vibrator::class.java)
                if (v != null && v.hasVibrator()) {
                    v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 900), 0))
                    vibrating = true
                }
            }
        }
    }

    fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
        if (vibrating) {
            runCatching {
                @Suppress("DEPRECATION")
                app.getSystemService(Vibrator::class.java)?.cancel()
            }
            vibrating = false
        }
    }

    /** Tonalité « ça sonne » pour l'appelant, dans l'écouteur. */
    fun startRingback() {
        stopRingback()
        runCatching {
            ringback = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).also { it.startTone(ToneGenerator.TONE_SUP_RINGTONE) }
        }
    }

    fun stopRingback() {
        runCatching { ringback?.stopTone(); ringback?.release() }
        ringback = null
    }
}
