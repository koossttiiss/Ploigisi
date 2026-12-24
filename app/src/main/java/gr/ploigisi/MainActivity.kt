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
    private var pal = DAY
    private val skin = ArrayList<(Pal) -> Unit>()

    private var started = false; private var resumed = false
    private var place: Place? = null
    private var plan: Route? = null
    private var base: Route? = null        // the first way offered; grey while another one is chosen
    private lateinit var sNote: TextView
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
    private lateinit var side: LinearLayout; private lateinit var locBtn: ImageView; private lateinit var muteBtn: ImageView; private lateinit var gearBtn: ImageView; private lateinit var gearTop: ImageView
    private lateinit var page: LinearLayout; private lateinit var pageWrap: ScrollView; private var pageKind = 0 // 0 closed, 1 settings, 2 name for a place
    private lateinit var contBtn: TextView
    private lateinit var updCard: LinearLayout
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
        lookups.execute { try { if (Updates.state != State.INSTALLING) Data.tidy(this, Data.current(this)); search = Search(this) } catch (e: Throwable) { Log.e("Ploigisi", "search", e) }; main.post { open(intent) }; search?.ready() }
        buildUi()
        Nav.onChange = { refresh() }
        hookUpdates(); pickTheme()
        val want = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(want[0]) == PackageManager.PERMISSION_GRANTED) Nav.listen() else requestPermissions(want.toTypedArray(), 1)
        refresh()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, g: IntArray) {
        Nav.listen(); refresh() }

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
            // Moving, turning or zooming by hand lets the map go; tilting with two fingers keeps it on the road.
            fun letGo() { if (follow) { follow = false; heldAt = SystemClock.uptimeMillis(); refresh() } }
            m.addOnMoveListener(object : MapLibreMap.OnMoveListener { override fun onMoveBegin(g: org.maplibre.android.gestures.MoveGestureDetector) = letGo(); override fun onMove(g: org.maplibre.android.gestures.MoveGestureDetector) {}; override fun onMoveEnd(g: org.maplibre.android.gestures.MoveGestureDetector) {} })
            m.addOnScaleListener(object : MapLibreMap.OnScaleListener { override fun onScaleBegin(g: org.maplibre.android.gestures.StandardScaleGestureDetector) = letGo(); override fun onScale(g: org.maplibre.android.gestures.StandardScaleGestureDetector) {}; override fun onScaleEnd(g: org.maplibre.android.gestures.StandardScaleGestureDetector) {} })
            m.addOnRotateListener(object : MapLibreMap.OnRotateListener { override fun onRotateBegin(g: org.maplibre.android.gestures.RotateGestureDetector) = letGo(); override fun onRotate(g: org.maplibre.android.gestures.RotateGestureDetector) {}; override fun onRotateEnd(g: org.maplibre.android.gestures.RotateGestureDetector) {} })
            m.addOnShoveListener(object : MapLibreMap.OnShoveListener {
                override fun onShoveBegin(g: org.maplibre.android.gestures.ShoveGestureDetector) { tilting = true; if (!follow && SystemClock.uptimeMillis() - heldAt < 700) { follow = true; refresh() } }
                override fun onShove(g: org.maplibre.android.gestures.ShoveGestureDetector) {}
                override fun onShoveEnd(g: org.maplibre.android.gestures.ShoveGestureDetector) { tilting = false; val t = m.cameraPosition.tilt.toFloat(); if (Nav.active) Nav.store.driveTilt = t else Nav.store.tilt = if (t < 8) 0f else t; Log.i("Ploigisi", "TILT $t follow $follow") }
            })
            m.addOnCameraIdleListener { if (plan != null && !Nav.active) tags() }
            m.addOnMapLongClickListener { p -> drop(p); true }
            m.addOnMapClickListener { p -> tap(p) }
            loadStyle()
        }

        // search
        searchBar = row().apply { setPadding(dp(4), 0, dp(4), 0) }; panel(searchBar, 27)
        leadBtn = iconBtn("Αναζήτηση") { if (resultsWrap.visibility == View.VISIBLE) closeSearch() else openSearch() }
        gearTop = iconBtn("Ρυθμίσεις") { openSettings() }
        endBtn = iconBtn("Καθαρισμός") { query.setText(""); clearPlace(); openSearch() }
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
        searchBar.addView(leadBtn, dp(48), dp(48)); searchBar.addView(query, LinearLayout.LayoutParams(0, dp(48), 1f)); searchBar.addView(endBtn, dp(48), dp(48)); searchBar.addView(gearTop, dp(46), dp(48))
        skin += { p -> gearTop.setImageDrawable(Icon(Paths.GEAR, p.ink, dp(24))); paintEnds() }

        results = col(); resultsWrap = ScrollView(this).apply { visibility = View.GONE; addView(results); isClickable = true; skin += { p -> setBackgroundColor(p.panel) } }
        root.addView(resultsWrap, lp(MATCH, MATCH)); 

        // chosen place
        sheet = col().apply { visibility = View.GONE; isClickable = true; elevation = dp(8).toFloat(); skin += { p -> background = GradientDrawable().apply { setColor(p.panel); cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f) } } }
        sName = text(24f, 700) { it.ink }.apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }; sInfo = text(15f, 400) { it.soft2 }
        sTime = text(24f, 700) { it.good }; sDist = text(18f, 400) { it.ink }.apply { setPadding(dp(12), 0, 0, 0); maxLines = 2 }; sNote = text(15f, 400) { it.soft2 }.apply { maxLines = 2 }
        goBtn = button("Έναρξη", { 0xFF1D63E0.toInt() }, { -1 }, 52, 18f) { go(false) }
        saveBtn = button("Αποθήκευση", { it.chip }, { it.ink }, 52, 16f) { if (plan?.by != null) firstWay() else place?.let { openName(it) } }
        tollBtn = button("", { it.chip }, { it.ink }, 44, 15f) { Nav.store.tolls = !Nav.store.tolls; showTolls(); makePlan() }
        demoBtn = button("Εικονική οδήγηση", { it.chip }, { it.ink }, 44, 15f) { go(true) }
        val r1 = row().apply { addView(sTime); addView(sDist, LinearLayout.LayoutParams(0, WRAP, 1f)) }
        val r2 = row().apply { addView(goBtn, LinearLayout.LayoutParams(0, dp(52), 1f)); addView(saveBtn, LinearLayout.LayoutParams(WRAP, dp(52)).apply { leftMargin = dp(10) }) }
        val r3 = row().apply { addView(tollBtn, LinearLayout.LayoutParams(0, dp(44), 1f)); addView(demoBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(10) }) }
        sheet.addView(sName); sheet.addView(sInfo, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        for ((v, m) in listOf(r1 to 12, sNote to 2, r2 to 14, r3 to 10)) sheet.addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(m) })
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
        contBtn = button("Συνέχεια", { 0xFF1D63E0.toInt() }, { -1 }, 52, 17f) { goOn() }.apply { visibility = View.GONE }
        bar.addView(contBtn, LinearLayout.LayoutParams(WRAP, dp(52)).apply { rightMargin = dp(10) })
        bar.addView(button("Τέλος", { 0xFFC93425.toInt() }, { -1 }, 52, 18f) { end() }, LinearLayout.LayoutParams(WRAP, dp(52)))
        root.addView(bar, lp(MATCH, WRAP, Gravity.BOTTOM))

        speed = col().apply { gravity = Gravity.CENTER; visibility = View.GONE }; panel(speed, 36)
        speedNum = text(26f, 700) { it.ink }.apply { gravity = Gravity.CENTER }
        speed.addView(speedNum); speed.addView(text(13f, 400) { it.soft2 }.apply { text = "χλμ/ώ"; gravity = Gravity.CENTER })
        root.addView(speed, lp(dp(72), dp(72), Gravity.BOTTOM or Gravity.START))

        side = col()
        fun sideBtn(label: String, f: () -> Unit) = iconBtn(label, f).also { panel(it, 28); side.addView(it, LinearLayout.LayoutParams(dp(56), dp(56)).apply { topMargin = dp(12) }) }
        gearBtn = sideBtn("Ρυθμίσεις") { openSettings() }
        muteBtn = sideBtn("Φωνή") { Nav.store.mute = !Nav.store.mute; if (Nav.store.mute) Nav.hush(); applySkin() }
        locBtn = sideBtn("Η θέση μου") { follow = true; if (Nav.loc == null) note("Περιμένω σήμα GPS") ; if (!Nav.active) Nav.loc?.let { toMe() }; refresh() }
        side.gravity = Gravity.END
        side.clipToPadding = false; side.clipChildren = false
        skin += { p ->
            gearBtn.setImageDrawable(Icon(Paths.GEAR, p.ink, dp(26)))
            muteBtn.setImageDrawable(Icon(if (Nav.store.mute) Paths.MUTE else Paths.SOUND, p.ink, dp(26)))
            locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else p.ink, dp(26), follow))
        }
        root.addView(side, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END))

        updCard = bottomCard(8); root.addView(updCard, lp(MATCH, WRAP, Gravity.BOTTOM))

        credit = text(11f, 400, null).apply { text = "© OpenStreetMap"; skin += { p -> setTextColor(Color.parseColor(p.soft)) } }
        root.addView(credit, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        pill = text(16f, 600, null).apply { visibility = View.GONE; setTextColor(-1); background = round(0xF01B2430.toInt(), 22); setPadding(dp(18), dp(12), dp(18), dp(12)); elevation = dp(16).toFloat(); gravity = Gravity.CENTER; maxWidth = dp(320) }
        root.addView(pill, lp(WRAP, WRAP, Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        root.addView(searchBar, lp(MATCH, dp(54), Gravity.TOP))
        resultsWrap.elevation = dp(9).toFloat(); searchBar.elevation = dp(10).toFloat()

        page = col(); pageWrap = ScrollView(this).apply { visibility = View.GONE; isClickable = true; isFillViewport = true; elevation = dp(14).toFloat(); addView(page) }
        root.addView(pageWrap, lp(MATCH, MATCH))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, i ->
            val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()); insTop = s.top; insBottom = s.bottom
            place(i.getInsets(WindowInsetsCompat.Type.ime()).bottom); i
        }
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) main.post { place(0) } }
        for (v in listOf<View>(sheet, bar, updCard)) v.addOnLayoutChangeListener { _, _, t, _, bt, _, ot, _, ob -> if (bt - t != ob - ot) main.post { lift() } }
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
        for (v in listOf(updCard)) { set(v) { width = w; gravity = Gravity.BOTTOM or Gravity.START }; v.setPadding(dp(20), dp(22), dp(20), dp(18) + insBottom) }
        sheet.setPadding(dp(20), dp(22), dp(20), dp(18) + insBottom); bar.setPadding(dp(20), dp(18), dp(20), dp(18) + insBottom)
        resultsWrap.setPadding(0, insTop + dp(72), 0, max(ime, insBottom)); pageWrap.setPadding(0, insTop, 0, max(ime, insBottom)); set(pill) { topMargin = insTop + dp(150) }
        lift()
    }

    private fun lift() {
        val wide = root.width > root.height && root.width > dp(600)
        val h = listOf(sheet, bar, updCard).filter { it.visibility == View.VISIBLE }.maxOfOrNull { it.height } ?: insBottom
        for ((v, m) in listOf(side to 20, speed to 20, credit to 6)) {
            val p = v.layoutParams as FrameLayout.LayoutParams
            p.bottomMargin = (if (wide && v === side) insBottom else h) + dp(m); p.leftMargin = dp(16); p.rightMargin = dp(16)
            if (v === credit) p.leftMargin = dp(if (speed.visibility == View.VISIBLE) 96 else 16)
            v.layoutParams = p
        }
    }

    // ---- theme ----
    private fun pickTheme() {
        val l = Nav.loc; val n = when (Nav.store.theme) { 1 -> false; 2 -> true; else -> Geo.isNight(l?.latitude ?: 39.0, l?.longitude ?: 23.0) }
        if (n != night) { night = n; applyTheme() }
        main.removeCallbacks(themeTick); main.postDelayed(themeTick, 300_000)
    }
    private val themeTick = Runnable { pickTheme() }
    private fun applySkin() { for (f in skin.toList()) f(pal); WindowCompat.getInsetsController(window, root).apply { isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night } }
    private fun applyTheme() { pal = if (night) NIGHT else DAY; applySkin(); loadStyle(); if (resultsWrap.visibility == View.VISIBLE) lookup.run(); if (pageKind == 1) drawSettings() }

    private fun loadStyle() {
        val m = map ?: return
        style = null
        m.setStyle(Style.Builder().fromJson(MapStyle.json(pal, Data.tiles(this)))) { s ->
            s.addImage("arrow", Bitmaps.arrow(d)); s.addImage("dot", Bitmaps.dot(d)); s.addImage("pin", Bitmaps.pin(d)); s.addImage("by", Bitmaps.by(d)); s.addImage("shield", Bitmaps.shield(d))
            for ((k, v) in Bitmaps.pois(d)) s.addImage(k, v)
            style = s; drawnSeg = -1; choiceUp = true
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
    private var tilting = false; private var heldAt = 0L; private var saving = false
    /** Under 20% and not charging, or when asked: calmer movement. */
    private fun battery() {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val pc = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val on = when (Nav.store.saver) { 0 -> false; 2 -> true; else -> pc < 20 && !plugged }
        if (on != saving) { saving = on; Log.i("Ploigisi", "SAVER $on $pc%"); if (on && Nav.store.saver == 1 && Nav.active) note("Οικονομία μπαταρίας, $pc%") }
        try { mapView.setMaximumFps(if (on) 15 else 60) } catch (_: Exception) {}
    }
    private val batteryTick = object : Runnable { override fun run() { main.removeCallbacks(this); if (!started) return; battery(); main.postDelayed(this, 30_000) } }
    private fun drawPin() { val p = if (Nav.active) Nav.dest else place; src("pin")?.setGeoJson(if (p == null) empty else pt(p.lat, p.lon)) }
    /** The grey way, the tapped point and the labels with kilometres and minutes. Only while choosing. */
    private var choiceUp = false
    private fun drawChoice() {
        val r = plan; val o = base?.takeIf { r != null && it !== r }; val b = r?.by; val on = r != null && !Nav.active
        if (!on && !choiceUp) return
        choiceUp = on
        src("other")?.setGeoJson(if (on && o != null) o.geojson() else empty); src("by")?.setGeoJson(if (on && b != null) pt(b[0], b[1]) else empty)
        tags()
    }
    private fun tags() {
        val s = style ?: return; val m = map ?: return; val r = plan
        if (r == null || Nav.active) { src("tags")?.setGeoJson(empty); return }
        val o = base?.takeIf { it !== r }; val fs = ArrayList<String>()
        fun put(id: String, a: Route, other: Route?) {
            // Where the two ways are furthest apart, or half way along.
            var i = a.cum.indexOfFirst { it > a.length / 2 }.coerceAtLeast(0); var side = 0.0
            if (other != null) { var far = -1.0; for (k in 0 until a.lat.size step max(1, a.lat.size / 80)) { val x = other.nearest(a.lat[k], a.lon[k]).first; if (x > far) { far = x; i = k } }
                val n = other.lat.indices.minBy { Geo.dist(other.lat[it], other.lon[it], a.lat[i], a.lon[i]) }; side = a.lon[i] - other.lon[n] }
            val im = Bitmaps.tag(d, Geo.trip(a.length), Geo.duration(a.time), a === r, font(700), font(400)); s.addImage(id, im)
            val x = m.projection.toScreenLocation(LatLng(a.lat[i], a.lon[i])).x
            val right = if (x + im.width > root.width) false else if (x - im.width < 0) true else side >= 0
            fs += pt(a.lat[i], a.lon[i], "\"i\":\"$id\",\"a\":\"${if (right) "left" else "right"}\"")
        }
        if (o != null) put("tag0", o, r); put("tag1", r, o)
        src("tags")?.setGeoJson("""{"type":"FeatureCollection","features":[${fs.joinToString(",")}]}""")
    }
    private fun drawRoute() {
        drawChoice()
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
        muteBtn.visibility = if (on) View.VISIBLE else View.GONE; gearBtn.visibility = muteBtn.visibility
        contBtn.visibility = if (on && Nav.arrived && Nav.after != null) View.VISIBLE else View.GONE
        showUpdate()
        locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else pal.ink, dp(26), follow))
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lift(); status()
    }

    private fun showDrive() {
        val r = Nav.route ?: return
        val s = r.steps[Nav.step]
        if (Nav.arrived) { turn.set(4, 0); bDist.text = "Έφτασες"; bText.text = Nav.dest?.title; val a = Nav.after; nTime.text = if (a != null) "Μετά" else "Τέλος διαδρομής"; nInfo.text = a?.title ?: "" }
        else {
            turn.set(s.type, s.exit); bDist.text = if (Nav.toStep < 30) "Τώρα" else "Σε ${Geo.meters(Nav.toStep)}"; bText.text = s.text
            nTime.text = Geo.duration(Nav.leftTime)
            nInfo.text = "${if (Nav.left < 30) "0 μ." else Geo.meters(Nav.left)} Άφιξη ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() + (Nav.leftTime * 1000).toLong()))}"
        }
        speedNum.text = "${((Nav.loc?.speed ?: 0f) * 3.6f).roundToInt()}"
        drawRoute()
    }

    private var noteText: String? = null
    private var noteTap: (() -> Unit)? = null
    private val clearNote = Runnable { noteText = null; noteTap = null; status() }
    private fun note(t: String, ms: Long = 3500, tap: (() -> Unit)? = null) { noteText = t; noteTap = tap; main.removeCallbacks(clearNote); main.postDelayed(clearNote, ms); status() }
    private val statusTick = Runnable { status() }
    private fun status() {
        val lm = getSystemService(LocationManager::class.java)
        val lost = SystemClock.elapsedRealtime() - Nav.fixAt > 6000
        var tap: (() -> Unit)? = null
        val t = when {
            noteText != null -> { tap = noteTap?.let { f -> { main.removeCallbacks(clearNote); clearNote.run(); f() } }; noteText }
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
                if (now - last < (if (saving) 90 else 30) && f < 1f) return@addUpdateListener
                last = now
                sLat = a0 + (lat - a0) * f; sLon = o0 + (lon - o0) * f; sBear = (b0 + db * min(1f, f * 1.6f) + 360) % 360; sZoom = z0 + (z1 - z0) * f
                drawMe(); if (Nav.active && follow && !tilting) camera()
            }
            start()
        }
    }
    private fun camera() {
        val m = map ?: return; val h = root.height.toDouble(); val wide = root.width > root.height && root.width > dp(600)
        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(sLat, sLon)).zoom(sZoom).tilt(Nav.store.driveTilt.toDouble()).bearing(sBear)
            .padding(if (wide) dp(400).toDouble() else 0.0, h * .36, 0.0, 0.0).build()))
    }
    private fun toMe() {
        val l = Nav.loc ?: return; sLat = l.latitude; sLon = l.longitude; drawMe()
        map?.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(l.latitude, l.longitude)).zoom(max(15.0, map?.cameraPosition?.zoom ?: 15.0)).tilt(Nav.store.tilt.toDouble()).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()), 700)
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
    private fun closeSearch() { resultsWrap.visibility = View.GONE; query.clearFocus(); hideKeys(); lookSeq++; query.setText(place?.title ?: ""); paintEnds(); status() }
    private fun paintEnds() {
        val open = resultsWrapOpen()
        leadBtn.setImageDrawable(Icon(if (open) Paths.BACK else Paths.SEARCH, pal.soft2, dp(22))); leadBtn.contentDescription = if (open) "Πίσω" else "Αναζήτηση"
        val has = query.text.isNotEmpty(); gearTop.visibility = if (open || has) View.GONE else View.VISIBLE
        endBtn.setImageDrawable(Icon(Paths.CLOSE, pal.soft2, dp(22))); endBtn.visibility = if (has) View.VISIBLE else View.GONE
    }
    private fun resultsWrapOpen() = this::resultsWrap.isInitialized && resultsWrap.visibility == View.VISIBLE

    // ---- newer maps ----
    private fun bottomCard(e: Int) = col().apply { visibility = View.GONE; isClickable = true; elevation = dp(e).toFloat(); skin += { p -> background = GradientDrawable().apply { setColor(p.panel); val r = dp(26).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) } } }
    private fun hookUpdates() {
        Updates.init(this)
        // Version 3 could fetch a speech engine of almost 1 GB; it is no longer used.
        lookups.execute { (noBackupFilesDir.listFiles { f -> f.name.startsWith("speech") }?.toList().orEmpty() + java.io.File(getExternalFilesDir(null), "speech")).forEach { it.deleteRecursively() } }
        Updates.onChange = { showUpdate(); paintPacks() }; Updates.onNote = { note(it, 5000) }
        Updates.onInstalled = {
            lookups.execute { val o = search; try { search = Search(this) } catch (e: Throwable) { Log.e("Ploigisi", "search", e) }; try { o?.close() } catch (_: Exception) {} }
            Nav.work.execute {
                try { Nav.router = Router(applicationContext) } catch (e: Throwable) { Log.e("Ploigisi", "router", e) }
                main.post { loadStyle(); lookups.execute { Data.tidy(this, Data.current(this)) } }
            }
            paintPacks()
        }
        main.postDelayed({ if (started && !Nav.active) Updates.check(false) }, 4000)
        batteryTick.run()
    }
    private var updKey = ""
    private var updBar: ProgressBar? = null; private var updLeft: TextView? = null; private var updRight: TextView? = null
    private fun plain(t: String, size: Float, w: Int, c: Int) = TextView(this).apply { text = t; textSize = size; typeface = font(w); setTextColor(c); setLineSpacing(0f, 1.12f) }
    private fun act(t: String, main: Boolean, f: () -> Unit) = TextView(this).apply { text = t; textSize = 17f; typeface = font(600); gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); setTextColor(if (main) -1 else pal.ink); background = ripple(round(if (main) 0xFF1D63E0.toInt() else pal.chip, 26), 26); accessibilityDelegate = asButton; setOnClickListener { f() } }
    private fun gap(v: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(v) }

    private fun showUpdate() {
        if (!this::pill.isInitialized) return
        val u = Updates; val st = u.state
        val on = !u.hidden && pageKind == 0 && !Nav.active && place == null && !resultsWrapOpen() && st in busyStates
        val was = updCard.visibility
        updCard.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            val key = "$st$night${u === Updates}"
            if (key != updKey || updCard.childCount == 0) { updKey = key; buildUpdate(u, st) }
            if (st != State.AVAILABLE) {
                val m = u.maps; val total = max(1L, m?.bytes ?: 1L); val pc = if (st == State.INSTALLING) u.percent else (u.done * 100 / total).toInt()
                updBar?.progress = pc; updRight?.text = "$pc%"
                updLeft?.text = if (st == State.INSTALLING) "Σχεδόν έτοιμο" else if (u.waiting) "Περιμένει Wi‑Fi" else "${u.done / 1_000_000} από ${total / 1_000_000} MB"
            }
        }
        if (was != updCard.visibility) main.post { lift() }
    }
    private val busyStates = setOf(State.AVAILABLE, State.LOADING, State.INSTALLING)
    private fun buildUpdate(u: Pack, st: State) {
        updCard.removeAllViews(); val m = u.maps; val maps = u === Updates
        if (st == State.AVAILABLE) {
            updCard.addView(row().apply {
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; background = round(pal.chip, 24); setImageDrawable(Icon(Paths.MAP, 0xFF1D63E0.toInt(), dp(26))) }, LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(plain(if (maps) "Υπάρχει νέος χάρτης" else "Φωνή χωρίς ίντερνετ", 23f, 700, pal.ink), LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14) }) })
            updCard.addView(plain("${if (maps) "Ελλάδα, ${Maps.label(m?.id)}. Περίπου" else "Θα σε καταλαβαίνει και χωρίς δίκτυο. Περίπου"} ${((m?.bytes ?: 0) + 5_000_000) / 10_000_000 * 10} MB, κατεβαίνει μόνο με Wi‑Fi.", 16f, 400, pal.soft2), gap(12))
            updCard.addView(row().apply { addView(act(if (maps) "Ενημέρωση" else "Λήψη", true) { u.start() }, LinearLayout.LayoutParams(0, dp(52), 1f)); addView(act("Αργότερα", false) { u.later() }, LinearLayout.LayoutParams(WRAP, dp(52)).apply { leftMargin = dp(10) }) }, gap(18))
        } else {
            val busy = st == State.INSTALLING
            updCard.addView(plain(if (maps) (if (busy) "Ετοιμάζω τον νέο χάρτη" else "Κατεβαίνει ο νέος χάρτης") else if (busy) "Ετοιμάζω τη φωνή" else "Κατεβαίνει η φωνή", 23f, 700, pal.ink))
            updBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = ColorStateList.valueOf(0xFF1D63E0.toInt()) }
            updCard.addView(updBar, gap(12))
            updLeft = plain("", 15f, 400, pal.soft2); updRight = plain("", 15f, 600, pal.ink)
            updCard.addView(row().apply { addView(updLeft, LinearLayout.LayoutParams(0, WRAP, 1f)); addView(updRight) }, gap(2))
            updCard.addView(plain(if (maps) "Συνέχισε κανονικά με τον τωρινό χάρτη." else "Μπορείς να συνεχίσεις κανονικά.", 16f, 400, pal.soft2), gap(10))
            updCard.addView(row().apply {
                addView(act("Απόκρυψη", false) { u.hidden = true; showUpdate() }, LinearLayout.LayoutParams(0, dp(52), 1f))
                if (!busy) addView(act("Ακύρωση", false) { u.cancel() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(10) }) }, gap(18))
        }
    }
    // ---- settings, and names for saved places ----
    private var packPaint: (() -> Unit)? = null
    private fun paintPacks() { if (pageKind == 1) packPaint?.invoke() }
    private fun openPage(k: Int) { if (resultsWrapOpen()) closeSearch(); pageKind = k; pageWrap.visibility = View.VISIBLE; pageWrap.scrollTo(0, 0); showUpdate() }
    private fun closePage() { pageKind = 0; packPaint = null; hideKeys(); page.clearFocus(); pageWrap.visibility = View.GONE; page.removeAllViews(); showUpdate(); status() }
    private val pageBg get() = if (night) 0xFF12181F.toInt() else 0xFFF1F4F9.toInt()
    private fun pageHead(t: String) {
        page.removeAllViews(); pageWrap.setBackgroundColor(pageBg)
        page.addView(row().apply {
            addView(iconBtn("Πίσω") { closePage() }.apply { setImageDrawable(Icon(Paths.BACK, pal.ink, dp(24))) }, dp(52), dp(56))
            addView(plain(t, 24f, 700, pal.ink), LinearLayout.LayoutParams(0, WRAP, 1f)) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(8), dp(4), dp(16), 0) })
    }
    private fun group(t: String): LinearLayout {
        page.addView(plain(t, 14f, 600, pal.soft2), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(34), dp(14), dp(34), dp(7)) })
        return col().apply { background = round(if (night) 0xFF1C242E.toInt() else -1, 20); setPadding(0, dp(4), 0, dp(4)) }.also { page.addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), 0, dp(16), 0) }) }
    }
    private fun line(g: LinearLayout, a: String, b: String?, end: View?, w: Int = WRAP): TextView {
        val sub = plain(b ?: "", 14f, 400, pal.soft2).apply { visibility = if (b == null) View.GONE else View.VISIBLE }
        g.addView(row().apply { minimumHeight = dp(if (b == null) 54 else 68); setPadding(dp(18), dp(8), dp(14), dp(8))
            addView(col().apply { addView(plain(a, 17f, 500, pal.ink)); addView(sub) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(12) }); if (end != null) addView(end, LinearLayout.LayoutParams(w, WRAP)) }, LinearLayout.LayoutParams(MATCH, WRAP))
        return sub
    }
    private fun switch(g: LinearLayout, a: String, on: Boolean, f: (Boolean) -> Unit) {
        val s = Toggle(this, if (night) 0xFF6EA0FF.toInt() else 0xFF1D63E0.toInt(), if (night) 0xFF4A5665.toInt() else 0xFFAAB4C0.toInt()).apply { isChecked = on; contentDescription = a; setOnCheckedChangeListener { _, v -> f(v) } }
        line(g, a, null, s)
    }
    private fun choice(g: LinearLayout, names: List<String>, at: Int, f: (Int) -> Unit) {
        g.addView(row().apply { background = round(pal.chip, 22); setPadding(dp(3), dp(3), dp(3), dp(3))
            names.forEachIndexed { i, t -> addView(TextView(context).apply { text = t; textSize = 15f; typeface = font(600); gravity = Gravity.CENTER; accessibilityDelegate = asButton; isSelected = i == at
                setTextColor(if (i == at) (if (night) 0xFF0F1A2C.toInt() else pal.ink) else pal.soft2); background = if (i == at) round(if (night) 0xFF6EA0FF.toInt() else -1, 19) else null
                setOnClickListener { if (i != at) f(i) } }, LinearLayout.LayoutParams(0, dp(40), 1f)) } }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(14), dp(6), dp(14), dp(6)) })
    }
    private fun small(t: String, main: Boolean, f: () -> Unit) = act(t, main, f).apply { textSize = 15f; minHeight = dp(44); background = ripple(round(if (main) 0xFF1D63E0.toInt() else pal.chip, 22), 22) }

    private fun openSettings() { openPage(1); drawSettings() }
    private fun drawSettings() {
        val st = Nav.store; val y = pageWrap.scrollY; pageHead("Ρυθμίσεις")
        val g1 = group("Χάρτες")
        val mb = small("Ενημέρωση", true) { when (Updates.state) { State.AVAILABLE -> Updates.start(); State.LOADING -> Updates.cancel(); else -> Updates.check(true) } }
        val mi = line(g1, "Χάρτης Ελλάδας", " ", mb)
        packPaint = {
            fun left(p: Pack) = if (p.waiting) "Περιμένει Wi‑Fi" else "Κατεβαίνει, ${p.done * 100 / max(1L, p.maps?.bytes ?: 1L)}%"
            mi.text = when (Updates.state) { State.LOADING -> left(Updates); State.INSTALLING -> "Ετοιμάζεται, ${Updates.percent}%"; State.AVAILABLE -> "Υπάρχει νέος: ${Maps.label(Updates.maps?.id)}"; else -> Maps.label(Data.current(this)) }
            mb.text = when (Updates.state) { State.CHECKING -> "Ψάχνω…"; State.AVAILABLE -> "Λήψη"; State.LOADING -> "Ακύρωση"; State.INSTALLING -> "Περίμενε"; else -> "Ενημέρωση" }
        }
        packPaint?.invoke()
        val g2 = group("Εμφάνιση")
        choice(g2, listOf("Αυτόματα", "Μέρα", "Νύχτα"), st.theme) { st.theme = it; pickTheme(); drawSettings() }
        val g3 = group("Οδήγηση")
        switch(g3, "Φωνητικές οδηγίες", !st.mute) { st.mute = !it; if (st.mute) Nav.hush(); applySkin() }
        switch(g3, "Χωρίς διόδια", !st.tolls) { st.tolls = !it; showTolls(); if (place != null && !Nav.active) makePlan() }
        val g4 = group("Οικονομία μπαταρίας")
        choice(g4, listOf("Ποτέ", "Αυτόματα", "Πάντα"), st.saver) { st.saver = it; battery(); drawSettings() }
        g4.addView(plain(when (st.saver) { 0 -> "Ομαλή κίνηση του χάρτη μέχρι τέλους."; 2 -> "Ο χάρτης κινείται πιο αραιά και καίει λιγότερο."; else -> "Ανάβει μόνη της κάτω από 20%, όταν δεν φορτίζει." }, 14f, 400, pal.soft2), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(18), dp(4), dp(18), dp(10)) })
        page.addView(plain("My Maps, έκδοση ${BuildConfig.VERSION_NAME}\nΧάρτες © OpenStreetMap", 13f, 400, pal.soft2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(24), dp(18), dp(24), dp(24)) })
        pageWrap.post { pageWrap.scrollTo(0, y) }
    }

    /** Gives a place any name: home, work, village, grandma's. */
    private fun openName(p: Place, done: (() -> Unit)? = null) {
        openPage(2); val had = Nav.store.saved().firstOrNull { it.lat == p.lat && it.lon == p.lon }
        pageHead(if (had == null) "Πώς να το λέω;" else "Αλλαγή ονόματος")
        page.addView(plain(listOf(p.name, p.info).filter { it.isNotEmpty() }.joinToString("\n"), 16f, 400, pal.soft2), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(24), dp(8), dp(24), dp(14)) })
        val e = EditText(this).apply { background = round(if (night) 0xFF1C242E.toInt() else -1, 18); hint = "Όνομα"; textSize = 19f; typeface = font(500); isSingleLine = true; setTextColor(pal.ink); setHintTextColor(pal.soft2); setPadding(dp(18), 0, dp(18), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI; filters = arrayOf(InputFilter.LengthFilter(40)); setText(had?.tag ?: ""); setSelection(text.length) }
        fun keep() { val t = e.text.toString().trim(); Nav.store.save(p, t); if (place?.lat == p.lat && place?.lon == p.lon) { place = p.copy(tag = t); sName.text = place!!.title; showSaved() }; closePage(); note(if (t.isEmpty()) "Αποθηκεύτηκε" else "Αποθηκεύτηκε: $t"); done?.invoke() }
        e.setOnEditorActionListener { _, _, _ -> keep(); true }
        page.addView(e, LinearLayout.LayoutParams(MATCH, dp(58)).apply { setMargins(dp(16), 0, dp(16), 0) })
        val taken = Nav.store.saved().map { it.tag }
        val strip = row().apply { setPadding(dp(16), dp(12), dp(8), dp(4)) }
        for (t in listOf("Σπίτι", "Εργασία", "Χωριό", "Σπίτι γιαγιάς")) if (t !in taken || t == had?.tag) strip.addView(chip(t) { e.setText(t); e.setSelection(t.length) }, LinearLayout.LayoutParams(WRAP, dp(44)).apply { rightMargin = dp(8) })
        page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
        page.addView(row().apply {
            addView(act("Αποθήκευση", true) { keep() }, LinearLayout.LayoutParams(0, dp(54), 1f))
            if (had != null) addView(act("Διαγραφή", false) { closePage(); wipe(p, true); done?.invoke() }, LinearLayout.LayoutParams(WRAP, dp(54)).apply { leftMargin = dp(10) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), dp(16), dp(16), dp(24)) })
        if (had == null) { e.requestFocus(); getSystemService(InputMethodManager::class.java).showSoftInput(e, 0) }
    }
    /** Removes a saved or recent place; the note can be tapped to bring it back. */
    private fun wipe(p: Place, saved: Boolean) {
        val s = Nav.store.saved(); val r = Nav.store.recent()
        if (saved) Nav.store.unsave(p) else Nav.store.forget(p)
        if (saved && place?.lat == p.lat && place?.lon == p.lon) { place = place!!.copy(tag = ""); sName.text = place!!.title }
        showSaved(); if (resultsWrapOpen()) showStart()
        note("Διαγράφηκε. Πάτα εδώ για αναίρεση.", 6000) { Nav.store.keep(s, r); showSaved(); if (resultsWrapOpen()) showStart(); note("Επανήλθε") }
    }

    private fun goOn() {
        val p = Nav.after ?: return; val s = Nav.simulating; note("Υπολογίζω…")
        Nav.plan(p, null) { r, e -> if (r == null) note(e ?: "") else if (Nav.active) { follow = true; Nav.start(r, p, s); drawPin(); drawRoute() } }
    }

    /** Test builds only: a missed turn, a tilt and an old map edition, asked for from outside. */
    private fun probe(i: Intent?) {
        if (i?.hasExtra("shove") == true) { val up = i.getIntExtra("shove", 0); i.removeExtra("shove"); shove(up * d) }
        i?.getStringExtra("road")?.let { v -> i.removeExtra("road"); val (a, b) = v.split(',').map { it.toDouble() }; tap(LatLng(a, b)) }
        if (i?.getBooleanExtra("stray", false) == true) { i.removeExtra("stray"); Nav.stray = true }
        i?.getIntExtra("battery", -1)?.let { v -> if (v >= 0) { i.removeExtra("battery"); Nav.store.saver = v; battery() } }
        if (i?.getBooleanExtra("oldmaps", false) == true) { i.removeExtra("oldmaps"); Data.pretendOld(this); Updates.check(true) }
    }

    /** Two fingers sliding together over the map. */
    private fun shove(by: Float) {
        val t0 = SystemClock.uptimeMillis(); val x = root.width / 2f; val y = root.height * .55f; val n = 24
        val ps = Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(a: Int, k: Int, dy: Float) { val pc = Array(k) { MotionEvent.PointerCoords().apply { this.x = x + (if (it == 0) -90 else 90) * d; this.y = y + dy; pressure = 1f; size = 1f } }
            val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), a, k, ps, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0); mapView.dispatchTouchEvent(e); e.recycle() }
        send(MotionEvent.ACTION_DOWN, 1, 0f); main.postDelayed({ send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 0f) }, 12)
        for (k in 1..n) main.postDelayed({ send(MotionEvent.ACTION_MOVE, 2, -by * k / n) }, 12L + k * 16)
        main.postDelayed({ send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, -by); send(MotionEvent.ACTION_UP, 1, -by) }, 12L + (n + 2) * 16)
    }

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
        if (saved.isNotEmpty()) { head("Αποθηκευμένα"); saved.forEach { p -> item(p, when (Sound.norm(p.tag)) { "σπιτι" -> Paths.HOME; "εργασια", "δουλεια" -> Paths.WORK; else -> Paths.STAR }) { openName(p) } } }
        if (rec.isNotEmpty()) { head("Πρόσφατα"); rec.forEach { p -> item(p, Paths.CLOCK) { wipe(p, false) } }; hint("Κράτα πατημένο ένα πρόσφατο ή αποθηκευμένο για διαγραφή.") }
        if (saved.isEmpty() && rec.isEmpty()) hint("Γράψε πόλη, δρόμο ή όνομα. Μπορείς και να κρατήσεις πατημένο ένα σημείο στον χάρτη.")
    }
    private fun chip(t: String, f: () -> Unit) = TextView(this).apply { text = t; textSize = 15f; typeface = font(600); setTextColor(pal.ink); gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); background = ripple(round(pal.chip, 22), 22); accessibilityDelegate = asButton; setOnClickListener { f() } }
    private fun head(t: String) = results.addView(TextView(this).apply { text = t; textSize = 15f; typeface = font(600); setTextColor(pal.soft2); setPadding(dp(20), dp(14), dp(20), dp(4)) })
    private fun hint(t: String) = results.addView(TextView(this).apply { text = t; textSize = 16f; typeface = font(400); setTextColor(pal.soft2); setPadding(dp(20), dp(18), dp(20), dp(18)); setLineSpacing(0f, 1.2f) })
    private fun showList(l: List<Place>, none: String) { results.removeAllViews(); resultsWrap.scrollTo(0, 0); if (l.isEmpty()) hint(none) else l.forEach { item(it, Paths.PIN) } }
    private fun item(p: Place, icon: String, held: (() -> Unit)? = null) {
        val r = row().apply { minimumHeight = dp(64); setPadding(dp(20), dp(10), dp(20), dp(10)); background = ripple(ColorDrawable(0), 0); setOnClickListener { choose(p) } }
        // Holding a row down offers to remove it, right where the finger is.
        if (held != null) r.setOnLongClickListener {
            hideKeys(); r.removeAllViews(); r.isClickable = false; r.isLongClickable = false
            r.addView(plain(p.title, 17f, 500, pal.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(10) })
            if (icon != Paths.CLOCK) r.addView(small("Όνομα", false) { held() }, LinearLayout.LayoutParams(WRAP, dp(44)).apply { rightMargin = dp(8) })
            r.addView(small("Διαγραφή", true) { wipe(p, icon != Paths.CLOCK) }.apply { background = ripple(round(0xFFC93425.toInt(), 22), 22) }, LinearLayout.LayoutParams(WRAP, dp(44)))
            r.addView(small("Άκυρο", false) { showStart() }, LinearLayout.LayoutParams(WRAP, dp(44)).apply { leftMargin = dp(8) }); true
        }
        r.addView(ImageView(this).apply { setImageDrawable(Icon(icon, pal.soft2, dp(22))) }, dp(22), dp(22))
        r.addView(col().apply {
            addView(TextView(context).apply { text = p.title; textSize = 17f; typeface = font(500); setTextColor(pal.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            val sub = if (p.tag.isEmpty()) p.info else p.name
            if (sub.isNotEmpty()) addView(TextView(context).apply { text = sub; textSize = 14f; typeface = font(400); setTextColor(pal.soft2); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(16); rightMargin = dp(12) })
        Nav.loc?.let { r.addView(TextView(this).apply { text = Geo.meters(max(30.0, Geo.dist(it.latitude, it.longitude, p.lat, p.lon))); textSize = 14f; typeface = font(500); setTextColor(pal.soft2) }) }
        results.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    // ---- chosen place and its route ----
    private fun choose(p: Place) {
        place = p; plan = null; base = null; wanted = null; follow = false
        closeSearch(); drawPin(); drawRoute()
        sName.text = p.title; sInfo.text = if (p.tag.isEmpty()) p.info else p.name; sInfo.visibility = if (sInfo.text.isEmpty()) View.GONE else View.VISIBLE
        sheet.visibility = View.VISIBLE; showSaved(); makePlan(); refresh()
        map?.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(15.0).tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()), 500)
    }
    private fun clearPlace() { place = null; plan = null; base = null; wanted = null; planSeq++; sheet.visibility = View.GONE; drawPin(); drawRoute(); refresh() }
    private fun showSaved() { saveBtn.text = if (plan?.by != null) (if (base?.short == false) "Πιο γρήγορη" else "Πιο σύντομη") else if (place?.let { Nav.store.isSaved(it) } == true) "Αποθηκευμένο" else "Αποθήκευση" }
    private fun showTolls() { tollBtn.text = if (Nav.store.tolls) "Με διόδια" else "Χωρίς διόδια" }
    private fun makePlan() {
        val p = place ?: return; val by = plan?.by ?: wanted
        plan = null; base = null; val seq = ++planSeq; sTime.text = "Υπολογίζω…"; sDist.text = ""; sNote.text = ""; enable(false); drawRoute()
        Nav.plan(p, null) { r, err ->
            if (seq != planSeq) return@plan
            base = r
            if (r == null) { sTime.text = ""; sDist.text = err; sDist.setPadding(0, 0, 0, 0) }
            else { sDist.setPadding(dp(12), 0, 0, 0); if (by != null) goBy(by) else show(r) }
        }
    }
    private var wanted: DoubleArray? = null  // kept while a new first way is being worked out
    private fun show(r: Route) {
        val b = base ?: r; plan = r; wanted = r.by
        sTime.text = Geo.trip(r.length); sDist.text = Geo.duration(r.time) + (if (r.tolls) ", έχει διόδια" else "")
        val km = r.length - b.length; val min = ((r.time / 60).roundToInt() - (b.time / 60).roundToInt())
        val name = if (b.short) "την πιο σύντομη" else "την πιο γρήγορη"
        sNote.text = if (r === b) (if (b.short) "Τα λιγότερα χιλιόμετρα." else "Ο πιο γρήγορος δρόμος.") + " Πάτα έναν δρόμο στον χάρτη για να πας από εκεί."
            else (if (abs(km) < 50) "Ίδια χιλιόμετρα με $name" else "${Geo.trip(abs(km))} ${if (km > 0) "παραπάνω" else "λιγότερα"} από $name") + (if (min == 0) "" else ", ${Geo.duration(abs(min) * 60.0)} ${if (min > 0) "παραπάνω" else (if (min == -1) "λιγότερο" else "λιγότερα")}")
        Log.i("Ploigisi", "ROUTE ${r.length.toInt()}m ${r.time.toInt()}s short ${r.short} by ${r.by != null} via ${r.via}"); r.steps.forEach { s -> Log.i("Ploigisi", "STEP ${s.type} ${s.text}") }
        enable(true); showSaved(); drawRoute(); main.postDelayed({ if (plan === r) fit(r, b) }, 60)
    }
    /** The way through a road the user tapped. The first way stays on the map in grey. */
    private fun goBy(by: DoubleArray) {
        val p = place ?: return; val b = base ?: return; val seq = ++planSeq
        src("by")?.setGeoJson(pt(by[0], by[1]))
        Nav.plan(p, null, b.short, by) { r, _ ->
            if (seq != planSeq || place !== p) return@plan
            if (r == null) { note("Δεν γίνεται να πας από εκεί"); show(plan ?: b) } else show(r)
        }
    }
    private fun firstWay() { planSeq++; base?.let { show(it) } }
    private fun enable(on: Boolean) { for (b in listOf(goBtn, demoBtn)) { b.isEnabled = on; b.alpha = if (on) 1f else .45f } }
    private fun fit(r: Route, o: Route = r) {
        val m = map ?: return; val b = LatLngBounds.from(max(r.lat.max(), o.lat.max()), max(r.lon.max(), o.lon.max()), min(r.lat.min(), o.lat.min()), min(r.lon.min(), o.lon.min()))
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
        val s = m.projection.toScreenLocation(p); val k = (if (base != null) 8 else 14) * d
        val f = m.queryRenderedFeatures(RectF(s.x - k, s.y - k, s.x + k, s.y + k), "poi1", "poi2", "poi3").firstOrNull() ?: return road(m, s)
        val g = f.geometry() as? org.maplibre.geojson.Point ?: return false
        val n = f.getStringProperty("name:el") ?: f.getStringProperty("name") ?: return false
        choose(Place(n, "", g.latitude(), g.longitude())); return true
    }

    /** The road under the finger, a big one before a small one. */
    private fun road(m: MapLibreMap, s: PointF): Boolean {
        if (place == null || base == null) return false
        val k = 20 * d; var best = Double.MAX_VALUE; var at: DoubleArray? = null; var what = ""
        for (f in m.queryRenderedFeatures(RectF(s.x - k, s.y - k, s.x + k, s.y + k), "o1", "p1", "s1", "m1", "o1b", "p1b", "s1b", "m1b")) {
            val c = f.getStringProperty("class") ?: ""; if (c == "service") continue
            val plus = when (c) { "motorway", "trunk", "primary" -> 0; "secondary" -> 3; "tertiary" -> 5; else -> 10 } * d
            val g = f.geometry(); val ls = when (g) { is org.maplibre.geojson.LineString -> listOf(g.coordinates()); is org.maplibre.geojson.MultiLineString -> g.coordinates(); else -> emptyList() }
            for (l in ls) for (i in 0 until l.size - 1) {
                val a = m.projection.toScreenLocation(LatLng(l[i].latitude(), l[i].longitude())); val b = m.projection.toScreenLocation(LatLng(l[i + 1].latitude(), l[i + 1].longitude()))
                val dx = b.x - a.x; val dy = b.y - a.y; val q = dx * dx + dy * dy; val t = if (q == 0f) 0f else (((s.x - a.x) * dx + (s.y - a.y) * dy) / q).coerceIn(0f, 1f)
                val far = hypot(s.x - a.x - t * dx, s.y - a.y - t * dy); if (far > k) continue
                if (far + plus < best) { best = (far + plus).toDouble(); what = c; at = doubleArrayOf(l[i].latitude() + t * (l[i + 1].latitude() - l[i].latitude()), l[i].longitude() + t * (l[i + 1].longitude() - l[i].longitude())) }
            }
        }
        val p = at ?: return false
        Log.i("Ploigisi", "ROAD $what"); goBy(p); return true
    }

    private fun go(demo: Boolean) { val r = plan ?: return; val p = place ?: return; follow = true; drawnSeg = -1; sLat = r.lat[0]; sLon = r.lon[0]; Nav.start(r, p, demo); drawPin(); drawRoute() }
    private fun repeatStep() { val r = Nav.route ?: return; Nav.say("Σε ${Geo.spoken(Nav.toStep)}, ${r.steps[Nav.step].text.replaceFirstChar { it.lowercase() }}", true) }
    private fun end() { Nav.stop(); glide?.cancel(); follow = true; clearPlace(); query.setText(""); toMe(); pickTheme() }

    private fun back() {
        when { !this::pill.isInitialized -> moveTaskToBack(true); pageKind != 0 -> closePage(); resultsWrapOpen() -> closeSearch(); Nav.active -> moveTaskToBack(true); place != null -> { query.setText(""); clearPlace(); follow = true; toMe() }; else -> moveTaskToBack(true) }
    }
    @Deprecated("") override fun onBackPressed() = back()

    /** Another app sent a point (geo: link), or the search text to look for. */
    private fun open(i: Intent?) {
        if (BuildConfig.DEBUG) probe(i)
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
    override fun onStart() { super.onStart(); started = true; if (this::pill.isInitialized) { mapView.onStart(); Nav.onChange = { refresh() }; hookUpdates(); Nav.listen(); pickTheme(); refresh() } }
    override fun onResume() { super.onResume(); resumed = true; if (this::pill.isInitialized) { mapView.onResume(); refresh() } }
    override fun onPause() { resumed = false; if (this::pill.isInitialized) mapView.onPause(); super.onPause() }
    override fun onStop() { started = false; if (this::pill.isInitialized) { mapView.onStop(); Nav.onChange = null; Updates.onChange = null; Updates.onNote = null; Nav.unlisten(); main.removeCallbacks(statusTick) }; super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); if (this::pill.isInitialized) mapView.onLowMemory() }
    override fun onDestroy() { if (this::pill.isInitialized) mapView.onDestroy(); super.onDestroy() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if (this::pill.isInitialized) root.post { ViewCompat.requestApplyInsets(root); place(0) } }
}
