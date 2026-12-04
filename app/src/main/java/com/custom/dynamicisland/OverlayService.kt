package com.custom.dynamicisland

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.random.Random

class OverlayService : Service(), IslandBus.Listener {

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var capsuleContainer: LinearLayout
    private lateinit var layoutCompact: LinearLayout
    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutMediaControls: LinearLayout
    private lateinit var layoutNotifActions: LinearLayout
    private lateinit var layoutEqualizer: LinearLayout
    private lateinit var vinylCompactContainer: FrameLayout

    private lateinit var ivCompactLeft: ImageView
    private lateinit var ivExpandedIcon: ImageView
    private lateinit var ivAppBadge: ImageView
    private lateinit var viewCompactVinylHole: View
    private lateinit var viewExpandedVinylHole: View

    private lateinit var tvExpandedHeader: TextView
    private lateinit var tvExpandedTitle: TextView
    private lateinit var tvExpandedSubtitle: TextView
    private lateinit var btnPlayPause: ImageView
    private lateinit var progressMedia: ProgressBar

    private lateinit var eqBar1: View
    private lateinit var eqBar2: View
    private lateinit var eqBar3: View

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var activeNotifIntent: PendingIntent? = null
    private var showingNotifPopup = false
    private var widthAnimator: ValueAnimator? = null
    private var compactVinylAnim: ObjectAnimator? = null
    private var expandedVinylAnim: ObjectAnimator? = null

    private val autoCollapseRunnable = Runnable {
        showingNotifPopup = false
        activeNotifIntent = null
        collapseCapsule()
    }

    private val eqRunnable = object : Runnable {
        override fun run() {
            val media = IslandBus.currentMedia
            if (media != null && media.isPlaying && !isExpanded) {
                eqBar1.animate().scaleY(Random.nextFloat() * 0.75f + 0.25f).setDuration(150).start()
                eqBar2.animate().scaleY(Random.nextFloat() * 0.85f + 0.15f).setDuration(150).start()
                eqBar3.animate().scaleY(Random.nextFloat() * 0.75f + 0.25f).setDuration(150).start()
                handler.postDelayed(this, 170L)
            } else {
                eqBar1.scaleY = 0.35f
                eqBar2.scaleY = 0.35f
                eqBar3.scaleY = 0.35f
            }
        }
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
        handler.removeCallbacks(eqRunnable)
        widthAnimator?.cancel()
        compactVinylAnim?.cancel()
        expandedVinylAnim?.cancel()
        if (::rootView.isInitialized && rootView.isAttachedToWindow) {
            try {
                windowManager.removeView(rootView)
            } catch (_: Exception) {
            }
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
        rootView = LayoutInflater.from(this).inflate(R.layout.layout_capsule, null)

        capsuleContainer = rootView.findViewById(R.id.capsuleContainer)
        layoutCompact = rootView.findViewById(R.id.layoutCompact)
        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutMediaControls = rootView.findViewById(R.id.layoutMediaControls)
        layoutNotifActions = rootView.findViewById(R.id.layoutNotifActions)
        layoutEqualizer = rootView.findViewById(R.id.layoutEqualizer)
        vinylCompactContainer = rootView.findViewById(R.id.vinylCompactContainer)

        ivCompactLeft = rootView.findViewById(R.id.ivCompactLeft)
        ivExpandedIcon = rootView.findViewById(R.id.ivExpandedIcon)
        ivAppBadge = rootView.findViewById(R.id.ivAppBadge)
        viewCompactVinylHole = rootView.findViewById(R.id.viewCompactVinylHole)
        viewExpandedVinylHole = rootView.findViewById(R.id.viewExpandedVinylHole)

        tvExpandedHeader = rootView.findViewById(R.id.tvExpandedHeader)
        tvExpandedTitle = rootView.findViewById(R.id.tvExpandedTitle)
        tvExpandedSubtitle = rootView.findViewById(R.id.tvExpandedSubtitle)
        btnPlayPause = rootView.findViewById(R.id.btnPlayPause)
        progressMedia = rootView.findViewById(R.id.progressMedia)

        eqBar1 = rootView.findViewById(R.id.eqBar1)
        eqBar2 = rootView.findViewById(R.id.eqBar2)
        eqBar3 = rootView.findViewById(R.id.eqBar3)

        val btnOpenNotif: TextView = rootView.findViewById(R.id.btnOpenNotif)
        val btnClose: TextView = rootView.findViewById(R.id.btnCloseCapsule)
        val btnPrev: ImageView = rootView.findViewById(R.id.btnPrev)
        val btnNext: ImageView = rootView.findViewById(R.id.btnNext)

        // Potong ikon menjadi lingkaran penuh & siapkan lubang tengah vinyl
        applyCircleCrop(ivCompactLeft)
        applyCircleCrop(ivExpandedIcon)
        applyCircleCrop(ivAppBadge)

        ivAppBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
        }
        viewCompactVinylHole.background = createVinylHoleDrawable(1)
        viewExpandedVinylHole.background = createVinylHoleDrawable(2)

        // Gaya tombol pill iOS
        btnOpenNotif.background = createPillDrawable("#262629", "#3A3A3C")
        btnClose.background = createPillDrawable("#1A1A1C", "#2C2C2E")

        setCapsuleAccentBorder(null)
        attachToWindow()

        val openAction = View.OnClickListener {
            if (!isExpanded) {
                expandCapsule()
            } else {
                if (showingNotifPopup) {
                    try {
                        activeNotifIntent?.send()
                    } catch (_: Exception) {
                    }
                    handler.removeCallbacks(autoCollapseRunnable)
                    showingNotifPopup = false
                    activeNotifIntent = null
                } else {
                    IslandBus.openMediaPlayer()
                }
                collapseCapsule()
            }
        }

        capsuleContainer.setOnClickListener(openAction)
        btnOpenNotif.setOnClickListener(openAction)

        btnClose.setOnClickListener {
            handler.removeCallbacks(autoCollapseRunnable)
            showingNotifPopup = false
            activeNotifIntent = null
            collapseCapsule()
        }

        btnPlayPause.setOnClickListener { IslandBus.togglePlayPause() }
        btnNext.setOnClickListener { IslandBus.skipNext() }
        btnPrev.setOnClickListener { IslandBus.skipPrevious() }

        updateCompactState(animate = false)
    }

