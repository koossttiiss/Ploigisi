package gr.ploigisi

import android.content.Context
import org.json.JSONObject
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** One edition of the maps, or of the speech engine, as described by its json file. */
class Maps(val json: JSONObject) {
    class Part(val name: String, val asset: String, val bytes: Long, val raw: Long, val sha256: String, val file: String)
    val id: String = json.getString("id")
    val format = json.getInt("format")
    val parts = json.getJSONArray("files").let { a -> List(a.length()) { val f = a.getJSONObject(it); Part(f.getString("name"), f.getString("asset"), f.getLong("bytes"), f.getLong("raw"), f.getString("sha256"), f.optString("file", when (f.getString("name")) { "valhalla.bin" -> "valhalla.tar"; "search.bin" -> "search.db"; else -> f.getString("name") })) } }
    val bytes get() = parts.sumOf { it.bytes }
    fun newerThan(o: String?) = o == null || compareValuesBy(key(id), key(o), { it.first }, { it.second }) > 0
    companion object {
        const val FORMAT = 1
        private fun key(i: String) = i.take(10) to (i.drop(11).toIntOrNull() ?: 0)
        private val months = listOf("Ιανουάριος", "Φεβρουάριος", "Μάρτιος", "Απρίλιος", "Μάιος", "Ιούνιος", "Ιούλιος", "Αύγουστος", "Σεπτέμβριος", "Οκτώβριος", "Νοέμβριος", "Δεκέμβριος")
        fun label(id: String?): String = try { "${months[id!!.substring(5, 7).toInt() - 1]} ${id.take(4)}" } catch (_: Exception) { "" }
    }
}

/**
 * Every edition lives in its own folder, maps-<id>. The pointer in current.txt moves only when
 * a folder is complete, so a stopped update never touches the maps in use.
 */
object Data {
    private fun home(c: Context) = c.noBackupFilesDir
    private fun dir(c: Context, id: String) = File(home(c), "maps-$id")

    fun bundled(c: Context) = Maps(JSONObject(c.assets.open("maps.json").bufferedReader().use { it.readText() }))

    fun current(c: Context): String? {
        val p = File(home(c), "current.txt"); if (!p.exists()) return null
        val id = p.readText().trim()
        return id.takeIf { File(dir(c, it), "valhalla.tar").length() > 0 && File(dir(c, it), "search.db").length() > 0 }
    }
    fun file(c: Context, name: String) = File(dir(c, current(c) ?: error("no maps")), name)
    fun ready(c: Context): Boolean { val id = current(c) ?: return false; return !bundled(c).newerThan(id) }

    /** Address of the drawn map: a downloaded file, or the one inside the APK. */
    fun tiles(c: Context): String = file(c, "greece.pmtiles").let { if (it.exists()) "pmtiles://file://${it.path}" else "pmtiles://asset://greece.pmtiles" }

    private fun point(c: Context, id: String) {
        val t = File(home(c), "current.tmp"); t.writeText(id); check(t.renameTo(File(home(c), "current.txt")))
    }
    /** Removes every edition but the one in use, and what version 1 of the app left behind. */
    fun tidy(c: Context, keep: String?) {
        home(c).listFiles()?.forEach { if ((it.name.startsWith("maps-") && it.name != "maps-$keep") || it.name in setOf("valhalla.tar", "search.db", "data.txt", "valhalla.json")) it.deleteRecursively() }
    }

    /** Test builds: makes the maps in use look years old, to try an update. */
    fun pretendOld(c: Context) { val id = current(c) ?: return; val old = "2020-01-01-1"; if (dir(c, id).renameTo(dir(c, old))) point(c, old) }

    /** First run, or a new app with newer maps inside. Returns null when fine, else a message. */
    fun install(c: Context, progress: (Int) -> Unit): String? = try {
        val m = bundled(c)
        tidy(c, null) // frees the old maps first: the new ones are already in the APK
        val need = m.parts.filter { it.name.endsWith(".bin") }
        if (home(c).usableSpace < need.sumOf { it.raw } + 50_000_000) "Δεν υπάρχει αρκετός χώρος. Ελευθέρωσε ${need.sumOf { it.raw } / 1_000_000 + 50} MB και άνοιξε ξανά την εφαρμογή."
        else { unpack(c, m, need, progress) { c.assets.open(it.name) }; null }
    } catch (e: Exception) { "Οι χάρτες δεν ετοιμάστηκαν: ${e.message}" }

    /** Checks, unpacks and switches to a downloaded edition. Throws and leaves the old one in use when anything is wrong. */
    fun apply(c: Context, m: Maps, from: File, progress: (Int) -> Unit) = unpack(c, m, m.parts, progress) { File(from, it.name).inputStream() }

    private fun unpack(c: Context, m: Maps, parts: List<Maps.Part>, progress: (Int) -> Unit, open: (Maps.Part) -> InputStream) {
        val d = dir(c, m.id)
        try { write(d, parts, progress, open); point(c, m.id) } catch (e: Exception) { d.deleteRecursively(); throw e }
    }

    /** Checks and unpacks every part into an empty folder. */
    fun write(d: File, parts: List<Maps.Part>, progress: (Int) -> Unit, open: (Maps.Part) -> InputStream) {
        d.deleteRecursively(); check(d.mkdirs())
        val total = parts.sumOf { it.raw }; var done = 0L; var last = -1
        val buf = ByteArray(1 shl 20)
        for (p in parts) {
            val sum = MessageDigest.getInstance("SHA-256")
            val src = DigestInputStream(open(p).buffered(1 shl 16), sum); var size = 0L
            src.use { s ->
                val i: InputStream = if (p.name.endsWith(".bin")) XZInputStream(s) else s
                File(d, p.file).outputStream().use { o ->
                    while (true) {
                        val r = i.read(buf); if (r < 0) break
                        o.write(buf, 0, r); size += r; done += r
                        val q = (done * 100 / total).toInt(); if (q != last) { last = q; progress(q) }
                    }
                    o.fd.sync()
                }
                while (s.read(buf) >= 0) { /* the checksum covers the whole file */ }
            }
            check(size == p.raw && sum.digest().joinToString("") { "%02x".format(it) } == p.sha256) { "χαλασμένο αρχείο ${p.name}" }
        }
    }
}
