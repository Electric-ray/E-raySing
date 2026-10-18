package com.example.eraysing

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import com.example.eraysing.ui.AppRoot
import com.example.eraysing.ui.ERayTheme

class MainActivity : ComponentActivity() {

    private val app get() = application as ERayApp

    // 재생 알림 표시용 (Android 13+). 거부해도 재생과 서비스는 동작한다.
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.activityRef = java.lang.ref.WeakReference(this)
        askNotificationPermissionOnce()
        setContent { ERayTheme { Surface { AppRoot(app) } } }
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.getBoolean("askedNotif", false)) return
        prefs.edit().putBoolean("askedNotif", true).apply()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onDestroy() {
        if (app.activityRef?.get() === this) app.activityRef = null
        // 재생 서비스가 있으므로 화면을 닫아도 재생은 계속된다. 재생 중이 아닐 때만 엔진을 정리한다.
        if (isFinishing && !PlaybackService.running) app.playback.release()
        super.onDestroy()
    }
}