    private fun applyCircleCrop(view: View) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setOval(0, 0, v.width, v.height)
            }
        }
        view.clipToOutline = true
    }

    private fun createVinylHoleDrawable(strokeDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
            setStroke(dpToPx(strokeDp), Color.parseColor("#88FFFFFF"))
        }
    }

    private fun createPillDrawable(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(18).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(1, Color.parseColor(strokeHex))
        }
    }

    private fun setCapsuleAccentBorder(accentHex: String?) {
        val strokeColor = if (accentHex != null) {
            Color.parseColor(accentHex)
        } else {
            Color.parseColor("#242426")
        }
        capsuleContainer.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(34).toFloat()
            setColor(Color.BLACK)
            setStroke(dpToPx(1), strokeColor)
        }
    }

    private fun updateVinylSpin(isPlaying: Boolean) {
        if (isPlaying && !showingNotifPopup) {
            if (!isExpanded) {
                expandedVinylAnim?.cancel()
                if (compactVinylAnim == null || compactVinylAnim?.isRunning != true) {
                    val startAngle = ivCompactLeft.rotation % 360f
                    compactVinylAnim = ObjectAnimator.ofFloat(
                        ivCompactLeft, View.ROTATION, startAngle, startAngle + 360f
                    ).apply {
                        duration = 7500L
                        interpolator = LinearInterpolator()
                        repeatCount = ValueAnimator.INFINITE
                        start()
                    }
                }
            } else {
                compactVinylAnim?.cancel()
                if (expandedVinylAnim == null || expandedVinylAnim?.isRunning != true) {
                    val startAngle = ivExpandedIcon.rotation % 360f
                    expandedVinylAnim = ObjectAnimator.ofFloat(
                        ivExpandedIcon, View.ROTATION, startAngle, startAngle + 360f
                    ).apply {
                        duration = 8500L
                        interpolator = LinearInterpolator()
                        repeatCount = ValueAnimator.INFINITE
                        start()
                    }
                }
            }
        } else {
            compactVinylAnim?.cancel()
            expandedVinylAnim?.cancel()
        }
    }

    private fun attachToWindow() {
        if (::rootView.isInitialized && rootView.isAttachedToWindow) {
            try {
                windowManager.removeView(rootView)
            } catch (_: Exception) {
            }
        }

        val accService = IslandAccessibilityService.instance
        val targetContext: Context = accService ?: this
        windowManager = targetContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val overlayType = if (accService != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        applyCalibration()
        try {
            windowManager.addView(rootView, params)
        } catch (_: Exception) {
        }
    }

    private fun animateCapsuleWidth(targetWidthPx: Int, bounce: Boolean) {
        widthAnimator?.cancel()
        val startWidth = capsuleContainer.width.takeIf { it > 0 } ?: capsuleContainer.layoutParams.width
        widthAnimator = ValueAnimator.ofInt(startWidth, targetWidthPx).apply {
            duration = if (bounce) 380L else 240L
            interpolator = if (bounce) OvershootInterpolator(1.06f) else DecelerateInterpolator()
            addUpdateListener { anim ->
                capsuleContainer.layoutParams.width = anim.animatedValue as Int
                capsuleContainer.requestLayout()
            }
            start()
        }
    }

    private fun applyCalibration() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val posY = prefs.getInt("pos_y", 10)
        val posX = prefs.getInt("pos_x", 0)

        params.y = posY
        params.x = posX
        if (!isExpanded) {
            updateCompactState(animate = false)
        }
        if (rootView.isAttachedToWindow) {
            windowManager.updateViewLayout(rootView, params)
        }
    }

    private fun expandCapsule() {
        val media = IslandBus.currentMedia
        if (!showingNotifPopup && media == null) return

        isExpanded = true
        handler.removeCallbacks(eqRunnable)

        val screenWidth = resources.displayMetrics.widthPixels
        val targetW = (screenWidth * 0.92).toInt()

        layoutCompact.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE
        layoutExpanded.alpha = 0f
        layoutExpanded.animate().alpha(1f).setDuration(220L).start()

        capsuleContainer.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        animateCapsuleWidth(targetW, bounce = true)

        if (!showingNotifPopup && media != null) {
            setCapsuleAccentBorder(null)
            ivExpandedIcon.rotation = ivCompactLeft.rotation
            if (media.albumArt != null) {
                ivExpandedIcon.setImageBitmap(media.albumArt)
                viewExpandedVinylHole.visibility = View.VISIBLE
            } else {
                ivExpandedIcon.setImageResource(R.drawable.ic_music)
                viewExpandedVinylHole.visibility = View.GONE
            }
            ivAppBadge.visibility = View.GONE
            tvExpandedHeader.text = "SEDANG DIPUTAR"
            tvExpandedTitle.text = media.title
            tvExpandedSubtitle.text = media.artist.ifEmpty { "Pemutar Musik" }
            layoutNotifActions.visibility = View.GONE
            layoutMediaControls.visibility = View.VISIBLE
            btnPlayPause.setImageResource(
                if (media.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            )

            if (media.durationMs > 0) {
                progressMedia.visibility = View.VISIBLE
                val pct = ((media.positionMs * 100) / media.durationMs).toInt().coerceIn(0, 100)
                progressMedia.progress = pct
            } else {
                progressMedia.visibility = View.GONE
            }
            updateVinylSpin(media.isPlaying)
        }
    }

    private fun collapseCapsule() {
        isExpanded = false
        setCapsuleAccentBorder(null)
        layoutExpanded.visibility = View.GONE
        layoutCompact.visibility = View.VISIBLE
        capsuleContainer.layoutParams.height = dpToPx(30)
        updateCompactState(animate = true)
    }

    private fun updateCompactState(animate: Boolean) {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val activeWidthDp = prefs.getInt("width_dp", 146)
        val media = IslandBus.currentMedia

        if (showingNotifPopup || media != null) {
            vinylCompactContainer.visibility = View.VISIBLE
            if (!showingNotifPopup && media?.albumArt != null) {
                ivCompactLeft.setImageBitmap(media.albumArt)
                viewCompactVinylHole.visibility = View.VISIBLE
            } else {
                ivCompactLeft.rotation = 0f
                viewCompactVinylHole.visibility = View.GONE
                ivCompactLeft.setImageResource(
                    if (showingNotifPopup) R.drawable.ic_notif else R.drawable.ic_music
                )
            }

            layoutEqualizer.visibility =
                if (!showingNotifPopup && media != null) View.VISIBLE else View.GONE
            handler.removeCallbacks(eqRunnable)
            if (media != null && media.isPlaying && !showingNotifPopup) {
                handler.post(eqRunnable)
            }
            updateVinylSpin(media?.isPlaying == true && !showingNotifPopup)

            val targetW = dpToPx(activeWidthDp)
            if (animate) {
                animateCapsuleWidth(targetW, bounce = true)
            } else {
                capsuleContainer.layoutParams.width = targetW
                capsuleContainer.requestLayout()
            }
        } else {
            vinylCompactContainer.visibility = View.GONE
            viewCompactVinylHole.visibility = View.GONE
            layoutEqualizer.visibility = View.GONE
            handler.removeCallbacks(eqRunnable)
            updateVinylSpin(false)

            val idleW = dpToPx(38)
            if (animate) {
                animateCapsuleWidth(idleW, bounce = false)
            } else {
                capsuleContainer.layoutParams.width = idleW
                capsuleContainer.requestLayout()
            }
        }
    }

    override fun onNewNotification(payload: NotifPayload) {
        handler.post {
            handler.removeCallbacks(autoCollapseRunnable)
            showingNotifPopup = true
            activeNotifIntent = payload.contentIntent
            updateVinylSpin(false)

            // Reset rotasi vinyl agar foto profil pengirim tetap tegak
            ivExpandedIcon.rotation = 0f
            viewExpandedVinylHole.visibility = View.GONE

            // Tampilkan avatar pengirim + lencana ikon aplikasi ala iOS
            if (payload.avatarIcon != null) {
                ivExpandedIcon.setImageDrawable(payload.avatarIcon)
                if (payload.appIcon != null) {
                    ivAppBadge.setImageDrawable(payload.appIcon)
                    ivAppBadge.visibility = View.VISIBLE
                } else {
                    ivAppBadge.visibility = View.GONE
                }
            } else if (payload.appIcon != null) {
                ivExpandedIcon.setImageDrawable(payload.appIcon)
                ivAppBadge.visibility = View.GONE
            } else {
                ivExpandedIcon.setImageResource(R.drawable.ic_notif)
                ivAppBadge.visibility = View.GONE
            }

            // Format header ala iOS (contoh: "WHATSAPP • SEKARANG")
            val rawTitle = payload.title
            if (payload.appName != null) {
                tvExpandedHeader.text = "${payload.appName.uppercase()} • SEKARANG"
                tvExpandedTitle.text = rawTitle
            } else if (rawTitle.contains(" • ")) {
                val parts = rawTitle.split(" • ", limit = 2)
                tvExpandedHeader.text = "${parts[0].uppercase()} • SEKARANG"
                tvExpandedTitle.text = parts[1]
            } else {
                tvExpandedHeader.text = "PESAN MASUK • SEKARANG"
                tvExpandedTitle.text = rawTitle
            }

            tvExpandedSubtitle.text = payload.text
            layoutNotifActions.visibility = View.VISIBLE
            layoutMediaControls.visibility = View.GONE
            progressMedia.visibility = View.GONE

            // Aksen garis tepi halus saat pesan masuk
            setCapsuleAccentBorder("#34C759")
            handler.postDelayed({
                if (showingNotifPopup) setCapsuleAccentBorder(null)
            }, 1400L)

            expandCapsule()
            handler.postDelayed(autoCollapseRunnable, 5000L)
        }
    }

    override fun onMediaUpdated(payload: MediaPayload?) {
        handler.post {
            if (!showingNotifPopup) {
                if (payload != null && isExpanded) {
                    if (payload.albumArt != null) {
                        ivExpandedIcon.setImageBitmap(payload.albumArt)
                        viewExpandedVinylHole.visibility = View.VISIBLE
                    } else {
                        ivExpandedIcon.setImageResource(R.drawable.ic_music)
                        viewExpandedVinylHole.visibility = View.GONE
                    }
                    ivAppBadge.visibility = View.GONE
                    tvExpandedHeader.text = "SEDANG DIPUTAR"
                    tvExpandedTitle.text = payload.title
                    tvExpandedSubtitle.text = payload.artist.ifEmpty { "Pemutar Musik" }
                    layoutNotifActions.visibility = View.GONE
                    layoutMediaControls.visibility = View.VISIBLE
                    btnPlayPause.setImageResource(
                        if (payload.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )
                    if (payload.durationMs > 0) {
                        progressMedia.visibility = View.VISIBLE
                        val pct = ((payload.positionMs * 100) / payload.durationMs).toInt().coerceIn(0, 100)
                        progressMedia.progress = pct
                    }
                    updateVinylSpin(payload.isPlaying)
                } else if (payload == null && isExpanded) {
                    collapseCapsule()
                } else {
                    updateCompactState(animate = true)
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

    override fun onOverlayLayerChanged() {
        handler.post {
            attachToWindow()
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
           
