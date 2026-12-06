package com.varietytech.tradejournal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

val TIMEFRAMES = listOf("Monthly", "Weekly", "Daily", "4H", "1H")
const val OUTCOME = "Outcome"
val RESULTS = listOf("Win", "Loss", "BE", "Open")
val UNITS = listOf("pips", "$", "R", "%")

data class Trade(
    val id: String = UUID.randomUUID().toString(),
    val pair: String = "",
    val date: String = LocalDate.now().toString(),
    val direction: String = "Buy",
    val analysis: Map<String, String> = emptyMap(),
    /** Slot (a timeframe or [OUTCOME]) to photo file name in [Store.photosDir]. */
    val photos: Map<String, String> = emptyMap(),
    val result: String = "Open",
    val pnl: String = "",
    val unit: String = "pips",
    val outcome: String = "",
    val improvement: String = "",
    val updated: Long = 0,
) {
    /** P/L is typed as a plain amount; a Loss always counts as negative. */
    val signedPnl: Double?
        get() = pnl.toDoubleOrNull()?.let { if (result == "Loss") -kotlin.math.abs(it) else it }
}

private fun Trade.toJson() = JSONObject().apply {
    put("id", id); put("pair", pair); put("date", date); put("direction", direction)
    put("analysis", JSONObject(analysis)); put("photos", JSONObject(photos))
    put("result", result); put("pnl", pnl); put("unit", unit)
    put("outcome", outcome); put("improvement", improvement); put("updated", updated)
}

private fun JSONObject.strMap(k: String): Map<String, String> =
    optJSONObject(k)?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: emptyMap()

private fun tradeFrom(o: JSONObject) = Trade(
    o.getString("id"), o.optString("pair"), o.optString("date"), o.optString("direction", "Buy"),
    o.strMap("analysis"), o.strMap("photos"), o.optString("result", "Open"), o.optString("pnl"),
    o.optString("unit", "pips"), o.optString("outcome"), o.optString("improvement"), o.optLong("updated"),
)

/** Everything lives in the app's private storage: one JSON file per trade plus JPEG photos. */
class Store(private val ctx: Context) {
    private val tradesDir = File(ctx.filesDir, "trades").apply { mkdirs() }
    val photosDir = File(ctx.filesDir, "photos").apply { mkdirs() }

    fun all(): List<Trade> = tradesDir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { tradeFrom(JSONObject(it.readText())) }.getOrNull() }
        .sortedWith(compareByDescending<Trade> { it.date }.thenByDescending { it.updated })

    fun save(t: Trade) {
        val tmp = File(tradesDir, "${t.id}.tmp")
        tmp.writeText(t.copy(updated = System.currentTimeMillis()).toJson().toString())
        tmp.renameTo(File(tradesDir, "${t.id}.json"))
        cleanPhotos()
    }

    fun delete(t: Trade) {
        File(tradesDir, "${t.id}.json").delete()
        cleanPhotos()
    }

    /** Removes photos no saved trade points to (replaced, removed, or picked then discarded). */
    fun cleanPhotos() {
        val used = all().flatMap { it.photos.values }.toSet()
        photosDir.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    /** Copies a picked image in, scaled down so the longest side stays under 4096 px. */
    fun importPhoto(uri: Uri): String? {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds, 2048) }
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val name = "${UUID.randomUUID()}.jpg"
        File(photosDir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return name
    }

    fun exportTo(uri: Uri) {
        ctx.contentResolver.openOutputStream(uri)!!.use { os ->
            ZipOutputStream(os).use { z ->
                for (dir in listOf(tradesDir, photosDir)) dir.listFiles().orEmpty()
                    .filter { it.extension != "tmp" }
                    .forEach { f ->
                        z.putNextEntry(ZipEntry("${dir.name}/${f.name}"))
                        f.inputStream().use { it.copyTo(z) }
                        z.closeEntry()
                    }
            }
        }
    }

    /** Merges a backup in (same trade id is overwritten). Returns the number of trades read. */
    fun importFrom(uri: Uri): Int {
        var n = 0
        ctx.contentResolver.openInputStream(uri)!!.use { ins ->
            ZipInputStream(ins).use { z ->
                generateSequence { z.nextEntry }.forEach { e ->
                    val parts = e.name.split('/')
                    if (parts.size == 2 && parts[1].isNotBlank() && !parts[1].startsWith(".")) {
                        val dir = when (parts[0]) { "trades" -> tradesDir; "photos" -> photosDir; else -> null }
                        if (dir != null) {
                            File(dir, parts[1]).outputStream().use { z.copyTo(it) }
                            if (dir == tradesDir) n++
                        }
                    }
                }
            }
        }
        return n
    }
}

private fun sampleFor(o: BitmapFactory.Options, max: Int): Int {
    var s = 1
    while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
    return s
}

fun loadBitmap(f: File, max: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, bounds)
    return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds, max) })
}
