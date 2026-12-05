
fun c0(t: TLight.Track, now: Long): Char = t.col?.takeIf { now - t.seenAt < min(t.holdMs, if (it=='G') 700L else 2000L) } ?: '-'
fun main(a: Array<String>) {
    val t = TLight.Track()
    var v = 0; var shownScans = 0; var episodes = 0; var prev: Char? = null; var chon = 0
    val re = Regex("""^(\d\d):(\d\d):(\d\d) DENQ( dem)? \d+ms .* quet (\S+) · ?(.*)$""")
    val lr = Regex("""([RYG])(\d+) @(\d+),(\d+) (\d+)x(\d+)(?: so (\d+))?(?: mui (\w)(\w|\?))?""")
    val sp = Regex("""^\S+ (\d+)km/h""")
    val out = StringBuilder()
    for (l in File(a[0]).readLines()) {
        sp.find(l)?.let { v = it.groupValues[1].toInt() }
        val m = re.find(l) ?: continue
        val g = m.groupValues
        val now = ((g[1].toLong()*60 + g[2].toLong())*60 + g[3].toLong())*1000
        val night = g[4].isNotEmpty()
        val q = g[5]; val qc = if (q == "-") null else q[0]
        val qs = q.substringAfter('/', "").toIntOrNull()
        val lamps = lr.findAll(g[6]).map { x -> val y = x.groupValues
            val cx = y[3].toFloat()/100; val cy = y[4].toFloat()/100
            val w = max(y[5].toFloat(), 0.5f)/100; val h = max(y[6].toFloat(),0.5f)/100
            val ar = y[8].firstOrNull(); val ac = y[9].firstOrNull()?.takeIf { it != '?' }
            TLight.Lamp(y[1][0], y[2].toFloat()/100, cx-w/2, cy-h/2, cx+w/2, cy+h/2, y[7].toIntOrNull(), arrow = ar, arrowCol = ac)
        }.toList()
        t.holdMs = if (v < 3) 3500L else 2000L
        t.update(TLight.Res(qc, qs, lamps, 0, night), now)
        if (t.want != null) chon++
        if (a.size>1) File(a[1]).appendText("${now/1000},${qc ?: '-'},${t.want ?: '-'},${t.trackInfo.substringAfter("candidate=")},${c0(t, now)}\n")
        val c = t.col?.takeIf { now - t.seenAt < min(t.holdMs, if (it=='G') 700L else 2000L) }
        if (c != null) shownScans++
        if (c != null && c != prev) { episodes++; out.append("${g[1]}:${g[2]}:${g[3]} HIEN $c\n") }
        prev = c
    }
    print(out); println("chon=$chon hien_scans=$shownScans lan_hien=$episodes")
}
