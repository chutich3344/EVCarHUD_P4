package com.evcarhud.adas

import android.content.Context

/** Cai dat luu tren may. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("adas", Context.MODE_PRIVATE)
    init { WazeNav.pick = navSrc }
    /** 05/12: SharedPreferences goc cho man xe Android Auto (car/CarLayout, nghe thay doi tu dien thoai remote). */
    val raw get() = p

    /** 05/12 Android Auto: nguon dan duong cho ban do (man phu tren xe + PiP): auto / lane / waze / gmaps. */
    var navSrc: String
        get() = p.getString("navSrc", "auto") ?: "auto"
        set(v) { p.edit().putString("navSrc", v).apply(); WazeNav.pick = v }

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
    var hudMac: String
        get() = p.getString("mac", "") ?: ""
        set(v) = p.edit().putString("mac", v).apply()
    var mapSrc: String
        get() = (p.getString("msrc", "google") ?: "google").let { if (it == "carto") "google" else it }
        set(v) = p.edit().putString("msrc", v).apply()
    var showMap: Boolean
        get() = p.getBoolean("map", true)
        set(v) = p.edit().putBoolean("map", v).apply()
    /** Ban do Google tu dong sang/toi theo gio mat troi (ngay = anh goc, dem = dao mau toi). Chi tac dung voi nguon Google. Mac dinh TAT. */
    var mapAuto: Boolean
        get() = p.getBoolean("mapauto", false)
        set(v) = p.edit().putBoolean("mapauto", v).apply()
    /** 07/12 (Issue #33): o ban do dung ban do 3D MapLibre (repo evcarhud-3d-map). Mac dinh BAT; loi tai thi tu ve 2D. */
    var map3d: Boolean
        get() = p.getBoolean("map3d", true)
        set(v) = p.edit().putBoolean("map3d", v).apply()
    /** Chia doi man hinh: trai = camera + ADAS, phai = ban do. Mac dinh TAT. */
    var splitScreen: Boolean
        get() = p.getBoolean("split", false)
        set(v) = p.edit().putBoolean("split", v).apply()
    /** Man canh lai 3D kieu Tesla: 0 tat, 1 toan man (camera thanh cua so goc), 2 thay cho ban do (nua phai khi chia doi). Mac dinh TAT. */
    var scene3d: Int
        get() = p.getInt("scene3d", 0)
        set(v) = p.edit().putInt("scene3d", v).apply()
    /** Lan bat gan nhat cua nut 3D (1 hoac 2) de nut tren man bat lai dung kieu. */
    var scene3dLast: Int
        get() = p.getInt("scene3dlast", 1)
        set(v) = p.edit().putInt("scene3dlast", v).apply()
    /** Goc nhin canh 3D: "chase" sau xe, "high" tren cao, "low" thap sat sau xe, "fsd" xeo 3/4 cao kieu Tesla FSD (23/11). */
    var scene3dView: String
        // 23/11 toi: khoa moi -> moi may vao thang goc V14 (fsd) 1 lan, sau do giu goc nguoi dung chon
        get() = p.getString("scene3dview_v14", null) ?: "fsd"
        set(v) = p.edit().putString("scene3dview_v14", v).apply()
    /** Mau xe minh trong canh 3D: file .glb da chep vao filesDir (rong = xe mac dinh), quay 180 do, son trang. */
    var egoGlb: String
        get() = p.getString("egoglb", "") ?: ""
        set(v) = p.edit().putString("egoglb", v).apply()
    /** Xe minh khi khong co file .glb: "vf7" (mac dinh, dang VinFast VF7 trang) | "basic" (xe co ban cu). */
    var egoKind: String
        get() = p.getString("egokind", "vf7") ?: "vf7"
        set(v) = p.edit().putString("egokind", v).apply()
    var egoFlip: Boolean
        get() = p.getBoolean("egoflip", false)
        set(v) = p.edit().putBoolean("egoflip", v).apply()
    /** 23/11 toi: cay + nha minh hoa trong canh 3D (khong co du lieu that -> mac dinh TAT, nguoi dung thay "gia"). */
    var scene3dDeco: Boolean
        get() = p.getBoolean("scene3ddeco", false)
        set(v) = p.edit().putBoolean("scene3ddeco", v).apply()
    /** 30/11: phu anh cam that len canh 3D (kieu Reality View). */
    var scene3dCamSkin: Boolean
        get() = p.getBoolean("scene3dskin", true)
        set(v) = p.edit().putBoolean("scene3dskin", v).apply()
    var egoWhite: Boolean
        get() = p.getBoolean("egowhite", false)
        set(v) = p.edit().putBoolean("egowhite", v).apply()
    /** Cong tac tat NHANH het cua so noi (PiP: ban do + o nhiet) de xem camera gon. Mac dinh TAT (van hien PiP). */
    var hidePip: Boolean
        get() = p.getBoolean("hidepip", false)
        set(v) = p.edit().putBoolean("hidepip", v).apply()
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
    /** Tu noi Wi-Fi cam (WifiNetworkSpecifier, mat khau 12345678): app tu nam + giu chat ket noi Wi-Fi
     *  cam de Android khong ngat (tranh rot ENONET). Lan dau Android hoi 1 lan. Mac dinh TAT. */
    var camAutoWifi: Boolean
        get() = p.getBoolean("camautowifi", false)
        set(v) = p.edit().putBoolean("camautowifi", v).apply()
    var showDbg: Boolean
        get() = p.getBoolean("dbg", false)
        set(v) = p.edit().putBoolean("dbg", v).apply()
    var signs: Boolean
        get() = p.getBoolean("signs", true)
        set(v) = p.edit().putBoolean("signs", v).apply()
    /** Den giao thong + dem giay (quet khi xe cham/dung gan giao lo; AI openpilot nghi bot khi dung den do). */
    var tlight: Boolean
        get() = p.getBoolean("tlight", true)
        set(v) = p.edit().putBoolean("tlight", v).apply()
    var beep: Boolean
        get() = p.getBoolean("beep", true)
        set(v) = p.edit().putBoolean("beep", v).apply()
    var showTemp: Boolean
        get() = p.getBoolean("temp", true)
        set(v) = p.edit().putBoolean("temp", v).apply()
    /** Goc dat cua so: 0 tren trai, 1 tren phai, 2 duoi trai, 3 duoi phai. */
    var tempCorner: Int
        get() = p.getInt("tc", 2)
        set(v) = p.edit().putInt("tc", v).apply()
    var mapCorner: Int
        get() = p.getInt("mc", 2)   // mac dinh goc duoi-trai (khop thiet ke 21/11); overlay.avoid() da tranh ve vach de len map
        set(v) = p.edit().putInt("mc", v).apply()
    /** Khoa HERE Routing v8 (platform.here.com), trong = dung OSRM. */
    var hereKey: String
        get() = p.getString("here", "") ?: ""
        set(v) = p.edit().putString("here", v.trim()).apply()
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
    /** Keu khi vuot toc do: -1 tat, 0 / 5 / 10 km/h qua bien. */
    var overKmh: Int
        get() = p.getInt("over", 5)
        set(v) = p.edit().putInt("over", v).apply()
    var camAlert: Boolean
        get() = p.getBoolean("camal", true)
        set(v) = p.edit().putBoolean("camal", v).apply()
    /** Toc do mac dinh theo luat (50/60) khi chua thay bien. */
    var defLimit: Boolean
        get() = p.getBoolean("deflim", true)
        set(v) = p.edit().putBoolean("deflim", v).apply()
    /** Dung bien toc do (bong bong) Waze/GOFA ma HUD chuyen sang. */
    var navLimit: Boolean
        get() = p.getBoolean("navlim", true)
        set(v) = p.edit().putBoolean("navlim", v).apply()
    /** Gui bien toc do doc tu camera len HUD (goi S1). */
    var hudSign: Boolean
        get() = p.getBoolean("hudsign", true)
        set(v) = p.edit().putBoolean("hudsign", v).apply()
    /** Che do: 0 tiet kiem, 1 can bang, 2 toi da. */
    var signSize: Int
        get() = p.getInt("signSize", 1)
        set(v) = p.edit().putInt("signSize", v).apply()
    var perf: Int
        get() = p.getInt("perf", 1)
        set(v) = p.edit().putInt("perf", v).apply()
    /** Chon duong khi dan duong PiP: "fast" nhanh nhat / "short" ngan nhat. */
    var routeMode: String
        get() = p.getString("rmode", "fast") ?: "fast"
        set(v) = p.edit().putString("rmode", v).apply()
}
