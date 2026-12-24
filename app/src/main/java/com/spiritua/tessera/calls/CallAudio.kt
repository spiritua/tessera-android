package com.spiritua.tessera.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

/** Choix de la sortie son d'un appel (sans dépendance au téléphone, testé). */
object SortieAppel {
    /** Du plus prioritaire au moins : Bluetooth (LE, classique, appareil auditif), puis USB et filaire. */
    val CASQUES = listOf(
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    )

    /** [parleurParDefaut] : appel vidéo. [choix] : bouton haut-parleur (null = pas touché). */
    fun choisir(dispo: Set<Int>, parleurParDefaut: Boolean, choix: Boolean?): Int {
        val parleur = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        if (choix == true) return parleur
        CASQUES.firstOrNull { it in dispo }?.let { return it }
        return if (choix ?: parleurParDefaut) parleur else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
    }
}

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

    /** Appelé quand la sortie change (casque branché ou débranché, haut-parleur) : vrai = haut-parleur. */
    @Volatile var onSortie: ((Boolean) -> Unit)? = null
    private var actif = false
    private var parleurParDefaut = false
    /** Choix fait avec le bouton haut-parleur ; null = automatique (le casque d'abord). */
    private var choix: Boolean? = null
    private var externes: Set<Int> = emptySet()
    private var sco = false
    private val fil = Handler(Looper.getMainLooper())

    /** Casque branché, allumé ou éteint pendant l'appel : le son suit aussitôt. */
    private val surveillance = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = suivre()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = suivre()
    }

    private fun suivre() {
        synchronized(this) {
            if (!actif) return
            val maintenant = types().filter { it in SortieAppel.CASQUES }.toSet()
            // Un casque vient d'arriver : il prend le son, même si le haut-parleur était allumé.
            if ((maintenant - externes).isNotEmpty()) choix = null
            externes = maintenant
            router()
        }
    }

    /** Sorties utilisables pour un appel, casques Bluetooth compris (aucune permission nécessaire). */
    private fun types(): Set<Int> {
        val am = am ?: return emptySet()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.availableCommunicationDevices.map { it.type }.toSet()
            else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        }.getOrDefault(emptySet())
    }

    fun start(speaker: Boolean) {
        val am = am ?: return
        synchronized(this) {
            if (!actif) previousMode = am.mode
            actif = true
            parleurParDefaut = speaker
            choix = null
            runCatching { am.mode = AudioManager.MODE_IN_COMMUNICATION }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(playbackAttributes)
                .build()
            focus = req
            runCatching { am.requestAudioFocus(req) }
            externes = types().filter { it in SortieAppel.CASQUES }.toSet()
            router()
        }
        runCatching { am.registerAudioDeviceCallback(surveillance, fil) }
    }

    /** Bouton haut-parleur : allumé, il passe devant le casque ; éteint, le son revient au casque ou à l'écouteur. */
    fun setSpeaker(on: Boolean) = synchronized(this) {
        choix = on
        if (actif) router()
    }

    private fun router() {
        val am = am ?: return
        val dispo = types()
        val type = SortieAppel.choisir(dispo, parleurParDefaut, choix)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val d = am.availableCommunicationDevices.firstOrNull { it.type == type }
                if (d == null || !am.setCommunicationDevice(d)) am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    am.isSpeakerphoneOn = false
                    if (!sco) { am.startBluetoothSco(); sco = true }
                    am.isBluetoothScoOn = true
                } else {
                    couperSco(am)
                    am.isSpeakerphoneOn = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
            }
        }
        onSortie?.invoke(type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    }

    @Suppress("DEPRECATION")
    private fun couperSco(am: AudioManager) {
        if (!sco) return
        am.isBluetoothScoOn = false
        am.stopBluetoothSco()
        sco = false
    }

    fun stop() {
        stopRinging()
        stopRingback()
        val am = am ?: return
        synchronized(this) {
            if (!actif) return
            actif = false
            runCatching { am.unregisterAudioDeviceCallback(surveillance) }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.clearCommunicationDevice()
                else { couperSco(am); @Suppress("DEPRECATION") run { am.isSpeakerphoneOn = false } }
            }
            focus?.let { f -> runCatching { am.abandonAudioFocusRequest(f) } }
            focus = null
            runCatching { am.mode = previousMode }
        }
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
