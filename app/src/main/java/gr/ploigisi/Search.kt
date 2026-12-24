package gr.ploigisi

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** [tag] is the person's own name for a saved place, such as "Σπίτι". */
data class Place(val name: String, val info: String, val lat: Double, val lon: Double, val tag: String = "") {
    val title get() = tag.ifEmpty { name }
    /** Name and area, for reading aloud. */
    val aloud get() = if (tag.isNotEmpty()) tag else { val a = info.substringAfterLast(" · ", "").substringAfterLast(", "); if (a.isEmpty() || a == name) name else "$name, $a" }
    fun json(): JSONObject = JSONObject().put("n", name).put("i", info).put("a", lat).put("o", lon).put("t", tag)
    companion object { fun of(j: JSONObject) = Place(j.getString("n"), j.getString("i"), j.getDouble("a"), j.getDouble("o"), j.optString("t")) }
}

class Search(c: Context) {
    private val db = SQLiteDatabase.openDatabase(Data.file(c, "search.db").path, null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    private val fives = Regex("(?:^| )(\\d{5}|\\d{3} \\d{2}|\\d{2} \\d{3})$")

    fun find(text: String, lat: Double, lon: Double): List<Place> {
        val n = norm(text)
        if (n.length < 2) return emptyList()
        // A postal code at the end tells which of the many streets of the same name is meant.
        fives.find(n)?.let { m ->
            val code = m.groupValues[1].replace(" ", ""); val at = post(code)
            if (at != null) {
                val rest = n.substring(0, m.range.first).trim()
                if (rest.isEmpty()) return listOf(area(code, at))
                val near = match(rest, at[0], at[1]).ifEmpty { match(rest.split(' ').filterNot { it[0].isDigit() }.joinToString(" "), at[0], at[1]) }
                    .map { it to Geo.dist(it.lat, it.lon, at[0], at[1]) }.filter { it.second < 8000 }.sortedBy { (it.second / 1500).toInt() }
                return near.map { it.first } + area(code, at)
            }
        }
        val r = match(n, lat, lon)
        // Many house numbers are missing from the map; the street itself is the next best thing.
        val plain = n.split(' ').filterNot { it[0].isDigit() }.joinToString(" ")
        if (r.isNotEmpty() || plain.length < 2 || plain == n) return r
        // A number the map lacks: the closest number of that street goes first, under the name that was asked for.
        val near = try { heard(text, lat, lon).places.firstOrNull { p -> p.info.startsWith("Διεύθυνση") } } catch (_: Exception) { null }
        return listOfNotNull(near) + match(plain, lat, lon)
    }

    /** Spoken Greek bends names ("στους Νέους Επιβάτες"), so when nothing fits the endings are cut off. */
    fun spoken(text: String, lat: Double, lon: Double): List<Place> {
        val r = find(text, lat, lon); if (r.isNotEmpty()) return r
        val cut = norm(text).split(' ').joinToString(" ") { if (it.length > 4) it.dropLast(2) else it }
        return find(cut, lat, lon)
    }
    private fun area(code: String, at: DoubleArray) = Place(code.take(3) + " " + code.drop(3), "Ταχυδρομικός κώδικας" + (postArea?.let { " · $it" } ?: ""), at[0], at[1])
    private var postArea: String? = null

    /** The middle of a postal code; an unknown code falls back to the one that shares most of its digits. */
    private fun post(code: String): DoubleArray? {
        for (k in 5 downTo 3) try {
            db.rawQuery("SELECT lat,lon,area FROM post WHERE code BETWEEN ? AND ? ORDER BY ABS(code-?) LIMIT 1", arrayOf(code.take(k).padEnd(5, '0'), code.take(k).padEnd(5, '9'), code)).use {
                if (it.moveToFirst()) { postArea = it.getString(2); return doubleArrayOf(it.getDouble(0), it.getDouble(1)) } }
        } catch (_: Exception) { return null }
        return null
    }

    private fun items(sql: String, args: Array<String>, ph: String = "i.ph"): List<Pair<String, Item>> {
        val out = ArrayList<Pair<String, Item>>()
        db.rawQuery("SELECT i.id,i.name,i.kind,i.area,i.lat,i.lon,i.score,i.nn,$ph FROM $sql", args).use { c ->
            while (c.moveToNext()) out += (c.getString(8) ?: "") to Item(c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getDouble(4), c.getDouble(5), c.getInt(6), c.getString(7)) }
        return out
    }
    /** Maps made before version 3 of the app lack the short street names. */
    private val short by lazy { try { db.rawQuery("SELECT 1 FROM alias LIMIT 1", null).use { it.count > 0 } } catch (_: Exception) { false } }
    /** Compares what was heard with the sound of every name on the map. Reads them all once, on first use. */
    private val finder by lazy {
        val t = System.currentTimeMillis()
        Finder(object : Finder.Source {
            override fun sounds(each: (String) -> Unit) = db.rawQuery("SELECT ph FROM item WHERE ph IS NOT NULL UNION SELECT ph FROM ${if (short) "alias" else "item WHERE ph IS NOT NULL"}", null).use { while (it.moveToNext()) each(it.getString(0)) }
            override fun named(sounds: List<String>) = if (sounds.isEmpty()) emptyList() else sounds.joinToString(",") { "?" }.let { q -> val a = sounds.toTypedArray(); items("item i WHERE i.ph IN ($q) AND i.ph IS NOT NULL", a) + if (!short) emptyList() else items("alias a JOIN item i ON i.id=a.id WHERE a.ph IN ($q)", a, "a.ph") }
            override fun words(match: String) = try { items("fts JOIN item i ON i.id=fts.docid WHERE fts MATCH ? AND i.ph IS NOT NULL LIMIT 400", arrayOf(match)).map { it.second } } catch (_: Exception) { emptyList() }
            override fun post(code: String) = this@Search.post(code)
            override fun number(street: Item, num: Int): Pair<DoubleArray, Int>? {
                // Addresses may carry the first name or not: "Τσιμισκή 43", "Ιωάννη Τσιμισκή 45".
                val w = street.nn.substringAfterLast(' '); val full = Sound.of(street.name); val short = Sound.of(street.nn.substringAfter(' '))
                return items("fts JOIN item i ON i.id=fts.docid WHERE fts MATCH ? AND i.kind='Διεύθυνση' AND i.lat BETWEEN ${street.lat - .025} AND ${street.lat + .025} AND i.lon BETWEEN ${street.lon - .032} AND ${street.lon + .032}", arrayOf(w))
                    .mapNotNull { (_, x) -> val base = Sound.of(x.nn.substringBeforeLast(' ')); if (Sound.alike(base, full) < 90 && Sound.alike(base, short) < 92) null else x.nn.substringAfterLast(' ').takeWhile { it.isDigit() }.toIntOrNull()?.let { n -> doubleArrayOf(x.lat, x.lon) to n } }
                    .filter { abs(it.second - num) <= 10 }.minByOrNull { abs(it.second - num) * 2 + (it.second + num) % 2 }
            }
        }).also { Log.i("Ploigisi", "SOUNDS ${it.size} in ${System.currentTimeMillis() - t}ms") }
    }
    fun ready() { try { finder.size } catch (e: Exception) { Log.e("Ploigisi", "sounds", e) } }

    class Heard(val places: List<Place>, val sure: Boolean)
    fun heard(text: String, lat: Double, lon: Double): Heard {
        val r = finder.find(text, lat, lon)
        return Heard(r.hits.map { h -> Place(h.item.name + (h.num?.let { " $it" } ?: ""), listOf(if (h.num != null) "Διεύθυνση" else h.item.kind, h.item.area).filter { it.isNotEmpty() && it != h.item.name }.joinToString(" · "), h.lat, h.lon) }, r.sure)
    }

    /** Every traffic light, for the spoken directions. */
    fun lights(): Lights = try { db.rawQuery("SELECT lat,lon FROM light", null).use { c -> val a = DoubleArray(c.count); val o = DoubleArray(c.count); var i = 0; while (c.moveToNext()) { a[i] = c.getDouble(0); o[i++] = c.getDouble(1) }; Lights(a, o) } } catch (_: Exception) { Lights(DoubleArray(0), DoubleArray(0)) }
    fun close() = db.close()

    private fun match(n: String, lat: Double, lon: Double): List<Place> {
        val match = n.split(' ').joinToString(" ") { "$it*" }
        return rows("""SELECT i.name,i.kind,i.area,i.lat,i.lon,
            i.score + CASE WHEN i.nn=? THEN 45 WHEN i.nn LIKE '% '||? AND i.kind='Δρόμος' THEN 42 WHEN i.nn LIKE ?||'%' THEN 18 WHEN i.nn LIKE '% '||?||'%' THEN 14 ELSE 0 END
            - CASE WHEN i.score<60 THEN MIN(48,(ABS(i.lat-?)+ABS(i.lon-?))*70) ELSE MIN(25,(ABS(i.lat-?)+ABS(i.lon-?))*12) END AS s
            FROM fts JOIN item i ON i.id=fts.docid WHERE fts MATCH ? ORDER BY s DESC LIMIT 40""",
            arrayOf(n, n, n, n, "$lat", "$lon", "$lat", "$lon", match))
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
        fun norm(s: String) = Sound.norm(s)
    }
}

/** Saved and recent destinations, kept only on this phone. */
class Store(c: Context) {
    private val p = c.getSharedPreferences("places", Context.MODE_PRIVATE)
    private fun read(k: String): List<Place> = JSONArray(p.getString(k, "[]")).let { a -> List(a.length()) { Place.of(a.getJSONObject(it)) } }
    private fun write(k: String, l: List<Place>) = p.edit().putString(k, JSONArray(l.map { it.json() }).toString()).apply()
    private fun same(a: Place, b: Place) = Geo.dist(a.lat, a.lon, b.lat, b.lon) < 15 && (a.name == b.name || a.tag.isNotEmpty() || b.tag.isNotEmpty())

