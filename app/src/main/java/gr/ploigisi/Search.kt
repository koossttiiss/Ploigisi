package gr.ploigisi

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

data class Place(val name: String, val info: String, val lat: Double, val lon: Double) {
    fun json(): JSONObject = JSONObject().put("n", name).put("i", info).put("a", lat).put("o", lon)
    companion object { fun of(j: JSONObject) = Place(j.getString("n"), j.getString("i"), j.getDouble("a"), j.getDouble("o")) }
}

class Search(c: Context) {
    private val db = SQLiteDatabase.openDatabase(Data.file(c, "search.db").path, null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    fun find(text: String, lat: Double, lon: Double): List<Place> {
        val n = norm(text)
        if (n.length < 2) return emptyList()
        val r = match(n, lat, lon)
        // Many house numbers are missing from the map; the street itself is the next best thing.
        val plain = n.split(' ').filterNot { it[0].isDigit() }.joinToString(" ")
        return if (r.isEmpty() && plain.length > 1 && plain != n) match(plain, lat, lon) else r
    }

    /** Spoken Greek bends names ("στους Νέους Επιβάτες"), so when nothing fits the endings are cut off. */
    fun spoken(text: String, lat: Double, lon: Double): List<Place> {
        val r = find(text, lat, lon); if (r.isNotEmpty()) return r
        val cut = norm(text).split(' ').joinToString(" ") { if (it.length > 4) it.dropLast(2) else it }
        return find(cut, lat, lon)
    }
    fun close() = db.close()

    private fun match(n: String, lat: Double, lon: Double): List<Place> {
        val match = n.split(' ').joinToString(" ") { "$it*" }
        return rows("""SELECT i.name,i.kind,i.area,i.lat,i.lon,
            i.score + CASE WHEN i.nn=? THEN 45 WHEN i.nn LIKE ?||'%' THEN 18 WHEN i.nn LIKE '% '||?||'%' THEN 10 ELSE 0 END
            - CASE WHEN i.score<60 THEN MIN(48,(ABS(i.lat-?)+ABS(i.lon-?))*70) ELSE MIN(25,(ABS(i.lat-?)+ABS(i.lon-?))*12) END AS s
            FROM fts JOIN item i ON i.id=fts.docid WHERE fts MATCH ? ORDER BY s DESC LIMIT 40""",
            arrayOf(n, n, n, "$lat", "$lon", "$lat", "$lon", match))
    }

    fun nearby(kind: String, lat: Double, lon: Double): List<Place> =
        rows("""SELECT name,kind,area,lat,lon FROM item WHERE kind=? AND lat BETWEEN ?-0.6 AND ?+0.6 AND lon BETWEEN ?-0.8 AND ?+0.8
            ORDER BY (lat-?)*(lat-?)+(lon-?)*(lon-?)*0.6 LIMIT 40""",
            arrayOf(kind, "$lat", "$lat", "$lon", "$lon", "$lat", "$lat", "$lon", "$lon"))

    /** Closest known name for a point pressed on the map. */
    fun near(lat: Double, lon: Double): Place? =
        rows("""SELECT name,kind,area,lat,lon FROM item WHERE lat BETWEEN ?-0.003 AND ?+0.003 AND lon BETWEEN ?-0.004 AND ?+0.004
            ORDER BY (lat-?)*(lat-?)+(lon-?)*(lon-?)*0.6 LIMIT 1""",
            arrayOf("$lat", "$lat", "$lon", "$lon", "$lat", "$lat", "$lon", "$lon")).firstOrNull()

    private fun rows(sql: String, args: Array<String>): List<Place> {
        val out = ArrayList<Place>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val a = c.getDouble(3); val o = c.getDouble(4)
                val info = listOf(c.getString(1), c.getString(2)).filter { it.isNotEmpty() && it != c.getString(0) }.joinToString(" · ")
                out += Place(c.getString(0), info, a, o)
            }
        }
        return out
    }

    companion object {
        fun norm(s: String): String {
            val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace('ς', 'σ')
            return Regex("[\\p{L}\\p{N}_]+").findAll(d).joinToString(" ") { it.value }
        }
    }
}

/** Saved and recent destinations, kept only on this phone. */
class Store(c: Context) {
    private val p = c.getSharedPreferences("places", Context.MODE_PRIVATE)
    private fun read(k: String): List<Place> = JSONArray(p.getString(k, "[]")).let { a -> List(a.length()) { Place.of(a.getJSONObject(it)) } }
    private fun write(k: String, l: List<Place>) = p.edit().putString(k, JSONArray(l.map { it.json() }).toString()).apply()
    private fun same(a: Place, b: Place) = Geo.dist(a.lat, a.lon, b.lat, b.lon) < 15 && a.name == b.name

    fun saved() = read("saved")
    fun recent() = read("recent")
    fun isSaved(x: Place) = saved().any { same(it, x) }
    fun toggle(x: Place) = write("saved", if (isSaved(x)) saved().filterNot { same(it, x) } else listOf(x) + saved())
    fun visited(x: Place) = write("recent", (listOf(x) + recent().filterNot { same(it, x) }).take(12))
    var tolls: Boolean get() = p.getBoolean("tolls", true); set(v) = p.edit().putBoolean("tolls", v).apply()
    var mute: Boolean get() = p.getBoolean("mute", false); set(v) = p.edit().putBoolean("mute", v).apply()
}
