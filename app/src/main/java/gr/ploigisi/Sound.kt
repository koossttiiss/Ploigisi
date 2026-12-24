package gr.ploigisi

import java.text.Normalizer
import kotlin.math.*

/** Greek as it sounds: spellings that are said alike become the same text. Must agree with sound() in tools/build_search.py. */
object Sound {
    fun norm(s: String): String {
        val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace('ς', 'σ')
        return words.findAll(d).joinToString(" ") { it.value }
    }
    private val marks = Regex("\\p{Mn}+"); private val words = Regex("[\\p{L}\\p{N}_]+")
    private val pairs = listOf("ου" to "u", "αι" to "e", "ει" to "i", "οι" to "i", "αυ" to "av", "ευ" to "ev", "τζ" to "ts", "μπ" to "b", "ντ" to "d", "γκ" to "g", "γγ" to "g",
        "ck" to "k", "sh" to "s", "ch" to "x", "th" to "θ", "ph" to "f", "ou" to "u", "oo" to "u", "ee" to "i", "ea" to "i")
    private val letter: Map<Char, String> = HashMap<Char, String>().apply {
        "αβγδεζηθικλμνξοπρστυφχψω".forEachIndexed { i, c -> put(c, listOf("a","v","k","t","e","s","i","θ","i","k","l","m","n","ks","o","p","r","s","t","i","f","x","ps","o")[i]) }
        "abcdefghijklmnopqrstuvwxyz".forEachIndexed { i, c -> put(c, "apktefkxikklmnopkrstuvvxis"[i].toString()) }
    }
    private val twice = Regex("(.)\\1+")
    fun of(name: String): String = norm(name).split(' ').joinToString("") { w0 ->
        var w = w0; for ((a, b) in pairs) w = w.replace(a, b)
        w = buildString { for (c in w) append(letter[c] ?: c) }.replace(twice, "$1")
        if (w.length > 3 && (w.last() == 's' || w.last() == 'n')) w.dropLast(1) else w
    }

    /** 0 to 100: how much of the two texts is common, in order. */
    fun alike(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val s = if (a.length <= 64) a else a.take(64); val m = HashMap<Char, Long>(); for (i in s.indices) m[s[i]] = (m[s[i]] ?: 0L) or (1L shl i)
        var v = -1L; for (c in b) { val y = m[c] ?: 0L; val u = v and y; v = (v + u) or (v - u) }
        val mask = if (s.length == 64) -1L else (1L shl s.length) - 1
        return 200.0 * java.lang.Long.bitCount(v.inv() and mask) / (s.length + b.length)
    }

    // The engine sometimes slips into another alphabet; the sound is still right.
    private val cyr = "абвгдежзийклмнопрстуфхцчшщыьэюя".toList().zip(listOf("a","b","v","g","d","e","s","s","i","i","k","l","m","n","o","p","r","s","t","u","f","x","ts","ts","s","s","i","","e","iu","ia")).toMap()
    private val ones = mapOf("μηδεν" to 0, "ενα" to 1, "ενασ" to 1, "μια" to 1, "δυο" to 2, "τρια" to 3, "τρεισ" to 3, "τεσσερα" to 4, "τεσσερισ" to 4, "τεσερα" to 4, "πεντε" to 5, "εξι" to 6, "εξη" to 6, "εφτα" to 7, "επτα" to 7, "οκτω" to 8, "οχτω" to 8, "εννεα" to 9, "εννια" to 9, "ενια" to 9,
        "εντεκα" to 11, "ενδεκα" to 11, "δωδεκα" to 12, "δεκατρια" to 13, "δεκατεσσερα" to 14, "δεκαπεντε" to 15, "δεκαεξι" to 16, "δεκαεφτα" to 17, "δεκαεπτα" to 17, "δεκαοκτω" to 18, "δεκαοχτω" to 18, "δεκαεννεα" to 19, "δεκαεννια" to 19)
    private val tens = mapOf("δεκα" to 10, "εικοσι" to 20, "τριαντα" to 30, "σαραντα" to 40, "πενηντα" to 50, "εξηντα" to 60, "εβδομηντα" to 70, "ογδοντα" to 80, "ενενηντα" to 90)
    private val hundreds = mapOf("εκατο" to 100, "εκατον" to 100, "διακοσια" to 200, "τριακοσια" to 300, "τετρακοσια" to 400, "πεντακοσια" to 500, "εξακοσια" to 600, "εφτακοσια" to 700, "επτακοσια" to 700, "οκτακοσια" to 800, "οχτακοσια" to 800, "εννιακοσια" to 900)
    private val edge = Regex("(?<=\\d)(?=[^\\W\\d])|(?<=[^\\W\\d])(?=\\d)", RegexOption.IGNORE_CASE)

