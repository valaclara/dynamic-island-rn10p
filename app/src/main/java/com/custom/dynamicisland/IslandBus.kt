package com.custom.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.media.session.PlaybackState

enum class LiveActivityType {
    TIMER,
    NAVIGATION,
    INCOMING_CALL,
    ACTIVE_CALL
}

data class LiveActivityPayload(
    val type: LiveActivityType,
    val label: String,
    val detail: String,
    val sourceKey: String,
    val icon: Drawable? = null,
    val avatarIcon: Drawable? = null,
    val contentIntent: PendingIntent? = null,
    val acceptIntent: PendingIntent? = null,
    val declineIntent: PendingIntent? = null,
    val targetEndTimeMs: Long? = null,
    val startTimeMs: Long? = null,
    val autoExpandOnArrive: Boolean = false
)

data class NotifPayload(
    val title: String,
    val text: String,
    val contentIntent: PendingIntent? = null,
    val appIcon: Drawable? = null,
    val avatarIcon: Drawable? = null,
    val appName: String? = null,
    val key: String = "sim_${System.nanoTime()}",
    val replyAction: Notification.Action? = null,
    val remoteInput: RemoteInput? = null
)

data class MediaPayload(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val albumArt: Bitmap? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val playbackUpdateTimeMs: Long = 0L,
    val playbackSpeed: Float = 1f
)

object IslandBus {
    interface Listener {
        fun onNewNotification(payload: NotifPayload)
        fun onNotificationQueueChanged()
        fun onMediaUpdated(payload: MediaPayload?)
        fun onLiveActivityUpdated(payload: LiveActivityPayload?)
        fun onCalibrationChanged()
        fun onOverlayLayerChanged()
        fun onCustomAppearanceChanged()
    }

    private const val MAX_NOTIFICATIONS = 5

    var listener: Listener? = null
    var activeMediaController: MediaController? = null
    var currentMedia: MediaPayload? = null
    var currentLiveActivity: LiveActivityPayload? = null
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

    fun updateLiveActivity(payload: LiveActivityPayload?) {
        currentLiveActivity = payload
        listener?.onLiveActivityUpdated(payload)
    }

    fun clearLiveActivityByKey(key: String) {
        if (currentLiveActivity?.sourceKey == key) {
            currentLiveActivity = null
            listener?.onLiveActivityUpdated(null)
        }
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

    fun seekTo(positionMs: Long) {
        activeMediaController?.transportControls?.seekTo(positionMs)
    }

    fun openMediaPlayer() {
        try {
            activeMediaController?.sessionActivity?.send()
        } catch (_: Exception) {
        }
    }
}