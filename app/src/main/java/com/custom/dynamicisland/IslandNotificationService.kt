package com.custom.dynamicisland

import android.app.Notification
import android.app.Person
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {

    companion object {
        var instance: IslandNotificationService? = null
    }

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
            bindBestController(controllers)
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        try {
            mediaSessionManager =
                getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(this, IslandNotificationService::class.java)
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsListener, component)
            refreshActiveSessions()
        } catch (_: SecurityException) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instance = null
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
            trackedController?.unregisterCallback(mediaCallback)
        } catch (_: Exception) {
        }
    }

    fun refreshActiveSessions() {
        try {
            val component = ComponentName(this, IslandNotificationService::class.java)
            bindBestController(mediaSessionManager?.getActiveSessions(component))
        } catch (_: Exception) {
        }
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        val best = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull {
            val s = it.playbackState?.state
            s != null && s != PlaybackState.STATE_STOPPED && s != PlaybackState.STATE_NONE
        } ?: controllers?.firstOrNull()

        bindController(best)
    }

    private fun bindController(controller: MediaController?) {
        if (controller != null && trackedController?.sessionToken == controller.sessionToken) {
            pushMediaUpdate(trackedController)
            return
        }

        trackedController?.unregisterCallback(mediaCallback)
        trackedController = controller
        IslandBus.activeMediaController = controller

        if (controller != null) {
            controller.registerCallback(mediaCallback)
            pushMediaUpdate(controller)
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
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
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
                    positionMs = position,
                    playbackUpdateTimeMs = playback?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
                    playbackSpeed = playback?.playbackSpeed ?: 1f
                )
            )
        }
    }

    @Suppress("DEPRECATION")
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (tryHandleLiveActivity(sbn, extras, appName, appIcon)) {
                return
        }

        val extras = sbn.notification?.extras ?: return

        // Tangkap sesi pemutar musik dari notifikasi MediaStyle sebelum filter isOngoing
        val mediaToken = extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        if (mediaToken != null) {
            try {
                bindController(MediaController(this, mediaToken))
            } catch (_: Exception) {
            }
            return
        }

        if (sbn.isOngoing) return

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

            val avatar = extractAvatarDrawable(sbn, extras)
            val replyPair = extractReplyAction(sbn.notification)

            IslandBus.postNotification(
                NotifPayload(
                    key = sbn.key,
                    title = title,
                    text = text,
                    contentIntent = sbn.notification.contentIntent,
                    appIcon = appIcon,
                    avatarIcon = avatar,
                    appName = appName,
                    replyAction = replyPair?.first,
                    remoteInput = replyPair?.second
                )
            )
        }
    }

    @Suppress("DEPRECATION")
    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val extras = sbn.notification?.extras ?: return
        val mediaToken = extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        if (mediaToken != null && trackedController?.sessionToken == mediaToken) {
            refreshActiveSessions()
            return
        }
        IslandBus.removeNotificationByKey(sbn.key)
        IslandBus.clearLiveActivityByKey(sbn.key)
        IslandBus.removeNotificationByKey(sbn.key)
    }

    @Suppress("DEPRECATION")
    private fun extractAvatarDrawable(sbn: StatusBarNotification, extras: Bundle): Drawable? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!messages.isNullOrEmpty()) {
                for (i in messages.indices.reversed()) {
                    val bundle = messages[i] as? Bundle ?: continue
                    val person = bundle.getParcelable<Person>("sender_person")
                    val iconDrawable = try {
                        person?.icon?.loadDrawable(this)
                    } catch (_: Exception) {
                        null
                    }
                    if (iconDrawable != null) return iconDrawable
                }
            }

            val messagingPerson = extras.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            val msgPersonDrawable = try {
                messagingPerson?.icon?.loadDrawable(this)
            } catch (_: Exception) {
                null
            }
            if (msgPersonDrawable != null) return msgPersonDrawable
        }

        val largeIconDrawable = try {
            sbn.notification.getLargeIcon()?.loadDrawable(this)
        } catch (_: Exception) {
            null
        }
        if (largeIconDrawable != null) return largeIconDrawable

        val legacyBitmap = extras.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
        if (legacyBitmap != null) {
            return BitmapDrawable(resources, legacyBitmap)
        }

        return null
    }

    private fun tryHandleLiveActivity(
        sbn: StatusBarNotification,
        extras: Bundle,
        appName: String?,
        appIcon: Drawable?
    ): Boolean {
        val pkg = sbn.packageName.lowercase()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val combined = "$title $text"
        val isOngoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

        // 1. Panggilan aktif (Telepon / WhatsApp / Messenger)
        val isCallCategory = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
            sbn.notification.category == Notification.CATEGORY_CALL
        if (isCallCategory || (isOngoing && combined.contains("panggilan", ignoreCase = true) ||
                combined.contains("call", ignoreCase = true) || combined.contains("calling", ignoreCase = true))
        ) {
            val startTime = if (sbn.notification.`when` > 0L) {
                sbn.notification.`when`
            } else {
                System.currentTimeMillis()
            }
            IslandBus.updateLiveActivity(
                LiveActivityPayload(
                    type = LiveActivityType.CALL,
                    label = title.ifEmpty { appName ?: "Panggilan Aktif" },
                    detail = text.ifEmpty { "Sedang berlangsung" },
                    sourceKey = sbn.key,
                    icon = appIcon,
                    contentIntent = sbn.notification.contentIntent,
                    startTimeMs = startTime
                )
            )
            return true
        }

        // 2. Navigasi Google Maps
        val isMaps = pkg.contains("maps") ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
                sbn.notification.category == Notification.CATEGORY_NAVIGATION)
        if (isMaps && (isOngoing || title.isNotEmpty() || text.isNotEmpty())) {
            val navSummary = when {
                title.isNotEmpty() && text.isNotEmpty() -> "$title • $text"
                title.isNotEmpty() -> title
                else -> text
            }
            IslandBus.updateLiveActivity(
                LiveActivityPayload(
                    type = LiveActivityType.NAVIGATION,
                    label = appName ?: "Navigasi",
                    detail = navSummary,
                    sourceKey = sbn.key,
                    icon = appIcon,
                    contentIntent = sbn.notification.contentIntent
                )
            )
            return true
        }

        // 3. Timer / Hitung mundur aplikasi Jam
        val isClock = pkg.contains("deskclock") || pkg.contains("clock") || pkg.contains("alarm")
        val chronometerCountDown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
        val usesChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) ||
            chronometerCountDown || sbn.notification.usesChronometer
        val countdownFromText = parseCountdownMillis(combined)

        if (isClock && (chronometerCountDown || usesChronometer || countdownFromText != null)) {
            val targetEnd = when {
                countdownFromText != null -> SystemClock.elapsedRealtime() + countdownFromText
                chronometerCountDown && sbn.notification.`when` > 0L -> {
                    val deltaWall = sbn.notification.`when` - System.currentTimeMillis()
                    SystemClock.elapsedRealtime() + deltaWall.coerceAtLeast(1000L)
                }
                else -> null
            }
            IslandBus.updateLiveActivity(
                LiveActivityPayload(
                    type = LiveActivityType.TIMER,
                    label = title.ifEmpty { appName ?: "Timer" },
                    detail = text.ifEmpty { "Hitung mundur" },
                    sourceKey = sbn.key,
                    icon = appIcon,
                    contentIntent = sbn.notification.contentIntent,
                    targetEndTimeMs = targetEnd
                )
            )
            return true
        }

        return false
    }

    private fun parseCountdownMillis(source: String): Long? {
        val hmsRegex = Regex("""\b(\d{1,2}):([0-5]\d):([0-5]\d)\b""")
        hmsRegex.find(source)?.let { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val min = m.groupValues[2].toLongOrNull() ?: 0L
            val sec = m.groupValues[3].toLongOrNull() ?: 0L
            val total = ((h * 3600L) + (min * 60L) + sec) * 1000L
            if (total > 0L) return total
        }

        val msRegex = Regex("""\b(\d{1,3}):([0-5]\d)\b""")
        msRegex.find(source)?.let { m ->
            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val total = ((min * 60L) + sec) * 1000L
            if (total > 0L) return total
        }
        return null
    }

    private fun extractReplyAction(notification: Notification): Pair<Notification.Action, RemoteInput>? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            for (input in inputs) {
                if (input.allowFreeFormInput) {
                    return Pair(action, input)
                }
            }
        }
        return null
    }
}
