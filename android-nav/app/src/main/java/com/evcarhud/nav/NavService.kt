package com.evcarhud.nav

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings

/**
 * Dich vu chay nen: giu GPS + BLE song khi tat man hinh / chuyen app (Waze chay tren man hinh), hien bong bong noi.
 */
class NavService : Service() {
    companion object {
        private const val CH = "nav"
        @Volatile var running = false
        fun start(ctx: Context) {
            val i = Intent(ctx, NavService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        fun refresh(ctx: Context) { if (running) ctx.startService(Intent(ctx, NavService::class.java).setAction("refresh")) }
    }

    private var lm: LocationManager? = null
    private var wl: PowerManager.WakeLock? = null
    private var bubble: Bubble? = null

    private val ll = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            Core.onGps(l.latitude, l.longitude, l.speed, if (l.hasBearing()) l.bearing else null)
            bubble?.update()
        }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    override fun onBind(i: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onCreate() {
        super.onCreate()
        Core.init(this)
        running = true
        val nm = getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel(CH, "Dẫn đường", NotificationManager.IMPORTANCE_LOW))
        val n = note()
        // Android 14+: kieu "thiet bi ket noi" chi duoc khai khi da cap quyen Bluetooth, khong thi dich vu bi tat ngay
        val bt = Build.VERSION.SDK_INT < 31 || checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or (if (bt) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, type) else startForeground(1, n)
        lm = getSystemService(LocationManager::class.java)
        try { lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, ll, Looper.getMainLooper()) } catch (_: Exception) {}
        try { lm?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, ll, Looper.getMainLooper()) } catch (_: Exception) {}
        try { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { ll.onLocationChanged(it) } } catch (_: Exception) {}
        wl = getSystemService(PowerManager::class.java)!!.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "evcarhud:nav").also { it.acquire(6 * 3600 * 1000L) }
    }

    private fun note(): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val txt = if (Core.active) "Đang dẫn đường · ${Core.hud.state}" else Core.hud.state
        return Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_notif).setContentTitle("EVCarHUD Nav")
            .setContentText(txt).setContentIntent(pi).setOngoing(true).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)!!.notify(1, note())
        syncBubble()
        // het dan duong va app khong mo: tu tat
        if (!Core.active && !Core.fg && intent?.action == "refresh") stopSelf()
        return START_STICKY
    }

    /** Bong bong noi: chi khi dang dan duong, app o nen, nguoi dung bat va may cho ve de len app khac. */
    fun syncBubble() {
        val want = Core.active && !Core.fg && Core.prefs.bubble && Settings.canDrawOverlays(this)
        if (want && bubble == null) bubble = Bubble(this).also { it.show() }
        if (!want) { bubble?.hide(); bubble = null }
    }

    override fun onDestroy() {
        running = false
        try { lm?.removeUpdates(ll) } catch (_: Exception) {}
        bubble?.hide(); bubble = null
        try { wl?.release() } catch (_: Exception) {}
        super.onDestroy()
    }
}
