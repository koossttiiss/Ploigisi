package gr.ploigisi

import android.content.Context
import java.io.File
import org.tukaani.xz.XZInputStream

/**
 * Routing tiles and the search database need real files, so they are unpacked from the APK once.
 * data.txt holds one line per file: name, unpacked size, and the build it came from.
 */
object Data {
    private val files = listOf("valhalla.tar", "search.db")
    fun file(c: Context, name: String) = File(c.noBackupFilesDir, name)

    private fun stamp(c: Context) = c.assets.open("data.txt").bufferedReader().use { it.readText().trim() }

    fun ready(c: Context): Boolean {
        val s = file(c, "data.txt")
        return s.exists() && s.readText() == stamp(c) && files.all { file(c, it).length() > 0 }
    }

    /** Runs on a worker thread. Returns null when fine, else a message for the user. */
    fun install(c: Context, progress: (Int) -> Unit): String? {
        try {
            file(c, "data.txt").delete()
            val total = stamp(c).lines().sumOf { it.split(" ")[1].toLong() }
            val have = files.sumOf { file(c, it).length() }
            if (c.noBackupFilesDir.usableSpace + have < total + 50_000_000)
                return "Δεν υπάρχει αρκετός χώρος. Ελευθέρωσε ${total / 1_000_000 + 50} MB και άνοιξε ξανά την εφαρμογή."
            var done = 0L; var last = -1
            val buf = ByteArray(1 shl 20)
            for (n in files) {
                file(c, n).delete()
                XZInputStream(java.io.BufferedInputStream(c.assets.open("${n.substringBefore('.')}.bin"), 1 shl 16)).use { i -> file(c, n).outputStream().use { o ->
                    while (true) {
                        val r = i.read(buf); if (r < 0) break
                        o.write(buf, 0, r); done += r
                        val p = (done * 100 / total).toInt(); if (p != last) { last = p; progress(p) }
                    }
                } }
            }
            file(c, "data.txt").writeText(stamp(c))
            return null
        } catch (e: Exception) {
            return "Οι χάρτες δεν ετοιμάστηκαν: ${e.message}"
        }
    }
}
