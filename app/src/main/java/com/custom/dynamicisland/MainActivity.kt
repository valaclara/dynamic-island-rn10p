package com.custom.dynamicisland

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private var simPlaying = false
    private lateinit var tvCustomModeStatus: TextView
    private lateinit var rgCustomVisualMode: RadioGroup
    private lateinit var rbModeDefault: RadioButton
    private lateinit var rbModeCustomBg: RadioButton
    private lateinit var rbModeCustomShape: RadioButton

    private val pickBgLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = saveNormalizedImage(uri, "custom_island_bg.png", maxWidth = 1080)
            if (saved) {
                val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
                prefs.edit().putString("custom_visual_mode", "background").apply()
                rbModeCustomBg.isChecked = true
                updateCustomStatusText()
                IslandBus.listener?.onCustomAppearanceChanged()
                Toast.makeText(this, "Custom Background diterapkan", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickShapeLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = saveNormalizedImage(uri, "custom_island_shape.png", maxWidth = 720)
            if (saved) {
                val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
                prefs.edit().putString("custom_visual_mode", "shape").apply()
                rbModeCustomShape.isChecked = true
                updateCustomStatusText()
                IslandBus.listener?.onCustomAppearanceChanged()
                Toast.makeText(this, "Custom Shape (Mode Idle) diterapkan", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memuat gambar PNG", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)

        val btnPermOverlay: Button = findViewById(R.id.btnPermOverlay)
        val btnPermAccessibility: Button = findViewById(R.id.btnPermAccessibility)
        val btnPermNotif: Button = findViewById(R.id.btnPermNotif)
        val btnToggleService: Button = findViewById(R.id.btnToggleService)

        tvCustomModeStatus = findViewById(R.id.tvCustomModeStatus)
        rgCustomVisualMode = findViewById(R.id.rgCustomVisualMode)
        rbModeDefault = findViewById(R.id.rbModeDefault)
        rbModeCustomBg = findViewById(R.id.rbModeCustomBg)
        rbModeCustomShape = findViewById(R.id.rbModeCustomShape)
        val btnPickCustomBg: Button = findViewById(R.id.btnPickCustomBg)
        val btnPickCustomShape: Button = findViewById(R.id.btnPickCustomShape)

        val tvShapeScale: TextView = findViewById(R.id.tvShapeScale)
        val seekShapeScale: SeekBar = findViewById(R.id.seekShapeScale)
        val tvShapeOffsetX: TextView = findViewById(R.id.tvShapeOffsetX)
        val seekShapeOffsetX: SeekBar = findViewById(R.id.seekShapeOffsetX)
        val tvShapeOffsetY: TextView = findViewById(R.id.tvShapeOffsetY)
        val seekShapeOffsetY: SeekBar = findViewById(R.id.seekShapeOffsetY)
        val btnResetShape: Button = findViewById(R.id.btnResetShape)

        val tvPosY: TextView = findViewById(R.id.tvPosY)
        val seekPosY: SeekBar = findViewById(R.id.seekPosY)
        val tvPosX: TextView = findViewById(R.id.tvPosX)
        val seekPosX: SeekBar = findViewById(R.id.seekPosX)
        val tvIdleWidth: TextView = findViewById(R.id.tvIdleWidth)
        val seekIdleWidth: SeekBar = findViewById(R.id.seekIdleWidth)
        val tvWidth: TextView = findViewById(R.id.tvWidth)
        val seekWidth: SeekBar = findViewById(R.id.seekWidth)
        val btnResetCalibration: Button = findViewById(R.id.btnResetCalibration)

        val btnTestNotif: Button = findViewById(R.id.btnTestNotif)
        val btnTestMusic: Button = findViewById(R.id.btnTestMusic)

        btnPermOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnPermNotif.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnToggleService.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin Overlay terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            Toast.makeText(this, "Dynamic Island dijalankan", Toast.LENGTH_SHORT).show()
        }

        when (prefs.getString("custom_visual_mode", "default")) {
            "background" -> rbModeCustomBg.isChecked = true
            "shape" -> rbModeCustomShape.isChecked = true
            else -> rbModeDefault.isChecked = true
        }
        updateCustomStatusText()

        rgCustomVisualMode.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.rbModeDefault -> {
                    prefs.edit().putString("custom_visual_mode", "default").apply()
                    updateCustomStatusText()
                    IslandBus.listener?.onCustomAppearanceChanged()
                }
                R.id.rbModeCustomBg -> {
                    val bgFile = File(filesDir, "custom_island_bg.png")
                    if (!bgFile.exists()) {
                        Toast.makeText(this, "Pilih gambar background dari galeri dulu", Toast.LENGTH_SHORT).show()
                        pickBgLauncher.launch("image/*")
                    } else {
                        prefs.edit().putString("custom_visual_mode", "background").apply()
                        updateCustomStatusText()
                        IslandBus.listener?.onCustomAppearanceChanged()
                    }
                }
                R.id.rbModeCustomShape -> {
                    val shapeFile = File(filesDir, "custom_island_shape.png")
                    if (!shapeFile.exists()) {
                        Toast.makeText(this, "Pilih gambar PNG transparan untuk shape dulu", Toast.LENGTH_SHORT).show()
                        pickShapeLauncher.launch("image/*")
                    } else {
                        prefs.edit().putString("custom_visual_mode", "shape").apply()
                        updateCustomStatusText()
                        IslandBus.listener?.onCustomAppearanceChanged()
                    }
                }
            }
        }

        btnPickCustomBg.setOnClickListener {
            pickBgLauncher.launch("image/*")
        }

        btnPickCustomShape.setOnClickListener {
            pickShapeLauncher.launch("image/*")
        }

        // Scale & Posisi Custom Shape (50% - 160%, X: -80..80 dp, Y: -60..60 dp)
        val savedScale = prefs.getInt("shape_scale_pct", 100).coerceIn(50, 160)
        seekShapeScale.progress = savedScale - 50
        tvShapeScale.text = "Scale Custom Shape: $savedScale%"
        seekShapeScale.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realScale = 50 + progress
                tvShapeScale.text = "Scale Custom Shape: $realScale%"
                prefs.edit().putInt("shape_scale_pct", realScale).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val savedShapeX = prefs.getInt("shape_offset_x", 0).coerceIn(-80, 80)
        seekShapeOffsetX.progress = savedShapeX + 80
        tvShapeOffsetX.text = "Posisi X Shape: $savedShapeX dp"
        seekShapeOffsetX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realX = progress - 80
                tvShapeOffsetX.text = "Posisi X Shape: $realX dp"
                prefs.edit().putInt("shape_offset_x", realX).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val savedShapeY = prefs.getInt("shape_offset_y", 0).coerceIn(-60, 60)
        seekShapeOffsetY.progress = savedShapeY + 60
        tvShapeOffsetY.text = "Posisi Y Shape: $savedShapeY dp"
        seekShapeOffsetY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realY = progress - 60
                tvShapeOffsetY.text = "Posisi Y Shape: $realY dp"
                prefs.edit().putInt("shape_offset_y", realY).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnResetShape.setOnClickListener {
            prefs.edit()
                .putInt("shape_scale_pct", 100)
                .putInt("shape_offset_x", 0)
                .putInt("shape_offset_y", 0)
                .apply()
            seekShapeScale.progress = 50
            seekShapeOffsetX.progress = 80
            seekShapeOffsetY.progress = 60
            tvShapeScale.text = "Scale Custom Shape: 100%"
            tvShapeOffsetX.text = "Posisi X Shape: 0 dp"
            tvShapeOffsetY.text = "Posisi Y Shape: 0 dp"
            IslandBus.listener?.onCustomAppearanceChanged()
            Toast.makeText(this, "Scale & posisi shape direset", Toast.LENGTH_SHORT).show()
        }

        // Kalibrasi Posisi Y
        val savedY = prefs.getInt("pos_y", 10)
        seekPosY.progress = savedY.coerceIn(0, 120)
        tvPosY.text = "Posisi Atas (Y): $savedY px"
        seekPosY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvPosY.text = "Posisi Atas (Y): $progress px"
                prefs.edit().putInt("pos_y", progress).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Kalibrasi Posisi X
        val savedX = prefs.getInt("pos_x", 0)
        seekPosX.progress = (savedX + 100).coerceIn(0, 200)
        tvPosX.text = "Geser Kiri / Kanan (X): $savedX px"
        seekPosX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realX = progress - 100
                tvPosX.text = "Geser Kiri / Kanan (X): $realX px"
                prefs.edit().putInt("pos_x", realX).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Kalibrasi Lebar Mode Idle (38dp - 180dp)
        val savedIdleW = prefs.getInt("idle_width_dp", 38)
        seekIdleWidth.progress = (savedIdleW - 38).coerceIn(0, 142)
        tvIdleWidth.text = "Lebar Mode Idle (Diam): $savedIdleW dp"
        seekIdleWidth.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realIdleW = 38 + progress
                tvIdleWidth.text = "Lebar Mode Idle (Diam): $realIdleW dp"
                prefs.edit().putInt("idle_width_dp", realIdleW).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Kalibrasi Lebar Kapsul Aktif (100dp - 280dp)
        val savedW = prefs.getInt("width_dp", 146)
        seekWidth.progress = (savedW - 100).coerceIn(0, 180)
        tvWidth.text = "Lebar Kapsul Aktif: $savedW dp"
        seekWidth.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realW = 100 + progress
                tvWidth.text = "Lebar Kapsul Aktif: $realW dp"
                prefs.edit().putInt("width_dp", realW).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnResetCalibration.setOnClickListener {
            prefs.edit()
                .putInt("pos_y", 10)
                .putInt("pos_x", 0)
                .putInt("idle_width_dp", 38)
                .putInt("width_dp", 146)
                .apply()
            seekPosY.progress = 10
            seekPosX.progress = 100
            seekIdleWidth.progress = 0
            seekWidth.progress = 46
            tvPosY.text = "Posisi Atas (Y): 10 px"
            tvPosX.text = "Geser Kiri / Kanan (X): 0 px"
            tvIdleWidth.text = "Lebar Mode Idle (Diam): 38 dp"
            tvWidth.text = "Lebar Kapsul Aktif: 146 dp"
            IslandBus.listener?.onCalibrationChanged()
            Toast.makeText(this, "Kalibrasi posisi & lebar direset", Toast.LENGTH_SHORT).show()
        }

        btnTestNotif.setOnClickListener {
            IslandBus.postNotification(
                NotifPayload(
                    title = "Pesan Simulasi",
                    text = "Halo! Ini contoh tampilan notifikasi dengan tema baru.",
                    appName = "Dynamic Island"
                )
            )
        }

        btnTestMusic.setOnClickListener {
            simPlaying = !simPlaying
            if (simPlaying) {
                IslandBus.updateMedia(
                    MediaPayload(
                        title = "Midnight Drive",
                        artist = "Synthwave Studio",
                        isPlaying = true,
                        durationMs = 180_000L,
                        positionMs = 42_000L
                    )
                )
            } else {
                IslandBus.updateMedia(null)
            }
        }
    }

    private fun updateCustomStatusText() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val mode = prefs.getString("custom_visual_mode", "default")
        val hasBg = File(filesDir, "custom_island_bg.png").exists()
        val hasShape = File(filesDir, "custom_island_shape.png").exists()

        tvCustomModeStatus.text = when (mode) {
            "background" -> if (hasBg) {
                "Mode Aktif: Custom Background (Semua Kondisi)"
            } else {
                "Mode Aktif: Custom Background (Belum ada gambar)"
            }
            "shape" -> if (hasShape) {
                "Mode Aktif: Custom Shape (Khusus Mode Idle)"
            } else {
                "Mode Aktif: Custom Shape (Belum ada PNG)"
            }
            else -> "Mode Aktif: Default (Hitam Polos)"
        }
    }

    private fun saveNormalizedImage(uri: Uri, targetFilename: String, maxWidth: Int): Boolean {
        return try {
            val input = contentResolver.openInputStream(uri) ?: return false
            val original = BitmapFactory.decodeStream(input)
            input.close()
            if (original == null) return false

            val scaled = if (original.width > maxWidth) {
                val ratio = maxWidth.toFloat() / original.width.toFloat()
                val targetH = (original.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(original, maxWidth, targetH, true)
            } else {
                original
            }

            val outFile = File(filesDir, targetFilename)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val pkgName = packageName
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (!TextUtils.isEmpty(flat)) {
            val names = flat.split(":")
            for (name in names) {
                val cn = ComponentName.unflattenFromString(name)
                if (cn != null && TextUtils.equals(pkgName, cn.packageName)) {
                    return true
                }
            }
        }
        return false
    }
}