    /** What was heard, as plain words, with spoken numbers turned into digits. */
    fun words(heard: String): List<String> {
        val t = heard.replace("<unk>", "ς").lowercase()
        val plain = norm(buildString { for (c in t) append(cyr[c] ?: c) })
        val split = ArrayList<String>()
        for (w in plain.split(' ')) if (w.isNotEmpty()) {
            if (Regex("\\d+(η|ησ|οσ|ο|α)").matches(w)) { split += w; continue } // 28ης, 1ο
            var i = 0; for (j in 1..w.length) if (j == w.length || w[j].isDigit() != w[j - 1].isDigit()) { split += w.substring(i, j); i = j }
        }
        val out = ArrayList<String>(); var last = 0 // how big the previous spoken part was
        for (w in split) {
            val (v, l) = hundreds[w]?.let { it to 3 } ?: tens[w]?.let { it to 2 } ?: ones[w]?.let { it to 1 } ?: (null to 0)
            if (v == null) { out += w; last = 0; continue }
            if (last > l && out.isNotEmpty() && (l == 2 || v < 10 || last == 3)) out[out.size - 1] = "${out.last().toInt() + v}" else out += "$v"
            last = if (l == 1) 0 else l
        }
        return out
    }
}

class Item(val id: Int, val name: String, val kind: String, val area: String, val lat: Double, val lon: Double, val score: Int, val nn: String)

/** Finds a spoken place even when the words were heard a little wrong, by comparing sounds with every name on the map. */
class Finder(private val src: Source) {
    interface Source {
        fun sounds(each: (String) -> Unit)
        fun named(sounds: List<String>): List<Pair<String, Item>>
        fun words(match: String): List<Item>
        fun post(code: String): DoubleArray?
        fun number(street: Item, num: Int): Pair<DoubleArray, Int>?
    }
    /** [sure] is false when the best guess is weak or has a close rival, and the person should pick. */
    class Hit(val item: Item, val value: Double, val alike: Double, val num: String?, val lat: Double, val lon: Double, val near: Int?)
    class Result(val hits: List<Hit>, val sure: Boolean)

    private val towns = setOf("Πόλη", "Περιοχή", "Χωριό", "Συνοικία", "Γειτονιά", "Οικισμός", "Νησί")
    // All names in one block of memory: about two million letters.
    private val text: CharArray; private val at: IntArray
    init {
        var b = CharArray(1 shl 20); var n = 0; var p = IntArray(1 shl 16); var c = 0
        src.sounds { s -> if (n + s.length > b.size) b = b.copyOf(b.size * 2); s.toCharArray(b, n); n += s.length; if (c + 1 >= p.size) p = p.copyOf(p.size * 2); p[++c] = n }
        text = b.copyOf(n); at = p.copyOf(c + 1)
    }
    val size get() = at.size - 1

    private fun scan(q: String, keep: Int, cut: Double): List<Pair<String, Double>> {
        if (q.length < 2) return emptyList()
        val s = q.take(64); val m = s.length; val low = LongArray(128); val high = HashMap<Char, Long>()
        for (i in 0 until m) { val c = s[i]; if (c.code < 128) low[c.code] = low[c.code] or (1L shl i) else high[c] = (high[c] ?: 0L) or (1L shl i) }
        val mask = if (m == 64) -1L else (1L shl m) - 1
        val top = java.util.PriorityQueue<Pair<Int, Double>>(compareBy { it.second }); var bar = cut
        for (k in 0 until size) {
            val a = at[k]; val e = at[k + 1]; val n = e - a; if (200.0 * min(m, n) / (m + n) < bar) continue
            var v = -1L
            for (i in a until e) { val c = text[i]; val y = if (c.code < 128) low[c.code] else high[c] ?: 0L; val u = v and y; v = (v + u) or (v - u) }
            val r = 200.0 * java.lang.Long.bitCount(v.inv() and mask) / (m + n)
            if (r >= bar) { top += k to r; if (top.size > keep) { top.poll(); bar = max(bar, top.peek()!!.second) } }
        }
        return top.sortedByDescending { it.second }.map { String(text, at[it.first], at[it.first + 1] - at[it.first]) to it.second }
    }

