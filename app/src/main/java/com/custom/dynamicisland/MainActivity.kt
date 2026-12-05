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

        val tvPosY: TextView = findViewById(R.id.tvPosY)
        val seekPosY: SeekBar = findViewById(R.id.seekPosY)
        val tvPosX: TextView = findViewById(R.id.tvPosX)
        val seekPosX: SeekBar = findViewById(R.id.seekPosX)
        val tvIdleWidth: TextView = findViewById(R.id.tvIdleWidth)
        val seekIdleWidth: SeekBar = findViewById(R.id.seekIdleWidth)
        val tvWidth: TextView = findViewById(R.id.tvWidth)
        val seekWidth: SeekBar = findViewById(R.id.seekWidth)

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

        // Inisialisasi pilihan mode kustom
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
