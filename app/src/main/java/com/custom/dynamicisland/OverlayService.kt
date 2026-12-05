package com.custom.dynamicisland

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.RemoteInput
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class OverlayService : Service(), IslandBus.Listener {

    private sealed class CarouselItem {
        data class Notif(val payload: NotifPayload) : CarouselItem()
        data class Media(val payload: MediaPayload) : CarouselItem()
        data class Live(val payload: LiveActivityPayload) : CarouselItem()
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: View
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var capsuleContainer: FrameLayout
    private lateinit var ivCapsuleCustomBg: ImageView
    private lateinit var viewCapsuleBgScrim: View
    private lateinit var ivIdleCustomShape: ImageView
    private lateinit var capsuleContentWrapper: LinearLayout

    private lateinit var layoutCompact: LinearLayout
    private lateinit var layoutCharging: LinearLayout
    private lateinit var layoutExpanded: LinearLayout
    private lateinit var layoutMediaControls: LinearLayout
    private lateinit var layoutMediaSeek: LinearLayout
    private lateinit var layoutNotifActions: LinearLayout
    private lateinit var layoutIncomingCallControls: LinearLayout
    private lateinit var layoutActiveCallControls: LinearLayout
    private lateinit var layoutReplyInput: LinearLayout
    private lateinit var layoutEqualizer: LinearLayout
    private lateinit var layoutPageDots: LinearLayout
    private lateinit var vinylCompactContainer: FrameLayout

    private lateinit var ivCompactLeft: ImageView
    private lateinit var tvCompactBadge: TextView
    private lateinit var tvCompactLive: TextView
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
    private lateinit var btnReplyNotif: TextView
    private lateinit var btnAcceptCall: ImageView
    private lateinit var btnDeclineCall: ImageView
    private lateinit var btnToggleCallAudio: ImageView
    private lateinit var btnEndCall: ImageView
    private lateinit var etQuickReply: EditText
    private lateinit var btnSendReply: TextView
    private lateinit var btnPlayPause: ImageView
    private lateinit var seekBarMedia: SeekBar
    private lateinit var tvMediaElapsed: TextView
    private lateinit var tvMediaDuration: TextView

    private lateinit var eqBar1: View
    private lateinit var eqBar2: View
    private lateinit var eqBar3: View

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var currentPageIndex = 0
    private var showingChargingPopup = false
    private var isUserSeeking = false
    private var widthAnimator: ValueAnimator? = null

    private var customBgBitmap: Bitmap? = null
    private var customShapeBitmap: Bitmap? = null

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
            val hasLive = IslandBus.currentLiveActivity != null
            if (media != null && media.isPlaying && !hasNotifs && !hasLive && !isExpanded && !showingChargingPopup) {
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
            val hasLive = IslandBus.currentLiveActivity != null
            val items = getCarouselItems()
            val viewingMediaCard = isExpanded && items.getOrNull(currentPageIndex) is CarouselItem.Media

            if (media != null && media.isPlaying && !showingChargingPopup) {
                if (!isExpanded && !hasNotifs && !hasLive) {
                    ivCompactLeft.rotation = (ivCompactLeft.rotation + 1.8f) % 360f
                    handler.postDelayed(this, 32L)
                } else if (viewingMediaCard) {
                    ivExpandedIcon.rotation = (ivExpandedIcon.rotation + 1.5f) % 360f
                    handler.postDelayed(this, 32L)
                }
            }
        }
    }

    private val mediaProgressRunnable = object : Runnable {
        override fun run() {
            val media = IslandBus.currentMedia
            val items = getCarouselItems()
            val viewingMedia = isExpanded && items.getOrNull(currentPageIndex) is CarouselItem.Media

            if (media != null && viewingMedia && media.durationMs > 0L) {
                if (!isUserSeeking) {
                    val currentPos = computeCurrentPositionMs(media)
                    val pct = ((currentPos * 1000L) / media.durationMs).toInt().coerceIn(0, 1000)
                    seekBarMedia.progress = pct
                    tvMediaElapsed.text = formatTimeMs(currentPos)
                    tvMediaDuration.text = formatTimeMs(media.durationMs)
                }
                if (media.isPlaying) {
                    handler.postDelayed(this, 500L)
                }
            }
        }
    }

    private val liveTickRunnable = object : Runnable {
        override fun run() {
            val live = IslandBus.currentLiveActivity ?: return
            if (showingChargingPopup) return

            val compactText = formatLiveCompactText(live)
            if (!isExpanded && IslandBus.notifQueue.isEmpty() && tvCompactLive.visibility == View.VISIBLE) {
                tvCompactLive.text = compactText
            }

            val items = getCarouselItems()
            val activeItem = items.getOrNull(currentPageIndex)
            if (isExpanded && activeItem is CarouselItem.Live && activeItem.payload.sourceKey == live.sourceKey) {
                tvExpandedSubtitle.text = formatLiveExpandedDetail(live)
            }

            if (live.type == LiveActivityType.TIMER || live.type == LiveActivityType.ACTIVE_CALL) {
                handler.postDelayed(this, 1000L)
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
        loadCustomBitmapsFromStorage()
        setupOverlayView()
        IslandBus.listener = this
        IslandNotificationService.instance?.refreshActiveSessions()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        IslandBus.currentMedia?.let { onMediaUpdated(it) }
        IslandBus.currentLiveActivity?.let { onLiveActivityUpdated(it) }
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
        handler.removeCallbacks(mediaProgressRunnable)
        handler.removeCallbacks(liveTickRunnable)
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

    private fun loadCustomBitmapsFromStorage() {
        val bgFile = File(filesDir, "custom_island_bg.png")
        customBgBitmap = if (bgFile.exists()) {
            try {
                BitmapFactory.decodeFile(bgFile.absolutePath)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val shapeFile = File(filesDir, "custom_island_shape.png")
        customShapeBitmap = if (shapeFile.exists()) {
            try {
                BitmapFactory.decodeFile(shapeFile.absolutePath)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    private fun applyShapeTransform() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val scalePct = prefs.getInt("shape_scale_pct", 100).coerceIn(50, 160)
        val offsetX = prefs.getInt("shape_offset_x", 0).coerceIn(-80, 80)
        val offsetY = prefs.getInt("shape_offset_y", 0).coerceIn(-60, 60)

        val scale = scalePct / 100f
        ivIdleCustomShape.scaleX = scale
        ivIdleCustomShape.scaleY = scale
        ivIdleCustomShape.translationX = dpToPx(offsetX).toFloat()
        ivIdleCustomShape.translationY = dpToPx(offsetY).toFloat()
    }

    private fun setupOverlayView() {
        rootView = LayoutInflater.from(this).inflate(R.layout.layout_capsule, null)

        capsuleContainer = rootView.findViewById(R.id.capsuleContainer)
        ivCapsuleCustomBg = rootView.findViewById(R.id.ivCapsuleCustomBg)
        viewCapsuleBgScrim = rootView.findViewById(R.id.viewCapsuleBgScrim)
        ivIdleCustomShape = rootView.findViewById(R.id.ivIdleCustomShape)
        capsuleContentWrapper = rootView.findViewById(R.id.capsuleContentWrapper)

        layoutCompact = rootView.findViewById(R.id.layoutCompact)
        layoutCharging = rootView.findViewById(R.id.layoutCharging)
        layoutExpanded = rootView.findViewById(R.id.layoutExpanded)
        layoutMediaControls = rootView.findViewById(R.id.layoutMediaControls)
        layoutMediaSeek = rootView.findViewById(R.id.layoutMediaSeek)
        layoutNotifActions = rootView.findViewById(R.id.layoutNotifActions)
        layoutIncomingCallControls = rootView.findViewById(R.id.layoutIncomingCallControls)
        layoutActiveCallControls = rootView.findViewById(R.id.layoutActiveCallControls)
        layoutReplyInput = rootView.findViewById(R.id.layoutReplyInput)
        layoutEqualizer = rootView.findViewById(R.id.layoutEqualizer)
        layoutPageDots = rootView.findViewById(R.id.layoutPageDots)
        vinylCompactContainer = rootView.findViewById(R.id.vinylCompactContainer)

        ivCompactLeft = rootView.findViewById(R.id.ivCompactLeft)
        tvCompactBadge = rootView.findViewById(R.id.tvCompactBadge)
        tvCompactLive = rootView.findViewById(R.id.tvCompactLive)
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
        btnReplyNotif = rootView.findViewById(R.id.btnReplyNotif)
        btnAcceptCall = rootView.findViewById(R.id.btnAcceptCall)
        btnDeclineCall = rootView.findViewById(R.id.btnDeclineCall)
        btnToggleCallAudio = rootView.findViewById(R.id.btnToggleCallAudio)
        btnEndCall = rootView.findViewById(R.id.btnEndCall)
        etQuickReply = rootView.findViewById(R.id.etQuickReply)
        btnSendReply = rootView.findViewById(R.id.btnSendReply)
        btnPlayPause = rootView.findViewById(R.id.btnPlayPause)
        seekBarMedia = rootView.findViewById(R.id.seekBarMedia)
        tvMediaElapsed = rootView.findViewById(R.id.tvMediaElapsed)
        tvMediaDuration = rootView.findViewById(R.id.tvMediaDuration)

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

        capsuleContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val radius = if (isExpanded) dpToPx(28).toFloat() else dpToPx(34).toFloat()
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }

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

        btnAcceptCall.background = createCircleButtonDrawable("#30D158")
        btnDeclineCall.background = createCircleButtonDrawable("#FF453A")
        btnToggleCallAudio.background = createCircleButtonDrawable("#2C2C2E")
        btnEndCall.background = createCircleButtonDrawable("#FF453A")

        btnReplyNotif.background = createPillDrawable("#1E2E22", "#30D158")
        btnOpenNotif.background = createPillDrawable("#262629", "#3A3A3C")
        btnClose.background = createPillDrawable("#1A1A1C", "#2C2C2E")
        etQuickReply.background = createPillDrawable("#1C1C1E", "#3A3A3C")
        btnSendReply.background = createPillDrawable("#30D158", "#30D158")

        applyCustomAppearance(isCurrentlyIdle = true)
        attachToWindow()
        setupGestureControls()
        setupSeekBarListener()

        btnAcceptCall.setOnClickListener {
            val live = IslandBus.currentLiveActivity
            try {
                (live?.acceptIntent ?: live?.contentIntent)?.send()
            } catch (_: Exception) {
            }
            collapseCapsule()
        }

        btnDeclineCall.setOnClickListener {
            val live = IslandBus.currentLiveActivity
            try {
                live?.declineIntent?.send()
            } catch (_: Exception) {
            }
            IslandBus.clearLiveActivityByKey(live?.sourceKey.orEmpty())
            collapseCapsule()
        }

        btnToggleCallAudio.setOnClickListener {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                am.isSpeakerphoneOn = !am.isSpeakerphoneOn
            }
        }

        btnEndCall.setOnClickListener {
            val live = IslandBus.currentLiveActivity
            try {
                (live?.declineIntent ?: live?.contentIntent)?.send()
            } catch (_: Exception) {
            }
            IslandBus.clearLiveActivityByKey(live?.sourceKey.orEmpty())
            collapseCapsule()
        }

        btnReplyNotif.setOnClickListener {
            showInlineReply()
        }

        btnSendReply.setOnClickListener {
            sendQuickReply()
        }

        etQuickReply.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendQuickReply()
                true
            } else {
                false
            }
        }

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

    private fun applyCustomAppearance(isCurrentlyIdle: Boolean) {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val mode = prefs.getString("custom_visual_mode", "default") ?: "default"

        val useCustomBg = mode == "background" && customBgBitmap != null
        val useCustomShape = mode == "shape" && isCurrentlyIdle && customShapeBitmap != null

        val cornerRadiusPx = if (isExpanded) dpToPx(28).toFloat() else dpToPx(34).toFloat()

        if (useCustomShape) {
            capsuleContainer.background = null
            capsuleContainer.clipToOutline = false
            capsuleContainer.clipChildren = false
            capsuleContainer.clipToPadding = false
            (rootView as? ViewGroup)?.clipChildren = false
            (rootView as? ViewGroup)?.clipToPadding = false
            capsuleContainer.elevation = 0f

            // Beri ruang vertikal lebih lega (56dp) dan izinkan gambar melampaui batas kapsul tanpa terpotong
            capsuleContainer.layoutParams.height = dpToPx(56)
            ivIdleCustomShape.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            ivIdleCustomShape.adjustViewBounds = true
            ivIdleCustomShape.scaleType = ImageView.ScaleType.FIT_CENTER

            ivCapsuleCustomBg.visibility = View.GONE
            viewCapsuleBgScrim.visibility = View.GONE

            ivIdleCustomShape.setImageBitmap(customShapeBitmap)
            applyShapeTransform()
            ivIdleCustomShape.visibility = View.VISIBLE
            capsuleContentWrapper.visibility = View.GONE
        } else if (useCustomBg) {
            capsuleContainer.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(Color.BLACK)
                setStroke(dpToPx(1), Color.parseColor("#38FFFFFF"))
            }
            capsuleContainer.clipToOutline = true
            capsuleContainer.elevation = dpToPx(8).toFloat()
            capsuleContainer.invalidateOutline()

            ivIdleCustomShape.visibility = View.GONE
            capsuleContentWrapper.visibility = View.VISIBLE

            val targetBgHeight = if (isExpanded) dpToPx(148) else dpToPx(32)
            ivCapsuleCustomBg.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                targetBgHeight
            )
            ivCapsuleCustomBg.scaleType = ImageView.ScaleType.CENTER_CROP
            ivCapsuleCustomBg.adjustViewBounds = false
            ivCapsuleCustomBg.setImageBitmap(customBgBitmap)
            ivCapsuleCustomBg.visibility = View.VISIBLE

            viewCapsuleBgScrim.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                targetBgHeight
            )
            viewCapsuleBgScrim.setBackgroundColor(
                Color.parseColor(if (isExpanded) "#B3000000" else "#66000000")
            )
            viewCapsuleBgScrim.visibility = if (isCurrentlyIdle) View.GONE else View.VISIBLE
        } else {
            capsuleContainer.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(Color.BLACK)
                setStroke(dpToPx(1), Color.parseColor("#242426"))
            }
            capsuleContainer.clipToOutline = true
            capsuleContainer.elevation = dpToPx(8).toFloat()
            capsuleContainer.invalidateOutline()

            ivCapsuleCustomBg.visibility = View.GONE
            viewCapsuleBgScrim.visibility = View.GONE
            ivIdleCustomShape.visibility = View.GONE
            capsuleContentWrapper.visibility = View.VISIBLE
        }
    }

    private fun createCircleButtonDrawable(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(colorHex))
        }
    }

    private fun setupSeekBarListener() {
        seekBarMedia.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val duration = IslandBus.currentMedia?.durationMs ?: 0L
                    if (duration > 0L) {
                        val previewMs = (progress * duration) / 1000L
                        tvMediaElapsed.text = formatTimeMs(previewMs)
                    }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val duration = IslandBus.currentMedia?.durationMs ?: 0L
                val progress = seekBar?.progress ?: 0
                if (duration > 0L) {
                    val targetMs = (progress * duration) / 1000L
                    IslandBus.seekTo(targetMs)
                }
                isUserSeeking = false
            }
        })
    }

    private fun setKeyboardFocusable(focusable: Boolean) {
        if (!::rootView.isInitialized || !rootView.isAttachedToWindow) return
        if (focusable) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager.updateViewLayout(rootView, params)
        } catch (_: Exception) {
        }
    }

    private fun showInlineReply() {
        handler.removeCallbacks(autoCollapseRunnable)
        layoutNotifActions.visibility = View.GONE
        layoutReplyInput.visibility = View.VISIBLE
        etQuickReply.setText("")

        setKeyboardFocusable(true)
        handler.postDelayed({
            etQuickReply.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(etQuickReply, InputMethodManager.SHOW_IMPLICIT)
        }, 70L)
    }

    private fun hideInlineReply() {
        if (::etQuickReply.isInitialized) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(etQuickReply.windowToken, 0)
            etQuickReply.clearFocus()
        }
        if (::layoutReplyInput.isInitialized) {
            layoutReplyInput.visibility = View.GONE
        }
        setKeyboardFocusable(false)
    }

    private fun sendQuickReply() {
        val text = etQuickReply.text.toString().trim()
        if (text.isEmpty()) return

        val items = getCarouselItems()
        val item = items.getOrNull(currentPageIndex)
        if (item is CarouselItem.Notif && item.payload.replyAction != null && item.payload.remoteInput != null) {
            try {
                val intent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(item.payload.remoteInput.resultKey, text)
                }
                RemoteInput.addResultsToIntent(arrayOf(item.payload.remoteInput), intent, bundle)
                item.payload.replyAction.actionIntent.send(this, 0, intent)
            } catch (_: Exception) {
            }
            hideInlineReply()
            IslandBus.removeNotification(item.payload)
            collapseCapsule()
        } else {
            hideInlineReply()
        }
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

                    if (dy < -swipeThreshold && abs(dy) > abs(dx)) {
                        handler.removeCallbacks(autoCollapseRunnable)
                        dismissCurrentCarouselItem()
                    } else if (abs(dx) > swipeThreshold && abs(dx) > abs(dy)) {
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
        hideInlineReply()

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
            is CarouselItem.Live -> {
                try {
                    item.payload.contentIntent?.send()
                } catch (_: Exception) {
                }
                collapseCapsule()
            }
            null -> collapseCapsule()
        }
    }

    private fun dismissCurrentCarouselItem() {
        val items = getCarouselItems()
        val item = items.getOrNull(currentPageIndex)
        hideInlineReply()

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
        IslandBus.currentLiveActivity?.let {
            if (it.type == LiveActivityType.INCOMING_CALL) {
                list.add(CarouselItem.Live(it))
            }
        }
        IslandBus.notifQueue.forEach { list.add(CarouselItem.Notif(it)) }
        IslandBus.currentLiveActivity?.let {
            if (it.type != LiveActivityType.INCOMING_CALL) {
                list.add(CarouselItem.Live(it))
            }
        }
        IslandBus.currentMedia?.let { list.add(CarouselItem.Media(it)) }
        return list
    }

    private fun renderCarouselPage(slideDir: Int) {
        val items = getCarouselItems()
        if (items.isEmpty()) {
            collapseCapsule()
            return
        }
        hideInlineReply()
        currentPageIndex = currentPageIndex.coerceIn(0, items.lastIndex)
        val item = items[currentPageIndex]

        if (slideDir != 0) {
            layoutExpanded.translationX = (slideDir * dpToPx(28)).toFloat()
            layoutExpanded.translationY = 0f
            layoutExpanded.alpha = 0.35f
            layoutExpanded.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            layoutExpanded.translationX = 0f
            layoutExpanded.translationY = 0f
            layoutExpanded.alpha = 1f
        }

        when (item) {
            is CarouselItem.Notif -> {
                handler.removeCallbacks(mediaProgressRunnable)
                val payload = item.payload
                ivExpandedIcon.rotation = 0f
                viewExpandedVinylHole.visibility = View.GONE
                layoutIncomingCallControls.visibility = View.GONE
                layoutActiveCallControls.visibility = View.GONE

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
                btnReplyNotif.visibility =
                    if (payload.replyAction != null && payload.remoteInput != null) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
                layoutMediaControls.visibility = View.GONE
                layoutMediaSeek.visibility = View.GONE
                syncVinylSpin(false)
            }

            is CarouselItem.Live -> {
                handler.removeCallbacks(mediaProgressRunnable)
                val live = item.payload
                ivExpandedIcon.rotation = 0f
                viewExpandedVinylHole.visibility = View.GONE

                val mainIcon = live.avatarIcon ?: live.icon
                if (mainIcon != null) {
                    ivExpandedIcon.setImageDrawable(mainIcon)
                    if (live.avatarIcon != null && live.icon != null) {
                        ivAppBadge.setImageDrawable(live.icon)
                        ivAppBadge.visibility = View.VISIBLE
                    } else {
                        ivAppBadge.visibility = View.GONE
                    }
                } else {
                    ivExpandedIcon.setImageResource(R.drawable.ic_notif)
                    ivAppBadge.visibility = View.GONE
                }

                when (live.type) {
                    LiveActivityType.INCOMING_CALL -> {
                        tvExpandedHeader.text = "PANGGILAN MASUK"
                        tvExpandedTitle.text = live.label
                        tvExpandedSubtitle.text = live.detail
                        layoutIncomingCallControls.visibility = View.VISIBLE
                        layoutActiveCallControls.visibility = View.GONE
                        layoutNotifActions.visibility = View.GONE
                    }
                    LiveActivityType.ACTIVE_CALL -> {
                        val dur = formatCallElapsed(live)
                        tvExpandedHeader.text = dur
                        tvExpandedTitle.text = live.label
                        tvExpandedSubtitle.text = live.detail
                        layoutIncomingCallControls.visibility = View.GONE
                        layoutActiveCallControls.visibility = View.VISIBLE
                        layoutNotifActions.visibility = View.GONE
                    }
                    LiveActivityType.TIMER -> {
                        tvExpandedHeader.text = "TIMER AKTIF"
                        tvExpandedTitle.text = live.label
                        tvExpandedSubtitle.text = formatLiveExpandedDetail(live)
                        layoutIncomingCallControls.visibility = View.GONE
                        layoutActiveCallControls.visibility = View.GONE
                        layoutNotifActions.visibility = View.VISIBLE
                        btnReplyNotif.visibility = View.GONE
                    }
                    LiveActivityType.NAVIGATION -> {
                        tvExpandedHeader.text = "NAVIGASI AKTIF"
                        tvExpandedTitle.text = live.label
                        tvExpandedSubtitle.text = live.detail
                        layoutIncomingCallControls.visibility = View.GONE
                        layoutActiveCallControls.visibility = View.GONE
                        layoutNotifActions.visibility = View.VISIBLE
                        btnReplyNotif.visibility = View.GONE
                    }
                }

                layoutMediaControls.visibility = View.GONE
                layoutMediaSeek.visibility = View.GONE
                syncVinylSpin(false)
            }

            is CarouselItem.Media -> {
                val media = item.payload
                val accentColor = extractDominantColor(media.albumArt)
                applyAdaptiveMediaColors(accentColor)
                layoutIncomingCallControls.visibility = View.GONE
                layoutActiveCallControls.visibility = View.GONE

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

                handler.removeCallbacks(mediaProgressRunnable)
                if (media.durationMs > 0L) {
                    layoutMediaSeek.visibility = View.VISIBLE
                    handler.post(mediaProgressRunnable)
                } else {
                    layoutMediaSeek.visibility = View.GONE
                }
                syncVinylSpin(media.isPlaying)
            }
        }

        renderPageDots(items.size, currentPageIndex)
    }

    private fun formatCallElapsed(live: LiveActivityPayload): String {
        val startMs = live.startTimeMs
        return if (startMs != null && startMs > 0L) {
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            formatTimeMs(elapsedMs)
        } else {
            "0:00"
        }
    }

    private fun formatLiveCompactText(live: LiveActivityPayload): String {
        return when (live.type) {
            LiveActivityType.TIMER -> {
                val endMs = live.targetEndTimeMs
                if (endMs != null) {
                    val remMs = (endMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    formatTimeMs(remMs)
                } else {
                    live.detail.ifEmpty { live.label }
                }
            }
            LiveActivityType.ACTIVE_CALL -> formatCallElapsed(live)
            LiveActivityType.INCOMING_CALL -> "Masuk"
            LiveActivityType.NAVIGATION -> live.detail.ifEmpty { live.label }
        }
    }

    private fun formatLiveExpandedDetail(live: LiveActivityPayload): String {
        return when (live.type) {
            LiveActivityType.TIMER -> {
                val endMs = live.targetEndTimeMs
                if (endMs != null) {
                    val remMs = (endMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    "Sisa waktu: ${formatTimeMs(remMs)}"
                } else {
                    live.detail
                }
            }
            LiveActivityType.ACTIVE_CALL -> live.detail
            LiveActivityType.INCOMING_CALL -> live.detail
            LiveActivityType.NAVIGATION -> live.detail
        }
    }

    private fun renderPageDots(total: Int, activeIdx: Int) {
        layoutPageDots.removeAllViews()
        if (total <= 1) {
            layoutPageDots.visibility = View.GONE
            return
        }
        layoutPageDots.visibility = View.VISIBLE
        for (i in 0 until total) {
            val isSelected = i == activeIdx
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dpToPx(if (isSelected) 14 else 6),
                    dpToPx(6)
                ).apply {
                    marginEnd = if (i < total - 1) dpToPx(5) else 0
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpToPx(3).toFloat()
                    setColor(
                        if (isSelected) Color.WHITE else Color.parseColor("#48484A")
                    )
                }
            }
            layoutPageDots.addView(dot)
        }
    }

    private fun extractDominantColor(bitmap: Bitmap?): Int {
        val defaultGreen = Color.parseColor("#1DB954")
        if (bitmap == null) return defaultGreen
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            var bestColor = defaultGreen
            var bestScore = 0f
            val hsv = FloatArray(3)
            for (x in 0 until scaled.width) {
                for (y in 0 until scaled.height) {
                    val pixel = scaled.getPixel(x, y)
                    if (Color.alpha(pixel) < 200) continue
                    Color.colorToHSV(pixel, hsv)
                    val sat = hsv[1]
                    val brightness = hsv[2]
                    if (brightness in 0.28f..0.96f && sat > 0.28f) {
                        val score = sat * brightness
                        if (score > bestScore) {
                            bestScore = score
                            bestColor = pixel
                        }
                    }
                }
            }
            bestColor
        } catch (_: Exception) {
            defaultGreen
        }
    }

    private fun lightenColor(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = (hsv[1] * 0.72f).coerceIn(0f, 1f)
        hsv[2] = (hsv[2] * 1.25f).coerceIn(0f, 1f)
        return Color.HSVToColor(hsv)
    }

    private fun applyAdaptiveMediaColors(accentColor: Int) {
        eqBar1.setBackgroundColor(accentColor)
        eqBar2.setBackgroundColor(lightenColor(accentColor))
        eqBar3.setBackgroundColor(accentColor)
        seekBarMedia.progressTintList = ColorStateList.valueOf(accentColor)
        seekBarMedia.thumbTintList = ColorStateList.valueOf(accentColor)
    }

    private fun computeCurrentPositionMs(media: MediaPayload): Long {
        if (!media.isPlaying || media.playbackUpdateTimeMs <= 0L) {
            return media.positionMs.coerceIn(0L, media.durationMs)
        }
        val elapsed = (SystemClock.elapsedRealtime() - media.playbackUpdateTimeMs).coerceAtLeast(0L)
        val estimated = media.positionMs + (elapsed * media.playbackSpeed).toLong()
        return estimated.coerceIn(0L, media.durationMs)
    }

    private fun formatTimeMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format("%d:%02d", mins, secs)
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

    private fun createBoltDrawable(): Drawable {
        return object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#30D158")
                style = Paint.Style.FILL
            }
            private val path = Path()

            override fun draw(canvas: Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                path.reset()
                path.moveTo(w * 0.58f, h * 0.05f)
                path.lineTo(w * 0.18f, h * 0.55f)
                path.lineTo(w * 0.48f, h * 0.55f)
                path.lineTo(w * 0.38f, h * 0.95f)
                path.lineTo(w * 0.82f, h * 0.43f)
                path.lineTo(w * 0.52f, h * 0.43f)
                path.close()
                canvas.drawPath(path, paint)
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                paint.colorFilter = colorFilter
            }

            @Suppress("DEPRECATION")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    private fun syncVinylSpin(isPlaying: Boolean) {
        handler.removeCallbacks(vinylRunnable)
        if (isPlaying && !showingChargingPopup) {
            handler.post(vinylRunnable)
        }
    }

    private fun showChargingPopup(level: Int, isFast: Boolean, isFull: Boolean) {
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return

        handler.removeCallbacks(autoHideChargingRunnable)
        handler.removeCallbacks(autoCollapseRunnable)
        handler.removeCallbacks(eqRunnable)
        handler.removeCallbacks(vinylRunnable)
        handler.removeCallbacks(mediaProgressRunnable)
        handler.removeCallbacks(liveTickRunnable)
        hideInlineReply()

        showingChargingPopup = true
        isExpanded = false

        applyCustomAppearance(isCurrentlyIdle = false)
        updateChargingViews(level, isFast, isFull)

        layoutCompact.visibility = View.GONE
        layoutExpanded.visibility = View.GONE
        layoutCharging.visibility = View.VISIBLE
        layoutCharging.alpha = 0f
        layoutCharging.animate().alpha(1f).setDuration(200L).start()

        capsuleContainer.layoutParams.height = dpToPx(32)
        animateCapsuleWidth(dpToPx(264), bounce = true)

        handler.postDelayed(autoHideChargingRunnable, 3600L)
    }

    private fun updateChargingViews(level: Int, isFast: Boolean, isFull: Boolean) {
        tvChargingLabel.text = when {
            isFull -> "Daya Penuh"
            isFast -> "Fast Charging"
            else -> "Mengisi Daya"
        }
        tvChargingPercent.text = "$level%"

        val maxFillPx = dpToPx(21)
        val fillPx = ((maxFillPx * level) / 100f).toInt().coerceAtLeast(dpToPx(3))
        viewBatteryFill.layoutParams.width = fillPx
        viewBatteryFill.requestLayout()
    }

    private fun hideChargingPopup() {
        handler.removeCallbacks(autoHideChargingRunnable)
        if (!showingChargingPopup) return

        showingChargingPopup = false
        layoutCharging.visibility = View.GONE
        layoutCompact.visibility = View.VISIBLE
        capsuleContainer.layoutParams.height = dpToPx(30)
        updateCompactState(animate = true)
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
            updateOrientationVisibility(resources.configuration.orientation)
        } catch (_: Exception) {
        }
    }

    private fun updateOrientationVisibility(orientation: Int) {
        if (!::rootView.isInitialized) return
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            handler.removeCallbacks(autoCollapseRunnable)
            handler.removeCallbacks(autoHideChargingRunnable)
            handler.removeCallbacks(mediaProgressRunnable)
            handler.removeCallbacks(liveTickRunnable)
            hideInlineReply()
            showingChargingPopup = false
            if (isExpanded) {
                isExpanded = false
                layoutExpanded.visibility = View.GONE
                layoutCharging.visibility = View.GONE
                layoutCompact.visibility = View.VISIBLE
                capsuleContainer.layoutParams.height = dpToPx(30)
            }
            rootView.visibility = View.GONE
        } else {
            rootView.visibility = View.VISIBLE
            if (!isExpanded && !showingChargingPopup) {
                updateCompactState(animate = false)
            }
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
        if (!isExpanded && !showingChargingPopup) {
            updateCompactState(animate = false)
        }
        if (rootView.isAttachedToWindow) {
            windowManager.updateViewLayout(rootView, params)
        }
    }

    private fun expandCapsule() {
        val items = getCarouselItems()
        if (items.isEmpty()) return

        isExpanded = true
        showingChargingPopup = false
        handler.removeCallbacks(autoHideChargingRunnable)
        handler.removeCallbacks(eqRunnable)

        val screenWidth = resources.displayMetrics.widthPixels
        val targetW = (screenWidth * 0.92).toInt()

        layoutCompact.visibility = View.GONE
        layoutCharging.visibility = View.GONE
        layoutExpanded.visibility = View.VISIBLE

        capsuleContainer.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        applyCustomAppearance(isCurrentlyIdle = false)
        animateCapsuleWidth(targetW, bounce = true)
        renderCarouselPage(slideDir = 0)
    }

    private fun collapseCapsule() {
        val items = getCarouselItems()
        if (isExpanded && items.getOrNull(currentPageIndex) is CarouselItem.Media) {
            ivCompactLeft.rotation = ivExpandedIcon.rotation
        }
        hideInlineReply()
        handler.removeCallbacks(mediaProgressRunnable)
        isExpanded = false
        layoutExpanded.translationX = 0f
        layoutExpanded.translationY = 0f
        layoutExpanded.alpha = 1f
        layoutExpanded.visibility = View.GONE
        layoutCharging.visibility = View.GONE
        layoutCompact.visibility = View.VISIBLE
        capsuleContainer.layoutParams.height = dpToPx(30)
        updateCompactState(animate = true)
    }

    private fun updateCompactState(animate: Boolean) {
        if (showingChargingPopup) return

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val activeWidthDp = prefs.getInt("width_dp", 146)
        val idleWidthDp = prefs.getInt("idle_width_dp", 38)
        val media = IslandBus.currentMedia
        val latestNotif = IslandBus.notifQueue.firstOrNull()
        val live = IslandBus.currentLiveActivity

        handler.removeCallbacks(liveTickRunnable)

        if (live != null && (live.type == LiveActivityType.ACTIVE_CALL || live.type == LiveActivityType.INCOMING_CALL)) {
            applyCustomAppearance(isCurrentlyIdle = false)
            vinylCompactContainer.visibility = View.VISIBLE
            ivCompactLeft.rotation = 0f
            viewCompactVinylHole.visibility = View.GONE
            tvCompactBadge.visibility = View.GONE
            layoutEqualizer.visibility = View.GONE

            ivCompactLeft.setImageResource(android.R.drawable.ic_menu_call)
            ivCompactLeft.imageTintList = ColorStateList.valueOf(Color.parseColor("#30D158"))

            tvCompactLive.visibility = View.VISIBLE
            tvCompactLive.text = formatLiveCompactText(live)
            handler.removeCallbacks(eqRunnable)
            syncVinylSpin(false)
            handler.post(liveTickRunnable)

            val targetW = dpToPx(activeWidthDp)
            if (animate) {
                animateCapsuleWidth(targetW, bounce = true)
            } else {
                capsuleContainer.layoutParams.width = targetW
                capsuleContainer.requestLayout()
            }
        } else if (latestNotif != null) {
            applyCustomAppearance(isCurrentlyIdle = false)
            ivCompactLeft.imageTintList = null
            vinylCompactContainer.visibility = View.VISIBLE
            ivCompactLeft.rotation = 0f
            viewCompactVinylHole.visibility = View.GONE

            val compactIcon = latestNotif.avatarIcon ?: latestNotif.appIcon
            if (compactIcon != null) {
                ivCompactLeft.setImageDrawable(compactIcon)
            } else {
                ivCompactLeft.setImageResource(R.drawable.ic_notif)
            }

            layoutEqualizer.visibility = View.GONE
            tvCompactLive.visibility = View.GONE
            tvCompactBadge.visibility = View.VISIBLE
            tvCompactBadge.text = IslandBus.notifQueue.size.toString()

            handler.removeCallbacks(eqRunnable)
            syncVinylSpin(false)

            val targetW = dpToPx(activeWidthDp)
            if (animate) {
                animateCapsuleWidth(targetW, bounce = true)
            } else {
                capsuleContainer.layoutParams.width = targetW
                capsuleContainer.requestLayout()
            }
        } else if (live != null) {
            applyCustomAppearance(isCurrentlyIdle = false)
            ivCompactLeft.imageTintList = null
            vinylCompactContainer.visibility = View.VISIBLE
            ivCompactLeft.rotation = 0f
            viewCompactVinylHole.visibility = View.GONE
            tvCompactBadge.visibility = View.GONE
            layoutEqualizer.visibility = View.GONE

            val mainIcon = live.avatarIcon ?: live.icon
            if (mainIcon != null) {
                ivCompactLeft.setImageDrawable(mainIcon)
            } else {
                ivCompactLeft.setImageResource(R.drawable.ic_notif)
            }

            tvCompactLive.visibility = View.VISIBLE
            tvCompactLive.text = formatLiveCompactText(live)
            handler.removeCallbacks(eqRunnable)
            syncVinylSpin(false)
            handler.post(liveTickRunnable)

            val targetW = dpToPx(activeWidthDp)
            if (animate) {
                animateCapsuleWidth(targetW, bounce = true)
            } else {
                capsuleContainer.layoutParams.width = targetW
                capsuleContainer.requestLayout()
            }
        } else if (media != null) {
            applyCustomAppearance(isCurrentlyIdle = false)
            ivCompactLeft.imageTintList = null
            vinylCompactContainer.visibility = View.VISIBLE
            tvCompactBadge.visibility = View.GONE
            tvCompactLive.visibility = View.GONE
            applyAdaptiveMediaColors(extractDominantColor(media.albumArt))

            if (media.albumArt != null) {
                ivCompactLeft.setImageBitmap(media.albumArt)
                viewCompactVinylHole.visibility = View.VISIBLE
            } else {
                ivCompactLeft.rotation = 0f
                viewCompactVinylHole.visibility = View.GONE
                ivCompactLeft.setImageResource(R.drawable.ic_music)
            }

            layoutEqualizer.visibility = View.VISIBLE
            handler.removeCallbacks(eqRunnable)
            if (media.isPlaying) {
                handler.post(eqRunnable)
            }
            syncVinylSpin(media.isPlaying)

            val targetW = dpToPx(activeWidthDp)
            if (animate) {
                animateCapsuleWidth(targetW, bounce = true)
            } else {
                capsuleContainer.layoutParams.width = targetW
                capsuleContainer.requestLayout()
            }
        } else {
            applyCustomAppearance(isCurrentlyIdle = true)
            ivCompactLeft.imageTintList = null
            vinylCompactContainer.visibility = View.GONE
            viewCompactVinylHole.visibility = View.GONE
            layoutEqualizer.visibility = View.GONE
            tvCompactBadge.visibility = View.GONE
            tvCompactLive.visibility = View.GONE
            handler.removeCallbacks(eqRunnable)
            syncVinylSpin(false)

            val idleW = dpToPx(idleWidthDp)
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
            if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return@post

            handler.removeCallbacks(autoCollapseRunnable)
            handler.removeCallbacks(autoHideChargingRunnable)
            showingChargingPopup = false
            currentPageIndex = 0
            expandCapsule()
            handler.postDelayed(autoCollapseRunnable, 5000L)
        }
    }

    override fun onNotificationQueueChanged() {
        handler.post {
            if (isExpanded) {
                val items = getCarouselItems()
                if (items.isEmpty()) {
                    collapseCapsule()
                } else {
                    currentPageIndex = currentPageIndex.coerceIn(0, items.lastIndex)
                    renderCarouselPage(slideDir = 0)
                }
            } else if (!showingChargingPopup) {
                updateCompactState(animate = true)
            }
        }
    }

    override fun onMediaUpdated(payload: MediaPayload?) {
        handler.post {
            if (showingChargingPopup) return@post

            if (isExpanded) {
                val items = getCarouselItems()
                if (items.isEmpty()) {
                    collapseCapsule()
                } else {
                    currentPageIndex = currentPageIndex.coerceIn(0, items.lastIndex)
                    if (items[currentPageIndex] is CarouselItem.Media) {
                        renderCarouselPage(slideDir = 0)
                    } else {
                        renderPageDots(items.size, currentPageIndex)
                    }
                }
            } else {
                updateCompactState(animate = true)
            }
        }
    }

    override fun onLiveActivityUpdated(payload: LiveActivityPayload?) {
        handler.post {
            if (showingChargingPopup) return@post

            if (payload != null &&
                (payload.type == LiveActivityType.TIMER || payload.type == LiveActivityType.ACTIVE_CALL)
            ) {
                handler.removeCallbacks(liveTickRunnable)
                handler.post(liveTickRunnable)
            }

            if (payload != null && payload.autoExpandOnArrive &&
                resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            ) {
                val items = getCarouselItems()
                val liveIdx = items.indexOfFirst {
                    it is CarouselItem.Live && it.payload.sourceKey == payload.sourceKey
                }
                if (liveIdx >= 0) {
                    currentPageIndex = liveIdx
                    expandCapsule()
                    return@post
                }
            }

            if (isExpanded) {
                val items = getCarouselItems()
                if (items.isEmpty()) {
                    collapseCapsule()
                } else {
                    currentPageIndex = currentPageIndex.coerceIn(0, items.lastIndex)
                    if (items[currentPageIndex] is CarouselItem.Live) {
                        renderCarouselPage(slideDir = 0)
                    } else {
                        renderPageDots(items.size, currentPageIndex)
                    }
                }
            } else {
                updateCompactState(animate = true)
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

    override fun onCustomAppearanceChanged() {
        handler.post {
            loadCustomBitmapsFromStorage()
            if (isExpanded) {
                applyCustomAppearance(isCurrentlyIdle = false)
            } else if (!showingChargingPopup) {
                updateCompactState(animate = false)
            }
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
