package gr.ploigisi

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.location.LocationManager
import android.os.*
import android.speech.RecognizerIntent
import android.text.*
import android.util.Log
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.*
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val lookups = Executors.newSingleThreadExecutor()
    private var search: Search? = null
    private lateinit var root: FrameLayout
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Number) = (v.toFloat() * d).roundToInt()

    private var night = false
    private var nightManual = false
    private var pal = DAY
    private val skin = ArrayList<(Pal) -> Unit>()

    private var started = false; private var resumed = false
    private var place: Place? = null
    private var plan: Route? = null
    private var planSeq = 0
    private var follow = true
    private var firstFix = true
    private var drawnSeg = -1
    private var drawnVersion = -1
    private var insTop = 0; private var insBottom = 0

    // What the arrow shows now; it glides between GPS fixes.
    private var sLat = 0.0; private var sLon = 0.0; private var sBear = 0.0; private var sZoom = 16.5
    private var glide: ValueAnimator? = null

    private lateinit var searchBar: LinearLayout; private lateinit var query: EditText; private lateinit var leadBtn: ImageView; private lateinit var endBtn: ImageView
    private lateinit var results: LinearLayout; private lateinit var resultsWrap: ScrollView
    private lateinit var sheet: LinearLayout; private lateinit var sName: TextView; private lateinit var sInfo: TextView; private lateinit var sTime: TextView; private lateinit var sDist: TextView
    private lateinit var goBtn: TextView; private lateinit var saveBtn: TextView; private lateinit var tollBtn: TextView; private lateinit var demoBtn: TextView
    private lateinit var banner: LinearLayout; private lateinit var turn: TurnView; private lateinit var bDist: TextView; private lateinit var bText: TextView
    private lateinit var bar: LinearLayout; private lateinit var nTime: TextView; private lateinit var nInfo: TextView
    private lateinit var speed: LinearLayout; private lateinit var speedNum: TextView
    private lateinit var side: LinearLayout; private lateinit var locBtn: ImageView; private lateinit var muteBtn: ImageView; private lateinit var nightBtn: ImageView
    private lateinit var pill: TextView; private lateinit var credit: TextView

    private val faces = HashMap<Int, Typeface>()
    private fun font(w: Int) = faces.getOrPut(w) { Typeface.Builder(assets, "fonts/commissioner.ttf").setFontVariationSettings("'wght' $w").setWeight(w).build() ?: Typeface.DEFAULT }

    // ---- small view helpers ----
    private fun round(c: Int, r: Number) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }
    private fun ripple(bg: Drawable, r: Number) = RippleDrawable(ColorStateList.valueOf(0x2A7A8AA0), bg, round(-1, r))
    private fun text(size: Float, w: Int, ink: ((Pal) -> Int)?): TextView = TextView(this).apply { textSize = size; typeface = font(w); includeFontPadding = false; if (ink != null) skin += { p -> setTextColor(ink(p)) } }
    private fun panel(v: View, r: Number) { v.elevation = dp(5).toFloat(); skin += { p -> v.background = round(p.panel, r) } }
    private fun lp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT; private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private fun iconBtn(label: String, onTap: () -> Unit) = ImageView(this).apply { contentDescription = label; scaleType = ImageView.ScaleType.CENTER; setOnClickListener { onTap() } }
    private fun button(t: String, bg: (Pal) -> Int, fg: (Pal) -> Int, h: Int, size: Float, onTap: () -> Unit) = text(size, 600, fg).apply {
        text = t; gravity = Gravity.CENTER; minHeight = dp(h); setPadding(dp(18), 0, dp(18), 0); isClickable = true; accessibilityDelegate = asButton
        skin += { p -> background = ripple(round(bg(p), h / 2), h / 2) }; setOnClickListener { onTap() }
    }
    private val asButton = object : View.AccessibilityDelegate() { override fun onInitializeAccessibilityNodeInfo(h: View, i: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(h, i); i.className = "android.widget.Button" } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Nav.init(this)
        MapLibre.getInstance(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        root = FrameLayout(this); setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        if (Data.ready(this)) begin() else install()
    }

    private fun install() {
        val c = col().apply { gravity = Gravity.CENTER; setPadding(dp(32), 0, dp(32), 0); setBackgroundColor(DAY.panel) }
        val t = TextView(this).apply { text = "Ετοιμάζω τους χάρτες"; textSize = 26f; typeface = font(700); setTextColor(DAY.ink); gravity = Gravity.CENTER }
        val s = TextView(this).apply { text = "Γίνεται μόνο την πρώτη φορά και δεν χρειάζεται ίντερνετ."; textSize = 16f; typeface = font(400); setTextColor(DAY.soft2); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(24)) }
        val p = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        c.addView(t); c.addView(s); c.addView(p, LinearLayout.LayoutParams(MATCH, WRAP)); root.addView(c, lp(MATCH, MATCH))
        Nav.work.execute {
            val err = Data.install(this) { v -> main.post { p.progress = v } }
            main.post { if (err == null) { root.removeAllViews(); begin() } else { t.text = "Κάτι πήγε στραβά"; s.text = err; p.visibility = View.GONE } }
        }
    }

    private fun begin() {
        if (isDestroyed) return
        Nav.work.execute { try { if (Nav.router == null) Nav.router = Router(applicationContext) } catch (e: Throwable) { Log.e("Ploigisi", "router", e) }; main.post { if (place != null && plan == null) makePlan() } }
        lookups.execute { try { search = Search(this) } catch (e: Throwable) { Log.e("Ploigisi", "search", e) }; main.post { open(intent) } }
        buildUi()
        Nav.onChange = { refresh() }
        pickTheme()
        val want = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(want[0]) == PackageManager.PERMISSION_GRANTED) Nav.listen() else requestPermissions(want.toTypedArray(), 1)
        refresh()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, g: IntArray) { Nav.listen(); refresh() }

    // ---- building the screen ----
    private fun buildUi() {
        mapView = MapView(this, MapLibreMapOptions.createFromAttributes(this).logoEnabled(false).attributionEnabled(false).compassEnabled(false).foregroundLoadColor(Color.parseColor(DAY.land)))
        mapView.onCreate(null); if (started) mapView.onStart(); if (resumed) mapView.onResume()
        root.addView(mapView, lp(MATCH, MATCH))
        mapView.getMapAsync { m ->
            map = m
            m.setMaxZoomPreference(19.5); m.setMinZoomPreference(5.0)
            m.setLatLngBoundsForCameraTarget(LatLngBounds.from(42.5, 30.5, 34.0, 18.5))
            val l = Nav.loc
            m.cameraPosition = CameraPosition.Builder().target(if (l != null) LatLng(l.latitude, l.longitude) else LatLng(39.2, 23.2)).zoom(if (l != null) 15.0 else 5.8).build()
            m.addOnCameraMoveStartedListener { r -> if (r == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE && follow) { follow = false; refresh() } }
            m.addOnMapLongClickListener { p -> drop(p); true }
            m.addOnMapClickListener { p -> tap(p) }
            loadStyle()
        }

        // search
        searchBar = row().apply { setPadding(dp(4), 0, dp(4), 0) }; panel(searchBar, 27)
        leadBtn = iconBtn("Αναζήτηση") { if (resultsWrap.visibility == View.VISIBLE) closeSearch() else openSearch() }
        endBtn = iconBtn("Φωνητική αναζήτηση") { if (query.text.isNotEmpty()) { query.setText(""); clearPlace(); openSearch() } else dictate() }
        query = EditText(this).apply {
            background = null; hint = "Πού πάμε;"; textSize = 17f; typeface = font(500); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; setPadding(dp(4), 0, dp(4), 0); id = View.generateViewId()
            skin += { p -> setTextColor(p.ink); setHintTextColor(p.soft2) }
            setOnFocusChangeListener { _, f -> if (f) openSearch() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { paintEnds(); if (resultsWrap.visibility == View.VISIBLE) { main.removeCallbacks(lookup); main.postDelayed(lookup, 130) } }
            })
            setOnEditorActionListener { _, _, _ -> hideKeys(); true }
        }
        searchBar.addView(leadBtn, dp(48), dp(48)); searchBar.addView(query, LinearLayout.LayoutParams(0, dp(48), 1f)); searchBar.addView(endBtn, dp(48), dp(48))
        skin += { paintEnds() }

        results = col(); resultsWrap = ScrollView(this).apply { visibility = View.GONE; addView(results); isClickable = true; skin += { p -> setBackgroundColor(p.panel) } }
        root.addView(resultsWrap, lp(MATCH, MATCH)); 

        // chosen place
        sheet = col().apply { visibility = View.GONE; isClickable = true; elevation = dp(8).toFloat(); skin += { p -> background = GradientDrawable().apply { setColor(p.panel); cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f) } } }
        sName = text(24f, 700) { it.ink }.apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }; sInfo = text(15f, 400) { it.soft2 }
        sTime = text(18f, 700) { it.good }; sDist = text(17f, 400) { it.soft2 }.apply { setPadding(dp(10), 0, 0, 0); maxLines = 2 }
        goBtn = button("Έναρξη", { 0xFF1D63E0.toInt() }, { -1 }, 52, 18f) { go(false) }
        saveBtn = button("Αποθήκευση", { it.chip }, { it.ink }, 52, 16f) { place?.let { Nav.store.toggle(it); showSaved() } }
        tollBtn = button("", { it.chip }, { it.ink }, 44, 15f) { Nav.store.tolls = !Nav.store.tolls; showTolls(); makePlan() }
        demoBtn = button("Εικονική οδήγηση", { it.chip }, { it.ink }, 44, 15f) { go(true) }
        val r1 = row().apply { addView(sTime); addView(sDist, LinearLayout.LayoutParams(0, WRAP, 1f)) }
        val r2 = row().apply { addView(goBtn, LinearLayout.LayoutParams(0, dp(52), 1f)); addView(saveBtn, LinearLayout.LayoutParams(WRAP, dp(52)).apply { leftMargin = dp(10) }) }
        val r3 = row().apply { addView(tollBtn, LinearLayout.LayoutParams(0, dp(44), 1f)); addView(demoBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(10) }) }
        sheet.addView(sName); sheet.addView(sInfo, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        for ((v, m) in listOf(r1 to 14, r2 to 16, r3 to 10)) sheet.addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(m) })
        root.addView(sheet, lp(MATCH, WRAP, Gravity.BOTTOM))

        // driving
        banner = row().apply { visibility = View.GONE; background = round(0xFF173F8F.toInt(), 22); elevation = dp(6).toFloat(); setPadding(dp(18), dp(16), dp(18), dp(16)); isClickable = true; contentDescription = "Επανάληψη οδηγίας"; setOnClickListener { repeatStep() } }
        turn = TurnView(this)
        bDist = text(32f, 700, null).apply { setTextColor(-1) }; bText = text(19f, 500, null).apply { setTextColor(-1); maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) }
        banner.addView(turn, dp(58), dp(58)); banner.addView(col().apply { addView(bDist); addView(bText) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(18) })
        root.addView(banner, lp(MATCH, WRAP, Gravity.TOP))

        bar = row().apply { visibility = View.GONE; isClickable = true; elevation = dp(8).toFloat(); skin += { p -> background = GradientDrawable().apply { setColor(p.panel); cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f) } } }
        nTime = text(28f, 700) { it.good }; nInfo = text(16f, 400) { it.soft2 }.apply { setPadding(0, dp(4), 0, 0) }
        bar.addView(col().apply { addView(nTime); addView(nInfo) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(button("Τέλος", { 0xFFC93425.toInt() }, { -1 }, 52, 18f) { end() }, LinearLayout.LayoutParams(WRAP, dp(52)))
        root.addView(bar, lp(MATCH, WRAP, Gravity.BOTTOM))

        speed = col().apply { gravity = Gravity.CENTER; visibility = View.GONE }; panel(speed, 36)
        speedNum = text(26f, 700) { it.ink }.apply { gravity = Gravity.CENTER }
        speed.addView(speedNum); speed.addView(text(13f, 400) { it.soft2 }.apply { text = "χλμ/ώ"; gravity = Gravity.CENTER })
        root.addView(speed, lp(dp(72), dp(72), Gravity.BOTTOM or Gravity.START))

        side = col()
        fun sideBtn(label: String, f: () -> Unit) = iconBtn(label, f).also { panel(it, 28); side.addView(it, LinearLayout.LayoutParams(dp(56), dp(56)).apply { topMargin = dp(12) }) }
        nightBtn = sideBtn("Ημέρα ή νύχτα") { nightManual = true; night = !night; applyTheme() }
        muteBtn = sideBtn("Φωνή") { Nav.store.mute = !Nav.store.mute; if (Nav.store.mute) Nav.hush(); applySkin() }
        locBtn = sideBtn("Η θέση μου") { follow = true; if (Nav.loc == null) note("Περιμένω σήμα GPS") ; if (!Nav.active) Nav.loc?.let { toMe() }; refresh() }
        side.clipToPadding = false; side.clipChildren = false
        skin += { p ->
            nightBtn.setImageDrawable(Icon(if (night) Paths.SUN else Paths.MOON, p.ink, dp(26)))
            muteBtn.setImageDrawable(Icon(if (Nav.store.mute) Paths.MUTE else Paths.SOUND, p.ink, dp(26)))
            locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else p.ink, dp(26), follow))
        }
        root.addView(side, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END))

        credit = text(11f, 400, null).apply { text = "© OpenStreetMap"; skin += { p -> setTextColor(Color.parseColor(p.soft)) } }
        root.addView(credit, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        pill = text(16f, 600, null).apply { visibility = View.GONE; setTextColor(-1); background = round(0xF01B2430.toInt(), 22); setPadding(dp(18), dp(12), dp(18), dp(12)); elevation = dp(7).toFloat(); gravity = Gravity.CENTER; maxWidth = dp(320) }
        root.addView(pill, lp(WRAP, WRAP, Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        root.addView(searchBar, lp(MATCH, dp(54), Gravity.TOP))
        resultsWrap.elevation = dp(9).toFloat(); searchBar.elevation = dp(10).toFloat()

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, i ->
            val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()); insTop = s.top; insBottom = s.bottom
            place(i.getInsets(WindowInsetsCompat.Type.ime()).bottom); i
        }
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) main.post { place(0) } }
        for (v in listOf<View>(sheet, bar)) v.addOnLayoutChangeListener { _, _, t, _, bt, _, ot, _, ob -> if (bt - t != ob - ot) main.post { lift() } }
        mapView.defaultFocusHighlightEnabled = false; root.defaultFocusHighlightEnabled = false
        place(0); applySkin(); showTolls(); ViewCompat.requestApplyInsets(root)
    }

    private fun place(ime: Int) {
        // On a wide screen the panels keep a phone's width at the left, so the map stays visible.
        val wide = root.width > root.height && root.width > dp(600); val w = if (wide) dp(400) else MATCH
        fun set(v: View, f: FrameLayout.LayoutParams.() -> Unit) { val p = v.layoutParams as FrameLayout.LayoutParams; p.f(); v.layoutParams = p }
        set(searchBar) { width = w; setMargins(dp(16), insTop + dp(10), dp(16), 0) }
        set(banner) { width = w; setMargins(dp(12), insTop + dp(8), dp(12), 0) }
        set(sheet) { width = w; gravity = Gravity.BOTTOM or Gravity.START }; set(bar) { width = w; gravity = Gravity.BOTTOM or Gravity.START }
        sheet.setPadding(dp(20), dp(22), dp(20), dp(18) + insBottom); bar.setPadding(dp(20), dp(18), dp(20), dp(18) + insBottom)
        resultsWrap.setPadding(0, insTop + dp(72), 0, max(ime, insBottom)); set(pill) { topMargin = insTop + dp(150) }
        lift()
    }

    private fun lift() {
        val wide = root.width > root.height && root.width > dp(600)
        val h = if (sheet.visibility == View.VISIBLE) sheet.height else if (bar.visibility == View.VISIBLE) bar.height else insBottom
        for ((v, m) in listOf(side to 20, speed to 20, credit to 6)) {
            val p = v.layoutParams as FrameLayout.LayoutParams
            p.bottomMargin = (if (wide && v === side) insBottom else h) + dp(m); p.leftMargin = dp(16); p.rightMargin = dp(16)
            if (v === credit) p.leftMargin = dp(if (speed.visibility == View.VISIBLE) 96 else 16)
            v.layoutParams = p
        }
    }

    // ---- theme ----
    private fun pickTheme() {
        if (!nightManual) { val l = Nav.loc; val n = Geo.isNight(l?.latitude ?: 39.0, l?.longitude ?: 23.0); if (n != night) { night = n; applyTheme() } }
        main.removeCallbacks(themeTick); main.postDelayed(themeTick, 300_000)
    }
    private val themeTick = Runnable { pickTheme() }
    private fun applySkin() { for (f in skin.toList()) f(pal); WindowCompat.getInsetsController(window, root).apply { isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night } }
    private fun applyTheme() { pal = if (night) NIGHT else DAY; applySkin(); loadStyle(); if (resultsWrap.visibility == View.VISIBLE) lookup.run() }

    private fun loadStyle() {
        val m = map ?: return
        style = null
        m.setStyle(Style.Builder().fromJson(MapStyle.json(pal))) { s ->
            s.addImage("arrow", Bitmaps.arrow(d)); s.addImage("dot", Bitmaps.dot(d)); s.addImage("pin", Bitmaps.pin(d)); s.addImage("shield", Bitmaps.shield(d))
            for ((k, v) in Bitmaps.pois(d)) s.addImage(k, v)
            style = s; drawnSeg = -1
            calm(); drawPin(); drawRoute(); drawMe()
        }
    }
    private fun src(n: String) = style?.getSourceAs<GeoJsonSource>(n)
    private val empty = """{"type":"FeatureCollection","features":[]}"""
    private fun pt(lat: Double, lon: Double, props: String = "") = """{"type":"Feature","properties":{$props},"geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""
    /** While driving, only fuel and the bigger places stay on the map. */
    private fun calm() {
        val v = if (Nav.active) "none" else "visible"
        for (id in listOf("poi2", "poi3", "hn", "peak")) style?.getLayer(id)?.setProperties(org.maplibre.android.style.layers.PropertyFactory.visibility(v))
    }
    private fun drawPin() { val p = if (Nav.active) Nav.dest else place; src("pin")?.setGeoJson(if (p == null) empty else pt(p.lat, p.lon)) }
    private fun drawRoute() {
        val r = if (Nav.active) Nav.route else plan
        if (r == null) { src("route")?.setGeoJson(empty); drawnSeg = -1; return }
        if (Nav.active) { drawnSeg = Nav.seg; drawnVersion = Nav.routeVersion; src("route")?.setGeoJson(r.geojson(Nav.seg + 1, sLat, sLon)) } else src("route")?.setGeoJson(r.geojson())
    }
    private fun drawMe() { if (Nav.loc == null) return; src("me")?.setGeoJson(pt(sLat, sLon, "\"i\":\"${if (Nav.active) "arrow" else "dot"}\",\"b\":${if (Nav.active) sBear else 0}")) }

    // ---- live updates ----
    private var lastLat = 0.0; private var lastLon = 0.0; private var wasActive = false
    private fun refresh() {
        if (!this::pill.isInitialized) return
        val l = Nav.loc
        if (l != null) {
            val tLat = if (Nav.active) Nav.snapLat else l.latitude; val tLon = if (Nav.active) Nav.snapLon else l.longitude
            if (tLat != lastLat || tLon != lastLon || wasActive != Nav.active) { lastLat = tLat; lastLon = tLon; glideTo(tLat, tLon, Nav.bearing) }
            if (firstFix) { firstFix = false; if (place == null && !Nav.active) toMe(); if (place != null && plan == null) makePlan() }
        }
        if (wasActive != Nav.active) calm()
        wasActive = Nav.active
        if (Nav.active) showDrive()
        val on = Nav.active
        banner.visibility = if (on) View.VISIBLE else View.GONE; bar.visibility = banner.visibility; speed.visibility = banner.visibility
        searchBar.visibility = if (on) View.GONE else View.VISIBLE
        if (on) { sheet.visibility = View.GONE; resultsWrap.visibility = View.GONE }
        muteBtn.visibility = if (on) View.VISIBLE else View.GONE
        locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else pal.ink, dp(26), follow))
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lift(); status()
    }

    private fun showDrive() {
        val r = Nav.route ?: return
        val s = r.steps[Nav.step]
        if (Nav.arrived) { turn.set(4, 0); bDist.text = "Έφτασες"; bText.text = Nav.dest?.name; nTime.text = "Τέλος διαδρομής"; nInfo.text = "" }
        else {
            turn.set(s.type, s.exit); bDist.text = if (Nav.toStep < 30) "Τώρα" else "Σε ${Geo.meters(Nav.toStep)}"; bText.text = s.text
            nTime.text = Geo.duration(Nav.leftTime)
            nInfo.text = "${if (Nav.left < 30) "0 μ." else Geo.meters(Nav.left)} Άφιξη ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() + (Nav.leftTime * 1000).toLong()))}"
        }
        speedNum.text = "${((Nav.loc?.speed ?: 0f) * 3.6f).roundToInt()}"
        drawRoute()
    }

    private var noteText: String? = null
    private val clearNote = Runnable { noteText = null; status() }
    private fun note(t: String, ms: Long = 3500) { noteText = t; main.removeCallbacks(clearNote); main.postDelayed(clearNote, ms); status() }
    private val statusTick = Runnable { status() }
    private fun status() {
        val lm = getSystemService(LocationManager::class.java)
        val lost = SystemClock.elapsedRealtime() - Nav.fixAt > 6000
        var tap: (() -> Unit)? = null
        val t = when {
            noteText != null -> noteText
            resultsWrap.visibility == View.VISIBLE -> null
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED -> { tap = { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) }; "Δώσε άδεια για την ακριβή τοποθεσία. Πάτα εδώ." }
            !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> { tap = { startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }; "Η Τοποθεσία είναι κλειστή. Πάτα εδώ για να την ανοίξεις." }
            Nav.rerouting -> "Νέα διαδρομή…"
            Nav.active && !Nav.arrived && !Nav.simulating && lost -> "Χάθηκε το σήμα GPS"
            Nav.active && Nav.voiceOk == false -> { tap = { try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (_: Exception) {} }; "Λείπει η ελληνική φωνή. Πάτα εδώ για να την κατεβάσεις." }
            else -> null
        }
        pill.text = t; pill.visibility = if (t == null) View.GONE else View.VISIBLE
        if (tap != null) pill.setOnClickListener { tap() } else { pill.setOnClickListener(null); pill.isClickable = false }
        main.removeCallbacks(statusTick); main.postDelayed(statusTick, 3000)
    }

    private fun glideTo(lat: Double, lon: Double, b: Double) {
        glide?.cancel()
        val far = Geo.dist(sLat, sLon, lat, lon) > 400
        val a0 = if (far) lat else sLat; val o0 = if (far) lon else sLon; val b0 = sBear; val db = Geo.turn(b0, b)
        val v = Nav.loc?.speed ?: 0f
        val z0 = sZoom; val z1 = if (Nav.active && Nav.toStep < 180) 17.2 else (17.1 - v / 32.0 * 1.6).coerceIn(15.3, 17.1)
        var last = 0L
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (far) 1 else 1000; interpolator = null
            addUpdateListener {
                val now = SystemClock.uptimeMillis(); val f = it.animatedValue as Float
                if (now - last < 30 && f < 1f) return@addUpdateListener
                last = now
                sLat = a0 + (lat - a0) * f; sLon = o0 + (lon - o0) * f; sBear = (b0 + db * min(1f, f * 1.6f) + 360) % 360; sZoom = z0 + (z1 - z0) * f
                drawMe(); if (Nav.active && follow) camera()
            }
            start()
        }
    }
    private fun camera() {
        val m = map ?: return; val h = root.height.toDouble(); val wide = root.width > root.height && root.width > dp(600)
        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(sLat, sLon)).zoom(sZoom).tilt(48.0).bearing(sBear)
            .padding(if (wide) dp(400).toDouble() else 0.0, h * .36, 0.0, 0.0).build()))
    }
    private fun toMe() {
        val l = Nav.loc ?: return; sLat = l.latitude; sLon = l.longitude; drawMe()
        map?.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(l.latitude, l.longitude)).zoom(max(15.0, map?.cameraPosition?.zoom ?: 15.0)).tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()), 700)
    }

    // ---- search ----
    private fun centre(): Pair<Double, Double> { val l = Nav.loc; if (l != null) return l.latitude to l.longitude; val t = map?.cameraPosition?.target; return (t?.latitude ?: 39.0) to (t?.longitude ?: 23.0) }
    private var lookSeq = 0
    private val lookup = Runnable { doLookup() }
    private fun doLookup() {
        val q = query.text.toString(); val seq = ++lookSeq; val (a, o) = centre()
        if (Search.norm(q).length < 2) { showStart(); return }
        lookups.execute {
            val t = SystemClock.uptimeMillis()
            val r = try { search?.find(q, a, o) ?: emptyList() } catch (e: Exception) { Log.e("Ploigisi", "find", e); emptyList() }
            Log.i("Ploigisi", "FIND $q ${r.size} ${SystemClock.uptimeMillis() - t}ms ${r.take(3)}")
            main.post { if (seq == lookSeq) showList(r, "Δεν βρέθηκε. Δοκίμασε άλλη λέξη ή κράτα πατημένο το σημείο στον χάρτη.") }
        }
    }
    private fun openSearch() {
        if (Nav.active) return
        val was = resultsWrap.visibility == View.VISIBLE
        resultsWrap.visibility = View.VISIBLE; paintEnds()
        if (!was) { if (query.text.isNotEmpty()) query.selectAll(); showStart() }
        if (!query.hasFocus()) query.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(query, 0); status()
    }
    private fun hideKeys() { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0) }
    private fun closeSearch() { resultsWrap.visibility = View.GONE; query.clearFocus(); hideKeys(); lookSeq++; query.setText(place?.name ?: ""); paintEnds(); status() }
    private fun paintEnds() {
        val open = resultsWrapOpen()
        leadBtn.setImageDrawable(Icon(if (open) Paths.BACK else Paths.SEARCH, pal.soft2, dp(22))); leadBtn.contentDescription = if (open) "Πίσω" else "Αναζήτηση"
        val has = query.text.isNotEmpty()
        endBtn.setImageDrawable(Icon(if (has) Paths.CLOSE else Paths.MIC, if (has) pal.soft2 else 0xFF1D63E0.toInt(), dp(22))); endBtn.contentDescription = if (has) "Καθαρισμός" else "Φωνητική αναζήτηση"
        if (!has && !micThere) endBtn.visibility = View.INVISIBLE else endBtn.visibility = View.VISIBLE
    }
    private fun resultsWrapOpen() = this::resultsWrap.isInitialized && resultsWrap.visibility == View.VISIBLE
    private val micThere by lazy { packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty() }
    private fun dictate() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "el-GR").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true), 2) }
        catch (e: Exception) { note("Η φωνητική αναζήτηση δεν υπάρχει σε αυτό το κινητό") }
    }
    override fun onActivityResult(q: Int, r: Int, i: Intent?) { if (q == 2) i?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { openSearch(); query.setText(it) } }

    private fun showStart() {
        results.removeAllViews()
        val kinds = listOf("Βενζινάδικα" to "Βενζινάδικο", "Πάρκινγκ" to "Πάρκινγκ", "Φαρμακεία" to "Φαρμακείο", "Σούπερ μάρκετ" to "Σούπερ μάρκετ", "ΑΤΜ" to "ΑΤΜ", "Νοσοκομεία" to "Νοσοκομείο", "Φόρτιση" to "Φόρτιση αυτοκινήτου")
        val strip = row().apply { setPadding(dp(16), dp(4), dp(8), dp(8)) }
        for ((t, k) in kinds) strip.addView(chip(t) {
            hideKeys(); val (a, o) = centre(); val seq = ++lookSeq
            lookups.execute { val r = try { search?.nearby(k, a, o) ?: emptyList() } catch (e: Exception) { emptyList() }; main.post { if (seq == lookSeq) showList(r, "Δεν βρέθηκε κάτι κοντά.") } }
        }, LinearLayout.LayoutParams(WRAP, dp(44)).apply { rightMargin = dp(8) })
        results.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
        val saved = Nav.store.saved(); val rec = Nav.store.recent().filterNot { r -> saved.any { it.name == r.name && it.lat == r.lat } }
        if (saved.isNotEmpty()) { head("Αποθηκευμένα"); saved.forEach { item(it, Paths.STAR) } }
        if (rec.isNotEmpty()) { head("Πρόσφατα"); rec.forEach { item(it, Paths.CLOCK) } }
        if (saved.isEmpty() && rec.isEmpty()) hint("Γράψε πόλη, δρόμο ή όνομα. Μπορείς και να κρατήσεις πατημένο ένα σημείο στον χάρτη.")
    }
    private fun chip(t: String, f: () -> Unit) = TextView(this).apply { text = t; textSize = 15f; typeface = font(600); setTextColor(pal.ink); gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); background = ripple(round(pal.chip, 22), 22); accessibilityDelegate = asButton; setOnClickListener { f() } }
    private fun head(t: String) = results.addView(TextView(this).apply { text = t; textSize = 15f; typeface = font(600); setTextColor(pal.soft2); setPadding(dp(20), dp(14), dp(20), dp(4)) })
    private fun hint(t: String) = results.addView(TextView(this).apply { text = t; textSize = 16f; typeface = font(400); setTextColor(pal.soft2); setPadding(dp(20), dp(18), dp(20), dp(18)); setLineSpacing(0f, 1.2f) })
    private fun showList(l: List<Place>, none: String) { results.removeAllViews(); resultsWrap.scrollTo(0, 0); if (l.isEmpty()) hint(none) else l.forEach { item(it, Paths.PIN) } }
    private fun item(p: Place, icon: String) {
        val r = row().apply { minimumHeight = dp(64); setPadding(dp(20), dp(10), dp(20), dp(10)); background = ripple(ColorDrawable(0), 0); setOnClickListener { choose(p) } }
        r.addView(ImageView(this).apply { setImageDrawable(Icon(icon, pal.soft2, dp(22))) }, dp(22), dp(22))
        r.addView(col().apply {
            addView(TextView(context).apply { text = p.name; textSize = 17f; typeface = font(500); setTextColor(pal.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            if (p.info.isNotEmpty()) addView(TextView(context).apply { text = p.info; textSize = 14f; typeface = font(400); setTextColor(pal.soft2); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(16); rightMargin = dp(12) })
        Nav.loc?.let { r.addView(TextView(this).apply { text = Geo.meters(max(30.0, Geo.dist(it.latitude, it.longitude, p.lat, p.lon))); textSize = 14f; typeface = font(500); setTextColor(pal.soft2) }) }
        results.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    // ---- chosen place and its route ----
    private fun choose(p: Place) {
        place = p; plan = null; follow = false
        closeSearch(); drawPin(); drawRoute()
        sName.text = p.name; sInfo.text = p.info; sInfo.visibility = if (p.info.isEmpty()) View.GONE else View.VISIBLE
        sheet.visibility = View.VISIBLE; showSaved(); makePlan(); refresh()
        map?.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(15.0).tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()), 500)
    }
    private fun clearPlace() { place = null; plan = null; planSeq++; sheet.visibility = View.GONE; drawPin(); drawRoute(); refresh() }
    private fun showSaved() { saveBtn.text = if (place?.let { Nav.store.isSaved(it) } == true) "Αποθηκεύτηκε" else "Αποθήκευση" }
    private fun showTolls() { tollBtn.text = if (Nav.store.tolls) "Με διόδια" else "Χωρίς διόδια" }
    private fun makePlan() {
        val p = place ?: return
        plan = null; val seq = ++planSeq; sTime.text = "Υπολογίζω…"; sDist.text = ""; enable(false)
        Nav.plan(p, null) { r, err ->
            if (seq != planSeq) return@plan
            plan = r
            if (r == null) { sTime.text = ""; sDist.text = err; sDist.setPadding(0, 0, 0, 0) }
            else {
                sDist.setPadding(dp(10), 0, 0, 0)
                sTime.text = Geo.duration(r.time); sDist.text = Geo.meters(max(30.0, r.length)) + (if (r.via.isNotEmpty()) " μέσω ${r.via}" else "") + (if (r.tolls) ", έχει διόδια" else "")
                Log.i("Ploigisi", "ROUTE ${r.length.toInt()}m ${r.time.toInt()}s via ${r.via}"); r.steps.forEach { s -> Log.i("Ploigisi", "STEP ${s.type} ${s.text}") }
                enable(true); drawRoute(); main.postDelayed({ if (plan === r) fit(r) }, 60)
            }
        }
    }
    private fun enable(on: Boolean) { for (b in listOf(goBtn, demoBtn)) { b.isEnabled = on; b.alpha = if (on) 1f else .45f } }
    private fun fit(r: Route) {
        val m = map ?: return; val b = LatLngBounds.from(r.lat.max(), r.lon.max(), r.lat.min(), r.lon.min())
        val wide = root.width > root.height && root.width > dp(600)
        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).padding(0.0, 0.0, 0.0, 0.0).build()))
        m.easeCamera(CameraUpdateFactory.newLatLngBounds(b, 0.0, 0.0, if (wide) dp(440) else dp(48), insTop + dp(120), dp(48), if (wide) dp(48) else sheet.height + dp(40)), 700)
    }
    private fun drop(p: LatLng) {
        if (Nav.active) return
        val (la, lo) = p.latitude to p.longitude
        lookups.execute { val n = try { search?.near(la, lo) } catch (e: Exception) { null }
            main.post { choose(Place(if (n != null) "Κοντά: ${n.name}" else "Σημείο στον χάρτη", String.format(java.util.Locale.ROOT, "%.5f, %.5f", la, lo), la, lo)) } }
    }
    private fun tap(p: LatLng): Boolean {
        val m = map ?: return false; if (Nav.active) return false
        val s = m.projection.toScreenLocation(p); val k = 14 * d
        val f = m.queryRenderedFeatures(RectF(s.x - k, s.y - k, s.x + k, s.y + k), "poi1", "poi2", "poi3").firstOrNull() ?: return false
        val g = f.geometry() as? org.maplibre.geojson.Point ?: return false
        val n = f.getStringProperty("name:el") ?: f.getStringProperty("name") ?: return false
        choose(Place(n, "", g.latitude(), g.longitude())); return true
    }

    private fun go(demo: Boolean) { val r = plan ?: return; val p = place ?: return; follow = true; drawnSeg = -1; sLat = r.lat[0]; sLon = r.lon[0]; Nav.start(r, p, demo); drawPin(); drawRoute() }
    private fun repeatStep() { val r = Nav.route ?: return; Nav.say("Σε ${Geo.spoken(Nav.toStep)}, ${r.steps[Nav.step].text.replaceFirstChar { it.lowercase() }}", true) }
    private fun end() { Nav.stop(); glide?.cancel(); follow = true; clearPlace(); query.setText(""); toMe(); pickTheme() }

    private fun back() {
        when { !this::pill.isInitialized -> moveTaskToBack(true); resultsWrapOpen() -> closeSearch(); Nav.active -> moveTaskToBack(true); place != null -> { query.setText(""); clearPlace(); follow = true; toMe() }; else -> moveTaskToBack(true) }
    }
    @Deprecated("") override fun onBackPressed() = back()

    /** Another app sent a point (geo: link), or the search text to look for. */
    private fun open(i: Intent?) {
        val u = i?.data ?: return; i.data = null
        val s = android.net.Uri.decode(u.schemeSpecificPart); val num = Regex("(-?\\d+\\.?\\d*),(-?\\d+\\.?\\d*)")
        val q = s.substringAfter("q=", "").substringBefore('&').replace('+', ' ')
        val m = num.find(if (num.containsMatchIn(q)) q else s.substringBefore('?'))
        val la = m?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0; val lo = m?.groupValues?.get(2)?.toDoubleOrNull() ?: 0.0
        if (Nav.active) return
        if (la != 0.0 || lo != 0.0) choose(Place(Regex("\\(([^)]+)\\)").find(q)?.groupValues?.get(1) ?: "Σημείο στον χάρτη", "", la, lo))
        else if (q.isNotBlank()) { openSearch(); query.setText(q); hideKeys() }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); if (this::pill.isInitialized) open(i) }

    // ---- lifecycle ----
    override fun onStart() { super.onStart(); started = true; if (this::pill.isInitialized) { mapView.onStart(); Nav.onChange = { refresh() }; Nav.listen(); pickTheme(); refresh() } }
    override fun onResume() { super.onResume(); resumed = true; if (this::pill.isInitialized) { mapView.onResume(); refresh() } }
    override fun onPause() { resumed = false; if (this::pill.isInitialized) mapView.onPause(); super.onPause() }
    override fun onStop() { started = false; if (this::pill.isInitialized) { mapView.onStop(); Nav.onChange = null; Nav.unlisten(); main.removeCallbacks(statusTick) }; super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); if (this::pill.isInitialized) mapView.onLowMemory() }
    override fun onDestroy() { if (this::pill.isInitialized) mapView.onDestroy(); super.onDestroy() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if (this::pill.isInitialized) root.post { ViewCompat.requestApplyInsets(root); place(0) } }
}
