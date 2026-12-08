package com.evcarhud.adas

import android.content.Context
import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 70MAI LOW LATENCY ENGINE (04/12/2026) — engine rieng cho cam 70mai (DR1400_B51, HiSilicon), TACH khoi
 * cam guong Sinjet (MirrorCam giu nguyen).
 *
 * Doi chieu APK hang 70mai 4.5.0 (com.banyac.midrive.app.na, doc bang jadx — xem docs/lane/70MAI_LOW_LATENCY.md):
 *  - Live dung ijkplayer (libijkffmpeg), URL rtsp://192.168.0.1:554/livestream/12, RTSP UDP (TCP chi vai may vivo).
 *  - Tuy chon ijk: probesize=200, analyzeduration=1, flush_packets=1, packet-buffering=0, max-buffer-size=0,
 *    min-frames=2, infbuf=1, framedrop=5, start-on-prepared=1. "mediacodec"=0 cho H.264 (giai ma phan mem
 *    ijkffmpeg, da luong) va ve THANG len Surface — khong chuyen mau / chep khung tren Java.
 *  - DR1400_B51 (Mai14003KDashCamIntl -> Mai1400DashCam): rtspLowDelay()=false (khong codec_low_delay).
 *
 * LANE truoc day: FFmpegFrameGrabber giai ma phan mem + sws scale + chep YUV tung khung tren 1 luong; log cu chi
 * ~12 khung/s trong khi cam day nhanh hon -> goi UDP don trong buffer socket -> tre ~2 s. Engine nay:
 *  1. FFmpeg CHI tach goi (demux RTSP/RTP, khong giai ma), probe ngan.
 *  2. MediaCodec giai ma PHAN CUNG (low-latency neu may ho tro) -> ImageReader YUV_420_888 -> acquireLatestImage
 *     (khung cu tu bo, luon lay khung moi nhat) -> onFrame(YuvFrame) nhu camera dien thoai.
 *  3. MediaCodec loi / 2 lan khong ra khung -> FFmpeg cu (MirrorCam kind "70mai") lam du phong, nho theo may.
 *  4. Mot phien duy nhat: 1 NetworkCallback / 1 luong / 1 RTSP; mo phien moi thi dong han phien cu truoc.
 *  5. Khong khoi dong lai khi luong dang tot: chi mo lai khi khong co goi > 4 s hoac khong ra khung > 3 s.
 *  6. Log MAI70: mo luong, khung dau, giai ma, giao khung (render/onFrame), noi lai, PTS drift. Khong ghi mat khau.
 */
