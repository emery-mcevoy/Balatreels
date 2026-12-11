package com.example.reelsoverlay

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svc = Intent(this, InternalMediaCaptureService::class.java).apply {
                putExtra("resultCode", result.resultCode)
                putExtra("data", result.data)
            }
            ContextCompat.startForegroundService(this, svc)
            updateStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 48)
            setBackgroundColor(0xFF10131A.toInt())
        }

        val title = TextView(this).apply {
            text = "DIVINE ALGORITHM"
            textSize = 26f
            setTextColor(0xFFFFD166.toInt())
        }

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFE0E6F0.toInt())
            setPadding(0, 24, 0, 36)
        }

        val btnOverlay = Button(this).apply {
            text = "1. Grant Overlay Permission"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "2. Enable Accessibility HUD"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnCapture = Button(this).apply {
            text = "3. Start Vision & Audio Perception"
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        arrayOf(Manifest.permission.RECORD_AUDIO),
                        101
                    )
                }
                val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }

        val btnLaunchIg = Button(this).apply {
            text = "4. Launch Instagram Reels"
            setOnClickListener {
                val ig = packageManager.getLaunchIntentForPackage("com.instagram.android")
                if (ig != null) startActivity(ig)
            }
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(btnOverlay)
        root.addView(btnAccessibility)
        root.addView(btnCapture)
        root.addView(btnLaunchIg)

        setContentView(root)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasPerception = SharedMediaPipeBus.captureActive
        statusText.text = buildString {
            appendLine("Overlay Permission: ${if (hasOverlay) "READY" else "REQUIRED"}")
            appendLine("Vision/Audio Engine: ${if (hasPerception) "ONLINE" else "IDLE"}")
            appendLine("Round 1 Goal: 3 Sauce (20 Reels)")
        }
    }
}
