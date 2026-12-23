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
    private lateinit var side: LinearLayout; private lateinit var locBtn: ImageView; private lateinit var muteBtn: ImageView; private lateinit var gearBtn: ImageView; private lateinit var gearTop: ImageView; private lateinit var bLight: ImageView; private lateinit var vPick: LinearLayout
    private lateinit var page: LinearLayout; private lateinit var pageWrap: ScrollView; private var pageKind = 0 // 0 closed, 1 settings, 2 name for a place
    private lateinit var micBtn: ImageView; private lateinit var contBtn: TextView
    private lateinit var updCard: LinearLayout; private lateinit var voiceCard: LinearLayout; private lateinit var vTitle: TextView; private lateinit var vHint: TextView; private lateinit var vYes: TextView; private lateinit var vNo: TextView
    private val voice by lazy { Voice(this) }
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
        Nav.work.execute { try { if (Nav.router == null) Nav.router = Router(applicationContext, readLights()) } catch (e: Throwable) { Log.e("Ploigisi", "router", e) }; main.post { if (place != null && plan == null) makePlan() } }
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
        if (code == 3) { if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) speakNow() else note("Δώσε άδεια για το μικρόφωνο"); return }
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
                override fun onShove(g: org.maplibre.android.gestures.ShoveGestureDetector) { heights() }
                override fun onShoveEnd(g: org.maplibre.android.gestures.ShoveGestureDetector) { tilting = false; val t = m.cameraPosition.tilt.toFloat(); if (Nav.active) Nav.store.driveTilt = t else Nav.store.tilt = if (t < 8) 0f else t; Log.i("Ploigisi", "TILT $t follow $follow"); heights() }
            })
            m.addOnCameraIdleListener { heights() }
            m.addOnMapLongClickListener { p -> drop(p); true }
            m.addOnMapClickListener { p -> tap(p) }
            loadStyle()
        }

        // search
        searchBar = row().apply { setPadding(dp(4), 0, dp(4), 0) }; panel(searchBar, 27)
        leadBtn = iconBtn("Αναζήτηση") { if (resultsWrap.visibility == View.VISIBLE) closeSearch() else openSearch() }
        gearTop = iconBtn("Ρυθμίσεις") { openSettings() }
        endBtn = iconBtn("Φωνητική αναζήτηση") { if (query.text.isNotEmpty()) { query.setText(""); clearPlace(); openSearch() } else speakNow() }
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
        sTime = text(18f, 700) { it.good }; sDist = text(17f, 400) { it.soft2 }.apply { setPadding(dp(10), 0, 0, 0); maxLines = 2 }
        goBtn = button("Έναρξη", { 0xFF1D63E0.toInt() }, { -1 }, 52, 18f) { go(false) }
        saveBtn = button("Αποθήκευση", { it.chip }, { it.ink }, 52, 16f) { place?.let { openName(it) } }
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
        bLight = ImageView(this).apply { setImageBitmap(Bitmaps.light(d, true, 1.55f)); contentDescription = "Φανάρι"; visibility = View.GONE }
        banner.addView(turn, dp(58), dp(58)); banner.addView(col().apply { addView(row().apply { addView(bDist); addView(bLight, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(12) }) }); addView(bText) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(18) })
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
        micBtn = iconBtn("Φωνητική εντολή") { speakNow() }.apply { background = round(0xFF1D63E0.toInt(), 36); elevation = dp(6).toFloat(); setImageDrawable(Icon(Paths.MIC, -1, dp(34))); visibility = View.GONE }
        side.gravity = Gravity.END; side.addView(micBtn, LinearLayout.LayoutParams(dp(72), dp(72)).apply { topMargin = dp(14) })
        side.clipToPadding = false; side.clipChildren = false
        skin += { p ->
            gearBtn.setImageDrawable(Icon(Paths.GEAR, p.ink, dp(26)))
            muteBtn.setImageDrawable(Icon(if (Nav.store.mute) Paths.MUTE else Paths.SOUND, p.ink, dp(26)))
            locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else p.ink, dp(26), follow))
        }
        root.addView(side, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END))

        updCard = bottomCard(8); root.addView(updCard, lp(MATCH, WRAP, Gravity.BOTTOM))
        voiceCard = bottomCard(12)
        vTitle = text(24f, 700) { it.ink }.apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }; vHint = text(17f, 400) { it.soft2 }.apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
        val vMic = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER; background = round(0xFF1D63E0.toInt(), 28); setImageDrawable(Icon(Paths.MIC, -1, dp(28))) }
        voiceCard.addView(row().apply { addView(vMic, LinearLayout.LayoutParams(dp(56), dp(56))); addView(col().apply { addView(vTitle); addView(vHint, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) }) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(16) }) })
        // Up to three guesses, big enough to press in the car.
        vPick = col().apply { visibility = View.GONE }; voiceCard.addView(vPick, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        vYes = button("Ναι", { 0xFF1D63E0.toInt() }, { -1 }, 56, 19f) { answer(true) }; vNo = button("Όχι", { it.chip }, { it.ink }, 56, 19f) { answer(false) }
        voiceCard.addView(row().apply { addView(vYes, LinearLayout.LayoutParams(0, dp(56), 1f).apply { rightMargin = dp(10) }); addView(vNo, LinearLayout.LayoutParams(0, dp(56), 1f)) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(18) })
        root.addView(voiceCard, lp(MATCH, WRAP, Gravity.BOTTOM))

        credit = text(11f, 400, null).apply { text = "© OpenStreetMap"; skin += { p -> setTextColor(Color.parseColor(p.soft)) } }
        root.addView(credit, lp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        pill = text(16f, 600, null).apply { visibility = View.GONE; setTextColor(-1); background = round(0xF01B2430.toInt(), 22); setPadding(dp(18), dp(12), dp(18), dp(12)); elevation = dp(7).toFloat(); gravity = Gravity.CENTER; maxWidth = dp(320) }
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
        for (v in listOf<View>(sheet, bar, updCard, voiceCard)) v.addOnLayoutChangeListener { _, _, t, _, bt, _, ot, _, ob -> if (bt - t != ob - ot) main.post { lift() } }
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
        for (v in listOf(updCard, voiceCard)) { set(v) { width = w; gravity = Gravity.BOTTOM or Gravity.START }; v.setPadding(dp(20), dp(22), dp(20), dp(18) + insBottom) }
        sheet.setPadding(dp(20), dp(22), dp(20), dp(18) + insBottom); bar.setPadding(dp(20), dp(18), dp(20), dp(18) + insBottom)
        resultsWrap.setPadding(0, insTop + dp(72), 0, max(ime, insBottom)); pageWrap.setPadding(0, insTop, 0, max(ime, insBottom)); set(pill) { topMargin = insTop + dp(150) }
        lift()
    }

    private fun lift() {
        val wide = root.width > root.height && root.width > dp(600)
        val h = listOf(sheet, bar, updCard, voiceCard).filter { it.visibility == View.VISIBLE }.maxOfOrNull { it.height } ?: insBottom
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
            s.addImage("arrow", Bitmaps.arrow(d)); s.addImage("dot", Bitmaps.dot(d)); s.addImage("pin", Bitmaps.pin(d)); s.addImage("shield", Bitmaps.shield(d))
            for ((k, v) in Bitmaps.pois(d)) s.addImage(k, v)
            s.addImage("light", Bitmaps.light(d, night)); for (i in 0..4) s.addImage("wall$i", Bitmaps.wall(d, i, night))
            style = s; drawnSeg = -1; solidNow = false
            calm(); showLights(); heights(); drawPin(); drawRoute(); drawMe()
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
    private fun showLights() { style?.getLayer("lights")?.setProperties(org.maplibre.android.style.layers.PropertyFactory.visibility(if (Nav.store.lights) "visible" else "none")) }
    private var solidNow = false; private var tilting = false; private var heldAt = 0L; private var saving = false
    /** Buildings stand up only on a tilted map, close by, and when the battery allows. */
    private fun heights() {
        val c = map?.cameraPosition ?: return; val s = style ?: return
        val on = Nav.store.solid && !saving && c.tilt > (if (solidNow) 12 else 16) && c.zoom > 14.9
        if (on == solidNow) return; solidNow = on
        for (id in listOf("b3s", "b3w", "b3r")) s.getLayer(id)?.setProperties(org.maplibre.android.style.layers.PropertyFactory.visibility(if (on) "visible" else "none"))
    }
    /** Under 20% and not charging, or when asked: no standing buildings and calmer movement. */
    private fun battery() {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val pc = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val on = when (Nav.store.saver) { 0 -> false; 2 -> true; else -> pc < 20 && !plugged }
        if (on != saving) { saving = on; Log.i("Ploigisi", "SAVER $on $pc%"); heights(); if (on && Nav.store.saver == 1 && Nav.active) note("Οικονομία μπαταρίας, $pc%") }
        try { mapView.setMaximumFps(if (on) 15 else 60) } catch (_: Exception) {}
    }
    private val batteryTick = object : Runnable { override fun run() { main.removeCallbacks(this); if (!started) return; battery(); main.postDelayed(this, 30_000) } }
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
        muteBtn.visibility = if (on) View.VISIBLE else View.GONE; gearBtn.visibility = muteBtn.visibility
        micBtn.visibility = if (on && micThere) View.VISIBLE else View.GONE
        contBtn.visibility = if (on && Nav.arrived && Nav.after != null) View.VISIBLE else View.GONE
        showUpdate()
        locBtn.setImageDrawable(Icon(Paths.ARROW, if (follow) 0xFF1D63E0.toInt() else pal.ink, dp(26), follow))
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lift(); status()
    }

    private fun showDrive() {
        val r = Nav.route ?: return
        val s = r.steps[Nav.step]
        if (Nav.arrived) { turn.set(4, 0); bDist.text = "Έφτασες"; bLight.visibility = View.GONE; bText.text = Nav.dest?.title; val a = Nav.after; nTime.text = if (a != null) "Μετά" else "Τέλος διαδρομής"; nInfo.text = a?.title ?: "" }
        else {
            bLight.visibility = if (s.light && Nav.store.lights) View.VISIBLE else View.GONE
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
        endBtn.setImageDrawable(Icon(if (has) Paths.CLOSE else Paths.MIC, if (has) pal.soft2 else 0xFF1D63E0.toInt(), dp(22))); endBtn.contentDescription = if (has) "Καθαρισμός" else "Φωνητική αναζήτηση"
        if (!has && !micThere) endBtn.visibility = View.INVISIBLE else endBtn.visibility = View.VISIBLE
    }
    private fun resultsWrapOpen() = this::resultsWrap.isInitialized && resultsWrap.visibility == View.VISIBLE
    private val micThere get() = voice.there || Speech.current(this) != null || SpeechPack.state != State.IDLE

    // ---- newer maps ----
    private fun bottomCard(e: Int) = col().apply { visibility = View.GONE; isClickable = true; elevation = dp(e).toFloat(); skin += { p -> background = GradientDrawable().apply { setColor(p.panel); val r = dp(26).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) } } }
    private fun hookUpdates() {
        Updates.init(this)
        SpeechPack.init(this)
        for (p in listOf(Updates, SpeechPack)) { p.onChange = { showUpdate(); paintPacks(); if (p === SpeechPack) paintEnds() }; p.onNote = { note(it, 5000) } }
        SpeechPack.onInstalled = { Speech.warm(this); paintPacks() }
        Updates.onInstalled = {
            lookups.execute { val o = search; try { search = Search(this) } catch (e: Throwable) { Log.e("Ploigisi", "search", e) }; try { o?.close() } catch (_: Exception) {} }
            Nav.work.execute {
                try { Nav.router = Router(applicationContext, readLights()) } catch (e: Throwable) { Log.e("Ploigisi", "router", e) }
                main.post { loadStyle(); lookups.execute { Data.tidy(this, Data.current(this)) } }
            }
            paintPacks()
        }
        Nav.onGuide = { if (voice.on) shutVoice() }
        main.postDelayed({ if (started && !Nav.active) Updates.check(false) }, 4000)
        batteryTick.run(); if (Speech.current(this) != null) Speech.warm(this)
    }
    private var updKey = ""
    private var updBar: ProgressBar? = null; private var updLeft: TextView? = null; private var updRight: TextView? = null
    private fun plain(t: String, size: Float, w: Int, c: Int) = TextView(this).apply { text = t; textSize = size; typeface = font(w); setTextColor(c); setLineSpacing(0f, 1.12f) }
    private fun act(t: String, main: Boolean, f: () -> Unit) = TextView(this).apply { text = t; textSize = 17f; typeface = font(600); gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); setTextColor(if (main) -1 else pal.ink); background = ripple(round(if (main) 0xFF1D63E0.toInt() else pal.chip, 26), 26); accessibilityDelegate = asButton; setOnClickListener { f() } }
    private fun gap(v: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(v) }

    private fun showUpdate() {
        if (!this::pill.isInitialized) return
        val u = if (Updates.state in busyStates && !Updates.hidden) Updates else SpeechPack; val st = u.state
        val on = !u.hidden && pageKind == 0 && !Nav.active && place == null && !resultsWrapOpen() && voiceCard.visibility != View.VISIBLE && st in busyStates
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
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; background = round(pal.chip, 24); setImageDrawable(Icon(if (maps) Paths.MAP else Paths.MIC, 0xFF1D63E0.toInt(), dp(26))) }, LinearLayout.LayoutParams(dp(48), dp(48)))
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
    private fun openPage(k: Int) { if (resultsWrapOpen()) closeSearch(); if (voiceCard.visibility == View.VISIBLE) shutVoice(); pageKind = k; pageWrap.visibility = View.VISIBLE; pageWrap.scrollTo(0, 0); showUpdate() }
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
        val s = Switch(this).apply { isChecked = on; contentDescription = a; minHeight = dp(44)
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()); val blue = if (night) 0xFF6EA0FF.toInt() else 0xFF1D63E0.toInt()
            thumbTintList = ColorStateList(st, intArrayOf(-1, -1)); trackDrawable = StateListDrawable().apply { addState(st[0], pillTrack(blue)); addState(st[1], pillTrack(if (night) 0xFF4A5665.toInt() else 0xFFAAB4C0.toInt())) }
            thumbDrawable = InsetDrawable(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1); setSize(dp(24), dp(24)) }, dp(4)); showText = false
            setOnCheckedChangeListener { _, v -> f(v) } }
        line(g, a, null, s)
    }
    private fun pillTrack(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(16).toFloat(); setSize(dp(52), dp(32)) }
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
        val g1 = group("Χάρτες και φωνή")
        val mb = small("Ενημέρωση", true) { when (Updates.state) { State.AVAILABLE -> Updates.start(); State.LOADING -> Updates.cancel(); else -> Updates.check(true) } }
        val mi = line(g1, "Χάρτης Ελλάδας", " ", mb)
        val sb = small("Λήψη", false) { when { SpeechPack.state == State.LOADING -> SpeechPack.cancel(); SpeechPack.state == State.AVAILABLE -> SpeechPack.start(); Speech.current(this) != null -> { Speech.remove(this); main.postDelayed({ if (pageKind == 1) drawSettings() }, 400) }; else -> SpeechPack.check(true, true) } }
        val si = line(g1, "Φωνή χωρίς ίντερνετ", " ", sb)
        packPaint = {
            fun left(p: Pack) = if (p.waiting) "Περιμένει Wi‑Fi" else "Κατεβαίνει, ${p.done * 100 / max(1L, p.maps?.bytes ?: 1L)}%"
            mi.text = when (Updates.state) { State.LOADING -> left(Updates); State.INSTALLING -> "Ετοιμάζεται, ${Updates.percent}%"; State.AVAILABLE -> "Υπάρχει νέος: ${Maps.label(Updates.maps?.id)}"; else -> Maps.label(Data.current(this)) }
            mb.text = when (Updates.state) { State.CHECKING -> "Ψάχνω…"; State.AVAILABLE -> "Λήψη"; State.LOADING -> "Ακύρωση"; State.INSTALLING -> "Περίμενε"; else -> "Ενημέρωση" }
            val have = Speech.current(this) != null
            si.text = when (SpeechPack.state) { State.LOADING -> left(SpeechPack); State.INSTALLING -> "Ετοιμάζεται, ${SpeechPack.percent}%"; else -> if (have) "Έτοιμη" else "470 MB, μία φορά με Wi‑Fi" }
            sb.text = when (SpeechPack.state) { State.CHECKING -> "Ψάχνω…"; State.LOADING -> "Ακύρωση"; State.INSTALLING -> "Περίμενε"; else -> if (have) "Διαγραφή" else "Λήψη" }
        }
        packPaint?.invoke()
        val g2 = group("Εμφάνιση")
        choice(g2, listOf("Αυτόματα", "Μέρα", "Νύχτα"), st.theme) { st.theme = it; pickTheme(); drawSettings() }
        switch(g2, "Κτίρια 3D", st.solid) { st.solid = it; heights() }
        switch(g2, "Φανάρια", st.lights) { st.lights = it; showLights(); refresh() }
        val g3 = group("Οδήγηση")
        switch(g3, "Φωνητικές οδηγίες", !st.mute) { st.mute = !it; if (st.mute) Nav.hush(); applySkin() }
        switch(g3, "Χωρίς διόδια", !st.tolls) { st.tolls = !it; showTolls(); if (place != null && !Nav.active) makePlan() }
        val g4 = group("Οικονομία μπαταρίας")
        choice(g4, listOf("Ποτέ", "Αυτόματα", "Πάντα"), st.saver) { st.saver = it; battery(); drawSettings() }
        g4.addView(plain(when (st.saver) { 0 -> "Κτίρια 3D και ομαλή κίνηση μέχρι τέλους."; 2 -> "Χωρίς κτίρια 3D και με πιο αραιή κίνηση."; else -> "Ανάβει μόνη της κάτω από 20%, όταν δεν φορτίζει." }, 14f, 400, pal.soft2), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(18), dp(4), dp(18), dp(10)) })
        page.addView(plain("My Maps, έκδοση ${BuildConfig.VERSION_NAME}\nΧάρτες © OpenStreetMap. Φωνή: NVIDIA Parakeet, CC BY 4.0", 13f, 400, pal.soft2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(24), dp(18), dp(24), dp(24)) })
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
    private fun readLights(): Lights? = try { Search(this).let { s -> s.lights().also { s.close(); Log.i("Ploigisi", "LIGHTS ${it.size}") } } } catch (e: Throwable) { null }

    // ---- voice ----
    private var bySpeech = false                 // the next route is read out and asks yes or no
    private var onYes: (() -> Unit)? = null
    private var turnNo = 0                       // each listen or question gets a number, so late answers are dropped
    private var own = false                      // heard by our own engine, so names are matched by sound
    private var again = 0                        // how many times a question was not understood
    private var picks: List<Place> = emptyList() // guesses on the screen, to choose from
    private var fake = false                     // test builds feed text in place of the microphone
    private var options: List<Place> = emptyList(); private var optionsFor = ""

    private fun speakNow() {
        if (!fake) {
            if (Speech.current(this) == null && !voice.there) { note("Κατέβασε τη φωνή από το γρανάζι, μία φορά με Wi‑Fi.", 6000) { openSettings() }; return }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3); return }
        }
        if (resultsWrapOpen()) closeSearch()
        Nav.hush(); onYes = null; picks = emptyList(); vPick.visibility = View.GONE; again = 0
        card("Σε ακούω", if (Nav.active) "Πες π.χ. «βρες βενζινάδικο»" else if (plan != null) "Πες «πάμε» ή άλλον προορισμό" else "Πες π.χ. «πήγαινέ με στη Σάνη»", false); hear()
    }
    private fun card(t: String, h: String, ask: Boolean) {
        vPick.visibility = View.GONE
        vTitle.text = t; vHint.text = h; vYes.visibility = if (ask) View.VISIBLE else View.GONE; vNo.text = if (ask) "Όχι" else "Ακύρωση"
        voiceCard.visibility = View.VISIBLE; if (sheet.visibility == View.VISIBLE) sheet.visibility = View.INVISIBLE; showUpdate(); main.post { lift() }
    }
    private fun shutVoice() { if (!this::pill.isInitialized) return; turnNo++; voice.stop(); Speech.stop(); onYes = null; picks = emptyList(); vPick.visibility = View.GONE; bySpeech = false; voiceCard.visibility = View.GONE; if (sheet.visibility == View.INVISIBLE) sheet.visibility = View.VISIBLE; showUpdate(); main.post { lift() } }
    private fun hear() {
        val n = ++turnNo; val asked = onYes != null
        if (fake) return
        if (Speech.current(this) != null || feed != null) {
            own = true; Speech.listen(this, feed, { if (n == turnNo && !asked && picks.isEmpty()) vHint.text = "Μια στιγμή…" }) { t, e -> if (n == turnNo) heard(if (t.isEmpty()) emptyList() else listOf(t), e) }; feed = null; return
        }
        own = false
        voice.listen({ if (n == turnNo && !asked) vHint.text = it }) { l, e -> if (n == turnNo) heard(l, e) }
    }
    private fun heard(alts: List<String>, err: String?) {
        Log.i("Ploigisi", "HEARD $alts $err")
        val asked = onYes != null
        if (picks.isNotEmpty()) { pickSpoken(alts); return }
        if (alts.isEmpty()) { if (asked) { vHint.text = "Πάτα Ναι ή Όχι" } else { shutVoice(); note(err ?: "Δεν σε άκουσα", 5000) }; return }
        // "Go" with a route already on the screen starts it.
        val ready = !asked && !Nav.active && plan != null && place != null
        val asks = alts.mapNotNull { Phrase.read(it, asked || ready) }
        if (ready && asks.firstOrNull() is Ask.Yes) { shutVoice(); go(false); return }
        // A noise is not a new destination: while a question waits, only a clear answer or a clear request counts.
        if (asked && asks.firstOrNull() is Ask.Go && !Phrase.request(alts[0])) { if (again++ < 1) { vHint.text = "Πες «ναι» ή «όχι»"; hear() } else vHint.text = "Πάτα Ναι ή Όχι"; return }
        when (val a = asks.firstOrNull()) {
            null -> if (asked && again++ < 1) { vHint.text = "Πες «ναι» ή «όχι»"; hear() } else if (asked) vHint.text = "Πάτα Ναι ή Όχι" else { shutVoice(); note("Δεν κατάλαβα. Δοκίμασε ξανά.") }
            is Ask.Yes -> answer(true)
            is Ask.No -> if (asked) answer(false) else shutVoice()
            is Ask.Stop -> { shutVoice(); if (Nav.active) end() }
            else -> { onYes = null; seek(a, asks.filterIsInstance<Ask.Go>()) }
        }
    }
    private fun answer(yes: Boolean) {
        val f = onYes; val asked = f != null || picks.isNotEmpty(); Nav.hush(); shutVoice()
        if (yes) { f?.invoke(); return }
        // "No" outside a drive shows the other places that matched, to pick by hand.
        if (asked && !Nav.active) { clearPlace(); if (options.size > 1) { resultsWrap.visibility = View.VISIBLE; query.setText(optionsFor); main.removeCallbacks(lookup); lookSeq++; showList(options, ""); paintEnds() } else query.setText("") }
    }
    private fun seek(a: Ask, more: List<Ask.Go>) {
        val n = ++turnNo; val (la, lo) = centre(); val head = Nav.bearing; val driving = Nav.active
        vTitle.text = "Ψάχνω"; vHint.text = if (a is Ask.Near) a.kind else (a as Ask.Go).words
        lookups.execute {
            var word = ""; var l: List<Place> = emptyList(); var sure = true
            try {
                if (a is Ask.Near) {
                    word = a.kind; l = search?.nearby(a.kind, la, lo) ?: emptyList()
                    // On the move, a place ahead beats a slightly closer one behind.
                    if (driving && l.isNotEmpty()) { val near = Geo.dist(la, lo, l[0].lat, l[0].lon); l.firstOrNull { abs(Geo.turn(head, Geo.bearing(la, lo, it.lat, it.lon))) < 70 && Geo.dist(la, lo, it.lat, it.lon) < near * 2 + 3000 }?.let { b -> l = listOf(b) + l.filter { it !== b } } }
                } else {
                    // The person's own names come first: "σπίτι", "στη γιαγιά".
                    for (g in more) { word = g.words; Nav.store.called(g.raw)?.let { l = listOf(it) }; if (l.isNotEmpty()) break }
                    val gap = if (l.isEmpty()) more.firstNotNullOfOrNull { Nav.store.missing(it.raw) } else null
                    if (gap != null) { main.post { if (n == turnNo) { shutVoice(); note("Αποθήκευσε πρώτα έναν προορισμό με το όνομα «$gap».", 6000); Nav.say("Δεν έχεις αποθηκεύσει ακόμα το μέρος αυτό", true, false) } }; return@execute }
                    if (l.isEmpty() && !own) for (g in more) { word = g.words; l = search?.find(g.words, la, lo) ?: emptyList(); if (l.isNotEmpty()) break }
                    if (l.isEmpty()) more.firstOrNull()?.let { g -> word = g.words; val t = SystemClock.uptimeMillis(); search?.heard(g.raw, la, lo)?.let { h -> l = h.places; sure = h.sure }; Log.i("Ploigisi", "MATCH $sure ${SystemClock.uptimeMillis() - t}ms ${l.take(3).map { it.name + ", " + it.info }}") }
                }
            } catch (e: Exception) { Log.e("Ploigisi", "seek", e) }
            main.post { if (n == turnNo) found(l, word, a is Ask.Near, sure) }
        }
    }
    /** Not sure what was said: up to three guesses, to press or to answer with "το πρώτο". */
    private fun offer(l: List<Place>) {
        picks = l.take(3); val n = ++turnNo; card("Ποιο εννοείς;", "Πάτα ή πες «το πρώτο», «το δεύτερο»", false); vNo.text = "Κανένα"
        vPick.removeAllViews(); vPick.visibility = View.VISIBLE
        picks.forEachIndexed { i, p -> vPick.addView(row().apply { minimumHeight = dp(64); setPadding(dp(16), dp(8), dp(16), dp(8)); background = ripple(round(pal.chip, 20), 20); setOnClickListener { take(p) }; contentDescription = p.name
            addView(plain("${i + 1}", 20f, 700, if (night) 0xFF6EA0FF.toInt() else 0xFF1D63E0.toInt()), LinearLayout.LayoutParams(dp(28), WRAP))
            addView(col().apply { addView(plain(p.name, 18f, 600, pal.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }); addView(plain(p.info, 14f, 400, pal.soft2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }) }, LinearLayout.LayoutParams(0, WRAP, 1f)) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) }) }
        Nav.say("Ποιο εννοείς; ${picks[0].aloud};", true, false) { if (n == turnNo && picks.isNotEmpty()) hear() }
    }
    private fun take(p: Place) { val all = options; picks = emptyList(); vPick.visibility = View.GONE; Nav.hush(); voice.stop(); Speech.stop(); found(listOf(p) + all.filter { it !== p }, optionsFor, false, true) }
    private fun pickSpoken(alts: List<String>) {
        val t = alts.firstOrNull() ?: return; val i = Phrase.which(t)
        if (i != null && i < picks.size) { take(picks[i]); return }
        when (Phrase.read(t, true)) { is Ask.Yes -> take(picks[0]); is Ask.No -> answer(false); else -> if (Phrase.request(t)) { picks = emptyList(); vPick.visibility = View.GONE; heard(alts, null) } }
    }
    private fun found(l: List<Place>, word: String, stop: Boolean, sure: Boolean) {
        Log.i("Ploigisi", "FOUND $word ${l.size} ${l.firstOrNull()}")
        val p = l.firstOrNull()
        if (p == null) { shutVoice(); note("Δεν βρήκα «$word»", 5000); Nav.say("Δεν το βρήκα", true, false); return }
        options = l; optionsFor = word
        if (!sure && l.size > 1) { offer(l); return }
        if (!Nav.active) { bySpeech = true; vTitle.text = p.title; vHint.text = "Υπολογίζω…"; choose(p); return }
        val n = ++turnNo; vTitle.text = p.title; vHint.text = "Υπολογίζω…"
        Nav.plan(p, if ((Nav.loc?.speed ?: 0f) > 2) Nav.bearing else null) { r, err ->
            if (n != turnNo || !Nav.active) return@plan
            if (r == null) { shutVoice(); note(err ?: ""); return@plan }
            val then = if (stop) Nav.after ?: Nav.dest else null
            confirm(p.title, "${Geo.meters(max(30.0, r.length))}, ${Geo.duration(r.time)}", "${p.aloud}, σε ${Geo.spoken(max(30.0, r.length))}. Να πάμε;") { follow = true; Nav.start(r, p, Nav.simulating, then); drawPin(); drawRoute() }
        }
    }
    private fun confirm(name: String, info: String, aloud: String, yes: () -> Unit) {
        onYes = yes; again = 0; val n = ++turnNo
        card(name, "${info.trimEnd('.')}. ${if (Nav.active) "Να πάμε;" else "Ξεκινάμε;"}", true)
        Nav.say(aloud, true, false) { if (n == turnNo && onYes != null) hear() }
    }
    private fun goOn() {
        val p = Nav.after ?: return; val s = Nav.simulating; note("Υπολογίζω…")
        Nav.plan(p, null) { r, e -> if (r == null) note(e ?: "") else if (Nav.active) { follow = true; Nav.start(r, p, s); drawPin(); drawRoute() } }
    }

    private var feed: FloatArray? = null         // test builds: sound from a file in place of the microphone
    /** Test builds only: spoken text, recorded sound, the speech engine and an old map edition, given from outside. */
    private fun probe(i: Intent?) {
        i?.getStringExtra("wav")?.let { t -> i.removeExtra("wav"); val b = java.io.File(filesDir, t).readBytes(); feed = FloatArray((b.size - 44) / 2) { ((b[45 + it * 2].toInt() shl 8) or (b[44 + it * 2].toInt() and 255)) / 32768f }; fake = false; speakNow() }
        if (i?.getBooleanExtra("getspeech", false) == true) { i.removeExtra("getspeech"); SpeechPack.check(true, true) }
        if (i?.hasExtra("shove") == true) { val up = i.getIntExtra("shove", 0); i.removeExtra("shove"); shove(up * d) }
        i?.getIntExtra("battery", -1)?.let { v -> if (v >= 0) { i.removeExtra("battery"); Nav.store.saver = v; battery() } }
        i?.getStringExtra("say")?.let { t -> i.removeExtra("say"); fake = true; own = true; if (voiceCard.visibility != View.VISIBLE) speakNow(); heard(listOf(t), null) }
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
        place = p; plan = null; follow = false
        closeSearch(); drawPin(); drawRoute()
        sName.text = p.title; sInfo.text = if (p.tag.isEmpty()) p.info else p.name; sInfo.visibility = if (sInfo.text.isEmpty()) View.GONE else View.VISIBLE
        sheet.visibility = if (voiceCard.visibility == View.VISIBLE) View.INVISIBLE else View.VISIBLE; showSaved(); makePlan(); refresh()
        map?.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(15.0).tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()), 500)
    }
    private fun clearPlace() { place = null; plan = null; planSeq++; sheet.visibility = View.GONE; drawPin(); drawRoute(); refresh() }
    private fun showSaved() { saveBtn.text = if (place?.let { Nav.store.isSaved(it) } == true) "Αποθηκευμένο" else "Αποθήκευση" }
    private fun showTolls() { tollBtn.text = if (Nav.store.tolls) "Με διόδια" else "Χωρίς διόδια" }
    private fun makePlan() {
        val p = place ?: return
        val aloud = bySpeech; bySpeech = false
        plan = null; val seq = ++planSeq; sTime.text = "Υπολογίζω…"; sDist.text = ""; enable(false)
        Nav.plan(p, null) { r, err ->
            if (seq != planSeq) return@plan
            plan = r
            if (r == null) { if (aloud) { shutVoice(); Nav.say(err ?: "", true, false) }; sTime.text = ""; sDist.text = err; sDist.setPadding(0, 0, 0, 0) }
            else {
                sDist.setPadding(dp(10), 0, 0, 0)
                sTime.text = Geo.duration(r.time); sDist.text = Geo.meters(max(30.0, r.length)) + (if (r.via.isNotEmpty()) " μέσω ${r.via}" else "") + (if (r.tolls) ", έχει διόδια" else "")
                Log.i("Ploigisi", "ROUTE ${r.length.toInt()}m ${r.time.toInt()}s via ${r.via}"); r.steps.forEach { s -> Log.i("Ploigisi", "STEP ${s.type} ${s.text}") }
                if (aloud) confirm(p.title, "${if (p.tag.isEmpty() && p.info.contains(" · ")) p.info.substringAfterLast(" · ") + ". " else ""}${Geo.duration(r.time)}, ${Geo.meters(max(30.0, r.length))}", "Ξεκινάμε για ${p.aloud};") { go(false) }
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
        when { !this::pill.isInitialized -> moveTaskToBack(true); pageKind != 0 -> closePage(); voiceCard.visibility == View.VISIBLE -> shutVoice(); resultsWrapOpen() -> closeSearch(); Nav.active -> moveTaskToBack(true); place != null -> { query.setText(""); clearPlace(); follow = true; toMe() }; else -> moveTaskToBack(true) }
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
    override fun onStop() { started = false; if (this::pill.isInitialized) { mapView.onStop(); shutVoice(); Nav.onGuide = null; Nav.onChange = null; for (p in listOf(Updates, SpeechPack)) { p.onChange = null; p.onNote = null }; Nav.unlisten(); main.removeCallbacks(statusTick) }; super.onStop() }
    override fun onTrimMemory(l: Int) { super.onTrimMemory(l); if (l == TRIM_MEMORY_RUNNING_CRITICAL || l >= TRIM_MEMORY_BACKGROUND) Speech.free() }
    override fun onLowMemory() { super.onLowMemory(); Speech.free(); if (this::pill.isInitialized) mapView.onLowMemory() }
    override fun onDestroy() { if (this::pill.isInitialized) mapView.onDestroy(); super.onDestroy() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if (this::pill.isInitialized) root.post { ViewCompat.requestApplyInsets(root); place(0) } }
}