class Mai70Cam(
    private val ctx: Context,
    private val onFrame: (YuvFrame) -> Unit,
    private val onErr: (String) -> Unit,
    private val onSize: () -> Unit,
    private val log: (String) -> Unit = {},
    private val hd: Boolean = false,
) : FrameSource {
    private val HOST = "192.168.0.1"
    private val URL70 = "rtsp://$HOST:554/livestream/12"
    private val kind = "70mai"
    private val sp = ctx.getSharedPreferences("mai70_engine", Context.MODE_PRIVATE)

    @Volatile private var want = false
    @Volatile private var retired = false
    private val gen = AtomicInteger()
    private var worker: Thread? = null
    private var keep: Thread? = null
    @Volatile private var grabber: FFmpegFrameGrabber? = null
    /** Du phong FFmpeg (engine cu) khi MediaCodec khong dung duoc tren may nay. */
    @Volatile private var fallback: MirrorCam? = null

    // Kich thuoc that cua luong (MediaCodec khong scale); nho lan truoc de onSize/hinh hoc dung ngay tu dau.
    @Volatile private var w = sp.getInt("w", 1280)
    @Volatile private var h = sp.getInt("h", 720)
    override val size: Size get() = fallback?.size ?: Size(w, h)
    override val focalPx: Double get() = fallback?.focalPx ?: (561.0 * w / 1280.0)
    override val fisheye: Boolean get() = true
    override val focalSrc = "cam 70mai mắt cá"
    override val flip = false
    override val isOpen get() = want
    @Volatile var status = "chưa mở"
        get() = fallback?.let { "FFmpeg dự phòng · " + it.status } ?: field

    // ---------------- mang Wi-Fi cam (1 callback / 1 phien) ----------------
    private val cm get() = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val netLock = Object()
    @Volatile private var camNet: Network? = null
    @Volatile private var netCb: ConnectivityManager.NetworkCallback? = null
    private val profile = CameraWifi.get(ctx, kind)
    private val hiddenMode = CameraWifi.hidden(ctx, kind) && profile != null && Build.VERSION.SDK_INT >= 29
    @Volatile private var registered = false
    @Volatile private var denyUntil = 0L

    private fun myIp(n: Network): String? =
        cm.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress
    private fun correctNet(n: Network): Boolean {
        val ip = myIp(n) ?: return false
        return ip.substringBeforeLast('.') == HOST.substringBeforeLast('.') && ip != HOST
    }
    private fun acceptNet(n: Network, g: Int) {
        if (!want || g != gen.get() || !correctNet(n)) return
        synchronized(netLock) {
            if (camNet == n) return
            camNet = n; registered = false
            log("MAI70 net OK ip=${myIp(n)} hidden=$hiddenMode")
            netLock.notifyAll()
        }
    }

    private fun acquireNet(timeoutMs: Long, g: Int): Network? {
        camNet?.let { if (correctNet(it)) return it else camNet = null }
        if (SystemClock.elapsedRealtime() < denyUntil) return null
        if (netCb == null) {
            val b = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (hiddenMode && Build.VERSION.SDK_INT >= 29) {
                val p = profile ?: return null
                try { b.setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(p.ssid).setWpa2Passphrase(p.password).build()) }
                catch (_: Exception) { CameraWifi.failure = kind; onErr("Cấu hình Wi-Fi không hợp lệ"); denyUntil = SystemClock.elapsedRealtime() + 30000; return null }
            }
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) { if (netCb === this) acceptNet(n, g) }
                override fun onLinkPropertiesChanged(n: Network, lp: LinkProperties) {
                    if (netCb !== this) return
                    if (correctNet(n)) acceptNet(n, g) else synchronized(netLock) { if (camNet == n) { camNet = null; registered = false } }
                }
                override fun onLost(n: Network) {
                    if (netCb !== this) return
                    synchronized(netLock) {
                        if (camNet == n) {
                            camNet = null; registered = false; log("MAI70 net lost")
                            if(hiddenMode) { netCb=null; try { cm.unregisterNetworkCallback(this) } catch (_: Exception) {} }
                        }; netLock.notifyAll()
                    }
                }
                override fun onUnavailable() {
                    synchronized(netLock) {
                        if (netCb !== this) return
                        netCb = null; camNet = null; denyUntil = SystemClock.elapsedRealtime() + 30000
                        if (hiddenMode) CameraWifi.failure = kind
                        netLock.notifyAll()
                    }
                    log("MAI70 Wi-Fi unavailable (mật khẩu / ngoài tầm / chưa cho phép)")
                }
            }
            try {
                netCb = cb
                if (hiddenMode) cm.requestNetwork(b.build(), cb, 25000)
                else {
                    cm.registerNetworkCallback(b.build(), cb)
                    cm.allNetworks.firstOrNull { correctNet(it) && cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }?.let { acceptNet(it, g) }
                }
            } catch (_: Exception) {
                netCb = null; denyUntil = SystemClock.elapsedRealtime() + 30000
                if (hiddenMode) CameraWifi.failure = kind
                log("MAI70 Wi-Fi request failed"); return null
            }
        }
        synchronized(netLock) {
            val end = SystemClock.elapsedRealtime() + timeoutMs
            while (want && g == gen.get() && camNet == null && netCb!=null && SystemClock.elapsedRealtime() < end) {
                try { netLock.wait(maxOf(1L, end - SystemClock.elapsedRealtime())) } catch (_: InterruptedException) { break }
            }
        }
        return camNet
    }

    private fun bind(n: Network?): Boolean = synchronized(bindLock) {
        try {
            val ok = cm.bindProcessToNetwork(n)
            bindOwner = if (n != null && ok) this else null
            ok
        } catch (_: Exception) { false }
    }
    private fun unbindIfOwner() = synchronized(bindLock) {
        if (bindOwner === this) { try { cm.bindProcessToNetwork(null) } catch (_: Exception) {}; bindOwner = null }
    }
    private fun releaseNet() {
        netCb?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        netCb = null; camNet = null; registered = false
        unbindIfOwner()
    }

    private fun hisnet(n: Network, q: String): String = try {
        val c = n.openConnection(URL("http://$HOST/cgi-bin/hisnet/$q")) as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = 3000
        val code = c.responseCode
        val b = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText().replace('\n', ' ').take(160) } ?: ""
        c.disconnect(); "$code $b"
    } catch (e: Exception) { "lỗi ${e.javaClass.simpleName} ${e.message?.take(80) ?: ""}" }

    /** Phien live 70mai het han ~6 s neu khong lam tuoi: gui lai register moi 3 s (da xac nhan 0.1.109, cung IP = khong "ting"). */
    private fun startKeep(g: Int) {
        if (keep?.isAlive == true) return
        keep = Thread {
            var n = 0
            while (want && g == gen.get()) {
                val cur = camNet
                if (cur != null && correctNet(cur)) {
                    val r = hisnet(cur, "client.cgi?&-operation=register&-ip=${myIp(cur)}")
                    if (n++ < 2) log("MAI70 làm tươi phiên: ${r.take(12)}")
                }
                try { Thread.sleep(3000) } catch (_: InterruptedException) { break }
            }
        }.apply { isDaemon = true; name = "mai70-keep"; start() }
    }

    // ---------------- vong doi ----------------
    override fun open() {
        if (retired || want) return
        // 1 phien duy nhat toan app: phien 70mai cu (neu con) phai dong han truoc
        synchronized(Companion) {
            active?.takeIf { it !== this }?.let { old -> log("MAI70 đóng phiên cũ còn chạy"); old.close() }
            active = this
        }
        want = true
        val g = gen.incrementAndGet()
        if (mcBad()) { startFallback("MediaCodec đã lỗi trên máy này"); return }
        worker = Thread { runLoop(g) }.apply { isDaemon = true; name = "mai70-mc"; start() }
    }

    override fun close() {
        want = false
        gen.incrementAndGet()
        fallback?.let { f -> fallback = null; f.release() }
        val g = grabber; grabber = null
        if (g != null) Thread { try { g.stop() } catch (_: Exception) {} }.apply { isDaemon = true; start() }
        keep?.interrupt(); keep = null
        worker?.interrupt()
        synchronized(netLock) { netLock.notifyAll() }
        releaseNet()
        synchronized(Companion) { if (active === this) active = null }
        status = "đã tắt"
    }

    override fun setRate(hz: Int) { fallback?.setRate(hz) }
    override fun setPreview(s: Surface?) { fallback?.setPreview(s) }
    override fun release() { retired = true; close() }

    // ---------------- du phong FFmpeg ----------------
    private fun mcBad() = sp.getString("mc_bad", "") == Build.FINGERPRINT
    private fun startFallback(why: String) {
        if (!want) return
        log("MAI70 → FFmpeg dự phòng: $why")
        status = "FFmpeg dự phòng"
        keep?.interrupt(); keep = null
        releaseNet()   // engine du phong tu xin mang rieng: khong de 2 callback cung luc
        var ok = false
        val f = MirrorCam(ctx, { fr -> if (!ok) { ok = true; CameraWifi.markOk(ctx, kind) }; onFrame(fr) }, onErr, onSize, log, kind, hd)
        fallback = f
        if (want) f.open() else { fallback = null; f.release() }
    }

    // ---------------- do dac ----------------
    private val inN = AtomicLong(); private val outN = AtomicLong(); private val delivN = AtomicLong(); private val dropIn = AtomicLong()
    private val decSum = AtomicLong(); private val decMax = AtomicLong(); private val delivSum = AtomicLong()
    @Volatile private var ptsDrift = 0L
    @Volatile private var lastOutAt = 0L
    @Volatile private var lastPktAt = 0L
    @Volatile private var firstOutAt = 0L
    @Volatile private var sizeChanged = false
    private var metricAt = 0L
    private var reconnects = 0
    // pts (us, elapsedRealtime luc goi toi) -> luc dua vao decoder: do thoi gian giai ma
    private val inAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    private fun metric(now: Long) {
        if (metricAt == 0L) { metricAt = now; return }
        val span = now - metricAt; if (span < 5000) return
        metricAt = now
        val o = outN.getAndSet(0); val d = delivN.getAndSet(0)
        log("MAI70 mc in=${inN.getAndSet(0) * 1000 / span}/s decode=${o * 1000 / span}fps deliver=${d * 1000 / span}fps " +
            "decAvg=${decSum.getAndSet(0) / maxOf(1L, o)}ms decMax=${decMax.getAndSet(0)}ms onFrameAvg=${delivSum.getAndSet(0) / maxOf(1L, d)}ms " +
            "dropIn=${dropIn.getAndSet(0)} ptsDrift=${ptsDrift}ms reconnect=$reconnects ${w}x$h")
    }

    // ---------------- vong chinh ----------------
    private fun runLoop(g: Int) {
        avutil.av_log_set_level(avutil.AV_LOG_ERROR)
        var mcFail = 0
        var retry = 0
        while (want && g == gen.get()) {
            val t0 = SystemClock.elapsedRealtime()
            val net = acquireNet(6000, g)
            if (net == null) {
                status = "chưa nối Wi-Fi cam"; onErr("Chưa nối Wi-Fi cam 70mai (70mai_…)")
                sleep(2000); continue
            }
            if (!want || g != gen.get()) break
            val tNet = SystemClock.elapsedRealtime() - t0
            // register CHI 1 lan / phien mang (moi lan register = 70mai keu "ting"); noi lai chi kiem getdeviceattr
            val chk = if (registered) hisnet(net, "getdeviceattr.cgi")
                      else hisnet(net, "client.cgi?&-operation=register&-ip=${myIp(net)}").also { if (it.startsWith("200")) registered = true }
            if (!chk.startsWith("200") || chk.contains("<html") || chk.contains("<?xml")) {
                log("MAI70 sai mạng / cam chưa sẵn sàng (${chk.take(40)})")
                onErr("Camera chưa lên hình (hãy nối lại Wi-Fi 70mai)")
                registered = false
                if (!hiddenMode) releaseNet()
                retry++; sleep(minOf(6000L, 1500L * retry)); continue
            }
            startKeep(g)
            val tReg = SystemClock.elapsedRealtime() - t0 - tNet
            val r = try { session(net, g, t0, tNet, tReg) } catch (e: Throwable) { log("MAI70 lỗi: ${e.javaClass.simpleName} ${e.message?.take(100)}"); SessionEnd.ERROR }
            if (!want || g != gen.get()) break
            when (r) {
                SessionEnd.MC_FAIL -> {
                    mcFail++
                    if (mcFail >= 2) {
                        sp.edit().putString("mc_bad", Build.FINGERPRINT).apply()
                        startFallback("MediaCodec không ra khung 2 lần"); return
                    }
                }
                SessionEnd.MC_UNSUPPORTED -> { startFallback("không có bộ giải mã phần cứng phù hợp"); return }
                else -> {}
            }
            if (firstOutAt > 0) mcFail = 0
            reconnects++
            retry++
            // luong vua chay tot (chi gian doan) -> noi lai nhanh, khong register lai
            sleep(if (firstOutAt > 0) 300L else minOf(5000L, 1000L * retry))
        }
        keep?.interrupt(); keep = null
        if (fallback == null) releaseNet()
    }

    private enum class SessionEnd { STALL, ERROR, NET, MC_FAIL, MC_UNSUPPORTED, CLOSED }

    /** 1 phien RTSP: FFmpeg demux -> MediaCodec -> ImageReader. Tra ly do ket thuc. */
    private fun session(net: Network, g: Int, t0: Long, tNet: Long, tReg: Long): SessionEnd {
        sizeChanged = false
        firstOutAt = 0L; lastOutAt = 0L; lastPktAt = 0L; ptsDrift = 0L; metricAt = 0L; inAt.clear()
        status = "mở luồng"; onErr("Cam 70mai: đang mở luồng…")
        if (!bind(net)) return SessionEnd.NET
        val grab = FFmpegFrameGrabber(URL70).apply {
            format = "rtsp"
            setOption("rtsp_transport", "udp")          // nhu app hang (UDP; TCP 70mai dung sau ~6 s)
            setOption("timeout", "4000000")
            setOption("buffer_size", "1048576")         // buffer socket UDP: chi de khong mat goi luc burst, decoder phan cung doc kip
            setOption("fflags", "nobuffer")
            setOption("flags", "low_delay")
            // App hang: probesize=200, analyzeduration=1 (ijk). Giu nho nhung du de ffmpeg doc SPS tu SDP (kich thuoc).
            setOption("probesize", "32768")
            setOption("analyzeduration", "100000")
            setOption("max_delay", "100000")
        }
        var codec: MediaCodec? = null
        var reader: ImageReader? = null
        var imgThread: HandlerThread? = null
        try {
            grab.start()
            grabber = grab
            unbindIfOwner()       // socket RTSP da mo tren mang cam; nha tien trinh de ban do/log di 4G
            val tOpen = SystemClock.elapsedRealtime() - t0
            val fc = grab.formatContext
            var vIdx = -1
            for (i in 0 until fc.nb_streams()) if (fc.streams(i).codecpar().codec_type() == avutil.AVMEDIA_TYPE_VIDEO) { vIdx = i; break }
            if (vIdx < 0) { log("MAI70 không thấy luồng video"); return SessionEnd.ERROR }
            val st = fc.streams(vIdx); val cp = st.codecpar()
            val mime = when (cp.codec_id()) { avcodec.AV_CODEC_ID_H264 -> "video/avc"; avcodec.AV_CODEC_ID_HEVC -> "video/hevc"; else -> null }
            if (mime == null) { log("MAI70 codec ${cp.codec_id()} không hỗ trợ MediaCodec"); return SessionEnd.MC_UNSUPPORTED }
            val sw = cp.width(); val sh = cp.height()
            if (sw > 0 && sh > 0 && (sw != w || sh != h)) { w = sw; h = sh; sp.edit().putInt("w", sw).putInt("h", sh).apply(); onSize() }
            val tbNum = st.time_base().num().toLong(); val tbDen = maxOf(1L, st.time_base().den().toLong())
            log("MAI70 mở luồng ${tOpen}ms (mạng ${tNet}ms, đăng ký ${tReg}ms) $mime ${sw}x$sh tb=$tbNum/$tbDen")

            // ImageReader (YUV) tren luong rieng: luon lay khung MOI NHAT, khung cu tu bo
            val ht = HandlerThread("mai70-img").also { it.start() }; imgThread = ht
            val rd = ImageReader.newInstance(w, h, ImageFormat.YUV_420_888, 4); reader = rd
            rd.setOnImageAvailableListener({ r ->
                val im = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
                val now = SystemClock.elapsedRealtime()
                if (!want || g != gen.get()) { im.close(); return@setOnImageAvailableListener }
                lastOutAt = now
                if (firstOutAt == 0L) {
                    firstOutAt = now
                    log("MAI70 khung đầu ${now - t0}ms từ lúc bắt đầu ${im.width}x${im.height}")
                    onErr(""); status = "MediaCodec ${im.width}x${im.height}"
                    val saved=if (hiddenMode && profile != null) CameraWifi.verified(ctx, kind, profile) else false
                    log("MAI70 profile verified=$saved hidden=$hiddenMode")
                    if(!hiddenMode || saved) CameraWifi.markOk(ctx, kind)
                }
                val fr = im.toYuvFrame()
                try { onFrame(fr) } catch (e: Throwable) { Log.w(TAG, "onFrame", e) } finally { fr.close() }
                delivSum.addAndGet(SystemClock.elapsedRealtime() - now); delivN.incrementAndGet()
            }, Handler(ht.looper))

            val c = createCodec(mime, extradata(cp), rd.surface) ?: return SessionEnd.MC_UNSUPPORTED
            codec = c
            val info = MediaCodec.BufferInfo()
            // 06/12 (video Kevin: tre ~3 s KHONG doi du giai ma kip 30 khung/s): goi don lai luc mo luong (dang ky,
            // do luong) nam san trong bo dem -> giai ma bang nhip nguon thi khong bao gio duoi kip. Bo het goi doc ra
            // NGAY (<10 ms = lay tu bo dem), khi phai cho mang moi bat dau, tu khung khoa (keyframe) ke tiep.
            var p = grab.grabPacket()
            run {
                val f0 = SystemClock.elapsedRealtime(); var skipped = 0; var live = false
                while (want && p != null && SystemClock.elapsedRealtime() - f0 < 2500) {
                    val key = p.stream_index() == vIdx && (p.flags() and avcodec.AV_PKT_FLAG_KEY) != 0
                    if (live && key) break
                    avcodec.av_packet_unref(p); skipped++
                    val r0 = SystemClock.elapsedRealtime()
                    p = try { grab.grabPacket() } catch (e: Exception) { null }
                    if (SystemClock.elapsedRealtime() - r0 >= 10) live = true
                }
                if (skipped > 0) log("MAI70 bỏ $skipped gói tồn đọng lúc mở (${SystemClock.elapsedRealtime() - f0}ms)")
            }
            var pts0 = Long.MIN_VALUE; var wall0 = 0L
            var firstPktAt = 0L
            val sessStart = SystemClock.elapsedRealtime()
            while (want && g == gen.get()) {
                val now = SystemClock.elapsedRealtime()
                if (camNet != net) return SessionEnd.NET
                if (p == null) {
                    if (lastPktAt > 0 && now - lastPktAt > 4000) { log("MAI70 không có gói >4s → nối lại"); return SessionEnd.STALL }
                    if (lastPktAt == 0L && now - sessStart > 6000) { log("MAI70 mở được nhưng không có gói 6s"); return SessionEnd.STALL }
                    p = try { grab.grabPacket() } catch (e: Exception) { log("MAI70 đọc gói lỗi ${e.message?.take(60)}"); return SessionEnd.ERROR }
                    if (p == null) { drain(c, info); sleep(5) }
                    continue
                }
                try {
                    if (p.stream_index() == vIdx && p.size() > 0) {
                        lastPktAt = now
                        if (firstPktAt == 0L) { firstPktAt = now; log("MAI70 gói đầu ${now - t0}ms") }
                        val pts = p.pts()
                        if (pts != avutil.AV_NOPTS_VALUE) {
                            val ms = pts * 1000L * tbNum / tbDen
                            if (pts0 == Long.MIN_VALUE || ms < pts0 - 1000) { pts0 = ms; wall0 = now }
                            ptsDrift = (now - wall0) - (ms - pts0)
                        }
                        // moc thoi gian = luc goi toi (elapsedRealtime, us): AdasService tinh tuoi khung cung mien dong ho
                        val tUs = SystemClock.elapsedRealtimeNanos() / 1000L
                        var idx = c.dequeueInputBuffer(10_000)
                        if (idx < 0) { drain(c, info); idx = c.dequeueInputBuffer(40_000) }
                        if (idx >= 0) {
                            val ib = c.getInputBuffer(idx)
                            val n = p.size()
                            if (ib != null && ib.capacity() >= n) {
                                ib.clear(); ib.put(p.data().capacity(n.toLong()).asByteBuffer())
                                inAt[tUs] = now
                                c.queueInputBuffer(idx, 0, n, tUs, 0)
                                inN.incrementAndGet()
                            } else { c.queueInputBuffer(idx, 0, 0, tUs, 0); dropIn.incrementAndGet() }
                        } else dropIn.incrementAndGet()
                    }
                } finally { avcodec.av_packet_unref(p) }
                p = null
                drain(c, info)
                // da co goi ma decoder khong ra khung: MediaCodec khong dung duoc voi luong nay
                if (firstOutAt == 0L && firstPktAt > 0 && now - firstPktAt > 4000) { log("MAI70 MediaCodec 4s không ra khung"); return SessionEnd.MC_FAIL }
                if (sizeChanged) { log("MAI70 kích thước luồng đổi → mở lại với ${w}x$h"); onSize(); return SessionEnd.STALL }
                if (firstOutAt > 0 && lastOutAt > 0 && now - lastOutAt > 3000 && now - lastPktAt < 1000) { log("MAI70 có gói nhưng không ra khung >3s → nối lại"); return SessionEnd.STALL }
                metric(now)
                p = try { grab.grabPacket() } catch (e: Exception) { log("MAI70 đọc gói lỗi ${e.message?.take(60)}"); return SessionEnd.ERROR }
            }
            return SessionEnd.CLOSED
        } finally {
            unbindIfOwner()
            grabber = null
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            imgThread?.quitSafely()
            try { grab.stop() } catch (_: Exception) {}
            try { grab.release() } catch (_: Exception) {}
            status = if (want) "nối lại" else "đã tắt"
        }
    }

    /** Nha moi khung giai ma xong ra ImageReader (render=true). Do thoi gian giai ma theo pts. */
    private fun drain(c: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val o = try { c.dequeueOutputBuffer(info, 0) } catch (_: Exception) { return }
            when {
                o >= 0 -> {
                    inAt.remove(info.presentationTimeUs)?.let { a ->
                        val d = SystemClock.elapsedRealtime() - a
                        decSum.addAndGet(d); if (d > decMax.get()) decMax.set(d)
                    }
                    outN.incrementAndGet()
                    try { c.releaseOutputBuffer(o, info.size > 0) } catch (_: Exception) {}
                }
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = c.outputFormat
                    val ow = f.getInteger(MediaFormat.KEY_WIDTH); val oh = f.getInteger(MediaFormat.KEY_HEIGHT)
                    if (ow > 0 && oh > 0 && (ow != w || oh != h)) { w = ow; h = oh; sp.edit().putInt("w", ow).putInt("h", oh).apply(); sizeChanged = true }
                    log("MAI70 decoder format ${f.getInteger(MediaFormat.KEY_WIDTH)}x${f.getInteger(MediaFormat.KEY_HEIGHT)} color=${if (f.containsKey(MediaFormat.KEY_COLOR_FORMAT)) f.getInteger(MediaFormat.KEY_COLOR_FORMAT) else -1}")
                }
                else -> return   // INFO_TRY_AGAIN_LATER
            }
            if (inAt.size > 120) inAt.clear()
        }
    }

    /** Bo giai ma phan cung, uu tien che do do tre thap (Android 11+ / Qualcomm). Loi tuy chon -> thu lai khong tuy chon. */
    private fun createCodec(mime: String, csd: ByteArray?, surface: Surface): MediaCodec? {
        for (lowLatency in listOf(true, false)) {
            var c: MediaCodec? = null
            try {
                c = MediaCodec.createDecoderByType(mime)
                val f = MediaFormat.createVideoFormat(mime, w, h)
                f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
                if (csd != null) f.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                if (lowLatency) {
                    if (Build.VERSION.SDK_INT >= 30) f.setInteger("low-latency", 1)
                    f.setInteger("priority", 0)                               // realtime
                    f.setInteger("vendor.qti-ext-dec-low-latency.enable", 1)  // Snapdragon (bo qua neu khong ho tro)
                }
                c.configure(f, surface, null, 0)
                c.start()
                log("MAI70 MediaCodec ${c.name} lowLatency=$lowLatency csd=${csd?.size ?: 0}B")
                return c
            } catch (e: Exception) {
                log("MAI70 MediaCodec cấu hình lỗi (lowLatency=$lowLatency): ${e.javaClass.simpleName} ${e.message?.take(60)}")
                try { c?.release() } catch (_: Exception) {}
            }
        }
        return null
    }

    /** SPS/PPS tu SDP (sprop-parameter-sets) dang Annex-B; neu la avcC (byte dau = 1) thi doi sang Annex-B. */
    private fun extradata(cp: org.bytedeco.ffmpeg.avcodec.AVCodecParameters): ByteArray? {
        val n = cp.extradata_size(); if (n <= 0 || cp.extradata() == null) return null
        val b = ByteArray(n); cp.extradata().position(0).get(b)
        if (b.size > 4 && b[0].toInt() == 0 && b[1].toInt() == 0 && (b[2].toInt() == 1 || (b[2].toInt() == 0 && b[3].toInt() == 1))) return b
        if (cp.codec_id() != avcodec.AV_CODEC_ID_H264 || b[0].toInt() != 1 || b.size < 8) return null
        return try {
            val out = java.io.ByteArrayOutputStream()
            var i = 5
            val nSps = b[i++].toInt() and 0x1f
            repeat(nSps) { val l = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff); i += 2; out.write(START); out.write(b, i, l); i += l }
            val nPps = b[i++].toInt() and 0xff
            repeat(nPps) { val l = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff); i += 2; out.write(START); out.write(b, i, l); i += l }
            out.toByteArray()
        } catch (_: Exception) { null }
    }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    companion object {
        private const val TAG = "Mai70Cam"
        private val START = byteArrayOf(0, 0, 0, 1)
        private val bindLock = Any()
        private var bindOwner: Mai70Cam? = null
        private var active: Mai70Cam? = null
        /** Cho phep thu lai MediaCodec (vd. sau khi cap nhat app/hang sua loi). */
        fun resetEngine(ctx: Context) { ctx.getSharedPreferences("mai70_engine", Context.MODE_PRIVATE).edit().remove("mc_bad").remove("trying").apply() }
    }
}
