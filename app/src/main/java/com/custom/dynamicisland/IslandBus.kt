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
    val appName: String? = null,
    val key: String = "sim_${System.nanoTime()}"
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
        fun onNotificationQueueChanged()
        fun onMediaUpdated(payload: MediaPayload?)
        fun onCalibrationChanged()
        fun onOverlayLayerChanged()
    }

    private const val MAX_NOTIFICATIONS = 5

    var listener: Listener? = null
    var activeMediaController: MediaController? = null
    var currentMedia: MediaPayload? = null
    val notifQueue: MutableList<NotifPayload> = mutableListOf()

    fun postNotification(payload: NotifPayload) {
        notifQueue.removeAll { it.key == payload.key }
        notifQueue.add(0, payload)
        while (notifQueue.size > MAX_NOTIFICATIONS) {
            notifQueue.removeAt(notifQueue.lastIndex)
        }
        listener?.onNewNotification(payload)
    }

    fun removeNotification(payload: NotifPayload) {
        val removed = notifQueue.removeAll { it.key == payload.key }
        if (removed) {
            listener?.onNotificationQueueChanged()
        }
    }

    fun removeNotificationByKey(key: String) {
        val removed = notifQueue.removeAll { it.key == key }
        if (removed) {
            listener?.onNotificationQueueChanged()
        }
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
