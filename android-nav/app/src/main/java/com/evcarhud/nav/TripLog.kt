package com.evcarhud.nav

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 23/12: "Ghi log chuyen di" - moi giay 1 dong JSON (vi tri, toc do, bien, tuyen, the re GMaps, goi gui HUD, hang doi BLE...)
 * de anh Kevin chay xe that roi gui lai: kiem tra che do Google Maps, bien uoc tinh, do tre ban do / dinh vi.
 * File: <bo nho app>/logs/trip-YYYYMMDD-HHmm.jsonl; chia se qua LogProvider (khong can quyen bo nho).
 */
object TripLog {
    private var dir: File? = null
    private var w: FileWriter? = null
    var file: File? = null; private set
    var startedAt = 0L; private set
    val on get() = w != null

    private var ver = ""
    fun init(ctx: Context) {
        if (dir == null) dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "logs").apply { mkdirs() }
        if (ver.isEmpty()) ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
    }

    fun start() {
        if (on) return
        val d = dir ?: return
        d.listFiles()?.sortedBy { it.lastModified() }?.dropLast(9)?.forEach { it.delete() }     // giu 10 file gan nhat
        val f = File(d, "trip-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".jsonl")
        file = f; w = FileWriter(f, true); startedAt = System.currentTimeMillis()
        ev("bat_dau_ghi", JSONObject().put("app", ver))
    }

    fun stop() { ev("dung_ghi", JSONObject()); try { w?.close() } catch (_: Exception) {}; w = null }

    fun line(o: JSONObject) {
        val x = w ?: return
        try { x.write(o.put("t", System.currentTimeMillis()).toString()); x.write("\n"); x.flush() } catch (_: Exception) { stop() }
        if ((file?.length() ?: 0) > 40L * 1024 * 1024) stop()                // tran 40 MB thi dung
    }

    fun ev(kind: String, o: JSONObject) = line(o.put("ev", kind))

    fun status(): JSONObject {
        val f = file
        return JSONObject().put("on", on).put("file", f?.name ?: "").put("kb", ((f?.length() ?: 0) / 1024).toInt())
            .put("min", if (on) ((System.currentTimeMillis() - startedAt) / 60000).toInt() else 0)
    }

    fun latest(): File? = file ?: dir?.listFiles()?.maxByOrNull { it.lastModified() }
    fun byName(n: String): File? = dir?.let { File(it, n) }?.takeIf { it.exists() && !n.contains('/') }
}

/** Cho app khac (Zalo, Gmail, Drive...) doc file log khi chia se. */
class LogProvider : ContentProvider() {
    override fun onCreate(): Boolean { context?.let { TripLog.init(it) }; return true }
    private fun f(uri: Uri) = TripLog.byName(uri.lastPathSegment ?: "")
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? =
        f(uri)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun getType(uri: Uri) = "application/json"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
        val x = f(uri)
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        if (x != null) c.addRow(arrayOf<Any>(x.name, x.length()))
        return c
    }
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
