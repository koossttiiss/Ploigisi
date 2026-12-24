package gr.ploigisi

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.location.*
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

/** Follows the GPS and the route. Lives as long as the process, so guidance goes on with the screen off. */
@SuppressLint("StaticFieldLeak", "MissingPermission")
object Nav : LocationListener {
    lateinit var ctx: Context
    lateinit var store: Store
    var router: Router? = null
    val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    var loc: Location? = null; private set
    var bearing = 0.0; private set
    var fixAt = 0L; private set
    var route: Route? = null; private set
    var dest: Place? = null; private set
    var active = false; private set
    var arrived = false; private set
    var step = 0; private set          // index of the next manoeuvre
    var toStep = 0.0; private set      // metres to it
    var left = 0.0; private set        // metres to the destination
    var leftTime = 0.0; private set
    var seg = 0; private set
    var snapLat = 0.0; private set
    var snapLon = 0.0; private set
    var rerouting = false; private set
    var onChange: (() -> Unit)? = null

    private var along = 0.0
    private var off = 0                // how sure it is that the car took another road; 3 means a new route
    private var apart = 0.0            // how far from its own start the route was found, as in a car park
    private var lastAgain = -60000L
    private val said = HashSet<String>()
    private var tts: TextToSpeech? = null
    var voiceOk: Boolean? = null; private set
    private var focus: AudioFocusRequest? = null
    private var listening = false
    private var sim: Runnable? = null
    val simulating get() = sim != null

