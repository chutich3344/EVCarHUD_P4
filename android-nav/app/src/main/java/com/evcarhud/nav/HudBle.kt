package com.evcarhud.nav

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.UUID

/**
 * Ket noi GATT toi HUD P4, dich vu EVCarHUD 4556d001 (docs/NAV_MAP_BLE.md).
 * Waze Mod / GOFA tren cung dien thoai dang noi HUD thi Android dung chung duong ket noi: app chi mo them GATT client.
 *  - 4556d005 chu: D1 / E1 / N1 / L2 (moi loai chi giu ban moi nhat)
 *  - 4556d007 nhi phan: O / W / R / C gui theo thu tu (hang doi), P chi giu ban moi nhat
 * Moi ham goi tren luong chinh.
 */
@SuppressLint("MissingPermission")
class HudBle(private val ctx: Context, private val onState: (String) -> Unit) {
    companion object {
        private fun u(n: Int) = UUID.fromString("4556d00$n-8c2a-4b7e-9d3f-5a1c0e7b2f10")
        val SERVICE: UUID = u(1)
        val TEXT: UUID = u(5)
        val MAP: UUID = u(7)
        const val MAX = 244                       // MTU 247 - 3
    }

    private val main = Handler(Looper.getMainLooper())
    private val mgr = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var gatt: BluetoothGatt? = null
    private var txt: BluetoothGattCharacteristic? = null
    private var map: BluetoothGattCharacteristic? = null
    private var mac = ""
    private var busy = false
    private var stopped = true
    private var fails = 0
    private var writeErr = 0
    private val binQ = ArrayDeque<ByteArray>()
    private val rtQ = ArrayDeque<ByteArray>()          // tuyen (C2 + R): gui truoc duong pho de HUD co vach xanh ngay
    private fun isRt(b: ByteArray) = b[0] == 'R'.code.toByte() || (b[0] == 'C'.code.toByte() && b.size > 1 && b[1].toInt() == 2)
    private var posLatest: ByteArray? = null
    private var posSkip = 0
    private val txtLatest = LinkedHashMap<String, String>()
    private var inFlight: Pair<Boolean, ByteArray>? = null      // (la chu?, du lieu)

    @Volatile var state = "Chưa nối HUD"; private set
    val ready get() = txt != null
    val hasMap get() = map != null

    private fun st(s: String) { state = s; onState(s) }

    fun start(address: String) {
        stop()
        mac = address
        stopped = false
        fails = 0
        if (mac.isBlank()) { st("Chưa chọn HUD"); return }
        connect()
    }

