import com.evcarhud.adas.Fusion
import com.evcarhud.adas.Fcw
import com.evcarhud.adas.Op
import java.io.File
import kotlin.math.roundToInt

/** Doc file .txt (python chuyen tu JSON benchmark), chay Fusion + Fcw nhu AdasService, ghi ket qua tung buoc. */
fun main(args: Array<String>) {
    val lines = File(args[0]).readLines()
    val hdr = lines[0].split(' ')
    val w = hdr[0].toInt(); val h = hdr[1].toInt(); val f = hdr[2].toDouble(); val pitch = hdr[3].toDouble(); val yaw = hdr[4].toDouble()
    val cam = Op.Cam(w, h, f, pitch, yaw, 0.0, true)
    val fus = Fusion()
    val old = Fcw(true); val neu = Fcw(false)
    var poseKmh = 0f
    var last: Op.Out? = null
    val out = File(args[1]).bufferedWriter()
    for (ln in lines.drop(1)) {
        val p = ln.split(' ')
        val tMs = (p[1].toDouble() * 1000).roundToInt().toLong()
        if (p[0] == "D") {
            val n = p[2].toInt(); val bs = ArrayList<Fusion.Box>()
            for (i in 0 until n) { val b = 3 + i * 6
                bs += Fusion.Box(p[b + 5].toInt(), p[b + 4].toFloat(), p[b].toFloat(), p[b + 1].toFloat(), p[b + 2].toFloat(), p[b + 3].toFloat()) }
            val o = last
            synchronized(fus) { fus.onDets(bs, tMs, cam, o, maxOf(0f, poseKmh / 3.6f), o?.poseRz ?: 0f) }
            continue
        }
        // O: t + so lieu
        val v = p.drop(2).map { it.toFloat() }
        var k = 0
        fun nx() = v[k++]
        val o = Op.Out()
        o.leadProb = nx(); o.leadX = nx(); o.leadY = nx(); o.leadV = nx(); o.poseVx = nx(); o.poseRz = nx(); o.desireL = nx(); o.desireR = nx()
        val planOk = nx() > 0.5f
        for (i in 0..3) o.laneProb[i] = nx()
        for (i in 0..3) for (j in 0 until Op.N) o.laneY[i][j] = nx()
        for (i in 0..3) for (j in 0 until Op.N) o.laneZ[i][j] = nx()
        for (i in 0..3) for (j in 0 until Op.N) o.laneStd[i][j] = nx()
        for (i in 0..1) for (j in 0 until Op.N) o.edgeY[i][j] = nx()
        for (i in 0..1) for (j in 0 until Op.N) o.edgeZ[i][j] = nx()
        for (i in 0..1) for (j in 0 until Op.N) o.edgeStd[i][j] = nx()
        if (planOk) { for (j in 0 until Op.N) o.planX[j] = nx(); for (j in 0 until Op.N) o.planY[j] = nx(); for (j in 0 until Op.N) o.planZ[j] = nx(); o.planOk = true }
        last = o
        poseKmh = 0.8f * poseKmh + 0.2f * o.poseVx * 3.6f
        val vK = maxOf(0f, poseKmh)
        // V156: xe truoc = openpilot
        val oldLead = if (o.leadProb > 0.5f && o.leadX > 0) o.leadX else null
        val lvOld = old.level(oldLead, o.leadV, Float.NaN, o.poseVx, vK, 1, true, tMs, false)
        val r: Fusion.Res
        synchronized(fus) { fus.onOp(o, tMs); r = fus.decide(o, tMs, vK / 3.6f, o.poseRz, true) }
        val lvNew = neu.level(r.leadM, Float.NaN, r.leadV ?: Float.NaN, o.poseVx, vK, 1, true, tMs, false, r.cutIn != null, r.leadSrc == 'Y')
        val sb = StringBuilder()
        sb.append("R ${p[1]} ${"%.1f".format(vK)} ${oldLead?.let { "%.1f".format(it) } ?: "-"} $lvOld ${old.ttc?.let { "%.1f".format(it) } ?: "-"}")
        sb.append(" ${r.leadM?.let { "%.1f".format(it) } ?: "-"} ${r.leadSrc} ${r.leadId} $lvNew ${neu.ttc?.let { "%.1f".format(it) } ?: "-"} ${r.cutIn?.id ?: -1} ${r.cross}")
        sb.append(" ${r.laneMax.joinToString(",") { "%.0f".format(it) }} ${r.edgeMax.joinToString(",") { "%.0f".format(it) }} ${"%.0f".format(r.pathMax)} ${if (r.junction) 1 else 0} ${"%.3f".format(fus.dPitch)}")
        sb.append(" ${r.planY.joinToString(",") { "%.2f".format(it) }} ${r.planX.joinToString(",") { "%.1f".format(it) }}")
        sb.append(" ${r.events.trim().replace(' ', '+').ifEmpty { "-" }} ${r.tracks.size}")
        for (t in r.tracks) sb.append(" ${t.id},${t.cls},${t.role},${"%.3f".format(t.x1)},${"%.3f".format(t.y1)},${"%.3f".format(t.x2)},${"%.3f".format(t.y2)},${"%.1f".format(t.X)},${"%.2f".format(t.Y)},${"%.1f".format(t.vX)},${"%.2f".format(t.vY)},${if (t.inPath) 1 else 0}")
        out.write(sb.toString()); out.newLine()
    }
    out.close()
    System.err.println(fus.stats())
}
