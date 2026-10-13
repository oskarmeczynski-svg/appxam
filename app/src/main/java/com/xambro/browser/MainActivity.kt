package com.xambro.browser

import android.app.admin.DevicePolicyManager
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity

/**
 * MainActivity - WebView kiosk shell.
 *
 * Fitur yang diaktifkan di sini:
 *  1. FLAG_SECURE -> mencegah screenshot & screen recording (layar jadi hitam di hasil capture,
 *     dan thumbnail di Recent Apps juga disembunyikan).
 *  2. resizeableActivity="false" di Manifest -> mencegah aplikasi masuk mode split-screen.
 *  3. startLockTask() -> screen pinning, mengunci user di dalam app ini (perlu didaftarkan sebagai
 *     lock task package jika memakai Device Owner, lihat KioskDeviceAdminReceiver & README).
 *  4. Override tombol Back & volume agar user tidak mudah keluar.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var adminComponent: ComponentName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // --- 1) Cegah screenshot & screen recording ---
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webview)
        progressBar = findViewById(R.id.progressBar)

        devicePolicyManager = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        adminComponent = ComponentName(this, KioskDeviceAdminReceiver::class.java)

        setupWebView()
        webView.loadUrl(getString(R.string.start_url))

        enterKioskModeIfPossible()
    }

    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            // Matikan akses file:// & content:// dari halaman web untuk keamanan dasar.
            allowFileAccess = false
            allowContentAccess = false
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = android.view.View.GONE
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                progressBar.visibility = if (newProgress < 100) android.view.View.VISIBLE else android.view.View.GONE
                progressBar.progress = newProgress
            }
        }
    }

    /**
     * Mengaktifkan screen pinning (Lock Task Mode).
     *
     * - Jika app ini sudah didaftarkan sebagai Device Owner DAN sebagai lock task package
     *   (lihat README bagian "Mode Kiosk Penuh"), startLockTask() akan mengunci penuh:
     *   tombol Home / Recent / Back dinonaktifkan total, dan user tidak bisa keluar tanpa
     *   perintah dari aplikasi itu sendiri (misal lewat PIN admin).
     * - Jika app BUKAN device owner, startLockTask() tetap jalan sebagai "screen pinning"
     *   standar Android: user masih bisa keluar dengan menahan tombol Back + Recent
     *   beberapa detik (perilaku normal Android, tidak bisa dihilangkan tanpa Device Owner).
     */
    private fun enterKioskModeIfPossible() {
        try {
            val isDeviceOwner = devicePolicyManager.isDeviceOwnerApp(packageName)
            if (isDeviceOwner) {
                devicePolicyManager.setLockTaskPackages(adminComponent, arrayOf(packageName))
            }
            startLockTask()
        } catch (e: SecurityException) {
            // Device belum di-provision sebagai Device Owner / lock task tidak diizinkan.
            // App tetap berjalan normal, hanya tanpa penguncian penuh.
        }
    }

    /** Blokir tombol Back agar tidak keluar dari aplikasi. */
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        }
        // Sengaja tidak memanggil super.onBackPressed() supaya app tidak tertutup.
    }

    /** Blokir tombol volume (opsional, bisa dihapus jika tidak diperlukan). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        // Jaga-jaga: jika lock task sempat lepas (misal setelah rotasi/izin tertentu), kunci lagi.
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
                enterKioskModeIfPossible()
            }
        }
    }

    override fun onDestroy() {
        try {
            stopLockTask()
        } catch (e: IllegalStateException) {
            // Lock task memang belum/ tidak sedang aktif, aman diabaikan.
        }
        super.onDestroy()
    }
}