    private fun km(a: Double, b: Double, c: Double, d: Double) = Geo.dist(a, b, c, d) / 1000
    private fun pull(x: Item, la: Double, lo: Double): Double { val q = abs(x.lat - la) + abs(x.lon - lo); return x.score - if (x.score < 60) min(48.0, q * 70) else min(25.0, q * 12) }

    private class Anchor(val lat: Double, val lon: Double, val alike: Double, val score: Int, val km: Double, val code: Boolean = false)
    private fun anchor(ws: List<String>, cut: Double, la: Double, lo: Double): Anchor? {
        val s = scan(Sound.of(ws.joinToString(" ")), 60, cut).toMap(); if (s.isEmpty()) return null
        return src.named(s.keys.toList()).filter { it.second.kind in towns }.maxByOrNull { (p, x) -> s[p]!! + pull(x, la, lo) * .25 - min(18.0, km(x.lat, x.lon, la, lo) * .12) }?.let { (p, x) -> Anchor(x.lat, x.lon, s[p]!!, x.score, if (x.score >= 90) 6.0 else 1.5) }
    }
    private fun centre(w: String) = Sound.alike(Sound.of(w), "ketro") >= 75

    private class Cut(val name: List<String>, val num: String?, val code: String?, val tail: List<String>)
    private fun isNum(w: String) = w.all { it.isDigit() }
    private fun cut(ws: List<String>): Cut {
        var j = 1; while (j < ws.size && !isNum(ws[j])) j++
        j = min(j, ws.size)
        var nums = ws.drop(j).filter { isNum(it) }; val tail = ws.drop(j).filterNot { isNum(it) }.dropWhile { it in lead }
        var code: String? = null
        for (q in nums.indices) if (nums.drop(q).sumOf { it.length } == 5) { code = nums.drop(q).joinToString(""); nums = nums.take(q); break }
        return Cut(ws.take(j), nums.firstOrNull()?.takeIf { it.length < 4 }, code, tail)
    }

