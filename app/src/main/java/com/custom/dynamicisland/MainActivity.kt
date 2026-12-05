package com.custom.dynamicisland

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private var simPlaying = false
    private lateinit var btnToggleService: Button
    private lateinit var switchCustomChar: Switch
    private lateinit var tvCharStatus: TextView
    private lateinit var switchCustomBg: Switch
    private lateinit var tvBgStatus: TextView

    private val pickCharLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = saveNormalizedImage(uri, "custom_island_char.png", maxWidth = 512)
            if (saved) {
                val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
                prefs.edit().putBoolean("char_enabled", true).apply()
                switchCustomChar.isChecked = true
                updateCustomStatusTexts()
                IslandBus.listener?.onCustomAppearanceChanged()
                Toast.makeText(this, "Karakter PNG diterapkan", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memuat gambar PNG", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickBgLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = saveNormalizedImage(uri, "custom_island_bg.png", maxWidth = 1080)
            if (saved) {
                val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
                prefs.edit().putBoolean("custom_bg_enabled", true).apply()
                switchCustomBg.isChecked = true
                updateCustomStatusTexts()
                IslandBus.listener?.onCustomAppearanceChanged()
                Toast.makeText(this, "Custom Background diterapkan", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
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
        btnToggleService = findViewById(R.id.btnToggleService)

        switchCustomChar = findViewById(R.id.switchCustomChar)
        tvCharStatus = findViewById(R.id.tvCharStatus)
        val btnPickCustomChar: Button = findViewById(R.id.btnPickCustomChar)
        val tvCharScale: TextView = findViewById(R.id.tvCharScale)
        val seekCharScale: SeekBar = findViewById(R.id.seekCharScale)
        val tvCharOffsetX: TextView = findViewById(R.id.tvCharOffsetX)
        val seekCharOffsetX: SeekBar = findViewById(R.id.seekCharOffsetX)
        val tvCharOffsetY: TextView = findViewById(R.id.tvCharOffsetY)
        val seekCharOffsetY: SeekBar = findViewById(R.id.seekCharOffsetY)
        val btnResetChar: Button = findViewById(R.id.btnResetChar)

        switchCustomBg = findViewById(R.id.switchCustomBg)
        tvBgStatus = findViewById(R.id.tvBgStatus)
        val btnPickCustomBg: Button = findViewById(R.id.btnPickCustomBg)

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

        refreshToggleServiceButton()
        btnToggleService.setOnClickListener {
            val serviceIntent = Intent(this, OverlayService::class.java)
            if (OverlayService.isRunning) {
                stopService(serviceIntent)
                btnToggleService.postDelayed({ refreshToggleServiceButton() }, 120L)
                Toast.makeText(this, "Dynamic Island dimatikan", Toast.LENGTH_SHORT).show()
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Aktifkan izin Overlay terlebih dahulu", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                btnToggleService.postDelayed({ refreshToggleServiceButton() }, 150L)
                Toast.makeText(this, "Dynamic Island dijalankan", Toast.LENGTH_SHORT).show()
            }
        }

        // Kontrol Custom Character (PNG)
        switchCustomChar.isChecked = prefs.getBoolean("char_enabled", false)
        switchCustomChar.setOnCheckedChangeListener { _, isChecked ->
            val charFile = File(filesDir, "custom_island_char.png")
            if (isChecked && !charFile.exists()) {
                switchCustomChar.isChecked = false
                Toast.makeText(this, "Pilih gambar PNG karakter terlebih dahulu", Toast.LENGTH_SHORT).show()
                pickCharLauncher.launch("image/*")
            } else {
                prefs.edit().putBoolean("char_enabled", isChecked).apply()
                updateCustomStatusTexts()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
        }

        btnPickCustomChar.setOnClickListener {
            pickCharLauncher.launch("image/*")
        }

        // Scale Karakter: 40% .. 180% (progress 0..140, default 100% -> progress 60)
        val savedCharScale = prefs.getInt("char_scale_pct", 100).coerceIn(40, 180)
        seekCharScale.progress = savedCharScale - 40
        tvCharScale.text = "Ukuran Karakter (Scale): $savedCharScale%"
        seekCharScale.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realScale = 40 + progress
                tvCharScale.text = "Ukuran Karakter (Scale): $realScale%"
                prefs.edit().putInt("char_scale_pct", realScale).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Geser X Karakter: -120 .. +120 dp (progress 0..240, default 0 -> progress 120)
        val savedCharX = prefs.getInt("char_offset_x", 0).coerceIn(-120, 120)
        seekCharOffsetX.progress = savedCharX + 120
        tvCharOffsetX.text = "Geser Kiri / Kanan Karakter (X): $savedCharX dp"
        seekCharOffsetX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realX = progress - 120
                tvCharOffsetX.text = "Geser Kiri / Kanan Karakter (X): $realX dp"
                prefs.edit().putInt("char_offset_x", realX).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Geser Y Karakter: -60 .. +60 dp (progress 0..120, default 0 -> progress 60)
        val savedCharY = prefs.getInt("char_offset_y", 0).coerceIn(-60, 60)
        seekCharOffsetY.progress = savedCharY + 60
        tvCharOffsetY.text = "Geser Atas / Bawah Karakter (Y): $savedCharY dp"
        seekCharOffsetY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val realY = progress - 60
                tvCharOffsetY.text = "Geser Atas / Bawah Karakter (Y): $realY dp"
                prefs.edit().putInt("char_offset_y", realY).apply()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnResetChar.setOnClickListener {
            prefs.edit()
                .putInt("char_scale_pct", 100)
                .putInt("char_offset_x", 0)
                .putInt("char_offset_y", 0)
                .apply()
            seekCharScale.progress = 60
            seekCharOffsetX.progress = 120
            seekCharOffsetY.progress = 60
            tvCharScale.text = "Ukuran Karakter (Scale): 100%"
            tvCharOffsetX.text = "Geser Kiri / Kanan Karakter (X): 0 dp"
            tvCharOffsetY.text = "Geser Atas / Bawah Karakter (Y): 0 dp"
            IslandBus.listener?.onCustomAppearanceChanged()
            Toast.makeText(this, "Posisi & ukuran karakter direset", Toast.LENGTH_SHORT).show()
        }

        // Kontrol Custom Background Kapsul
        switchCustomBg.isChecked = prefs.getBoolean("custom_bg_enabled", false)
        switchCustomBg.setOnCheckedChangeListener { _, isChecked ->
            val bgFile = File(filesDir, "custom_island_bg.png")
            if (isChecked && !bgFile.exists()) {
                switchCustomBg.isChecked = false
                Toast.makeText(this, "Pilih gambar background dari galeri dulu", Toast.LENGTH_SHORT).show()
                pickBgLauncher.launch("image/*")
            } else {
                prefs.edit().putBoolean("custom_bg_enabled", isChecked).apply()
                updateCustomStatusTexts()
                IslandBus.listener?.onCustomAppearanceChanged()
            }
        }

        btnPickCustomBg.setOnClickListener {
            pickBgLauncher.launch("image/*")
        }

        updateCustomStatusTexts()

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
                    text = "Halo! Ini contoh tampilan notifikasi dengan maskot karakter.",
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

    override fun onResume() {
        super.onResume()
        refreshToggleServiceButton()
    }

    private fun refreshToggleServiceButton() {
        if (!::btnToggleService.isInitialized) return
        if (OverlayService.isRunning) {
            btnToggleService.text = "Matikan Dynamic Island"
            btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FF453A"))
            btnToggleService.setTextColor(Color.WHITE)
        } else {
            btnToggleService.text = "Jalankan Dynamic Island"
            btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#30D158"))
            btnToggleService.setTextColor(Color.BLACK)
        }
    }

    private fun updateCustomStatusTexts() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val charEnabled = prefs.getBoolean("char_enabled", false)
        val hasChar = File(filesDir, "custom_island_char.png").exists()

        tvCharStatus.text = when {
            charEnabled && hasChar -> "Status: Aktif (Karakter PNG terpasang)"
            hasChar -> "Status: Nonaktif (Gambar tersimpan)"
            else -> "Status: Nonaktif (Belum ada karakter)"
        }
        tvCharStatus.setTextColor(
            Color.parseColor(if (charEnabled && hasChar) "#30D158" else "#8E8E93")
        )

        val bgEnabled = prefs.getBoolean("custom_bg_enabled", false)
        val hasBg = File(filesDir, "custom_island_bg.png").exists()
        tvBgStatus.text = when {
            bgEnabled && hasBg -> "Background: Custom Gambar Aktif"
            hasBg -> "Background: Hitam Default (Gambar tersimpan)"
            else -> "Background: Hitam Default"
        }
        tvBgStatus.setTextColor(
            Color.parseColor(if (bgEnabled && hasBg) "#30D158" else "#8E8E93")
        )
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
}