    fun saved() = read("saved")
    fun recent() = read("recent")
    fun isSaved(x: Place) = saved().any { same(it, x) }
    fun save(x: Place, tag: String) = write("saved", listOf(x.copy(tag = tag)) + saved().filterNot { same(it, x) || (tag.isNotEmpty() && it.tag == tag) })
    fun unsave(x: Place) = write("saved", saved().filterNot { same(it, x) })
    fun forget(x: Place) = write("recent", recent().filterNot { same(it, x) })
    /** Puts back what was just removed. */
    fun keep(saved: List<Place>, recent: List<Place>) { write("saved", saved); write("recent", recent) }
    fun visited(x: Place) = write("recent", (listOf(x.copy(tag = "")) + recent().filterNot { same(it, x) }).take(12))

    private val same = mapOf("σπιτι" to listOf("σπιτι", "σπιτι μου", "σπιτακι", "σπιτακι μου"), "εργασια" to listOf("εργασια", "δουλεια", "δουλεια μου", "γραφειο", "γραφειο μου"))
    /** The saved place someone means by "σπίτι", "στη δουλειά" or "στη γιαγιά". */
    fun called(heard: String): Place? {
        val w = Sound.words(heard).dropWhile { it in Finder.lead }.filterNot { it in Finder.lead }; if (w.isEmpty()) return null
        val q = Sound.of(w.joinToString(" "))
        return saved().filter { it.tag.isNotEmpty() }.map { p ->
            val t = Sound.norm(p.tag); val all = listOf(t) + (same.entries.firstOrNull { t == it.key || t in it.value }?.value ?: emptyList())
            var v = all.maxOf { Sound.alike(q, Sound.of(it)) }
            // Part of the name is enough: "γιαγιά" for "Σπίτι γιαγιάς".
            val parts = t.split(' ').map { Sound.of(it) }; if (w.all { x -> parts.any { Sound.alike(it, Sound.of(x)) >= 80 } }) v = maxOf(v, 80.0 + w.size)
            p to v
        }.filter { it.second >= 80 }.maxByOrNull { it.second }?.first
    }
    /** "home" or "work" asked for, but not saved yet. */
    fun missing(heard: String): String? { val t = Sound.words(heard).filterNot { it in Finder.lead }.joinToString(" "); return if (same["σπιτι"]!!.any { it == t }) "Σπίτι" else if (same["εργασια"]!!.any { it == t }) "Εργασία" else null }

