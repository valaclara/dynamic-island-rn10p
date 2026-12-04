package com.custom.dynamicisland

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.media.session.PlaybackState

data class NotifPayload(
    val title: String,
    val text: String,
    val contentIntent: PendingIntent? = null,
    val appIcon: Drawable? = null,
    val avatarIcon: Drawable? = null,
    val appName: String? = null
)

data class MediaPayload(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val albumArt: Bitmap? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L
)

object IslandBus {
    interface Listener {
        fun onNewNotification(payload: NotifPayload)
        fun onMediaUpdated(payload: MediaPayload?)
        fun onCalibrationChanged()
        fun onOverlayLayerChanged()
    }

    var listener: Listener? = null
    var activeMediaController: MediaController? = null
    var currentMedia: MediaPayload? = null

    fun postNotification(payload: NotifPayload) {
        listener?.onNewNotification(payload)
    }

    fun updateMedia(payload: MediaPayload?) {
        currentMedia = payload
        listener?.onMediaUpdated(payload)
    }

    fun togglePlayPause() {
        val ctrl = activeMediaController ?: return
        val state = ctrl.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING) {
            ctrl.transportControls.pause()
        } else {
            ctrl.transportControls.play()
        }
    }

    fun skipNext() {
        activeMediaController?.transportControls?.skipToNext()
    }

    fun skipPrevious() {
        activeMediaController?.transportControls?.skipToPrevious()
    }

    fun openMediaPlayer() {
        try {
            activeMediaController?.sessionActivity?.send()
        } catch (_: Exception) {
        }
    }
}
