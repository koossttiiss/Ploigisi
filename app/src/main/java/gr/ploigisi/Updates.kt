package gr.ploigisi

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

enum class State { IDLE, CHECKING, AVAILABLE, LOADING, INSTALLING }

/** What can be fetched: newer maps, and once the speech engine. */
val Updates = Pack("maps", "maps.json", "νέος χάρτης", "Ο νέος χάρτης δεν μπήκε. Συνεχίζεις με τον παλιό.", { "Ο χάρτης ενημερώθηκε: ${Maps.label(it.id)}." }, { Data.current(it) }, { c, m, f, p -> Data.apply(c, m, f, p) })
val SpeechPack = Pack("speech", "speech.json", "φωνή χωρίς ίντερνετ", "Η φωνή δεν μπήκε. Δοκίμασε ξανά.", { "Η φωνή δουλεύει πια και χωρίς ίντερνετ." }, { Speech.current(it) }, { c, m, f, p -> Speech.apply(c, m, f, p) })

/** The only part of the app that uses the internet: looks for a newer edition and fetches it over Wi-Fi. */
class Pack(private val key: String, private val manifest: String, private val label: String, private val failed: String, private val done1: (Maps) -> String,
           private val have: (Context) -> String?, private val put: (Context, Maps, File, (Int) -> Unit) -> Unit) {
    private val isMaps get() = key == "maps"
    private val BASE = "https://github.com/koossttiiss/ploigisi/releases/download/data/"
    var state = State.IDLE; private set
    var maps: Maps? = null; private set
    var done = 0L; private set
    var waiting = false; private set       // no Wi-Fi right now
    var percent = 0; private set
    var hidden = false
    var onChange: (() -> Unit)? = null
    var onNote: ((String) -> Unit)? = null
    var onInstalled: (() -> Unit)? = null

    private lateinit var c: Context
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    private val p by lazy { c.getSharedPreferences(key, Context.MODE_PRIVATE) }
    private val dm by lazy { c.getSystemService(DownloadManager::class.java) }
    private fun folder() = File(c.getExternalFilesDir(null), key)
    private fun ids(): LongArray = JSONArray(p.getString("ids", "[]")).let { a -> LongArray(a.length()) { a.getLong(it) } }
    private fun set(s: State) { state = s; onChange?.invoke() }

    fun init(ctx: Context) {
        if (this::c.isInitialized) return
        c = ctx.applicationContext
        // A download that was running when the app closed goes on by itself; pick it up again.
        if (ids().isNotEmpty()) { maps = Maps(JSONObject(p.getString("json", "")!!)); if (maps!!.newerThan(have(c))) { state = State.LOADING; hidden = true; poll.run() } else clean() }
    }

    private fun online(): Boolean { val m = c.getSystemService(ConnectivityManager::class.java); return m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }

    /** [go] starts the download at once when there is something to fetch. */
    fun check(byHand: Boolean, go: Boolean = false) {
        if (state == State.CHECKING || state == State.INSTALLING) return
        if (state == State.LOADING) { hidden = false; onChange?.invoke(); return }
        val now = System.currentTimeMillis()
        if (!byHand && now - p.getLong("checked", 0) < 24 * 3600_000L) return
        if (!online()) { if (byHand) onNote?.invoke(if (isMaps) "Δεν υπάρχει ίντερνετ τώρα. Ο χάρτης σου δουλεύει κανονικά." else "Για τη λήψη χρειάζεται Wi‑Fi, μόνο αυτή τη φορά."); return }
        set(State.CHECKING)
        work.execute {
            val m = try {
                val h = URL(BASE + manifest).openConnection() as HttpURLConnection
                h.connectTimeout = 10000; h.readTimeout = 10000; h.useCaches = false
                try { Maps(JSONObject(h.inputStream.bufferedReader().use { it.readText() })) } finally { h.disconnect() }
            } catch (e: Exception) { Log.w("Ploigisi", "check", e); null }
            main.post {
                if (m != null) p.edit().putLong("checked", now).apply()
                val fresh = m != null && m.newerThan(have(c))
                val snoozed = !byHand && m != null && p.getString("later", "") == m.id && now < p.getLong("until", 0)
                Log.i("Ploigisi", "${key.uppercase()} have ${have(c)} found ${m?.id}")
                if (fresh && m!!.format == Maps.FORMAT && !snoozed) { maps = m; hidden = false; set(State.AVAILABLE); if (go) start() }
                else {
                    set(State.IDLE)
                    if (byHand) onNote?.invoke(when { m == null -> "Δεν απάντησε ο διακομιστής. Δοκίμασε αργότερα."; fresh -> "Αυτό θέλει νεότερη έκδοση της εφαρμογής."; else -> if (isMaps) "Έχεις ήδη τον πιο νέο χάρτη." else "Έχεις ήδη τη φωνή." })
                }
            }
        }
    }

    fun later() { maps?.let { p.edit().putString("later", it.id).putLong("until", System.currentTimeMillis() + 7 * 24 * 3600_000L).apply() }; set(State.IDLE) }

    fun start() {
        val m = maps ?: return
        val need = m.bytes + m.parts.sumOf { it.raw } + 100_000_000
        if (c.noBackupFilesDir.usableSpace < need) { onNote?.invoke("Χρειάζονται ${need / 1_000_000} MB ελεύθερα για την ενημέρωση. Ο χώρος αυτός μετά ελευθερώνεται."); return }
        folder().deleteRecursively(); folder().mkdirs()
        val a = JSONArray()
        try {
            for ((i, f) in m.parts.withIndex()) a.put(dm.enqueue(DownloadManager.Request(Uri.parse(BASE + f.asset))
                .setTitle("My Maps: $label (${i + 1} από ${m.parts.size})").setAllowedOverMetered(false).setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(c, null, "$key/${f.name}")))
        } catch (e: Exception) { Log.e("Ploigisi", "enqueue", e); for (i in 0 until a.length()) dm.remove(a.getLong(i)); onNote?.invoke("Η λήψη δεν ξεκίνησε. Δοκίμασε ξανά."); return }
        p.edit().putString("ids", a.toString()).putString("json", m.json.toString()).apply()
        done = 0; waiting = false; set(State.LOADING); poll.run()
    }

    fun cancel() { main.removeCallbacks(poll); val i = ids(); if (i.isNotEmpty()) dm.remove(*i); clean(); set(State.IDLE) }
    private fun clean() { p.edit().remove("ids").remove("json").apply(); folder().deleteRecursively() }

    private val poll = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (state != State.LOADING) return
            val i = ids(); var sum = 0L; var ok = 0; var bad = i.isEmpty(); var wait = false; var seen = 0
            if (!bad) dm.query(DownloadManager.Query().setFilterById(*i)).use { q ->
                while (q.moveToNext()) {
                    seen++
                    sum += q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
                    when (q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                        DownloadManager.STATUS_SUCCESSFUL -> ok++
                        DownloadManager.STATUS_FAILED -> { bad = true; Log.w("Ploigisi", "download failed ${q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))}") }
                        DownloadManager.STATUS_PAUSED -> wait = true
                    }
                }
            }
            if (bad || seen < i.size) { cancel(); onNote?.invoke(if (isMaps) "Η λήψη σταμάτησε. Ο χάρτης σου δεν πειράχτηκε, δοκίμασε ξανά." else "Η λήψη σταμάτησε. Δοκίμασε ξανά."); return }
            done = sum; waiting = wait; onChange?.invoke()
            // Unpacking is heavy work, so it waits until the drive is over.
            if (ok == i.size && !Nav.active) unpack() else main.postDelayed(this, 1000)
        }
    }

    private fun unpack() {
        val m = maps ?: return
        percent = 0; set(State.INSTALLING)
        work.execute {
            val err = try { put(c, m, folder()) { v -> main.post { percent = v; onChange?.invoke() } }; null } catch (e: Exception) { Log.e("Ploigisi", "apply", e); e }
            main.post {
                val i = ids(); if (i.isNotEmpty()) dm.remove(*i); clean(); set(State.IDLE)
                if (err == null) { Log.i("Ploigisi", "${key.uppercase()} now ${m.id}"); onInstalled?.invoke(); onNote?.invoke(done1(m)) }
                else onNote?.invoke(failed)
            }
        }
    }
}
