package com.custom.dynamicisland

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.random.Random

class OverlayService : Service(), IslandBus.Listener {

    private sealed class CarouselItem {
        data class Notif(val payload: NotifPayload) : CarouselItem()
        data class Media(val payload: MediaPayload) : CarouselItem()
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var capsuleContainer: LinearLayout
    private lateinit var layoutCompact: LinearLayout
    private lateinit var layoutCharging: LinearLayout
    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutMediaControls: LinearLayout
    private lateinit var layoutNotifActions: LinearLayout
    private lateinit var layoutEqualizer: LinearLayout
    private lateinit var layoutPageDots: LinearLayout
    private lateinit var vinylCompactContainer: FrameLayout

    private lateinit var ivCompactLeft: ImageView
    private lateinit var tvCompactBadge: TextView
    private lateinit var ivExpandedIcon: ImageView
    private lateinit var ivAppBadge: ImageView
    private lateinit var viewCompactVinylHole: View
    private lateinit var viewExpandedVinylHole: View

    private lateinit var ivChargingBolt: ImageView
    private lateinit var tvChargingLabel: TextView
    private lateinit var tvChargingPercent: TextView
    private lateinit var viewBatteryTrack: FrameLayout
    private lateinit var viewBatteryFill: View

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
    private var currentPageIndex = 0
    private var showingChargingPopup = false
    private var widthAnimator: ValueAnimator? = null

    private var hasInitializedBattery = false
    private var wasCharging = false
    private var notifiedFullCharge = false

    private val autoCollapseRunnable = Runnable {
        collapseCapsule()
    }

    private val autoHideChargingRunnable = Runnable {
        hideChargingPopup()
    }

