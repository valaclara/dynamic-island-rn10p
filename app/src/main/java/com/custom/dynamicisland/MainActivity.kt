package com.custom.dynamicisland

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatusOverlay: TextView
    private lateinit var tvStatusNotif: TextView
    private lateinit var tvStatusAcc: TextView
    private var isServiceRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatusOverlay = findViewById(R.id.tvStatusOverlay)
        tvStatusNotif = findViewById(R.id.tvStatusNotif)
        tvStatusAcc = findViewById(R.id.tvStatusAcc)

        val btnPermOverlay: Button = findViewById(R.id.btnPermOverlay)
        val btnPermNotif: Button = findViewById(R.id.btnPermNotif)
        val btnPermAcc: Button = findViewById(R.id.btnPermAcc)
        val btnPermMiui: Button = findViewById(R.id.btnPermMiui)
        val btnToggleService: Button = findViewById(R.id.btnToggleService)
        val btnTestNotif: Button = findViewById(R.id.btnTestNotif)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    10
                )
            }
        }

        btnPermOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnPermNotif.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnPermAcc.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnPermMiui.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnToggleService.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan Izin Overlay terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val serviceIntent = Intent(this, OverlayService::class.java)
            if (!isServiceRunning) {
                ContextCompat.startForegroundService(this, serviceIntent)
                isServiceRunning = true
                btnToggleService.text = "Matikan Dynamic Island"
            } else {
                stopService(serviceIntent)
                isServiceRunning = false
                btnToggleService.text = "Jalankan Dynamic Island"
            }
        }

        btnTestNotif.setOnClickListener {
            if (!isServiceRunning) {
                Toast.makeText(this, "Jalankan Dynamic Island dulu!", Toast.LENGTH_SHORT).show()
            } else {
                IslandBus.postNotification(
                    NotifPayload(
                        title = "WhatsApp • Budi",
                        text = "Halo! Dynamic Island di Redmi Note 10 Pro berhasil jalan!"
                    )
                )
            }
        }

        setupCalibrationSliders()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionLabels()
    }

    private fun updatePermissionLabels() {
        val overlayGranted = Settings.canDrawOverlays(this)
        tvStatusOverlay.text =
            if (overlayGranted) "1. Izin Overlay: Aktif" else "1. Izin Overlay: Belum Aktif"
        tvStatusOverlay.setTextColor(if (overlayGranted) 0xFF69F0AE.toInt() else 0xFFFF8A80.toInt())

        val notifGranted = NotificationManagerCompat.getEnabledListenerPackages(this)
            .contains(packageName)
        tvStatusNotif.text =
            if (notifGranted) "2. Akses Notifikasi & Musik: Aktif" else "2. Akses Notifikasi & Musik: Belum Aktif"
        tvStatusNotif.setTextColor(if (notifGranted) 0xFF69F0AE.toInt() else 0xFFFF8A80.toInt())

        val accGranted = IslandAccessibilityService.instance != null
        tvStatusAcc.text =
            if (accGranted) "3. Tampil di Atas Status Bar: Aktif" else "3. Tampil di Atas Status Bar: Belum Aktif"
        tvStatusAcc.setTextColor(if (accGranted) 0xFF69F0AE.toInt() else 0xFFFF8A80.toInt())
    }

    private fun setupCalibrationSliders() {
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)

        val seekPosY: SeekBar = findViewById(R.id.seekPosY)
        val tvPosY: TextView = findViewById(R.id.tvPosY)
        val seekPosX: SeekBar = findViewById(R.id.seekPosX)
        val tvPosX: TextView = findViewById(R.id.tvPosX)
        val seekWidth: SeekBar = findViewById(R.id.seekWidth)
        val tvWidth: TextView = findViewById(R.id.tvWidth)

        val savedY = prefs.getInt("pos_y", 10)
        val savedX = prefs.getInt("pos_x", 0)
        val savedW = prefs.getInt("width_dp", 146)

        seekPosY.progress = savedY
        tvPosY.text = "Posisi Atas-Bawah (Y): $savedY px"

        seekPosX.progress = savedX + 100
        tvPosX.text = "Posisi Kiri-Kanan (X): $savedX px"

        seekWidth.progress = savedW
        tvWidth.text = "Lebar Kapsul Ringkas: $savedW dp"

        seekPosY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvPosY.text = "Posisi Atas-Bawah (Y): $progress px"
                prefs.edit().putInt("pos_y", progress).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekPosX.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val realX = progress - 100
                tvPosX.text = "Posisi Kiri-Kanan (X): $realX px"
                prefs.edit().putInt("pos_x", realX).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekWidth.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val realW = progress.coerceAtLeast(90)
                tvWidth.text = "Lebar Kapsul Ringkas: $realW dp"
                prefs.edit().putInt("width_dp", realW).apply()
                IslandBus.listener?.onCalibrationChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }
}
