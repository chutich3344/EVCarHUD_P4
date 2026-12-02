package com.evcarhud.adas

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build

object StartupCheck {
    fun report(ctx: Context, kind:String, snap:Snap?):String {
        val wifi=ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val cm=ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val dual=if(Build.VERSION.SDK_INT>=31) try { if(wifi.isStaConcurrencyForLocalOnlyConnectionsSupported) "Hỗ trợ" else "Không hỗ trợ theo Android" } catch(_:Exception) {"Chưa xác định"} else "Android dưới 12"
        val validated=try { cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true } } catch(_:Exception){false}
        val networks=try { cm.allNetworks.count { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true } } catch(_:Exception){0}
        val loc=ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val nearby=Build.VERSION.SDK_INT<33 || ctx.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)==PackageManager.PERMISSION_GRANTED
        val camera=ctx.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        val profile=if(kind=="phone") null else CameraWifi.get(ctx,kind)
        val source=when(kind) {"70mai"->"70mai";"mirror"->"Sinjet";else->"Điện thoại"}
        return listOf(
            "Wi-Fi kép nội bộ: "+dual,
            "Wi-Fi: "+ifText(wifi.isWifiEnabled,"Bật","Tắt"),
            "Mạng Wi-Fi Android thấy: "+networks,
            "Internet đã xác thực: "+ifText(validated,"Có","Chưa thấy"),
            "Quyền camera: "+ifText(camera,"OK","Thiếu"),
            "Quyền dò Wi-Fi: "+ifText(loc && nearby,"OK","Cần vị trí chính xác / thiết bị lân cận"),
            "Nguồn: "+source,
            "Cấu hình: "+(if(kind=="phone") "Camera nội bộ" else if(profile!=null) "Có cấu hình" else "Chưa ghép nối"),
            "Khung hình: "+ifText(snap?.camLive==true,"Đang nhận","Chờ camera"),
            "AI: "+(if(snap==null) "Đang nạp" else if(snap.hz>0) "${snap.hz} Hz · ${snap.backend}" else "Chờ / nghỉ"),
            "3D: Tạm ẩn",
            "Có thể vào LANE dù chưa ở gần xe."
        ).joinToString("\n")
    }
    private fun ifText(b:Boolean,y:String,n:String)=if(b)y else n
}
