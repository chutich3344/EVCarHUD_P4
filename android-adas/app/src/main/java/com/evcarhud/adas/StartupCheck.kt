package com.evcarhud.adas

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build

object StartupCheck {
    data class Item(val title:String,val detail:String,val state:Int)
    fun dual(ctx:Context):Boolean = if(Build.VERSION.SDK_INT>=31) try {
        (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isStaConcurrencyForLocalOnlyConnectionsSupported
    } catch(_:Exception){false} else false
    fun mode(ctx:Context,kind:String):String = when {
        kind=="phone" -> "Camera điện thoại · Internet mặc định"
        dual(ctx) -> "Wi-Fi riêng: thiết bị báo hỗ trợ · cần kiểm tra RTSP"
        else -> "Giới hạn Dual STA · ưu tiên Wi-Fi camera + 4G/5G"
    }
    fun items(ctx:Context,kind:String,snap:Snap?):List<Item>{
        val wifi=ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val cm=ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val nets=try{cm.allNetworks.toList()}catch(_:Exception){emptyList()}
        val valid=nets.any{cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true}
        val count=nets.count{cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true}
        val loc=ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val nearby=Build.VERSION.SDK_INT<33||ctx.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)==PackageManager.PERMISSION_GRANTED
        val cam=ctx.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        val profile=kind=="phone"||CameraWifi.get(ctx,kind)!=null
        val live=snap?.camLive==true
        val source=when(kind){"70mai"->"70mai";"mirror"->"Sinjet";else->"Điện thoại"}
        return listOf(
            Item("Quyền camera",if(cam)"Đã cấp" else "Thiếu quyền",if(cam)1 else 3),
            Item("Quyền Wi-Fi / GPS",if(loc&&nearby)"Đã cấp" else "Thiếu quyền",if(loc&&nearby)1 else 3),
            Item("Wi-Fi",if(wifi.isWifiEnabled)"Bật · $count mạng" else "Tắt",if(wifi.isWifiEnabled)1 else 2),
            Item("Internet",if(valid)"Đã xác thực" else "Chưa xác thực",if(valid)1 else 2),
            Item("Dual STA",if(dual(ctx))"Android hỗ trợ" else "Android báo giới hạn",if(dual(ctx))1 else 2),
            Item("Nguồn camera",source,1),
            Item("Cấu hình",if(profile)"Có cấu hình" else "Chưa ghép nối",if(profile)1 else 2),
            Item("Khung hình",if(live)"Đang nhận" else "Chờ camera",if(live)1 else 2),
            Item("AI Engine",if(snap!=null&&snap.hz>0)"${snap.hz} Hz · ${snap.backend}" else "Chờ / nghỉ",if(snap!=null&&snap.hz>0&&live)1 else 2),
            Item("3D Engine","Tạm ẩn",2)
        )
    }
    fun report(ctx:Context,kind:String,snap:Snap?)=items(ctx,kind,snap).joinToString("\n"){it.title+": "+it.detail}
}