    fun stop() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        txt = null; map = null; busy = false; inFlight = null
        gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }
        gatt = null
    }

    /** Goi chu (D1|..., E1|...): moi tien to 2 ky tu chi giu ban moi nhat. */
    fun text(s: String) {
        txtLatest[s.take(2)] = s
        pump()
    }

    /** Goi ban do theo thu tu (O, W, R, C). Goi xoa ('O') bo het goi cu chua gui. */
    fun bin(b: ByteArray) {
        if (b.isEmpty()) return
        if (b[0] == 'O'.code.toByte()) { binQ.clear(); rtQ.clear() }
        if (isRt(b)) {
            if (b[0] == 'C'.code.toByte()) rtQ.clear()           // tuyen moi: bo goi tuyen cu chua gui
            rtQ.add(b)
        } else binQ.add(b)
        pump()
    }

    /** Bo goi duong pho cu chua gui (sap gui bo moi). */
    fun dropWays() {
        val it = binQ.iterator()
        while (it.hasNext()) { val b = it.next(); if (b[0] == 'W'.code.toByte() || (b[0] == 'C'.code.toByte() && b.size > 1 && (b[1].toInt() and 13) != 0)) it.remove() }
    }

    /** Vi tri xe: chi giu ban moi nhat. */
    fun pos(b: ByteArray) { posLatest = b; pump() }

    val backlog get() = binQ.size + rtQ.size

    private fun pump() {
        if (busy) return
        val g = gatt ?: return
        // uu tien: chu (canh bao, re) > vi tri > ban do
        val t = txtLatest.entries.firstOrNull()
        if (t != null && txt != null) {
            txtLatest.remove(t.key)
            write(g, txt!!, t.value.toByteArray(Charsets.UTF_8).let { if (it.size > MAX) it.copyOf(MAX) else it }, true)
            return
        }
        val m = map ?: return
        val p = posLatest
        // 23/12: dang day tuyen thi vi tri xe chi chen 1/3 luot (truoc: moi luot -> tuyen cham gap doi)
        if (p != null && (rtQ.isEmpty() || ++posSkip % 3 == 0)) { posLatest = null; write(g, m, p, false); return }
        // goc moi ('O') luon truoc; sau do tuyen; roi duong pho
        val b = (if (binQ.peekFirst()?.get(0) == 'O'.code.toByte()) binQ.poll() else rtQ.poll() ?: binQ.poll()) ?: return
        write(g, m, b, false)
    }

    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, data: ByteArray, isText: Boolean) {
        busy = true
        inFlight = isText to data
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == 0
        } else {
            @Suppress("DEPRECATION")
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            c.value = data
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) { busy = false; requeue(); main.postDelayed({ pump() }, 200) }
    }

    private fun requeue() {
        val f = inFlight ?: return
        inFlight = null
        if (f.first) { val s = String(f.second, Charsets.UTF_8); if (!txtLatest.containsKey(s.take(2))) txtLatest[s.take(2)] = s }
        else if (f.second.isNotEmpty() && f.second[0] == 'P'.code.toByte()) { if (posLatest == null) posLatest = f.second }
        else if (isRt(f.second)) rtQ.addFirst(f.second) else binQ.addFirst(f.second)
    }

    private fun connect() {
        if (stopped) return
        val adapter = mgr.adapter
        if (adapter == null || !adapter.isEnabled) { st("Bluetooth đang tắt"); retry(5000); return }
        val dev: BluetoothDevice = try { adapter.getRemoteDevice(mac) } catch (e: Exception) { st("Địa chỉ HUD sai"); return }
        val shared = mgr.getConnectedDevices(BluetoothProfile.GATT).any { it.address.equals(mac, true) }
        st(if (shared) "Đang mở kênh (dùng chung kết nối Waze/GOFA)…" else "Đang kết nối HUD…")
        gatt = dev.connectGatt(ctx, !shared && fails >= 3, cb, BluetoothDevice.TRANSPORT_LE)
    }

    private fun retry(ms: Long) { if (!stopped) main.postDelayed({ connect() }, ms) }

    private fun dropAndRetry(msg: String, ms: Long) {
        txt = null; map = null; busy = false; writeErr = 0
        requeue()
        fails++
        gatt?.let { try { it.close() } catch (_: Exception) {} }
        gatt = null
        st(msg)
        retry(ms)
    }

    /** Ket noi lai thi HUD mat ban do: ham nay bao cho NavCore gui lai goc + duong + tuyen. */
    var onReady: (() -> Unit)? = null

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    st("Đã nối, đang đọc dịch vụ…")
                    try { g.javaClass.getMethod("refresh").invoke(g) } catch (_: Exception) {}
                    // 23/12: anh Kevin chon tuyen xong lau moi thay vach tren HUD -> xin khoang noi BLE ngan (HIGH ~7,5-15 ms) de goi tuyen di nhanh hon
                    try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) {}
                    main.postDelayed({ if (g == gatt && !g.requestMtu(247)) g.discoverServices() }, 300)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    dropAndRetry("HUD mất kết nối, đang thử lại…", 3000)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            main.post { if (g == gatt) g.discoverServices() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (g != gatt) return@post
                val s = g.getService(SERVICE)
                val t = s?.getCharacteristic(TEXT)
                if (t == null) { dropAndRetry("HUD chưa có dịch vụ EVCarHUD (cần firmware mới)", 30000); return@post }
                txt = t
                map = s.getCharacteristic(MAP)
                fails = 0
                st(if (map != null) "Đã kết nối HUD · có màn bản đồ" else "Đã kết nối HUD (firmware cũ: chỉ rẽ + cảnh báo)")
                onReady?.invoke()
                pump()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (g != gatt) return@post
                busy = false
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    requeue()
                    if (++writeErr >= 3) { dropAndRetry("HUD không nhận dữ liệu, đang nối lại…", 1000); return@post }
                    main.postDelayed({ pump() }, 300)
                    return@post
                }
                inFlight = null
                writeErr = 0
                pump()
            }
        }
    }

    // ---------------- tim HUD ----------------
    data class Found(val name: String, val mac: String, val rssi: Int)

    private var scanCb: ScanCallback? = null

    /** Quet BLE 8 giay tim HUD (ten EVHUD* / HUD_*), kem cac may dang noi GATT (Waze/GOFA dang dung HUD). */
    fun scan(onDone: (List<Found>) -> Unit) {
        val ad = mgr.adapter
        val out = LinkedHashMap<String, Found>()
        for (d in mgr.getConnectedDevices(BluetoothProfile.GATT)) out[d.address] = Found((d.name ?: "HUD") + " (đang nối)", d.address, 0)
        val sc = ad?.bluetoothLeScanner
        if (sc == null || !ad.isEnabled) { onDone(out.values.toList()); return }
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                val n = r.scanRecord?.deviceName ?: r.device.name ?: return
                if (n.startsWith("EVHUD") || n.startsWith("HUD") || n.contains("EVCarHUD")) out[r.device.address] = Found(n, r.device.address, r.rssi)
            }
        }
        scanCb?.let { try { sc.stopScan(it) } catch (_: Exception) {} }
        scanCb = cb
        try { sc.startScan(cb) } catch (_: Exception) {}
        main.postDelayed({
            try { sc.stopScan(cb) } catch (_: Exception) {}
            if (scanCb == cb) scanCb = null
            onDone(out.values.sortedByDescending { it.rssi })
        }, 8000)
    }
}
