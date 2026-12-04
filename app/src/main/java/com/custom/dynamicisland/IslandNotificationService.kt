package com.custom.dynamicisland

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationService : NotificationListenerService() {

    companion object {
        var instance: IslandNotificationService? = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSessionManager: MediaSessionManager? = null
    private var trackedController: MediaController? = null

    private val activeSessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            bindBestController(controllers)
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushMediaUpdate()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushMediaUpdate()
        }

        override fun onSessionDestroyed() {
            mainHandler.post {
                if (trackedController?.sessionToken == activeMediaController?.sessionToken) {
                    activeMediaController = null
                }
                trackedController = null
                refreshActiveSessions()
            }
        }
    }

    private var activeMediaController: MediaController?
        get() = IslandBus.activeMediaController
        set(value) {
            IslandBus.activeMediaController = value
        }

    override fun onBind(intent: Intent?): IBinder? {
        return super.onBind(intent)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        setupMediaSessionMonitoring()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        setupMediaSessionMonitoring()
        refreshActiveSessions()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        releaseTrackedController()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)
        } catch (_: Exception) {
        }
        if (instance === this) {
            instance = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseTrackedController()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)
        } catch (_: Exception) {
        }
        if (instance === this) {
            instance = null
        }
    }

    private fun setupMediaSessionMonitoring() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        try {
            if (mediaSessionManager == null) {
                mediaSessionManager =
                    getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            }
            val componentName = ComponentName(this, IslandNotificationService::class.java)
            mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)
            mediaSessionManager?.addOnActiveSessionsChangedListener(
                activeSessionsChangedListener,
                componentName
            )
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    fun refreshActiveSessions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        try {
            if (mediaSessionManager == null) {
                mediaSessionManager =
                    getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            }
            val componentName = ComponentName(this, IslandNotificationService::class.java)
            val controllers = mediaSessionManager?.getActiveSessions(componentName)
            bindBestController(controllers)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        val list = controllers.orEmpty()
        val chosen = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.metadata != null }
            ?: list.firstOrNull()

        if (chosen == null) {
            releaseTrackedController()
            activeMediaController = null
            IslandBus.updateMedia(null)
            return
        }

        if (trackedController?.sessionToken != chosen.sessionToken) {
            releaseTrackedController()
            trackedController = chosen
            try {
                chosen.registerCallback(controllerCallback, mainHandler)
            } catch (_: Exception) {
            }
        }

        activeMediaController = chosen
        pushMediaUpdate()
    }

    private fun releaseTrackedController() {
        try {
            trackedController?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {
        }
        trackedController = null
    }

    private fun pushMediaUpdate() {
        val ctrl = trackedController ?: activeMediaController
        if (ctrl == null) {
            IslandBus.updateMedia(null)
            return
        }

        val playback = ctrl.playbackState
        val stateCode = playback?.state ?: PlaybackState.STATE_NONE
        val isPlaying = stateCode == PlaybackState.STATE_PLAYING ||
            stateCode == PlaybackState.STATE_BUFFERING

        if (stateCode == PlaybackState.STATE_NONE || stateCode == PlaybackState.STATE_STOPPED) {
            if (ctrl.metadata == null) {
                IslandBus.updateMedia(null)
                return
            }
        }

        val metadata = ctrl.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: getAppName(ctrl.packageName)
            ?: "Sedang Diputar"
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""

        val albumArt: Bitmap? = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val position = playback?.position ?: 0L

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

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: Bundle()

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()

        // Blokir notifikasi sistem pemilih metode input ("Choose input method")
        if (isInputMethodSystemNotification(sbn.packageName, rawTitle, rawText)) {
            return
        }

        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return
        }

        val mediaToken = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        } else {
            null
        }
        if (mediaToken != null) {
            refreshActiveSessions()
            return
        }

        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (isOngoing &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
            notification.category == Notification.CATEGORY_TRANSPORT
        ) {
            refreshActiveSessions()
            return
        }

        val appName = getAppName(sbn.packageName)
        val appIcon = getAppIcon(sbn.packageName)
        val avatar = extractAvatarDrawable(sbn, extras)

        if (tryHandleLiveActivity(sbn, extras, rawTitle, rawText, appName, appIcon, avatar)) {
            return
        }

        if (rawTitle.isEmpty() && rawText.isEmpty()) return

        val title = if (rawTitle.isNotEmpty()) rawTitle else (appName ?: sbn.packageName)
        val text = if (rawText.isNotEmpty()) rawText else "Notifikasi baru"
        val replyPair = extractReplyAction(notification)

        IslandBus.postNotification(
            NotifPayload(
                key = sbn.key,
                title = title,
                text = text,
                contentIntent = notification.contentIntent,
                appIcon = appIcon,
                avatarIcon = avatar,
                appName = appName,
                replyAction = replyPair?.first,
                remoteInput = replyPair?.second
            )
        )
    }

    @Suppress("DEPRECATION")
    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val extras = sbn.notification?.extras
        val mediaToken = if (extras != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        } else {
            null
        }
        if (mediaToken != null && trackedController?.sessionToken == mediaToken) {
            refreshActiveSessions()
            return
        }
        IslandBus.clearLiveActivityByKey(sbn.key)
        IslandBus.removeNotificationByKey(sbn.key)
    }

    private fun isInputMethodSystemNotification(
        packageName: String,
        title: String,
        text: String
    ): Boolean {
        val pkg = packageName.lowercase()
        val combined = "$title $text".lowercase()
        if (combined.contains("choose input method") ||
            combined.contains("pilih metode input") ||
            combined.contains("select input method")
        ) {
            return true
        }
        if (pkg == "android" && (combined.contains("input method") || combined.contains("gboard"))) {
            return true
        }
        return false
    }

    private fun tryHandleLiveActivity(
        sbn: StatusBarNotification,
        extras: Bundle,
        title: String,
        text: String,
        appName: String?,
        appIcon: Drawable?,
        avatar: Drawable?
    ): Boolean {
        val pkg = sbn.packageName.lowercase()
        val combined = "$title $text"
        val isOngoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

        // 1. Panggilan masuk & panggilan aktif (Telepon / WhatsApp / Instagram / dll.)
        val isCallCategory = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP &&
            sbn.notification.category == Notification.CATEGORY_CALL
        val isIncomingKeyword = combined.contains("incoming", ignoreCase = true) ||
            combined.contains("panggilan masuk", ignoreCase = true) ||
            combined.contains("menelpon", ignoreCase = true) ||
            combined.contains("calling you", ignoreCase = true)
        val isCallKeyword = combined.contains("panggilan", ignoreCase = true) ||
            combined.contains("call", ignoreCase = true) ||
            combined.contains("calling", ignoreCase = true) ||
            combined.contains("voice chat", ignoreCase = true) ||
            combined.contains("video chat", ignoreCase = true)

        if (isCallCategory || isIncomingKeyword || (isOngoing && isCallKeyword)) {
            val actions = sbn.notification.actions.orEmpty()
            val acceptAction = actions.firstOrNull { act ->
                val lbl = act.title?.toString()?.lowercase().orEmpty()
                lbl.contains("answer") || lbl.contains("accept") || lbl.contains("terima") || lbl.contains("jawab")
            }
            val declineAction = actions.firstOrNull { act ->
                val lbl = act.title?.toString()?.lowercase().orEmpty()
                lbl.contains("decline") || lbl.contains("reject") || lbl.contains("tolak") ||
                    lbl.contains("hang up") || lbl.contains("end") || lbl.contains("tutup")
            }

            val hasIncomingActions = acceptAction != null || declineAction != null
            val isIncoming = isIncomingKeyword || (hasIncomingActions && !isOngoing)

            if (isIncoming) {
                IslandBus.updateLiveActivity(
                    LiveActivityPayload(
                        type = LiveActivityType.INCOMING_CALL,
                        label = title.ifEmpty { appName ?: "Panggilan Masuk" },
                        detail = text.ifEmpty { appName ?: "Panggilan suara" },
                        sourceKey = sbn.key,
                        icon = appIcon,
                        avatarIcon = avatar,
                        contentIntent = sbn.notification.contentIntent,
                        acceptIntent = acceptAction?.actionIntent ?: sbn.notification.contentIntent,
                        declineIntent = declineAction?.actionIntent,
                        autoExpandOnArrive = true
                    )
                )
            } else {
                val startTime = if (sbn.notification.`when` > 0L) {
                    sbn.notification.`when`
                } else {
                    System.currentTimeMillis()
                }
                IslandBus.updateLiveActivity(
                    LiveActivityPayload(
                        type = LiveActivityType.ACTIVE_CALL,
                        label = title.ifEmpty { appName ?: "Panggilan Aktif" },
                        detail = text.ifEmpty { appName ?: "Sedang berlangsung" },
                        sourceKey = sbn.key,
                        icon = appIcon,
                        avatarIcon = avatar,
                        contentIntent = sbn.notification.contentIntent,
                        declineIntent = declineAction?.actionIntent,
                        startTimeMs = startTime,
                        autoExpandOnArrive = false
                    )
                )
            }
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
                    avatarIcon = avatar,
                    contentIntent = sbn.notification.contentIntent
                )
            )
            return true
        }

        // 3. Timer / Hitung mundur aplikasi Jam
        val isClock = pkg.contains("deskclock") || pkg.contains("clock") || pkg.contains("alarm") ||
            combined.contains("timer", ignoreCase = true)
        val chronometerCountDown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
        val usesChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) ||
            chronometerCountDown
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
                    avatarIcon = avatar,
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

    private fun getAppName(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        return try {
            val pm = applicationContext.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo)?.toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getAppIcon(packageName: String?): Drawable? {
        if (packageName.isNullOrBlank()) return null
        return try {
            applicationContext.packageManager.getApplicationIcon(packageName)
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun extractAvatarDrawable(sbn: StatusBarNotification, extras: Bundle): Drawable? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val iconObj = extras.getParcelable<Icon>(Notification.EXTRA_LARGE_ICON_BIG)
                ?: extras.getParcelable<Icon>(Notification.EXTRA_LARGE_ICON)
            if (iconObj != null) {
                try {
                    val drawable = iconObj.loadDrawable(this)
                    if (drawable != null) return drawable
                } catch (_: Exception) {
                }
            }
        }

        val legacyBitmap = extras.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
        if (legacyBitmap != null) {
            return BitmapDrawable(resources, legacyBitmap)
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    fun triggerMediaAction(action: String) {
        when (action) {
            "play_pause" -> IslandBus.togglePlayPause()
            "next" -> IslandBus.skipNext()
            "prev" -> IslandBus.skipPrevious()
            "open" -> IslandBus.openMediaPlayer()
            "audio_toggle" -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_SAME,
                    0
                )
            }
        }
    }

    fun ensureNotificationChannelExists() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm != null && nm.getNotificationChannel("island_service_channel") == null) {
                val channel = NotificationChannel(
                    "island_service_channel",
                    "Dynamic Island Service",
                    NotificationManager.IMPORTANCE_LOW
                )
                nm.createNotificationChannel(channel)
            }
        }
    }
}