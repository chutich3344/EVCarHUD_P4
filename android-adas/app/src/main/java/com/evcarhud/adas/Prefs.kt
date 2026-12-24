package com.evcarhud.adas

import android.content.Context

/** Cai dat luu tren may. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("adas", Context.MODE_PRIVATE)
    /** SharedPreferences goc (BoxLink luu cong tac + ma ghep). */
    val raw get() = p

    var calibrated: Boolean
        get() = p.getBoolean("calib", false)
        set(v) = p.edit().putBoolean("calib", v).apply()
    /** Tu hieu chinh (mac dinh): goc cui/nghieng tu cam bien trong luc, goc lech trai/phai tu chuyen dong (mo hinh). */
    var autoCalib: Boolean
        get() = p.getBoolean("auto", true)
        set(v) = p.edit().putBoolean("auto", v).apply()
    /** Hieu chinh dang dung (rad). */
    var pitch: Float
        get() = p.getFloat("pitch", 0f)
        set(v) = p.edit().putFloat("pitch", v).apply()
    var yaw: Float
        get() = p.getFloat("yaw", 0f)
        set(v) = p.edit().putFloat("yaw", v).apply()
    var roll: Float
        get() = p.getFloat("roll", 0f)
        set(v) = p.edit().putFloat("roll", v).apply()
    /** Chieu cao camera so voi mat duong (m). */
    var hood: Float
        get() = p.getFloat("hood", 1f)
        set(v) = p.edit().putFloat("hood", v).apply()
    var camH: Float
        get() = p.getFloat("camh", 1.2f)
        set(v) = p.edit().putFloat("camh", v).apply()
    var accel: String
        get() = p.getString("accel", "npu") ?: "npu"
        set(v) = p.edit().putString("accel", v).apply()
    /** MAC HUD P4 ban day du da luu: CloudLog dung lam ma may khi gui log. */
    val hudMac: String get() = p.getString("mac", "") ?: ""
    var overHood: Boolean
        get() = p.getBoolean("overhood", true)
        set(v) = p.edit().putBoolean("overhood", v).apply()
    /** Nguon camera: "phone" hoac "mirror" (cam guong Wi-Fi). */
    var camSrc: String
        get() = p.getString("camsrc", "phone") ?: "phone"
        set(v) = p.edit().putString("camsrc", v).apply()
    /** Do phan giai cam Wi-Fi: false = 720p (mat, muot, do tre), true = 1080p (net hon, nong hon). */
    var camHd: Boolean
        get() = p.getBoolean("camhd", false)
        set(v) = p.edit().putBoolean("camhd", v).apply()
    /** 06/12 (thu, mac dinh tat): 70mai dung Mai70Cam (MediaCodec low-latency, FFmpeg du phong) thay MirrorCam de giam tre. */
    var mai70Fast: Boolean
        get() = p.getBoolean("mai70fast", false)
        set(v) = p.edit().putBoolean("mai70fast", v).apply()
    /** Lam net anh xem cam Wi-Fi (unsharp nhe tren preview, khong dung cho AI). */
    /** 12/12 (#38): ve hinh camera bang GPU (CamGL) thay doi mau tung diem bang CPU. Tat = cach cu. */
    var gpuPreview: Boolean
        get() = p.getBoolean("gpuprev", true)
        set(v) = p.edit().putBoolean("gpuprev", v).apply()
    var camSharpen: Boolean
        get() = p.getBoolean("camsharp", true)
        set(v) = p.edit().putBoolean("camsharp", v).apply()
    /** Can mau tu dong cam Wi-Fi: gian dai gia tri (limited->full) + tang bao hoa cho preview. */
    var camColor: Boolean
        get() = p.getBoolean("camcolor", true)
        set(v) = p.edit().putBoolean("camcolor", v).apply()
    var showDbg: Boolean
        get() = p.getBoolean("dbg", false)
        set(v) = p.edit().putBoolean("dbg", v).apply()
    /** Den giao thong + dem giay (quet khi xe cham/dung gan giao lo; AI openpilot nghi bot khi dung den do). */
    var tlight: Boolean
        get() = p.getBoolean("tlight", true)
        set(v) = p.edit().putBoolean("tlight", v).apply()
    var beep: Boolean
        get() = p.getBoolean("beep", true)
        set(v) = p.edit().putBoolean("beep", v).apply()
    /** Am luong tieng canh bao: 0 nho, 1 vua, 2 to. */
    var vol: Int
        get() = p.getInt("vol", 1)
        set(v) = p.edit().putInt("vol", v).apply()
    /** Canh bao lech lan (tat khi di pho dong). */
    var ldwOn: Boolean
        get() = p.getBoolean("ldw", true)
        set(v) = p.edit().putBoolean("ldw", v).apply()
    /** Do nhay canh bao xe truoc: 0 som, 1 vua, 2 muon. */
    var fcwSens: Int
        get() = p.getInt("fcw", 1)
        set(v) = p.edit().putInt("fcw", v).apply()
    /** Che do: 0 tiet kiem, 1 can bang, 2 toi da. */
    var perf: Int
        get() = p.getInt("perf", 1)
        set(v) = p.edit().putInt("perf", v).apply()
}