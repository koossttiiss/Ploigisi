package gr.ploigisi

import android.content.Context
import com.valhalla.valhalla.Valhalla
import org.json.JSONArray
import org.json.JSONObject

class Step(val type: Int, val text: String, val alert: String, val pre: String, val post: String,
           val begin: Int, val end: Int, val time: Double, val meters: Double, val street: String, val exit: Int, val light: Boolean = false) {
    fun lit() = Step(type, "Στο φανάρι, " + low(text), "στο φανάρι, " + low(alert.ifEmpty { text }), "Στο φανάρι, " + low(pre.ifEmpty { text }), post, begin, end, time, meters, street, exit, true)
    private fun low(s: String) = s.replaceFirstChar { it.lowercase() }
}

class Route(val lat: DoubleArray, val lon: DoubleArray, all: List<Step>, val time: Double, val tolls: Boolean, lights: Lights? = null) {
    /** Distance from the start to each point, in metres. */
    val cum = DoubleArray(lat.size).also { for (i in 1 until lat.size) it[i] = it[i - 1] + Geo.dist(lat[i - 1], lon[i - 1], lat[i], lon[i]) }
    /** Turns made at traffic lights say so. */
    val steps: List<Step> = if (lights == null) all else all.mapIndexed { i, s -> if (i > 0 && s.type in 9..16 && lights.before(this, s.begin)) s.lit() else s }
    val length get() = cum.last()
    val via: String get() = steps.filter { it.street.isNotEmpty() }.groupBy { it.street }.maxByOrNull { e -> e.value.sumOf { it.meters } }?.key ?: ""

    fun geojson(from: Int = 0, flat: Double? = null, flon: Double? = null): String {
        val b = StringBuilder("{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
        if (flat != null) b.append("[$flon,$flat],")
        for (i in minOf(from, lat.size - 2) until lat.size) { b.append('[').append(lon[i]).append(',').append(lat[i]).append(']'); if (i < lat.size - 1) b.append(',') }
        return b.append("]}}").toString()
    }
}

/** Small repairs to the engine's Greek: the final ν before vowels and κ, π, τ, ξ, ψ, and road numbers nobody says aloud. */
object Greek {
    private val article = Regex("(?<![\\p{L}])([Σσ]τη|τη) (?=[ΑΕΗΙΟΥΩΆΈΉΊΌΎΏαεηιουωάέήίόύώΚκΠπΤτΞξΨψ]|[ΜμΝνΓγ][ΠπΤτΚκ])")
    private val number = Regex("/(ΕΟ|EO|Επαρ\\.?|E|Ε) ?\\d+[α-ωa-z]*(?=[/ .,]|$)")
    private val one = listOf("για να παραμείνετε" to "για να παραμείνεις", "για να πάρετε" to "για να πάρεις", "για να βγείτε" to "για να βγεις", "Θα φτάσετε" to "Θα φτάσεις", "Θα φτάσατε" to "Θα φτάσεις", "Φτάσατε" to "Έφτασες", "προορισμός σας" to "προορισμός σου", "προορισμό σας" to "προορισμό σου",
        "αριστερά σας" to "αριστερά σου", "δεξιά σας" to "δεξιά σου", "Κατευθυνθείτε" to "Κατευθύνσου", "Παραμείνετε" to "Μείνε", "Προχωρήστε" to "Προχώρησε", "Συνεχίστε" to "Συνέχισε", "Οδηγήστε" to "Οδήγησε", "Στρίψτε" to "Στρίψε", "Μείνετε" to "Μείνε", "Κάντε" to "Κάνε", "Βγείτε" to "Βγες", "Μπείτε" to "Μπες", "Πάρτε" to "Πάρε")
        .flatMap { (a, b) -> listOf(a to b, a.replaceFirstChar { it.lowercase() } to b.replaceFirstChar { it.lowercase() }) }
    /** The engine speaks politely, in the plural; the app talks to one person. */
    private fun single(s: String) = one.fold(s) { t, (a, b) -> t.replace(a, b) }
    fun fix(s: String) = single(s).replace(number, "").replace(article, "$1ν ")
        .replace("στον Πλατεία", "στην Πλατεία").replace("τον Πλατεία", "την Πλατεία")
        .replace(Regex("(Στη συνέχεια(?:, σε [^,]+,)?) (\\p{Lu})(?=\\p{Ll})")) { it.groupValues[1] + " " + it.groupValues[2].lowercase() }.trim()
}

class Router(c: Context, private val lights: Lights? = null) {
    private val engine: Valhalla

    init {
        val base = Valhalla::class.java.getResourceAsStream("/com/valhalla/valhalla/default.json")!!.use { it.readBytes().decodeToString() }
        val conf = JSONObject(base).apply { getJSONObject("mjolnir").put("tile_extract", Data.file(c, "valhalla.tar").path) }
        val f = Data.file(c, "valhalla.json"); f.writeText(conf.toString())
        engine = Valhalla(f.path)
    }

    @Synchronized fun route(aLat: Double, aLon: Double, heading: Double?, bLat: Double, bLon: Double, tolls: Boolean): Route {
        val from = JSONObject().put("lat", aLat).put("lon", aLon).put("radius", 15)
        if (heading != null) from.put("heading", heading.toInt()).put("heading_tolerance", 60)
        val q = JSONObject()
            .put("locations", JSONArray().put(from).put(JSONObject().put("lat", bLat).put("lon", bLon)))
            .put("costing", "auto").put("language", "el-GR").put("units", "kilometers")
            .put("costing_options", JSONObject().put("auto", JSONObject().put("use_tolls", if (tolls) 0.6 else 0.0)))
        val leg0 = JSONObject(engine.routeRaw(q.toString())).getJSONObject("trip")
        val leg = leg0.getJSONArray("legs").getJSONObject(0)
        val (la, lo) = decode(leg.getString("shape"))
        val ms = leg.getJSONArray("maneuvers")
        val steps = List(ms.length()) {
            val m = ms.getJSONObject(it); val s = m.optJSONArray("street_names")
            Step(m.getInt("type"), Greek.fix(m.optString("instruction").trimEnd('.')), Greek.fix(m.optString("verbal_transition_alert_instruction")),
                Greek.fix(m.optString("verbal_pre_transition_instruction")), Greek.fix(m.optString("verbal_post_transition_instruction")),
                m.getInt("begin_shape_index"), m.getInt("end_shape_index"), m.getDouble("time"), m.getDouble("length") * 1000,
                if (s != null && s.length() > 0) s.getString(0) else "", m.optInt("roundabout_exit_count"))
        }
        val sum = leg0.getJSONObject("summary")
        return Route(la, lo, steps, sum.getDouble("time"), sum.optBoolean("has_toll"), lights)
    }

    private fun decode(s: String): Pair<DoubleArray, DoubleArray> {
        val a = ArrayList<Double>(); val o = ArrayList<Double>(); var i = 0; var la = 0; var lo = 0
        fun next(): Int { var r = 0; var sh = 0; while (true) { val b = s[i++].code - 63; r = r or ((b and 31) shl sh); sh += 5; if (b < 32) break }; return if (r and 1 != 0) (r shr 1).inv() else r shr 1 }
        while (i < s.length) { la += next(); lo += next(); a += la / 1e6; o += lo / 1e6 }
        if (a.size == 1) { a += a[0]; o += o[0] }
        return a.toDoubleArray() to o.toDoubleArray()
    }
}
