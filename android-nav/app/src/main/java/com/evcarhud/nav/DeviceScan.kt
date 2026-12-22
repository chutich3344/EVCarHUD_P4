package com.evcarhud.nav

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File

/**
 * Quet cau hinh dien thoai: chip, RAM, nhan CPU, bo tang toc AI du doan theo hang chip, do nhanh CPU (nhan ma tran),
 * roi xep hang may A/B/C cho lop AI lan duong tu camera (giai doan 2: chay thu tung bo xu ly bang ONNX Runtime).
 */
object DeviceScan {
    fun run(ctx: Context): JSONObject {
        val am = ctx.getSystemService(ActivityManager::class.java)!!
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim() else Build.HARDWARE
        val cores = Runtime.getRuntime().availableProcessors()
        val maxKhz = (0 until cores).mapNotNull { i ->
            try { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() } catch (_: Exception) { null }
        }.maxOrNull() ?: 0L
        val s = (soc + " " + Build.HARDWARE + " " + Build.BOARD).lowercase()
        val npu = when {
            s.contains("qualcomm") || s.contains("qcom") || Regex("sm\\d{4}").containsMatchIn(s) -> "Qualcomm Hexagon NPU · QNN / NNAPI"
            s.contains("mediatek") || s.contains("mt6") || s.contains("dimensity") -> "MediaTek APU · NeuroPilot / NNAPI"
            s.contains("google") || s.contains("tensor") || s.contains("gs") && Build.MANUFACTURER.equals("Google", true) -> "Google TPU · LiteRT / NNAPI"
            s.contains("samsung") || s.contains("exynos") || s.contains("s5e") -> "Samsung NPU · ENN / NNAPI"
            s.contains("unisoc") || s.contains("ums") -> "Unisoc NPU (yếu) · NNAPI"
            else -> "Không rõ · dùng GPU/CPU"
        }
        // do nhanh CPU: nhan ma tran 192x192 float, 3 lan lay nhanh nhat
        val n = 192
        val a = FloatArray(n * n) { (it % 7) * 0.1f }; val b = FloatArray(n * n) { (it % 5) * 0.2f }; val c = FloatArray(n * n)
        var best = Long.MAX_VALUE
        repeat(6) {                                       // 2 lan dau de JIT bien dich, lay lan nhanh nhat
            val t0 = System.nanoTime()
            for (i in 0 until n) for (k in 0 until n) { val av = a[i * n + k]; val bo = k * n; val co = i * n; for (j in 0 until n) c[co + j] += av * b[bo + j] }
            best = minOf(best, System.nanoTime() - t0)
        }
        val gflops = 2.0 * n * n * n / best
        val ramGb = mi.totalMem / 1e9
        val tier = when {
            npu.startsWith("Qualcomm") && ramGb >= 7.5 || gflops > 3.0 -> "A"
            ramGb >= 5.5 && gflops > 1.5 -> "B"
            else -> "C"
        }
        val advice = when (tier) {
            "A" -> "Máy mạnh: chạy AI làn + biển trên NPU, 15–20 khung/giây, ít nóng."
            "B" -> "Máy khá: AI làn trên GPU/NPU 10–15 khung/giây; nên tắt bớt nhận diện biển khi nóng."
            else -> "Máy yếu: chỉ dẫn đường + Waze; AI làn có thể giật (dưới 8 khung/giây)."
        }
        return JSONObject()
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("android", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            .put("soc", soc).put("cores", cores).put("ghz", "%.2f".format(maxKhz / 1e6))
            .put("ram", "%.1f GB".format(ramGb)).put("npu", npu).put("nnapi", Build.VERSION.SDK_INT >= 27)
            .put("gflops", "%.2f".format(gflops)).put("tier", tier).put("advice", advice)
            .put("abi", Build.SUPPORTED_ABIS.joinToString(", "))
            .put("dualWifi", CamWifi(ctx).dual())
    }
}