    fun find(heard: String, la: Double, lo: Double): Result {
        val all = Sound.words(heard); if (all.isEmpty()) return Result(emptyList(), false)
        var k = 0; while (k < all.size - 1 && (all[k] in lead || (k < 2 && Sound.alike(Sound.of(all[k]), "pikene") >= 72))) k++
        val short = all.drop(k)
        class C(val x: Item, var v: Double, val s: Double, val num: String?)
        val got = HashMap<Int, C>()
        fun put(x: Item, v: Double, s: Double, num: String?) { val o = got[x.id]; if (o == null || v > o.v) got[x.id] = C(x, v, s, num) }
        for ((late, ws) in listOf(false to short, true to if (k > 0) all.drop(k - 1) else emptyList())) {
            if (ws.isEmpty()) continue
            val c = cut(ws); val h = c.name; val num = c.num
            val city = if (h.size > 1 && h.any { centre(it) }) h.filterNot { centre(it) || it in lead } else null
            var anc = c.code?.let { src.post(it) }?.let { Anchor(it[0], it[1], 100.0, 0, 1.0, true) }
            val rest = c.tail.filterNot { centre(it) || it in lead }
            if (anc == null && rest.isNotEmpty()) anc = anchor(rest, 66.0, la, lo)
            class Try(val name: List<String>, val anc: Anchor?, val mode: Int)
            val tries = arrayListOf(Try(h, anc, 0))
            if (!city.isNullOrEmpty()) tries += Try(city, null, 2)
            if (num == null && anc == null && city == null) for (q in 1 until h.size) for ((x, y0) in listOf(h.take(q) to h.drop(q), h.drop(q) to h.take(q))) {
                val y = y0.filterNot { it in lead }; if (y.isNotEmpty()) anchor(y, 90.0, la, lo)?.let { tries += Try(x, it, 1) }
            }
            for (t in tries) {
                val p = Sound.of(t.name.joinToString(" ")); val s = scan(p, 60, 56.0).toMap()
                for ((ph, x) in src.named(s.keys.toList())) {
                    if (t.mode == 2 && x.kind !in towns) continue
                    val raw = s[ph]!!; var v = if (num != null && x.kind != "Δρόμος") raw - 12 else raw
                    // A main road beats a lane of the same name; a street known by its surname alone comes just after one so called.
                    if (x.kind == "Δρόμος") v += (x.score - 40) * .3 - if (ph != Sound.of(x.name)) 1.5 else 0.0
                    if (x.kind == "Σταθμός λεωφορείων") v -= 5
                    if (x.score >= 90 && x.kind in towns) v += 4
                    val a = t.anc
                    if (a != null) {
                        val near = max(0.0, 1 - max(0.0, km(x.lat, x.lon, a.lat, a.lon) - a.km) / 6)
                        if (t.mode == 1) { if (near <= 0 || (x.kind in towns && x.score > a.score)) continue; v = (v * p.length + a.alike * 6) / (p.length + 6) + 4 * near } else v += if (a.code) 30 * near - 12 else 14 * near - 6
                    } else if (t.mode == 2) v += 6
                    put(x, v + pull(x, la, lo) * .2 - if (late) 4 else 0, raw, num)
                }
            }
        }
        // The same words as they are, in any order: names longer than what was said.
        val m = short.filterNot { it in lead || isNum(it) }.joinToString(" ") { "$it*" }
        if (m.isNotEmpty()) for (x in src.words(m)) put(x, 88 + pull(x, la, lo) * .2, 90.0, null)
        val said = short.joinToString(" ")
        for (c in got.values) c.v += (if (c.x.kind in towns && c.num == null && c.s >= 95) 5 else 0) + max(Sound.alike(c.x.nn, said), Sound.alike(c.x.nn.substringAfter(' '), said)) * .09
        val out = ArrayList<Hit>()
        for (c in got.values.sortedByDescending { it.v }) {
            if (out.any { it.item.name == c.x.name && km(it.item.lat, it.item.lon, c.x.lat, c.x.lon) < 2 }) continue
            val street = c.x.kind == "Δρόμος"; val n = if (street) c.num else null
            val spot = n?.let { src.number(c.x, it.toInt()) }
            out += Hit(c.x, c.v, c.s, n, spot?.first?.get(0) ?: c.x.lat, spot?.first?.get(1) ?: c.x.lon, spot?.second)
            if (out.size == 6) break
        }
        val a = out.firstOrNull(); val b = out.firstOrNull { it.item.name != a?.item?.name }
        // Spelled exactly as said, or clearly ahead of the next name.
        val exact = a != null && a.alike >= 99 && Sound.words(heard).filterNot { it in lead || isNum(it) }.joinToString(" ").startsWith(Sound.words(a.item.name).joinToString(" ")) && (b == null || a.value - b.value >= 3)
        // A postal code with no such street close to it: better ask.
        val code = cut(short).code?.let { src.post(it) }
        if (a != null && code != null && km(a.lat, a.lon, code[0], code[1]) > 1.6) return Result(out, false)
        return Result(out, a != null && (exact || a.alike >= 84 && (b == null || a.value - b.value >= 5)))
    }

    companion object {
        val lead = ("ε ειμαι εμε μαι λοιπον γεια παρακαλω τωρα θελω μπορεισ θα να με μασ μου πηγαινε πηγαινετε παω παμε πασ παρε φερε οδηγησε οδηγα πλοηγηση διαδρομη βρεσ ψαξε αναζητηση δειξε ξεκινα ξεκινησε και " +
            "το τον την τη τησ του τι τα τουσ τισ ο η οι στο στον στην στη στα στουσ στισ σε προσ για μεχρι ωσ").split(' ').toSet()
    }
}
