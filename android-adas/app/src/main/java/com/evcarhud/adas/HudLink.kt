package com.evcarhud.adas

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * Ket noi BLE toi HUD va ghi goi A1 vao dac tinh 4556d005 (dich vu 4556d001, chung voi app Tram sac).
 * Waze/GOFA tren cung dien thoai dang noi HUD thi Android dung chung duong ket noi do.
 * Tu tim HUD: thiet bi dang noi co ten EVHUD/HUD_, khong co thi quet 10 giay, luu dia chi.
 * Moi ham goi tren luong chinh.
 */
@SuppressLint("MissingPermission")
class HudLink(private val ctx: Context, private val onState: (String, Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val mgr = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var gatt: BluetoothGatt? = null
    private var chr: BluetoothGattCharacteristic? = null
    private var busy = false
    private var pending: ByteArray? = null
    private var navPending: ByteArray? = null
    private var sigPending: ByteArray? = null
    private var tlPending: ByteArray? = null
    private var tl2Pending: ByteArray? = null
    private var kPending: ByteArray? = null
    private var vPending: ByteArray? = null
    private var wid = 0
    /** Dang ghi CCCD (bat thong bao camera), khong phai ghi dac tinh. */
    private var descBusy = false
    private var stopped = true
    private var mac = ""
    private var fails = 0
    private var scanning = false
    private val health = HudWriteHealth()
    /** Canh gac: noi duoc nhung khong ra kenh (discoverServices treo / noi thang treo) thi bo, noi lai. */
    private var watch: Runnable? = null
    var onMac: (String) -> Unit = {}
    /** Camera HUD nhan tu Waze/GOFA (4556d006, "C1|loai|met"), goi tren luong chinh. */
    var onCam: (String) -> Unit = {}

    val ready get() = chr != null

    fun start(address: String) {
        stop()
        stopped = false
        mac = address
        fails = 0
        if (mac.isBlank()) find() else connect()
    }

    fun stop() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        stopScan()
        watch = null; health.reset()
        chr = null; busy = false; descBusy = false; pending = null; navPending = null; sigPending = null; tlPending = null; tl2Pending = null; kPending = null; vPending = null
        gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }
        gatt = null
    }

    /** Goi dan duong D1 (thua, ~1 lan/giay): ghi co phan hoi (goi dai > MTU van toi du), uu tien hon goi A1. */
    fun sendNav(data: ByteArray) {
        navPending = data
        if (!busy) flush()
    }

    /** Goi bien toc do S1 (thua, vai giay 1 lan): ghi co phan hoi, khong bi goi A1 de mat. */
    fun sendSign(data: ByteArray) {
        sigPending = data
        if (!busy) flush()
    }

    /** Goi den giao thong T1 (1 lan/giay khi thay den + ngay khi doi): ghi co phan hoi, khong bi goi A1 de mat. */
    fun sendTlPair(t1: ByteArray, t2: ByteArray) {
        tlPending=t1; tl2Pending=t2
        if(!busy) flush()
    }
    fun sendTl(data: ByteArray) {
        tlPending = data
        if (!busy) flush()
    }

    /** Goi gio K1 (khi noi + 1 phut/lan): HUD khong co Waze / GOFA van co dong ho. */
    fun sendClock(data: ByteArray) {
        kPending = data
        if (!busy) flush()
    }

    /** Goi VietMap Live V1 (khi doi + 2 s/lan): ghi co phan hoi, khong bi goi A1 de mat. */
    fun sendVml(data: ByteArray) {
        vPending = data
        if (!busy) flush()
    }

    /** Ghi goi moi nhat; dang ghi thi giu goi moi nhat de ghi sau (khong don hang doi). */
    fun send(data: ByteArray) = write(data, false)

    private fun write(data: ByteArray, nav: Boolean) {
        val c = chr; val g = gatt
        if (c == null || g == null || busy) { if (nav) navPending = data else pending = data; return }
        busy = true
        val noRsp = !nav && c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (noRsp) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, data, type) == 0
        } else {
            @Suppress("DEPRECATION") run { c.writeType = type; c.value = data; g.writeCharacteristic(c) }
        }
        if (!ok) {
            busy = false; if (nav) navPending = data else pending = data
            // Lien tiep bi tu choi ~6 s: kenh chet ma Android chua bao mat noi -> noi lai thay vi ghi mai
            if (health.submitFailed()) { dead(); return }
            main.postDelayed({ flush() }, 300); return
        }
        val t = health.sent(!noRsp)
        if (health.failing) { dead(); return }   // callback bi mat, hang cho qua dai
        if (noRsp) {
            // Du phong: may khong goi onCharacteristicWrite cho ghi khong phan hoi -> tu mo khoa sau 80 ms
            main.postDelayed({ if (g == gatt) act(health.noRspElapsed(t)) }, 80)
        } else {
            // Mat phan hoi: khong treo, tinh 1 lan loi cho dung lan ghi t
            main.postDelayed({ if (g == gatt) act(health.rspTimeout(t)) }, 1500)
        }
    }

    private fun act(a: HudWriteHealth.Act) {
        when (a) {
            HudWriteHealth.Act.DEAD -> dead()
            HudWriteHealth.Act.RELEASE -> if (busy && !descBusy) { busy = false; flush() }
            HudWriteHealth.Act.NONE -> {}
        }
    }

    /** Bat thong bao camera (firmware moi). true = dang ghi CCCD, flush khi xong. */
    private fun subscribeCam(g: BluetoothGatt): Boolean {
        val c = g.getService(SERVICE)?.getCharacteristic(CAM) ?: return false
        val d = c.getDescriptor(CCCD) ?: return false
        if (!g.setCharacteristicNotification(c, true)) return false
        val v = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val ok = if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) == 0
                 else @Suppress("DEPRECATION") run { d.value = v; g.writeDescriptor(d) }
        if (!ok) return false
        busy = true; descBusy = true; val w = ++wid
        main.postDelayed({ if (descBusy && w == wid) { descBusy = false; busy = false; flush() } }, 1500)
        return true
    }

    private fun flush() {
        navPending?.let { navPending = null; write(it, true); return }
        sigPending?.let { sigPending = null; write(it, true); return }
        tlPending?.let { tlPending = null; write(it, true); return }
        tl2Pending?.let { tl2Pending = null; write(it, true); return }
        kPending?.let { kPending = null; write(it, true); return }
        vPending?.let { vPending = null; write(it, true); return }
        val p = pending ?: return
        pending = null
        write(p, false)
    }

    private fun isHud(name: String?) = name != null && (name.startsWith("EVHUD") || name.startsWith("HUD_") || name.startsWith("EVCarHUD"))

    private fun find() {
        if (stopped) return
        val ad = mgr.adapter
        if (ad == null || !ad.isEnabled) { onState("Bluetooth đang tắt", false); main.postDelayed({ find() }, 5000); return }
        // HUD dang noi voi Waze/GOFA tren dien thoai nay
        val shared = try { mgr.getConnectedDevices(BluetoothProfile.GATT).firstOrNull { isHud(it.name) } } catch (_: Exception) { null }
        if (shared != null) { useMac(shared.address); return }
        val sc = ad.bluetoothLeScanner ?: run { main.postDelayed({ find() }, 5000); return }
        onState("Đang tìm HUD…", false)
        scanning = true
        try {
            sc.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCb)
        } catch (e: Exception) { scanning = false; onState("Không quét được Bluetooth", false) }
        main.postDelayed({
            if (scanning) { stopScan(); onState("Chưa thấy HUD, thử lại sau", false); main.postDelayed({ find() }, 20000) }
        }, 10000)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try { mgr.adapter?.bluetoothLeScanner?.stopScan(scanCb) } catch (_: Exception) {}
    }

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) {
            val n = r.scanRecord?.deviceName ?: r.device.name
            if (!isHud(n)) return
            main.post { if (scanning) { stopScan(); useMac(r.device.address) } }
        }
    }

    private fun useMac(a: String) {
        mac = a
        onMac(a)
        connect()
    }

    private fun connect() {
        if (stopped) return
        val ad = mgr.adapter
        if (ad == null || !ad.isEnabled) { onState("Bluetooth đang tắt", false); main.postDelayed({ connect() }, 5000); return }
        val dev: BluetoothDevice = try { ad.getRemoteDevice(mac) } catch (e: Exception) { mac = ""; find(); return }
        val shared = mgr.getConnectedDevices(BluetoothProfile.GATT).any { it.address.equals(mac, true) }
        onState(if (shared) "Mở kênh (chung kết nối Waze/GOFA)…" else "Đang nối HUD…", false)
        val auto = !shared && fails >= 3
        val g = dev.connectGatt(ctx, auto, cb, BluetoothDevice.TRANSPORT_LE)
        gatt = g
        // Noi thang: Android co the treo toi 30 s moi bao loi 133 -> tu bo sau 20 s.
        // autoConnect: cho HUD bat nguon bao lau cung duoc, chi canh tu luc noi duoc.
        if (!auto) arm(g, CONNECT_TIMEOUT_MS, "Nối HUD quá lâu, thử lại…")
    }

    private fun arm(g: BluetoothGatt, ms: Long, msg: String) {
        disarm()
        val r = Runnable { watch = null; if (g == gatt && chr == null && !stopped) drop(msg, 1000) }
        watch = r; main.postDelayed(r, ms)
    }

    /** Ghi loi lien tiep (bi tu choi / HUD tra loi / qua han): bo ket noi, noi lai. */
    private fun dead() = drop("HUD không nhận dữ liệu, nối lại…", 1000)

    private fun disarm() { watch?.let { main.removeCallbacks(it) }; watch = null }

    private fun drop(msg: String, ms: Long) {
        disarm()
        chr = null; busy = false; descBusy = false; tlPending=null; tl2Pending=null; fails++; health.reset()
        gatt?.let { try { it.close() } catch (_: Exception) {} }
        gatt = null
        onState(msg, false)
        if (!stopped) main.postDelayed({ connect() }, ms)
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    try { g.javaClass.getMethod("refresh").invoke(g) } catch (_: Exception) {}
                    arm(g, DISCOVER_TIMEOUT_MS, "HUD chưa trả kênh, nối lại…")
                    main.postDelayed({ if (g == gatt && !g.discoverServices()) drop("HUD chưa trả kênh, nối lại…", 2000) }, 300)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) drop("HUD mất kết nối, thử lại…", 3000)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (g != gatt) return@post
                disarm()
                // Do dich vu loi (129/133...) hoac chua thay dich vu: loi tam, noi lai nhanh.
                // Chi bao "can firmware moi" khi do thanh cong, co dich vu 4556d001 ma thieu kenh Lan.
                if (status != BluetoothGatt.GATT_SUCCESS || g.getService(SERVICE) == null) {
                    drop("HUD chưa trả kênh, nối lại…", 2000); return@post
                }
                val c = g.getService(SERVICE)?.getCharacteristic(ADAS)
                if (c == null) { drop("HUD chưa có kênh Làn (cần firmware mới)", 60000); return@post }
                chr = c; fails = 0
                onState("Đã nối HUD", true)
                if (!subscribeCam(g)) flush()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (g != gatt) return@post
                act(health.result(status == BluetoothGatt.GATT_SUCCESS))
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            main.post { if (g == gatt && descBusy) { descBusy = false; busy = false; flush() } }
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val v = c.value ?: return
            if (c.uuid == CAM) { val s = String(v, Charsets.UTF_8); main.post { onCam(s) } }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == CAM) { val s = String(value, Charsets.UTF_8); main.post { onCam(s) } }
        }
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("4556d001-8c2a-4b7e-9d3f-5a1c0e7b2f10")
        val ADAS: UUID = UUID.fromString("4556d005-8c2a-4b7e-9d3f-5a1c0e7b2f10")
        val CAM: UUID = UUID.fromString("4556d006-8c2a-4b7e-9d3f-5a1c0e7b2f10")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val DISCOVER_TIMEOUT_MS = 12_000L
    }
}
