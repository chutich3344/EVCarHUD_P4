package com.evcarhud.adas

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.LinkProperties
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.ffmpeg.global.swscale
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.FrameGrabber
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * Cam guong Wi-Fi (app hang "rearview_wifi", Sinjet): API http://192.168.5.1:8000/app/...,
 * goi app/enterrecorder thi cam mo RTSP rtsp://192.168.5.1:554 (KHONG path).
 * 70mai: rtsp://192.168.0.1:554/livestream/12 sau khi dang ky client.cgi.
 *
 * 20/11: VLC KHONG giai ma noi luong cam nay tren chip may (Vout=0 ca giai ma phan cung lan phan mem,
 * du da co du lieu buf=45-100%). Chuyen sang **ffmpeg truc tiep (JavaCV FFmpegFrameGrabber)** — DUNG
 * engine app hang (media_kit = mpv/ffmpeg) chay UDP on dinh. ffmpeg giai ma -> BGR24 1280x720 ->
 * doi sang YUV (I420) -> cung duong onFrame(YuvFrame) nhu camera dien thoai.
 * Goc nhin: 3 clip 4K 17/11 khop f ~ 520 px o ngang 1280.
 */
class MirrorCam(
    private val ctx: Context,
    private val onFrame: (YuvFrame) -> Unit,
    private val onErr: (String) -> Unit,
    private val onSize: () -> Unit,
    private val log: (String) -> Unit = {},
    /** "mirror" = cam guong Sinjet (goi API :8000 truoc), "70mai" = cam 70mai (RTSP /livestream/12, 192.168.0.1). */
    private val kind: String = "mirror",
    /** true = 1080p (net hon, nong + tre hon), false = 720p (mat, muot, do tre). AI tu thu nho nen 720p khong giam do chinh xac. */
    private val hd: Boolean = false,
) : FrameSource {
    private val is70 = kind == "70mai"
    private val HOST = if (is70) "192.168.0.1" else "192.168.5.1"
    private val paths70 = listOf("/livestream/12", "/livestream/11", "/livestream/1", "/live")

    // Nguon cam 4K -> ffmpeg scale ve do phan giai chon: 1080p net / 720p mat + do tre + nhe giai ma.
    private val W = if (hd) 1920 else 1280
    private val H = if (hd) 1080 else 720

    @Volatile private var want = false
    @Volatile private var grabber: FFmpegFrameGrabber? = null
    private var worker: Thread? = null
    private var retry = 0
    private var failed70 = 0
    private var ptsBase = Long.MIN_VALUE
    private var ptsLast = Long.MIN_VALUE
    private var ptsWall = 0L
    private var ptsAdvanceAt = 0L
    private var ptsDriftMs = 0L
    @Volatile private var frames = 0
    @Volatile private var gotFrame = false
    @Volatile private var lastFrameAt = 0L      // lan cuoi grabImage ra khung (watchdog đứng hình)
    // 70mai: nho luong (udp/path) da ra khung de uu tien, khoi do lai tu dau moi lan noi lai
    @Volatile private var goodUdp: Boolean? = null
    @Volatile private var goodPath = -1
    private var goodFail = 0
    private var curUdp = false
    private var curPath = 0
    private var watch: Thread? = null
    private var frAt = 0L
    // 70mai: da register thanh cong chua. true -> noi lai luong KHONG register nua (khoi keu "ting"), chi kiem mang.
    @Volatile private var registered70 = false
    // Thong ke VOT khung (cam guong giam tre): tong so khung da vot + so chu ky, log trung binh moi ~3s.
    private var drainSum = 0
    private var drainCyc = 0
    private var drainLogAt = 0L

    // 2 bo dem I420 luan phien (buffer chi can hop le trong luc goi onFrame dong bo)
    // Three reusable buffers: producer, pending latest, consumer. Never overwrite a consumer-owned frame.
    private data class Pending(val buffer: ByteBuffer, val at: Long)
    private val frameLock = Object()
    private val free = java.util.ArrayDeque<ByteBuffer>().apply {
        repeat(3) { add(ByteBuffer.allocateDirect(W*H*3/2)) }
    }
    private var pending: Pending? = null
    private var consumer: Thread? = null
    private val decodedCount = java.util.concurrent.atomic.AtomicLong()
    private val deliveredCount = java.util.concurrent.atomic.AtomicLong()
    private val droppedCount = java.util.concurrent.atomic.AtomicLong()
    private val queueSum = java.util.concurrent.atomic.AtomicLong()
    private val workSum = java.util.concurrent.atomic.AtomicLong()
    private val grabSum = java.util.concurrent.atomic.AtomicLong()
    private var metricAt=0L
    private fun clearPending() = synchronized(frameLock) {
        pending?.let { free.addLast(it.buffer) }; pending=null; frameLock.notifyAll()
    }
    private fun consumeLoop() {
        while(want) {
            val item=synchronized(frameLock) {
                while(want && pending==null) {
                    try { frameLock.wait(500) } catch(_:InterruptedException) {}
                }
                if(!want) null else pending.also { pending=null }
            } ?: continue
            try {
                val at=SystemClock.elapsedRealtime()
                if(want && camNet!=null && at-item.at<=250) {
                    val fr=YuvFrame(W,H,item.at*1_000_000L,arrayOf(
                        YuvFrame.Plane(sliced(item.buffer,0,W*H),W,1),
                        YuvFrame.Plane(sliced(item.buffer,W*H,W*H/4),W/2,1),
                        YuvFrame.Plane(sliced(item.buffer,W*H+W*H/4,W*H/4),W/2,1)
                    )) {}
                    queueSum.addAndGet(at-item.at)
                    try { onFrame(fr) } catch(e:Throwable){Log.w(TAG,"onFrame",e)}
                    workSum.addAndGet(SystemClock.elapsedRealtime()-at)
                    deliveredCount.incrementAndGet()
                } else droppedCount.incrementAndGet()
            } finally { synchronized(frameLock) { free.addLast(item.buffer) } }
        }
    }
    private fun metric(now:Long) {
        if(metricAt==0L) { metricAt=now; return }
        val span=now-metricAt
        if(span<5000)return
        metricAt=now
        val d=decodedCount.getAndSet(0);val n=deliveredCount.getAndSet(0)
        val drop=droppedCount.getAndSet(0);val q=queueSum.getAndSet(0);val w=workSum.getAndSet(0);val g=grabSum.getAndSet(0)
        // 06/12 (Issue #27) do tre that 70mai: RTCP SR cho gio tuyet doi cua khung (start_time_realtime, us epoch).
        // tre ~= gio DT - (rt + ts - st). Gio cam co the lech gio DT (lech co dinh) -> so sanh giua cac ban/cau hinh.
        if (is70) try {
            val oc = grabber?.formatContext
            if (oc != null && ptsLast != Long.MIN_VALUE) {
                val rt = oc.start_time_realtime(); val st = oc.start_time()
                if (rt > 0) log("TRE70 ~${(System.currentTimeMillis() * 1000L - (rt + ptsLast - (if (st > 0) st else 0L))) / 1000}ms rt=$rt st=$st ts=$ptsLast")
                else log("TRE70 chua co RTCP (rt=$rt)")
            }
        } catch (_: Throwable) {}
        log("RT154 decode=${d*1000/span}fps dispatch=${n*1000/span}fps drop=$drop queueAvg=${q/maxOf(1L,n)}ms dispatchAvg=${w/maxOf(1L,n)}ms grabAvg=${g/maxOf(1L,d)}ms ptsDrift=${ptsDriftMs}ms")
    }

    override val size: Size get() = Size(W, H)
    // 70mai: ong kinh mat ca goc rong -> tieu cu equidistant (f = 1262 px o ngang 2880 = 0.438*W,
    //   kiem bang openpilot tren clip 70mai that: pose/cu ly ve dung). Cam guong: pinhole ~520 px o 1280.
    override val focalPx: Double get() = (if (is70) 561.0 else 520.0) * W / 1280.0
    override val fisheye: Boolean get() = is70
    override val focalSrc = if (is70) "cam 70mai mắt cá" else "cam gương Wi-Fi"
    override val flip = false
    override val isOpen get() = want
    @Volatile var status = "chưa mở"

    private fun traceStr(udp: Boolean) = "FFMPEG[${if (udp) "UDP" else "TCP"} khung=$frames ${W}x$H]"

    // Cam Wi-Fi KHONG co internet -> he dieu hanh de luong mac dinh ra 5G, socket native cua ffmpeg
    // khong ra duoc cam (-101 ENETUNREACH) du da bindProcessToNetwork. Phai XIN rieng mang Wi-Fi
    // KHONG yeu cau NET_CAPABILITY_INTERNET (requestNetwork), cho onAvailable, roi bam ca tien trinh
    // vao mang do va GIU callback (buong callback = mat mang). Bam lai ngay truoc khi mo ffmpeg.
    private val cm get() = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    @Volatile private var camNet: Network? = null
    @Volatile private var bound = false
    @Volatile private var netCb: ConnectivityManager.NetworkCallback? = null

    private val netLock = Object()
    private val profile = CameraWifi.get(ctx, kind)
    private val hiddenMode = CameraWifi.hidden(ctx, kind) && profile != null && Build.VERSION.SDK_INT >= 29
    @Volatile private var denied = false
    @Volatile private var retryNetAt=0L
    private var failureReported=false
    @Volatile private var retired=false
    private var profileSaved=false
    private fun correctNet(n: Network): Boolean {
        val ip = myIp(n) ?: return false
        return ip.substringBeforeLast('.') == HOST.substringBeforeLast('.') && ip != HOST
    }
    private fun acceptNet(n: Network) {
        if (!want || !correctNet(n)) return
        synchronized(netLock) {
            if (!want || camNet == n) return
            camNet = n; registered70 = false; failureReported=false
            log("Camera network OK ip=${myIp(n)} hidden=$hiddenMode")
            netLock.notifyAll()
        }
    }

    /** Xin mang Wi-Fi cam (khong internet), cho co mang <=timeoutMs, bam tien trinh. Tra Network hoac null.
     *  Dung Wi-Fi may DANG NOI san (user tu chon Wi-Fi cam), requestNetwork thuong cho CA 2 cam.
     *  KHONG dung WifiNetworkSpecifier: mang specifier (local-only) KHONG dinh tuyen duoc socket native cua
     *  ffmpeg qua bindProcessToNetwork -> ca register HTTP lan RTSP deu ENONET (-64) (da thu 0.1.105, teo han).
     *  Chong nhay mang = viec nguoi dung (quen Wi-Fi nha / tat tu doi mang) — app chi lo khong dap nham router. */
    private fun acquireCamNet(timeoutMs: Long): Network? {
        camNet?.let { if(correctNet(it)) return it else camNet=null }
        if (denied) { if (SystemClock.elapsedRealtime()<retryNetAt) return null; denied=false }
        if (netCb == null) {
            val b = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (hiddenMode && Build.VERSION.SDK_INT >= 29) {
                val p = profile ?: return null
                try {
                    b.setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(p.ssid).setWpa2Passphrase(p.password).build())
                } catch (_: Exception) {
                    denied = true; CameraWifi.failure = kind
                    onErr("Cấu hình Wi-Fi không hợp lệ"); return null
                }
            }
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) { if (netCb === this) acceptNet(n) }
                override fun onLinkPropertiesChanged(n: Network, lp: LinkProperties) {
                    if (netCb !== this) return
                    if (correctNet(n)) acceptNet(n)
                    else synchronized(netLock) { if(camNet == n) { camNet=null; registered70=false } }
                }
                override fun onLost(n: Network) {
                    if (netCb !== this) return
                    synchronized(netLock) {
                        if (camNet == n) { camNet = null; registered70 = false; log("Camera network lost"); if(is70) { netCb=null; try { cm.unregisterNetworkCallback(this) } catch (_: Exception) {} } }
                        netLock.notifyAll()
                    }
                }
                override fun onUnavailable() {
                    synchronized(netLock) {
                        if(netCb !== this) return
                        netCb = null; camNet = null; denied = hiddenMode; retryNetAt=SystemClock.elapsedRealtime()+(if(is70) 10000L else 30000L)
                        if(hiddenMode && !failureReported) { failureReported=true; CameraWifi.failure = kind }
                        netLock.notifyAll()
                    }
                    log("Camera Wi-Fi unavailable (password, range or system approval)")
                }
            }
            try {
                netCb = cb
                if(hiddenMode) cm.requestNetwork(b.build(), cb, 25000)
                else cm.registerNetworkCallback(b.build(), cb)
                if(!hiddenMode) cm.allNetworks.firstOrNull { correctNet(it) &&
                    cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true }?.let { acceptNet(it) }
            } catch (_: Exception) {
                netCb = null; denied = hiddenMode; retryNetAt=SystemClock.elapsedRealtime()+(if(is70) 10000L else 30000L)
                if(hiddenMode && !failureReported) { failureReported=true; CameraWifi.failure = kind }
                log("Camera Wi-Fi request failed"); return null
            }
        }
        synchronized(netLock) {
            val end = SystemClock.elapsedRealtime() + timeoutMs
            while (want && !denied && camNet == null && netCb!=null && SystemClock.elapsedRealtime() < end) {
                try { netLock.wait(end - SystemClock.elapsedRealtime()) } catch (_: InterruptedException) { break }
            }
        }
        return camNet
    }

    /** Bam lai tien trinh vao mang cam (goi ngay truoc khi mo ffmpeg). */
    private fun rebind(net: Network): Boolean {
        synchronized(bindLock) {
            if (!want || camNet != net || !correctNet(net)) return false
            return try {
                val ok = cm.bindProcessToNetwork(net)
                if(ok) { bound = true; bindOwner = this }
                ok
            } catch (_: Exception) { false }
        }
    }

    private fun releaseCamNet() {
        netCb?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        netCb = null
        synchronized(bindLock) {
            if (bindOwner === this) {
                try { cm.bindProcessToNetwork(null) } catch (_: Exception) {}
                bindOwner = null
            }
        }
        bound = false; camNet = null
    }

    private fun api(net: Network, q: String): String = try {
        val c = net.openConnection(URL("http://$HOST:8000/app/$q")) as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = 3000
        val code = c.responseCode
        val b = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText().replace(Regex("\\s+"), " ").take(220) } ?: ""
        c.disconnect(); "$code $b"
    } catch (e: Exception) { "lỗi ${e.javaClass.simpleName} ${e.message?.take(80) ?: ""}" }

    private fun hisnet(net: Network, q: String): String = try {
        val c = net.openConnection(URL("http://$HOST/cgi-bin/hisnet/$q")) as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = 3000
        val code = c.responseCode
        val b = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText().replace('\n', ' ').take(160) } ?: ""
        c.disconnect(); "$code $b"
    } catch (e: Exception) { "lỗi ${e.javaClass.simpleName} ${e.message?.take(80) ?: ""}" }

    /** Ghi SSID/BSSID/RSSI cua mang dang bam -> phan biet cam TU NHA LAI IP MOI (cung AP, cung BSSID) vs
     *  may NHAY sang AP KHAC (Wi-Fi nha, khac BSSID). Can quyen vi tri (app da co cho GPS). */
    private fun wifiInfo(net: Network): String = try {
        val caps = cm.getNetworkCapabilities(net)
        val wi = caps?.transportInfo as? android.net.wifi.WifiInfo
        if (wi != null) "SSID=${wi.ssid} BSSID=${wi.bssid} RSSI=${wi.rssi}dBm" else "wifi?"
    } catch (e: Exception) { "wifi lỗi ${e.javaClass.simpleName}" }

    private fun myIp(net: Network): String? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.getLinkProperties(net)?.linkAddresses?.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress
    }

    // Dashcam cam guong co 2 mat: switchcam(0/1) chon mat SAU / mat TRUOC. Mac dinh cam phat mat SAU;
    // ADAS can mat TRUOC (nhin duong). Doc gia tri hien tai (= cam sau), dao sang gia tri con lai =
    // cam truoc, giu co dinh moi vong (khong doc-dao lai keo lat nguoc). Mac dinh doan 1 neu doc loi.
    @Volatile private var frontVal: String? = null
    @Volatile private var camLogged = false
    private fun selectFrontCam(net: Network) {
        if (frontVal == null) {
            val cur = api(net, "getparamvalue?param=switchcam")       // "<code> <body>"
            val body = cur.substringAfter(' ', cur)
            val after = if (body.contains("switchcam")) body.substringAfter("switchcam") else body
            val rear = after.firstOrNull { it == '0' || it == '1' }?.toString()
            frontVal = when (rear) { "0" -> "1"; "1" -> "0"; else -> "1" }
            log("switchcam đọc='$cur' → cam trước=$frontVal")
        }
        val r = api(net, "setparamvalue?param=switchcam&value=$frontVal")
        if (!camLogged) { camLogged = true; log("đặt cam trước ($frontVal): $r") }
    }

    private var keep: Thread? = null
    private fun startKeep(net: Network) {
        if (keep?.isAlive == true) return
        keep = Thread {
            var n = 0
            while (want) {
                val current = camNet
                if(current == null || !correctNet(current)) { sleep(500); continue }
                // 70mai: luong NGUNG day hinh ~6s sau khi mo = PHIEN LIVE het han vi thieu HEARTBEAT (app goc gui
                // lenh giu phien lien tuc khi xem live). getdeviceattr (0.1.108) KHONG giu duoc. => gui LAI register
                // (lenh DUY NHAT dong toi luong live) 3s/lan de LAM TUOI phien. Register lai tu CUNG mot IP = lam tuoi
                // nguoi xem san co, thuong KHONG keu "ting" moi (ting = nguoi xem MOI). Ghi 4 dap an dau de doi chieu.
                val r = if (is70) hisnet(current, "client.cgi?&-operation=register&-ip=${myIp(current)}")
                        else api(current, "getparamvalue?param=rec")
                if (n++ < 4) log("${if (is70) "70mai làm tươi phiên" else "cam gương giữ phiên"}: $r")
                try { Thread.sleep(if (is70) 3000 else 1500) } catch (_: InterruptedException) { break }
            }
        }.apply { isDaemon = true; start() }
    }

    override fun open() {
        if(retired) return
        if (worker?.isAlive == true) return
        want = true
        if(consumer?.isAlive==true) { want=false; return }
        consumer = Thread { consumeLoop() }.apply { isDaemon=true; name="mirror-latest"; start() }
        worker = Thread { runLoop() }.apply { isDaemon = true; name = "mirror-ffmpeg"; start() }
        watch = Thread { watchLoop() }.apply { isDaemon = true; name = "mirror-watch"; start() }
    }

    /** Canh luong đứng hình: cam gương hay treo (mat goi I-frame, UDP ngăt) nhung khong bao loi ->
     *  grabImage ket treo mai. Neu >4s khong co khung moi (da tung co khung) thi stop grabber de
     *  pha ket, vong lap bat loi -> noi lai luong. */
    private fun watchLoop() {
        // 70mai day khung theo tung DOT (UDP, co khe vai giay) -> cho rong 5s moi coi la treo that, tranh
        // noi lai lien tuc (moi lan noi lai den man ~2s, giat hon la cho dot ke tiep). Cam guong giu 4s nhu cu.
        val froze = if (is70) 5000L else 4000L
        while (want) {
            sleep(800)
            val last = lastFrameAt
            if (gotFrame && last > 0 && SystemClock.elapsedRealtime() - last > froze) {
                log("đứng hình >${froze / 1000.0}s → mở lại luồng")
                lastFrameAt = SystemClock.elapsedRealtime()      // tranh goi stop lien tuc
                try { grabber?.stop() } catch (_: Exception) {}   // pha grabImage dang ket
            }
        }
    }

    private fun runLoop() {
        avutil.av_log_set_level(avutil.AV_LOG_ERROR)
        while (want) {
            gotFrame = false
            lastFrameAt = 0L            // reset watchdog khi bat dau 1 lan noi: tranh watchLoop goi stop() luc dang mo lai
            val net = acquireCamNet(6000)
            if (net == null) {
                status = "chưa nối Wi-Fi cam"
                onErr(if (is70) "Chưa nối Wi-Fi cam 70mai (70mai_…)" else "Chưa nối Wi-Fi cam gương (mirror_wifi…)")
                sleep(2000); retry++; continue
            }
            if (!want) break    // da bi close() (doi nguon cam) -> dung ngay, DUNG goi API cam nua (tranh giành mang)
            // cam guong chi 1 phien RTSP -> reset phien (exit roi enter) de lan nao cung co du lieu
            val info = if (is70) {
                // "TING" = moi lan client.cgi register, 70mai keu. Luong hay dung ~11s roi noi lai -> moi lan noi
                // register lai = ting lien tuc. => CHI register 1 LAN (lan dau / sau khi mat hinh han). Lan noi lai
                // (da tung ra hinh) chi KIEM MANG bang getdeviceattr.cgi (thu dong, KHONG keu ting) roi mo lai RTSP.
                if (registered70) {
                    hisnet(net, "getdeviceattr.cgi")            // kiem con dung AP 70mai (200 = ok, 404 = sai mang)
                } else {
                    if (retry == 0) log("70mai device check: " + hisnet(net, "getdeviceattr.cgi").substringBefore(" "))
                    val r = hisnet(net, "client.cgi?&-operation=register&-ip=${myIp(net)}")
                    if (r.startsWith("200")) registered70 = true
                    r
                }
            } else {
                api(net, "exitrecorder"); sleep(400)
                selectFrontCam(net)                 // dashcam 2 mat: chon cam TRUOC (mat duong)
                api(net, "enterrecorder")
            }
            // 70mai: neu register KHONG thanh cong = may dang o NHAM mang (Wi-Fi nha trả 404/HTML) HOAC khong
            // dinh tuyen (ENONET/ENETUNREACH/UnknownHost). Dung mo ffmpeg (chi toi -64/-111 lap vo tan). Nha
            // mang (de he dieu hanh chon lai), backoff, cho may ve dung AP 70mai (nguoi dung co the can chon lai Wi-Fi).
            val bad70 = !info.startsWith("200") || info.startsWith("404") || info.contains("<?xml") || info.contains("<html") ||
                info.contains("<!DOCTYPE") || info.contains("ENONET") || info.contains("ENETUNREACH") ||
                info.contains("UnknownHost") || info.contains("ECONNREFUSED")
            if (is70 && bad70) {
                log("70mai: sai mạng (kiểm=$info) → chờ về AP 70mai")
                onErr("Camera chưa lên hình (hãy nối lại Wi-Fi 70mai)")
                registered70 = false        // mat mang = phien cu chet, lan sau phai register lai
                if (!hiddenMode) releaseCamNet()
                retry++
                sleep(minOf(6000L, 2000L * retry))
                continue
            }
            startKeep(net)
            log("${if (is70) "70mai" else "cam gương"} mở: $info")

            // REALTIME: dung UDP (bo goi cu -> tre co dinh thap, giong app hang). TCP khong mat goi nhung
            // neu giai ma khong kip thi don lai -> tre tang dan toi vai PHUT, va 70mai TCP chay ~6s roi
            // DUNG HAN (log 22/11: lap mo-treo moi 16s). 70mai CHI chay UDP /livestream/12 that su (da xac
            // nhan chay muot 7 phut o 0.1.95). => 70mai ep UDP + /12 luon; cam guong uu tien UDP (2/3 lan),
            // thinh thoang thu TCP phong UDP bi chan.
            val tv = if (is70) testVariant70 else 0
            val udp = if (is70) tv != 2 else (retry % 3 != 2)
            val pathIdx = if (tv == 3) 1 else 0 // Keep proven /12; fallback uses original buffer, not unverified stream.
            val low70 = is70 && (tv == 1 || failed70 % 2 == 0)
            if(is70) log("RT157 profile=${if(low70) "low" else "compat"} failures=$failed70")
            curUdp = udp; curPath = pathIdx
            if (!want) break    // doi nguon cam giua chung -> khong mo ffmpeg nua
            val url = "rtsp://$HOST:554" + (if (is70) paths70[pathIdx] else "")
            status = "mở ffmpeg ${if (udp) "UDP" else "TCP"} $url"
            log(status); onErr("Cam: " + traceStr(udp))

            var g: FFmpegFrameGrabber? = null
            try {
                if (!rebind(net)) throw IllegalStateException("Camera network bind failed")
                g = FFmpegFrameGrabber(url).apply {
                    format = "rtsp"
                    setOption("rtsp_transport", if (udp) "udp" else "tcp")
                    // KHONG set rtsp_flags="" (rong) -> avformat_open_input tra -22 EINVAL. Chi set khi co gia tri.
                    setOption("timeout", "4000000")       // timeout socket (us) cho rtsp (ffmpeg 6)
                    setOption("buffer_size", if(low70) "262144" else "1048576")
                    setOption("fflags", "nobuffer")       // khong don khung -> khong tre dan (realtime)
                    setOption("flags", "low_delay")
                    // Load NHANH (ca 2 cam): khong cho phan tich lau truoc khi ra khung dau (mac dinh ~5s -> ~10s load).
                    setOption("probesize", "500000")      // ~500KB (mac dinh 5MB)
                    setOption("analyzeduration", "500000") // toi da 0.5s (mac dinh ~5s)
                    // Cau hinh streaming ON DINH cho CA 2 cam (nhu ban cam guong chay muot truoc day). KHONG
                    // ep giam tre ganh (max_delay=0/reorder=0/rtbufsize nho): no lam luong UDP RUNG/RƠT ca 2 cam.
                    // Cam guong tre ~2s thi chap nhan (user: "tre thi khac phuc sau", uu tien on dinh).
                    setOption("max_delay", if(low70) "50000" else "100000")
                    if(low70) setOption("reorder_queue_size", "16")      // 0.1s
                    // 06/12 (Issue #27): giai ma H.264 mac dinh chia luong theo KHUNG (frame threads) -> giu lai (so luong - 1)
                    // khung truoc khi tra ra (~8 khung = ~0,27 s o 30 khung/s). 70mai: chi chia luong theo lat (slice) + low_delay.
                    if (is70) { setVideoOption("thread_type", "slice"); setVideoOption("flags", "low_delay") }
                    // 11/12 DoTre bien the 1 = gan cau hinh ijkplayer app 70mai: khong dem/khong sap lai goi, do nhanh
                    if (tv == 1) { setOption("max_delay", "0"); setOption("reorder_queue_size", "0"); setOption("buffer_size", "131072")
                        setOption("probesize", "32768"); setOption("analyzeduration", "100000"); setOption("fflags", "nobuffer+discardcorrupt") }
                    imageMode = FrameGrabber.ImageMode.COLOR
                    // Lay thang YUV420P (I420) tu ffmpeg -> KHONG phai doi mau BGR->YUV tung diem tren Kotlin
                    // (vong lap 2M diem/khung = nang, tre + nong). Chi can chep khoi -> nhanh hon nhieu.
                    pixelFormat = avutil.AV_PIX_FMT_YUV420P
                    imageWidth = W                        // ffmpeg tu scale ve 1920x1080 (nguon co the 4K)
                    imageHeight = H
                    imageScalingFlags = swscale.SWS_BILINEAR   // co anh net hon mac dinh (bilinear)
                }
                g.start()
                synchronized(bindLock) { if(bindOwner === this) { cm.bindProcessToNetwork(null); bindOwner=null; bound=false } }
                grabber = g
                // 06/12 (Issue #27, Kevin do xe do: 70mai tre ~3 s co dinh): goi don trong bo dem UDP luc mo (~1 MB = ~3 s
                // luong 720p) -> giai ma vua bang nhip nguon thi khong bao gio duoi kip. Bo goi doc ra NGAY (<10 ms) toi khi
                // phai cho mang (= da toi hien tai), toi da 2,5 s. Log so goi bo de biet tre co nam o bo dem hay khong.
                if (is70) try {
                    val f0 = SystemClock.elapsedRealtime(); var skipped = 0
                    while (want && SystemClock.elapsedRealtime() - f0 < 2500) {
                        val r0 = SystemClock.elapsedRealtime()
                        g.grabPacket() ?: break
                        skipped++
                        if (SystemClock.elapsedRealtime() - r0 >= 10) break
                    }
                    log("70mai bỏ $skipped gói tồn đọng lúc mở (${SystemClock.elapsedRealtime() - f0}ms)")
                } catch (e: Exception) { log("70mai bỏ gói lỗi ${e.message?.take(60)}") }
                log("ffmpeg mở luồng OK ${g.imageWidth}x${g.imageHeight} codec=${try { g.videoCodecName } catch (_: Exception) { "?" }} fps=${try { "%.0f".format(g.frameRate) } catch (_: Exception) { "?" }}")
                gotFrame = false
                lastFrameAt = 0L
                clearPending()
                ptsBase=Long.MIN_VALUE; ptsLast=Long.MIN_VALUE; ptsWall=0L; ptsAdvanceAt=0L; ptsDriftMs=0L
                metricAt=0L
                decodedCount.set(0);deliveredCount.set(0);droppedCount.set(0);queueSum.set(0);workSum.set(0);grabSum.set(0)
                var excN = 0                                  // so lan grabImage NEM LOI lien tiep (grabber da bi stop)
                val startAt = SystemClock.elapsedRealtime()
                while (want && camNet == net && correctNet(net)) {
                    val grabAt=SystemClock.elapsedRealtime()
                    var grabEx = false
                    val f: Frame? = try { g.grabImage() } catch (e: Exception) { grabEx = true; if (excN < 2) log("grab lỗi ${e.message?.take(80)}"); null }
                    if (f == null) {
                        // 70mai: neu mo luong duoc ma 5 s khong co khung thi chuyen luong khac cho nhanh (dò /12→/11→/1→/live)
                        if (!gotFrame && SystemClock.elapsedRealtime() - startAt > (if (is70) 5_000L else 12_000L)) {
                            log("không có khung ${if (is70) 5 else 12} s (${if (udp) "UDP" else "TCP"} $url)")
                            if (is70 && goodPath >= 0 && ++goodFail >= 2) { goodPath = -1; goodFail = 0; log("bỏ nhớ luồng, dò lại từ đầu") }
                            break
                        }
                        if (grabEx) {
                            // grabImage NEM LOI = grabber da bi watchLoop stop() de pha treo -> noi lai (backoff nhanh vi gotFrame=true).
                            excN++
                            if (gotFrame && excN >= 8) { log("luồng dừng (grabber stop) → nối lại"); break }
                            sleep(5)
                        } else {
                            // null KHONG loi = khe UDP tam thoi (70mai day khung theo tung dot). ĐUNG noi lai voi —
                            // cu cho dot ke tiep. Chi khi dung hinh THAT (watchLoop qua nguong froze) moi stop -> loi -> noi lai.
                            excN = 0
                            sleep(15)
                        }
                        continue
                    }
                    excN = 0
                    val now=SystemClock.elapsedRealtime()
                    val pts=f.timestamp
                    // Relative PTS drift is NOT absolute camera latency. Repeated timestamps or
                    // multi-second read gaps must not refresh the watchdog indefinitely.
                    if(pts>0L) {
                        if(ptsBase==Long.MIN_VALUE || pts<ptsLast-1_000_000L) {
                            ptsBase=pts; ptsWall=now; ptsLast=Long.MIN_VALUE
                        }
                        if(pts!=ptsLast) { ptsAdvanceAt=now; ptsLast=pts }
                        ptsDriftMs=(now-ptsWall)-(pts-ptsBase)/1000L
                    }
                    if(is70 && gotFrame && ((now-grabAt>=3000L) || (ptsAdvanceAt>0L && now-ptsAdvanceAt>2500L))) {
                        log("RT157 stalled read=${now-grabAt}ms ptsIdle=${now-ptsAdvanceAt}ms -> reopen")
                        clearPending(); break
                    }
                    decodedCount.incrementAndGet()
                    grabSum.addAndGet(now-grabAt)
                    deliver(f)
                    metric(now)
                    if (gotFrame && hiddenMode && profile != null && !profileSaved) { profileSaved=CameraWifi.verified(ctx,kind,profile); log("Camera profile verified frame; saved=$profileSaved") }        // cur luon non-null (f non-null + vot chi gan khung that), guard cho chac
                }
            } catch (e: Throwable) {
                status = "lỗi ffmpeg ${if (udp) "UDP" else "TCP"}"
                log("ffmpeg lỗi: ${e.javaClass.simpleName} ${e.message?.take(100)}")
                onErr("Cam ${if (udp) "UDP" else "TCP"}: ffmpeg lỗi · ${e.message?.take(60)}")
            } finally {
                clearPending()
                synchronized(bindLock) { if(bindOwner === this) { try { cm.bindProcessToNetwork(null) } catch (_: Exception) {}; bindOwner=null; bound=false } }
                grabber = null
                try { g?.stop() } catch (_: Exception) {}
                try { g?.release() } catch (_: Exception) {}
            }
            if (want) {
                retry++
                // 70mai: lan mo vua roi KHONG ra khung nao = phien co the chet han -> register lai lan sau (chap nhan
                // 1 "ting" de hoi phuc). Co ra khung (chi giat/treo) -> GIU registered70 -> noi lai KHONG register (im).
                if (is70) { failed70++; if(!gotFrame || camNet!=net) registered70 = false }
                // Luong vua roi DA tung ra khung (chi giat/treo) -> noi lai NHANH cho muot, nhat la 70mai
                // (da nho goodPath nen mo thang luong cu). Chua bao gio ra khung -> giai do dan tranh dap cam.
                val quick = gotFrame
                sleep(if (quick) (if (is70) 500L else 900L) else minOf(8000L, 1500L * retry))
            }
        }
        keep?.interrupt(); keep = null
        if (!is70) camNet?.let { n -> try { api(n, "exitrecorder") } catch (_: Exception) {} }
        releaseCamNet()
        status = "đã tắt"
    }

    /** ffmpeg xuat YUV420P. Tuy build JavaCV: Y/U/V co the o 3 BUFFER RIENG (image[0],[1],[2])
     *  HOAC LIEN KHOI trong 1 buffer image[0] (limit co the bi dat = W*H). Xu ly ca 2 kieu de
     *  khong vut khung (loi 0.1.88: ep 3 buffer, image[1]/[2] null -> deliver thoat som -> den man).
     *  Chep tung mat phang sang bo dem (stride chuan W) -> YuvFrame -> onFrame. Khong doi mau tung diem. */
    private fun deliver(f: Frame) {
        val img = f.image ?: return
        val yb = (img.getOrNull(0) as? ByteBuffer) ?: return
        if (f.imageWidth != W || f.imageHeight != H) return
        val yStride = f.imageStride                      // stride plane Y (>= W do can le)
        val cStride = yStride / 2                         // YUV420P: stride U/V = 1/2 plane Y
        val cw = W / 2; val ch = H / 2
        val buf = synchronized(frameLock) {
            if(free.isEmpty()) { pending?.let { free.addLast(it.buffer);pending=null;droppedCount.incrementAndGet() } }
            free.pollFirst()
        } ?: return
        buf.clear()
        val uStart = W * H
        val vStart = W * H + W * H / 4
        val ub = img.getOrNull(1) as? ByteBuffer
        val vb = img.getOrNull(2) as? ByteBuffer
        if (!layoutLogged) {
            layoutLogged = true
            log("YUV layout: planes=${img.size} y.lim=${yb.limit()} y.cap=${yb.capacity()} stride=$yStride" +
                (if (ub != null) " u.lim=${ub.limit()} u.cap=${ub.capacity()}" else " u=null") +
                (if (vb != null) " v.lim=${vb.limit()}" else " v=null"))
        }
        if (ub != null && vb != null) {                  // 3 buffer rieng
            copyPlane(yb, 0, yStride, buf, 0, W, W, H)
            copyPlane(ub, 0, cStride, buf, uStart, cw, cw, ch)
            copyPlane(vb, 0, cStride, buf, vStart, cw, cw, ch)
        } else {                                         // lien khoi trong image[0]: doc theo capacity
            val src = yb.duplicate(); src.position(0); src.limit(yb.capacity())
            val uOff = yStride * H                        // U bat dau sau plane Y
            val vOff = uOff + cStride * ch                // V sau plane U
            copyPlane(src, 0, yStride, buf, 0, W, W, H)
            copyPlane(src, uOff, cStride, buf, uStart, cw, cw, ch)
            copyPlane(src, vOff, cStride, buf, vStart, cw, cw, ch)
        }
        frames++; gotFrame = true; lastFrameAt=SystemClock.elapsedRealtime()
        if (is70 && goodPath < 0) { goodPath = curPath; goodUdp = curUdp; goodFail = 0; log("nhớ luồng chạy được: ${if (curUdp) "UDP" else "TCP"} ${paths70[curPath]}") }
        if (!gotFrameLogged) { gotFrameLogged = true; log("khung hình đầu tiên ${W}x$H"); onErr("") }
        val now = SystemClock.elapsedRealtime()
        if (now - frAt > 10_000) { log("nhận $frames khung/10 s"); frames = 0; frAt = now }

        synchronized(frameLock) {
            if(!want || camNet==null) { free.addLast(buf); return }
            pending?.let { free.addLast(it.buffer); droppedCount.incrementAndGet() }
            pending=Pending(buf,now)
            frameLock.notifyAll()
        }
    }

    private fun sliced(buf: ByteBuffer, start: Int, len: Int): ByteBuffer {
        val d = buf.duplicate(); d.position(start); d.limit(start + len); return d.slice()
    }

    /** Chep 1 mat phang: tu src (base, srcStride) sang dst (dstStart, dstStride=rowW) rong rowW cao rows.
     *  Chong tran: neu stride nguon la ma le khac du doan thi chep tung hang va bo qua hang vuot gioi han. */
    private fun copyPlane(src: ByteBuffer, base: Int, srcStride: Int, dst: ByteBuffer, dstStart: Int, rowW: Int, dstStride: Int, rows: Int) {
        val cap = src.capacity()
        if (srcStride == dstStride && base + srcStride * rows <= cap) {   // lien tuc + vua -> chep 1 phat
            val s = src.duplicate(); s.position(base); s.limit(base + srcStride * rows)
            val d = dst.duplicate(); d.position(dstStart); d.put(s)
            return
        }
        for (j in 0 until rows) {                            // co dem le: chep tung hang
            val sp = base + j * srcStride
            if (sp + rowW > cap) break                       // het du lieu nguon -> dung
            val s = src.duplicate(); s.position(sp); s.limit(sp + rowW)
            val d = dst.duplicate(); d.position(dstStart + j * dstStride); d.put(s)
        }
    }

    @Volatile private var gotFrameLogged = false
    @Volatile private var layoutLogged = false

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    override fun close() {
        want = false
        clearPending()
        consumer?.interrupt()
        val g = grabber
        grabber = null
        // Do not block the UI on native FFmpeg stop; worker owns final release.
        if (g != null) Thread { try { g.stop() } catch (_: Exception) {} }.apply { isDaemon=true; start() }
        keep?.interrupt(); keep = null
        watch?.interrupt()
        worker?.interrupt()
        // NHA mang + go callback NGAY: neu khong, cam cu van giu bindProcessToNetwork + callback ->
        // khi doi sang cam kia, 2 cam GIANH mang chung cua app -> cam kia bam nham mang, rot/ting.
        releaseCamNet()
    }

    override fun setRate(hz: Int) {}
    override fun setPreview(s: Surface?) {}
    override fun release() { retired=true; close() }

    companion object {
        private const val TAG = "MirrorCam"
        private val bindLock = Any()
        private var bindOwner: MirrorCam? = null
        /** 11/12 DoTre (chi khi do tre, mac dinh 0 = cau hinh hien hanh): 1 UDP khong dem, 2 TCP, 3 luong /11. */
        @Volatile var testVariant70 = 0
    }
}