    fun init(c: Context) {
        if (this::ctx.isInitialized) return
        ctx = c.applicationContext; store = Store(ctx)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
        tts = TextToSpeech(ctx) { s ->
            val t = tts
            if (s != TextToSpeech.SUCCESS || t == null) voiceOk = false
            else {
                val r = t.setLanguage(Locale("el", "GR"))
                voiceOk = r >= TextToSpeech.LANG_AVAILABLE
                // Prefer a voice stored on the phone over one that needs a server.
                try { t.voices?.filter { it.locale.language == "el" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }?.maxByOrNull { it.quality }?.let { t.voice = it } } catch (_: Exception) {}
                t.setAudioAttributes(attrs)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { if (tts?.isSpeaking != true) quiet(); finished(id) }
                    @Deprecated("") override fun onError(id: String?) { quiet(); finished(id) }
                })
            }
            main.post { onChange?.invoke() }
        }
    }

    private fun quiet() { focus?.let { ctx.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) } }

    private val waiting = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()
    private var serial = 0
    private fun finished(id: String?) { waiting.remove(id ?: return)?.let { main.post(it) } }

    /** [guide] is road guidance, silenced by the mute button. [done] runs when the phrase has been heard, or at once if it can't be. */
    fun say(t: String, flush: Boolean = false, guide: Boolean = true, done: (() -> Unit)? = null) {
        Log.i("Ploigisi", "SAY $t")
        if (t.isBlank() || store.mute || voiceOk != true) { done?.let { main.post(it) }; return }
        val id = "n${serial++}"; if (done != null) waiting[id] = done
        focus?.let { ctx.getSystemService(AudioManager::class.java).requestAudioFocus(it) }
        tts?.speak(t.replace("χλμ.", "χιλιόμετρα"), if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
    }
    fun hush() { waiting.clear(); tts?.stop(); quiet() }

    fun listen() {
        if (listening) return
        val lm = ctx.getSystemService(LocationManager::class.java)
        try {
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) if (p in lm.allProviders) {
                if (loc == null) lm.getLastKnownLocation(p)?.let { loc = it }
                lm.requestLocationUpdates(p, if (p == LocationManager.GPS_PROVIDER) 1000L else 5000L, 0f, this, Looper.getMainLooper())
            }
            listening = true
        } catch (e: SecurityException) { Log.w("Ploigisi", "no location permission") }
        onChange?.invoke()
    }
    fun unlisten() { if (!active) { ctx.getSystemService(LocationManager::class.java).removeUpdates(this); listening = false } }

    override fun onLocationChanged(l: Location) {
        if (sim != null) return
        // The rough network position is only a fallback for when GPS is silent.
        if (l.provider != LocationManager.GPS_PROVIDER && SystemClock.elapsedRealtime() - fixAt < 15000) return
        take(l, l.provider == LocationManager.GPS_PROVIDER)
    }
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
    @Deprecated("") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}

    private fun take(l: Location, gps: Boolean) {
        val prev = loc
        loc = l
        if (gps) fixAt = SystemClock.elapsedRealtime()
        if (l.hasBearing() && l.speed > 1.2) bearing = l.bearing.toDouble()
        else if (prev != null && !l.hasBearing()) { val d = Geo.dist(prev.latitude, prev.longitude, l.latitude, l.longitude); if (d > 6 && d < 200) bearing = Geo.bearing(prev.latitude, prev.longitude, l.latitude, l.longitude) }
        if (active && gps) follow(l)
        onChange?.invoke()
    }

    /** Looks for a route off the main thread. The callback gets a route, or a message to show. */
    fun plan(to: Place, heading: Double?, short: Boolean? = null, by: DoubleArray? = null, cb: (Route?, String?) -> Unit) {
        val l = loc ?: return cb(null, "Περιμένω σήμα GPS")
        val r = router ?: return cb(null, "Οι χάρτες φορτώνουν")
        val tolls = store.tolls
        work.execute {
            var res: Route? = null; var err: String? = null
            try { res = try { r.route(l.latitude, l.longitude, heading, to.lat, to.lon, tolls, short, by) } catch (e: Exception) { if (heading == null) throw e; r.route(l.latitude, l.longitude, null, to.lat, to.lon, tolls, short, by) } }
            catch (e: Exception) { Log.e("Ploigisi", "route", e); err = "Δεν βρέθηκε δρόμος μέχρι εκεί" }
            main.post { cb(res, err) }
        }
    }

    /** Where to go on to after a stop such as a petrol station. */
    var after: Place? = null; private set

    fun start(r: Route, to: Place, simulate: Boolean = false, then: Place? = null) {
        sim?.let { main.removeCallbacks(it) }; sim = null; rerouting = false; after = then; routeVersion++
        route = r; dest = to; active = true; arrived = false; reset()
        store.visited(to)
        listen()
        try { ctx.startForegroundService(Intent(ctx, NavService::class.java)) } catch (e: Exception) { Log.w("Ploigisi", "service", e) }
        snapLat = r.lat[0]; snapLon = r.lon[0]
        measure()
        say(r.steps[0].pre.ifEmpty { r.steps[0].text }, true)
        if (simulate) drive() else loc?.let { follow(it) }
        onChange?.invoke()
    }

    private fun reset() { along = 0.0; apart = 0.0; off = 0; seg = 0; step = 1; said.clear(); byNear = Double.MAX_VALUE; byAt = route?.let { r -> r.by?.let { r.nearest(it[0], it[1]).second } } ?: 0.0 }

    fun stop() {
        sim?.let { main.removeCallbacks(it) }; sim = null
        active = false; arrived = false; rerouting = false; route = null; after = null; hush()
        ctx.stopService(Intent(ctx, NavService::class.java))
        onChange?.invoke()
    }

    private var byAt = 0.0; private var byNear = Double.MAX_VALUE
    /** The road the user asked for, until the car has been there or has clearly gone past it. */
    private fun stillBy(l: Location): DoubleArray? {
        val b = route?.by ?: return null; val m = Geo.dist(l.latitude, l.longitude, b[0], b[1])
        return if (along > byAt - 30 || byNear < 60 || byNear < 1200 && m > byNear + 400) null else b
    }

    private fun measure() {
        val r = route ?: return
        step = r.steps.indexOfFirst { r.cum[it.begin] > along + 1 }.let { if (it < 1) r.steps.size - 1 else it }
        val s = r.steps[step]; val at = r.cum[s.begin]
        toStep = max(0.0, at - along); left = max(0.0, r.length - along)
        val cur = r.steps[max(0, step - 1)]
        val len = max(1.0, r.cum[cur.end] - r.cum[cur.begin])
        leftTime = cur.time * min(1.0, toStep / len) + r.steps.drop(step).sumOf { it.time }
    }

    private fun follow(l: Location) {
        val r = route ?: return
        if (arrived) return
        r.by?.let { byNear = min(byNear, Geo.dist(l.latitude, l.longitude, it[0], it[1])) }
        val k = cos(Math.toRadians(l.latitude))
        var best = Double.MAX_VALUE; var metres = 0.0; var bi = seg; var bt = 0.0
        fun scan(a: Int, b: Int) {
            for (i in a until b) {
                val x = (l.longitude - r.lon[i]) * k; val y = l.latitude - r.lat[i]
                val dx = (r.lon[i + 1] - r.lon[i]) * k; val dy = r.lat[i + 1] - r.lat[i]
                val q = dx * dx + dy * dy
                val t = if (q == 0.0) 0.0 else ((x * dx + y * dy) / q).coerceIn(0.0, 1.0)
                var d = hypot(x - t * dx, y - t * dy) * 111195; val real = d
                // On a road that doubles back, trust the direction of travel.
                if (l.hasBearing() && l.speed > 3 && q > 0 && abs(Geo.turn(l.bearing.toDouble(), Geo.bearing(r.lat[i], r.lon[i], r.lat[i + 1], r.lon[i + 1]))) > 100) d += 30
                if (d < best) { best = d; metres = real; bi = i; bt = t }
            }
        }
        val n = r.lat.size - 1
        var hi = seg; while (hi < n && r.cum[hi] < along + 600) hi++
        var lo = seg; while (lo > 0 && r.cum[lo] > along - 80) lo--
        scan(lo, max(hi, min(n, lo + 1)))
        val near = max(18.0, min(45.0, l.accuracy * 1.3)) + apart; val far = max(35.0, min(80.0, l.accuracy * 1.5)) + apart
        if (best > near) scan(0, n)
        if (best > near) {
            // Far away, or heading elsewhere: two fixes are enough. Only a little to the side may be a poor signal: three.
            val aside = l.hasBearing() && l.speed > 3 && abs(Geo.turn(l.bearing.toDouble(), Geo.bearing(r.lat[bi], r.lon[bi], r.lat[bi + 1], r.lon[bi + 1]))) > 35
            off += if (metres > far || aside) 2 else 1
            Log.i("Ploigisi", "OFF ${metres.toInt()}m aside $aside $off")
            snapLat = l.latitude; snapLon = l.longitude
            if (off >= 3 && !rerouting) again(l)
            return
        }
        off = 0; seg = bi
        snapLat = r.lat[bi] + bt * (r.lat[bi + 1] - r.lat[bi]); snapLon = r.lon[bi] + bt * (r.lon[bi + 1] - r.lon[bi])
        along = r.cum[bi] + bt * (r.cum[bi + 1] - r.cum[bi])
        if (r.cum[bi + 1] - r.cum[bi] > 3) bearing = Geo.bearing(r.lat[bi], r.lon[bi], r.lat[bi + 1], r.lon[bi + 1])
        measure()
        if (left < 25) { arrived = true; if ("${r.steps.size - 1}n" !in said) say(r.steps.last().pre.ifEmpty { "Έφτασες στον προορισμό σου" }); after?.let { say("Για να συνεχίσεις προς ${it.title}, πάτα Συνέχεια") }; return }
        speak(r, l.speed.toDouble())
    }

    private fun speak(r: Route, v: Double) {
        val s = r.steps[step]
        fun once(k: String, t: () -> String) { if (said.add("$step$k")) say(t()) }
        val near = max(45.0, v * 6); val mid = max(250.0, v * 22); val far = 2000.0
        val gap = r.cum[s.begin] - r.cum[r.steps[step - 1].begin]
        val alert = s.alert.ifEmpty { s.text }.replaceFirstChar { it.lowercase() }
        when {
            toStep < near -> { said.add("${step}m"); said.add("${step}f"); once("n") { s.pre.ifEmpty { s.text } } }
            toStep < mid && gap > mid * .6 && toStep > near * 1.8 -> { said.add("${step}f"); once("m") { "Σε ${Geo.spoken(toStep)}, $alert" } }
            toStep < far && toStep > 1200 && v > 19 -> once("f") { "Σε ${Geo.spoken(toStep)}, $alert" }
            toStep > 2500 && gap - toStep > 60 && step > 1 -> once("p") { r.steps[step - 1].post }
        }
    }

    private fun again(l: Location) {
        val d = dest ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAgain < 2500) return
        rerouting = true; hush() // the old directions no longer count
        lastAgain = now
        plan(d, if (l.speed > 2) (if (l.hasBearing()) l.bearing.toDouble() else bearing) else null, route?.short, stillBy(l)) { r, _ ->
            rerouting = false; off = 0
            if (r != null && active && dest === d) { Log.i("Ploigisi", "NEW ROUTE after ${SystemClock.elapsedRealtime() - now}ms short ${r.short} by ${r.by != null}"); route = r; reset(); apart = loc?.let { min(60.0, Geo.dist(it.latitude, it.longitude, r.lat[0], r.lon[0]) - 25) }?.coerceAtLeast(0.0) ?: 0.0; measure(); say(r.steps[0].pre.ifEmpty { r.steps[0].text }, true); loc?.let { follow(it) }; routeVersion++ }
            onChange?.invoke()
        }
    }
    var routeVersion = 0; private set

    /** Test builds only: the demo car misses its first turn. */
    var stray = false
    /** Demo drive along the route, for trying the app without moving. */
    private fun drive() {
        val r = route ?: return
        var at = 0.0; var gone = 0.0; val miss = stray; stray = false
        val t = object : Runnable {
            override fun run() {
                val rr = route; if (!active || rr !== r || arrived) return
                val v = if (toStep < 60) 7.0 else if (left > 5000) 25.0 else 13.0
                at = min(r.length, at + v)
                var i = r.cum.indexOfLast { it <= at }.coerceIn(0, r.lat.size - 2)
                while (i < r.lat.size - 2 && r.cum[i + 1] == r.cum[i]) i++
                val f = ((at - r.cum[i]) / max(.01, r.cum[i + 1] - r.cum[i])).coerceIn(0.0, 1.0)
                val turn = r.steps[1].begin; val way = if (miss && at > r.cum[turn] && turn > 0) Geo.bearing(r.lat[turn - 1], r.lon[turn - 1], r.lat[turn], r.lon[turn]) else null
                if (way != null) gone += v
                take(Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = r.lat[i] + f * (r.lat[i + 1] - r.lat[i]); longitude = r.lon[i] + f * (r.lon[i + 1] - r.lon[i])
                    speed = v.toFloat(); accuracy = 4f; time = System.currentTimeMillis()
                    bearing = Geo.bearing(r.lat[i], r.lon[i], r.lat[i + 1], r.lon[i + 1]).toFloat()
                    if (way != null) { bearing = way.toFloat(); val q = Math.toRadians(way); latitude = r.lat[turn] + gone * cos(q) / 111195; longitude = r.lon[turn] + gone * sin(q) / 111195 / cos(Math.toRadians(r.lat[turn])) }
                }, true)
                main.postDelayed(this, 1000)
            }
        }
        sim = t; main.post(t)
    }
}

class NavService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("nav", "Πλοήγηση", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "nav").setSmallIcon(R.drawable.ic_note).setContentTitle("Πλοήγηση σε εξέλιξη")
            .setContentText(Nav.dest?.title ?: "").setContentIntent(open).setOngoing(true).build()
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1, n) }
        catch (e: Exception) { Log.w("Ploigisi", "foreground", e); stopSelf() }
        return START_NOT_STICKY
    }
}