    private val eqRunnable = object : Runnable {
        override fun run() {
            val media = IslandBus.currentMedia
            val hasNotifs = IslandBus.notifQueue.isNotEmpty()
            if (media != null && media.isPlaying && !hasNotifs && !isExpanded && !showingChargingPopup) {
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

    private val vinylRunnable = object : Runnable {
        override fun run() {
            val media = IslandBus.currentMedia
            val hasNotifs = IslandBus.notifQueue.isNotEmpty()
            val items = getCarouselItems()
            val viewingMediaCard = isExpanded && items.getOrNull(currentPageIndex) is CarouselItem.Media

            if (media != null && media.isPlaying && !showingChargingPopup) {
                if (!isExpanded && !hasNotifs) {
                    ivCompactLeft.rotation = (ivCompactLeft.rotation + 1.8f) % 360f
                    handler.postDelayed(this, 32L)
                } else if (viewingMediaCard) {
                    ivExpandedIcon.rotation = (ivExpandedIcon.rotation + 1.5f) % 360f
                    handler.postDelayed(this, 32L)
                }
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return

            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val level = if (rawLevel >= 0) ((rawLevel * 100) / scale).coerceIn(0, 100) else 0

            if (!hasInitializedBattery) {
                hasInitializedBattery = true
                wasCharging = isCharging
                notifiedFullCharge = isCharging && level >= 100
                return
            }

            if (isCharging && !wasCharging) {
                notifiedFullCharge = level >= 100
                val isFast = plugged == BatteryManager.BATTERY_PLUGGED_AC
                showChargingPopup(level, isFast, level >= 100)
            } else if (isCharging && level >= 100 && !notifiedFullCharge) {
                notifiedFullCharge = true
                showChargingPopup(100, isFast = false, isFull = true)
            } else if (!isCharging && wasCharging) {
                notifiedFullCharge = false
                if (showingChargingPopup) {
                    hideChargingPopup()
                }
            } else if (showingChargingPopup && isCharging) {
                updateChargingViews(level, plugged == BatteryManager.BATTERY_PLUGGED_AC, level >= 100)
            }

            wasCharging = isCharging
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupOverlayView()
        IslandBus.listener = this
        IslandNotificationService.instance?.refreshActiveSessions()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        IslandBus.currentMedia?.let { onMediaUpdated(it) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientationVisibility(newConfig.orientation)
    }

    override fun onDestroy() {
        super.onDestroy()
        IslandBus.listener = null
        handler.removeCallbacks(autoCollapseRunnable)
        handler.removeCallbacks(autoHideChargingRunnable)
        handler.removeCallbacks(eqRunnable)
        handler.removeCallbacks(vinylRunnable)
        widthAnimator?.cancel()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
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
        layoutCharging = rootView.findViewById(R.id.layoutCharging)
        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutMediaControls = rootView.findViewById(R.id.layoutMediaControls)
        layoutNotifActions = rootView.findViewById(R.id.layoutNotifActions)
        layoutEqualizer = rootView.findViewById(R.id.layoutEqualizer)
        layoutPageDots = rootView.findViewById(R.id.layoutPageDots)
        vinylCompactContainer = rootView.findViewById(R.id.vinylCompactContainer)

        ivCompactLeft = rootView.findViewById(R.id.ivCompactLeft)
        tvCompactBadge = rootView.findViewById(R.id.tvCompactBadge)
        ivExpandedIcon = rootView.findViewById(R.id.ivExpandedIcon)
        ivAppBadge = rootView.findViewById(R.id.ivAppBadge)
        viewCompactVinylHole = rootView.findViewById(R.id.viewCompactVinylHole)
        viewExpandedVinylHole = rootView.findViewById(R.id.viewExpandedVinylHole)

        ivChargingBolt = rootView.findViewById(R.id.ivChargingBolt)
        tvChargingLabel = rootView.findViewById(R.id.tvChargingLabel)
        tvChargingPercent = rootView.findViewById(R.id.tvChargingPercent)
        viewBatteryTrack = rootView.findViewById(R.id.viewBatteryTrack)
        viewBatteryFill = rootView.findViewById(R.id.viewBatteryFill)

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

        applyCircleCrop(ivCompactLeft)
        applyCircleCrop(ivExpandedIcon)
        applyCircleCrop(ivAppBadge)
        ivCompactLeft.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        ivExpandedIcon.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        tvCompactBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(9).toFloat()
            setColor(Color.parseColor("#2C2C2E"))
        }
        ivAppBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
        }
        viewCompactVinylHole.background = createVinylHoleDrawable(1)
        viewExpandedVinylHole.background = createVinylHoleDrawable(2)

        ivChargingBolt.setImageDrawable(createBoltDrawable())
        viewBatteryTrack.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(3).toFloat()
            setColor(Color.parseColor("#2C2C2E"))
            setStroke(1, Color.parseColor("#48484A"))
        }
        viewBatteryFill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(2).toFloat()
            setColor(Color.parseColor("#30D158"))
        }

        btnOpenNotif.background = createPillDrawable("#262629", "#3A3A3C")
        btnClose.background = createPillDrawable("#1A1A1C", "#2C2C2E")

        applyNeutralCapsuleBackground()
        attachToWindow()
        setupGestureControls()

        btnOpenNotif.setOnClickListener {
            openActiveItem()
        }

        btnClose.setOnClickListener {
            handler.removeCallbacks(autoCollapseRunnable)
            collapseCapsule()
        }

        btnPlayPause.setOnClickListener { IslandBus.togglePlayPause() }
        btnNext.setOnClickListener { IslandBus.skipNext() }
        btnPrev.setOnClickListener { IslandBus.skipPrevious() }

        updateCompactState(animate = false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestureControls() {
        var downX = 0f
        var downY = 0f
        var isDragging = false
        val swipeThreshold = dpToPx(36).toFloat()
        val tapSlop = dpToPx(12).toFloat()

        capsuleContainer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > tapSlop || abs(dy) > tapSlop) {
                        isDragging = true
                    }
                    if (isExpanded && isDragging) {
                        if (abs(dx) > abs(dy)) {
                            layoutExpanded.translationX = dx * 0.42f
                            layoutExpanded.translationY = 0f
                            layoutExpanded.alpha = 1f
                        } else if (dy < 0f) {
                            layoutExpanded.translationX = 0f
                            layoutExpanded.translationY = dy * 0.6f
                            layoutExpanded.alpha =
                                (1f - (abs(dy) / dpToPx(130).toFloat())).coerceIn(0.3f, 1f)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    if (showingChargingPopup) {
                        hideChargingPopup()
                        return@setOnTouchListener true
                    }

                    if (!isExpanded) {
                        if (abs(dx) > swipeThreshold && abs(dx) > abs(dy) &&
                            IslandBus.notifQueue.isEmpty() && IslandBus.currentMedia != null
                        ) {
                            if (dx < 0f) IslandBus.skipNext() else IslandBus.skipPrevious()
                        } else if (abs(dx) <= tapSlop && abs(dy) <= tapSlop) {
                            currentPageIndex = 0
                            expandCapsule()
                        }
                        return@setOnTouchListener true
                    }

                    // Mode melebar (Expanded)
                    if (dy < -swipeThreshold && abs(dy) > abs(dx)) {
                        // Geser ke atas -> Hapus notifikasi tanpa membuka aplikasi
                        handler.removeCallbacks(autoCollapseRunnable)
                        dismissCurrentCarouselItem()
                    } else if (abs(dx) > swipeThreshold && abs(dx) > abs(dy)) {
                        // Geser kiri / kanan -> Pilih notifikasi / kartu berikutnya
                        handler.removeCallbacks(autoCollapseRunnable)
                        val items = getCarouselItems()
                        if (items.size > 1) {
                            val step = if (dx < 0f) 1 else -1
                            currentPageIndex = (currentPageIndex + step + items.size) % items.size
                            renderCarouselPage(slideDir = step)
                        } else {
                            resetExpandedTransform()
                        }
                    } else if (!isDragging && abs(dx) <= tapSlop && abs(dy) <= tapSlop) {
                        resetExpandedTransform()
                        openActiveItem()
                    } else {
                        resetExpandedTransform()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun resetExpandedTransform() {
        layoutExpanded.animate()
            .translationX(0f)
            .translationY(0f)
            .alpha(1f)
            .setDuration(160L)
            .start()
    }

    private fun openActiveItem() {
        val items = getCarouselItems()
        val item = items.getOrNull(currentPageIndex)
        handler.removeCallbacks(autoCollapseRunnable)

        when (item) {
            is CarouselItem.Notif -> {
                try {
                    item.payload.contentIntent?.send()
                } catch (_: Exception) {
                }
                IslandBus.removeNotification(item.payload)
                collapseCapsule()
            }
            is CarouselItem.Media -> {
                IslandBus.openMediaPlayer()
                collapseCapsule()
            }
            null -> collapseCapsule()
        }
    }

    private fun dismissCurrentCarouselItem() {
        val items = getCarouselItems()
        val item = items.getOrNull(currentPageIndex)

        layoutExpanded.animate()
            .translationY(-dpToPx(44).toFloat())
            .alpha(0f)
            .setDuration(150L)
            .withEndAction {
                layoutExpanded.translationX = 0f
                layoutExpanded.translationY = 0f
                layoutExpanded.alpha = 1f

                if (item is CarouselItem.Notif) {
                    IslandBus.removeNotification(item.payload)
                    val remaining = getCarouselItems()
                    if (remaining.isEmpty()) {
                        collapseCapsule()
                    } else {
                        currentPageIndex = currentPageIndex.coerceIn(0, remaining.lastIndex)
                        renderCarouselPage(slideDir = 0)
                    }
                } else {
                    collapseCapsule()
                }
            }
            .start()
    }

    private fun getCarouselItems(): List<CarouselItem> {
        val list = mutableListOf<CarouselItem>()
        IslandBus.notifQueue.forEach { list.add(CarouselItem.Notif(it)) }
        IslandBus.currentMedia?.let { list.add(CarouselItem.Media(it)) }
        return list
    }

    private fun renderCarouselPage(slideDir: Int) {
        val items = getCarouselItems()
        if (items.isEmpty()) {
            collapseCapsule()
            return
        }
        currentPageIndex = currentPageIndex.coerceIn(0, items.lastIndex)
        val item = items[currentPageIndex]

        if (slideDir != 0) {
     
