package com.custom.dynamicisland

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {

    private var mediaSessionManager: MediaSessionManager? = null
    private var trackedController: MediaController? = null

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushMediaUpdate(trackedController)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushMediaUpdate(trackedController)
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            bindFirstController(controllers)
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            mediaSessionManager =
                getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(this, IslandNotificationService::class.java)
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsListener, component)
            bindFirstController(mediaSessionManager?.getActiveSessions(component))
        } catch (_: SecurityException) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
            trackedController?.unregisterCallback(mediaCallback)
        } catch (_: Exception) {
        }
    }

    private fun bindFirstController(controllers: List<MediaController>?) {
        trackedController?.unregisterCallback(mediaCallback)
        val first = controllers?.firstOrNull()
        trackedController = first
        IslandBus.activeMediaController = first

        if (first != null) {
            first.registerCallback(mediaCallback)
            pushMediaUpdate(first)
        } else {
            IslandBus.updateMedia(null)
        }
    }

    private fun pushMediaUpdate(controller: MediaController?) {
        if (controller == null) {
            IslandBus.updateMedia(null)
            return
        }
        val meta = controller.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Memutar Musik"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val state = controller.playbackState?.state
        val isPlaying = state == PlaybackState.STATE_PLAYING

        if (state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_NONE) {
            IslandBus.updateMedia(null)
        } else {
            IslandBus.updateMedia(MediaPayload(title, artist, isPlaying))
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()

        if (!title.isNullOrEmpty() && !text.isNullOrEmpty()) {
            IslandBus.postNotification(
                NotifPayload(
                    title = title,
                    text = text,
                    contentIntent = sbn.notification.contentIntent
                )
            )
        }
    }
}
