package com.evcarhud.adas

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.content.Context
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.EnumSet

/**
 * P2 (03/12): do hieu nang AI tren chinh may (Snapdragon): YOLO xe (xe-coco 640x224) va openpilot vision,
 * moi kieu chay: CPU 1/2/4 nhan, XNNPACK, NNAPI (NPU/GPU cua hang) fp16/fp32. Chi chay khi dung xe (nang may ~1 phut):
 * MainActivity tu choi khi > 3 km/h, tam dung openpilot + YOLO xe cua AdasService (benchHold) trong luc do, xe chay lai (> 5 km/h) thi huy.
 * Ket qua: trung vi ms / lan, hoac loi. Khong doi cau hinh app; nguoi dung doc ket qua de chot.
 */
object Bench {
    private class Cfg(val name: String, val make: () -> OrtSession.SessionOptions)

    private fun cpu(n: Int) = Cfg("CPU $n nhân") { OrtSession.SessionOptions().apply { setIntraOpNumThreads(n); setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT) } }
    private val CFGS = listOf(
        cpu(1), cpu(2), cpu(4),
        Cfg("XNNPACK 2") { OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); addXnnpack(mapOf("intra_op_num_threads" to "2")) } },
        Cfg("NNAPI fp16 (NPU/GPU)") { OrtSession.SessionOptions().apply { addNnapi(EnumSet.of(NNAPIFlags.USE_FP16, NNAPIFlags.CPU_DISABLED)) } },
        Cfg("NNAPI fp32") { OrtSession.SessionOptions().apply { addNnapi(EnumSet.of(NNAPIFlags.CPU_DISABLED)) } },
    )

    /** Huy giua chung (xe bat dau chay): nem loi nay, MainActivity bao "da dung". */
    class Aborted : RuntimeException("dừng đo vì xe đang chạy")
    /** Chi 1 lan do tai 1 thoi diem (review Codex 05/12: 2 luong do song song, luong xong truoc tha benchHold som). */
    val running = java.util.concurrent.atomic.AtomicBoolean(false)

    /** abort(): goi giua moi cau hinh; true = xe chay lai -> dung ngay, tra may cho ADAS. */
    fun run(ctx: Context, abort: () -> Boolean = { false }, progress: (String) -> Unit): String {
        val env = OrtEnvironment.getEnvironment()
        val soc = if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else android.os.Build.HARDWARE
        val sb = StringBuilder("Đo trên ${android.os.Build.MODEL} ($soc):\n")
        // YOLO xe toan khung (VehDet)
        val yolo = try { ctx.assets.open("xe-coco.onnx").use { it.readBytes() } } catch (e: Exception) { null }
        if (yolo != null) {
            sb.append("\nYOLO xe 640x224 (VehDet):\n")
            val inp = FloatBuffer.allocate(3 * 224 * 640).also { for (i in 0 until it.capacity()) it.put(i, 114f) }
            for (c in CFGS) {
                if (abort()) throw Aborted()
                progress("YOLO · ${c.name}…")
                sb.append("  ${c.name}: ").append(time(10, abort) { s -> OnnxTensor.createTensor(env, inp.also { it.rewind() }, longArrayOf(1, 3, 224, 640)).use { t -> s.run(mapOf("images" to t)).close() } }
                    .let { f -> try { env.createSession(yolo, c.make()).use { s -> f(s) } } catch (e: Aborted) { throw e } catch (e: Throwable) { "lỗi (${e.message?.take(40)})" } }).append('\n')
            }
        }
        // openpilot vision (44 MB): bo CPU 1 nhan cho nhanh
        val vf = OpModel.asset(ctx, "driving_vision.onnx")
        val img = try { ctx.assets.open("selftest_img.u8").use { it.readBytes() } } catch (_: Exception) { null }
        val big = try { ctx.assets.open("selftest_big.u8").use { it.readBytes() } } catch (_: Exception) { null }
        if (vf != null && img != null && big != null) {
            sb.append("\nOpenpilot vision:\n")
            val ib = ByteBuffer.allocateDirect(img.size).put(img); val bb = ByteBuffer.allocateDirect(big.size).put(big)
            val shape = longArrayOf(1, 12, 128, 256)
            for (c in CFGS.drop(1)) {
                if (abort()) throw Aborted()
                progress("Openpilot · ${c.name}…")
                sb.append("  ${c.name}: ").append(time(5, abort) { s ->
                    ib.rewind(); bb.rewind()
                    OnnxTensor.createTensor(env, ib, shape, OnnxJavaType.UINT8).use { ti -> OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.UINT8).use { tb ->
                        s.run(mapOf("img" to ti, "big_img" to tb)).close() } }
                }.let { f -> try { env.createSession(vf.absolutePath, c.make()).use { s -> f(s) } } catch (e: Aborted) { throw e } catch (e: Throwable) { "lỗi (${e.message?.take(40)})" } }).append('\n')
            }
        }
        sb.append("\nGhi chú: NNAPI fp16 sai số lớn với openpilot trên một số máy (app tự đối chiếu CPU khi chạy thật).")
        return sb.toString()
    }

    /** Tra ve ham: chay 2 lan khoi dong + n lan do, trung vi ms. */
    /** abort kiem tra truoc MOI lan suy luan: xe chay lai giua 1 cau hinh cung dung ngay (review Codex 05/12). */
    private fun time(n: Int, abort: () -> Boolean, body: (OrtSession) -> Unit): (OrtSession) -> String = { s ->
        repeat(2) { if (abort()) throw Aborted(); body(s) }
        val ms = LongArray(n) { if (abort()) throw Aborted(); val t0 = SystemClock.elapsedRealtime(); body(s); SystemClock.elapsedRealtime() - t0 }
        ms.sort(); "${ms[n / 2]} ms (nhanh nhất ${ms[0]})"
    }
}
