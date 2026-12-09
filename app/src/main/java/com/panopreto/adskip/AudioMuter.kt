package com.panopreto.adskip

import android.content.Context
import android.media.AudioManager

/**
 * Mutes the music stream while an ad plays and restores it afterwards.
 * Uses ADJUST_MUTE / ADJUST_UNMUTE, which preserve the user's volume level,
 * and only unmutes if this class did the muting.
 */
class AudioMuter(context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var mutedByUs = false

    fun mute() {
        if (mutedByUs) return
        if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) return
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_MUTE,
            0
        )
        mutedByUs = true
    }

    fun unmute() {
        if (!mutedByUs) return
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_UNMUTE,
            0
        )
        mutedByUs = false
    }
}