    private fun flag(k: String, d: Boolean) = p.getBoolean(k, d); private fun set(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    var tolls: Boolean get() = flag("tolls", true); set(v) = set("tolls", v)
    var mute: Boolean get() = flag("mute", false); set(v) = set("mute", v)
    var solid: Boolean get() = flag("solid", true); set(v) = set("solid", v)     // buildings with height
    var lights: Boolean get() = flag("lights", true); set(v) = set("lights", v)
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()   // 0 automatic, 1 day, 2 night
    var saver: Int get() = p.getInt("saver", 1); set(v) = p.edit().putInt("saver", v).apply()   // 0 never, 1 under 20%, 2 always
    var tilt: Float get() = p.getFloat("tilt", 0f); set(v) = p.edit().putFloat("tilt", v).apply()
    var driveTilt: Float get() = p.getFloat("drivetilt", 48f); set(v) = p.edit().putFloat("drivetilt", v).apply()
    var offered: Boolean get() = flag("offered", false); set(v) = set("offered", v)
}

/** Traffic lights in small squares, so that the ones along a route are found fast. */
class Lights(private val lat: DoubleArray, private val lon: DoubleArray) {
    private val grid = HashMap<Long, MutableList<Int>>()
    private fun key(y: Int, x: Int) = y.toLong() * 100000 + x
    init { for (i in lat.indices) grid.getOrPut(key((lat[i] * 500).toInt(), (lon[i] * 400).toInt())) { ArrayList() } += i }
    val size get() = lat.size
    /** Is there a light on the road from [back] metres before the turn to just after it? */
    fun before(r: Route, at: Int, back: Double = 40.0): Boolean {
        if (lat.isEmpty()) return false
        val m = r.cum[at]; val y = (r.lat[at] * 500).toInt(); val x = (r.lon[at] * 400).toInt(); val k = Math.cos(Math.toRadians(r.lat[at]))
        for (a in y - 1..y + 1) for (b in x - 1..x + 1) for (i in grid[key(a, b)] ?: continue) {
            var j = at; while (j > 0 && r.cum[j] > m - back) j--
            while (j < r.lat.size - 1 && r.cum[j] < m + 12) {
                val px = (lon[i] - r.lon[j]) * k; val py = lat[i] - r.lat[j]; val dx = (r.lon[j + 1] - r.lon[j]) * k; val dy = r.lat[j + 1] - r.lat[j]; val q = dx * dx + dy * dy
                val t = if (q == 0.0) 0.0 else ((px * dx + py * dy) / q).coerceIn(0.0, 1.0); val along = r.cum[j] + t * (r.cum[j + 1] - r.cum[j])
                if (Math.hypot(px - t * dx, py - t * dy) * 111195 < 6 && along >= m - back && along <= m + 12) return true
                j++
            }
        }
        return false
    }
}
