package com.custom.dynamicisland

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

class OverlayService : Service(), IslandBus.Listener {

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var capsuleContainer: LinearLayout
    private lateinit var layoutCompact: LinearLayout
    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutMediaControls: LinearLayout

    private lateinit var ivCompactLeft: ImageView
    private lateinit var ivCompactRight: ImageView
    private lateinit var ivExpandedIcon: ImageView
    private lateinit var tvExpandedTitle: TextView
    private lateinit var tvExpandedSubtitle: TextView
    private lateinit var btnPlayPause: ImageView

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var activeNotifIntent: PendingIntent? = null
    private var showingNotifPopup = false

    private val autoCollapseRunnable = Runnable {
        showingNotifPopup = false
        activeNotifIntent = null
        collapseCapsule()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupOverlayView()
        IslandBus.listener = this
        IslandBus.currentMedia?.let { onMediaUpdated(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        IslandBus.listener = null
        handler.removeCallbacks(autoCollapseRunnable)
        if (::rootView.isInitialized) {
            windowManager.removeView(rootView)
        }
    }

    private fun startForegroundNotification() {
        val channelId = "dynamic_island_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            channelId,
            "Dynamic Island Service",
            NotificationManager.IMPORTANCE_MIN
        )
        nm.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Dynamic Island Aktif")
            .setSmallIcon(R.drawable.ic_island_logo)
            .setOngoing(true)
            .build()

        startForeground(101, notification)
    }

    private fun setupOverlayView() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        rootView = LayoutInflater.from(this).inflate(R.layout.layout_capsule, null)

        capsuleContainer = rootView.findViewById(R.id.capsuleContainer)
        layoutCompact = rootView.findViewById(R.id.layoutCompact)
        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutMediaControls = rootView.findViewById(R.id.layoutMediaControls)

        ivCompactLeft = rootView.findViewById(R.id.ivCompactLeft)
        ivCompactRight = rootView.findViewById(R.id.ivCompactRight)
        ivExpandedIcon = rootView.findViewById(R.id.ivExpandedIcon)
        tvExpandedTitle = rootView.findViewById(R.id.tvExpandedTitle)
        tvExpandedSubtitle = rootView.findViewById(R.id.tvExpandedSubtitle)
        btnPlayPause = rootView.findViewById(R.id.btnPlayPause)

        val btnClose: ImageView = rootView.findViewById(R.id.btnCloseCapsule)
        val btnPrev: ImageView = rootView.findViewById(R.id.btnPrev)
        val btnNext: ImageView = rootView.findViewById(R.id.btnNext)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }

        applyCalibration()
        windowManager.addView(rootView, params)

        capsuleContainer.setOnClickListener {
            if (!isExpanded) {
                expandCapsule()
            } else {
                if (showingNotifIntent != null) {
                    try {
                        showingNotifIntent?.send()
                    } catch (_: Exception) {
                    }
                } else {
                    IslandBus.openMediaPlayer()
                }
                collapseCapsule()
            }
        }

        btnClose.setOnClickListener {
            handler.removeCallbacks(autoCollapseRunnable)
            showingNotifPopup = false
            activeNotifIntent = null
            collapseCapsule()
        }

        btnPlayPause.setOnClickListener { IslandBus.togglePlayPause() }
        btnNext.setOnClickListener { IslandBus.skipNext() }
        btnPrev.setOnClickListener { IslandBus.skipPrevious() }

        updateIdleVisibility()
    }

    private fun applyCalibration() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val posY = prefs.getInt("pos_y", 10)
        val posX = prefs.getInt("pos_x", 0)
        val widthDp = prefs.getInt("width_dp", 136)

        params.y = posY
        params.x = posX
        if (!isExpanded) {
            capsuleContainer.layoutParams.width = dpToPx(widthDp)
        }
        if (rootView.isAttachedToWindow) {
            windowManager.updateViewLayout(rootView, params)
        }
    }

    private fun expandCapsule() {
        val media = IslandBus.currentMedia
        if (!showingNotifPopup && media == null) return

        isExpanded = true
        TransitionManager.beginDelayedTransition(rootView as ViewGroup)

        val screenWidth = resources.displayMetrics.widthPixels
        capsuleContainer.layoutParams.width = (screenWidth * 0.90).toInt()
        capsuleContainer.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT

        layoutCompact.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE

        if (!showingNotifPopup && media != null) {
            ivExpandedIcon.setImageResource(R.drawable.ic_music)
            tvExpandedTitle.text = media.title
            tvExpandedSubtitle.text = media.artist.ifEmpty { "Pemutar Musik" }
            layoutMediaControls.visibility = View.VISIBLE
            btnPlayPause.setImageResource(
                if (media.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            )
        }
        capsuleContainer.requestLayout()
    }

    private fun collapseCapsule() {
        isExpanded = false
        TransitionManager.beginDelayedTransition(rootView as ViewGroup)

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val widthDp = prefs.getInt("width_dp", 136)

        capsuleContainer.layoutParams.width = dpToPx(widthDp)
        capsuleContainer.layoutParams.height = dpToPx(34)

        layoutExpanded.visibility = View.GONE
        layoutCompact.visibility = View.VISIBLE
        capsuleContainer.requestLayout()
        updateIdleVisibility()
    }

    private fun updateIdleVisibility() {
        val media = IslandBus.currentMedia
        if (showingNotifPopup || media != null) {
            rootView.visibility = View.VISIBLE
            ivCompactLeft.setImageResource(
                if (showingNotifPopup) R.drawable.ic_notif else R.drawable.ic_music
            )
            ivCompactRight.visibility =
                if (media != null && media.isPlaying) View.VISIBLE else View.INVISIBLE
            ivCompactRight.setImageResource(R.drawable.ic_music)
        } else {
            // Tetap tampil tipis menyatu dengan kamera saat idle
            rootView.visibility = View.VISIBLE
            ivCompactLeft.setImageResource(R.drawable.ic_island_logo)
            ivCompactRight.visibility = View.INVISIBLE
        }
    }

    override fun onNewNotification(payload: NotifPayload) {
        handler.post {
            handler.removeCallbacks(autoCollapseRunnable)
            showingNotifPopup = true
            activeNotifIntent = payload.contentIntent

            ivExpandedIcon.setImageResource(R.drawable.ic_notif)
            tvExpandedTitle.text = payload.title
            tvExpandedSubtitle.text = payload.text
            layoutMediaControls.visibility = View.GONE

            expandCapsule()
            handler.postDelayed(autoCollapseRunnable, 4500L)
        }
    }

    override fun onMediaUpdated(payload: MediaPayload?) {
        handler.post {
            if (!showingNotifPopup) {
                if (payload != null && isExpanded) {
                    ivExpandedIcon.setImageResource(R.drawable.ic_music)
                    tvExpandedTitle.text = payload.title
                    tvExpandedSubtitle.text = payload.artist.ifEmpty { "Pemutar Musik" }
                    layoutMediaControls.visibility = View.VISIBLE
                    btnPlayPause.setImageResource(
                        if (payload.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )
                } else if (payload == null && isExpanded) {
                    collapseCapsule()
                } else {
                    updateIdleVisibility()
                }
            }
        }
    }

    override fun onCalibrationChanged() {
        handler.post {
            applyCalibration()
            capsuleContainer.requestLayout()
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
