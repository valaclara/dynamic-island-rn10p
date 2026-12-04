package com.custom.dynamicisland

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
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
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        val rawArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val albumArt = rawArt?.let {
            try {
                Bitmap.createScaledBitmap(it, 160, 160, true)
            } catch (_: Exception) {
                null
            }
        }

        val playback = controller.playbackState
        val state = playback?.state
        val position = playback?.position ?: 0L
        val isPlaying = state == PlaybackState.STATE_PLAYING

        if (state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_NONE) {
            IslandBus.updateMedia(null)
        } else {
            IslandBus.updateMedia(
                MediaPayload(
                    title = title,
                    artist = artist,
                    isPlaying = isPlaying,
                    albumArt = albumArt,
                    durationMs = duration,
                    positionMs = position
                )
            )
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
            val appIcon = try {
                packageManager.getApplicationIcon(sbn.packageName)
            } catch (_: Exception) {
                null
            }

            val appName = try {
                val info = packageManager.getApplicationInfo(sbn.packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            } catch (_: Exception) {
                null
            }

            val avatar = try {
                sbn.notification.getLargeIcon()?.loadDrawable(this)
            } catch (_: Exception) {
                null
            }

            IslandBus.postNotification(
                NotifPayload(
                    title = title,
                    text = text,
                    contentIntent = sbn.notification.contentIntent,
                    appIcon = appIcon,
                    avatarIcon = avatar,
                    appName = appName
                )
            )
        }
    }
}
