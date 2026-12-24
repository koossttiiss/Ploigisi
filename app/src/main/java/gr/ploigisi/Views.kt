package gr.ploigisi

import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.*

/** A 24x24 line icon. */
class Icon(path: String, val color: Int, private val px: Int, private val solid: Boolean = false) : Drawable() {
    private val shape = PathParser.createPathFromPathData(path)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Icon.color; style = if (solid) Paint.Style.FILL else Paint.Style.STROKE; strokeWidth = 2.1f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun draw(c: Canvas) { c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); c.scale(bounds.width() / 24f, bounds.height() / 24f); c.drawPath(shape, p); c.restore() }
    override fun getIntrinsicWidth() = px
    override fun getIntrinsicHeight() = px
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

object Paths {
    const val SEARCH = "M4 10.5 a6.5 6.5 0 1 0 13 0 a6.5 6.5 0 1 0 -13 0 M15.5 15.5 L21 21"
    const val BACK = "M20 12 H4 M11 5 L4 12 L11 19"
    const val CLOSE = "M6 6 L18 18 M18 6 L6 18"
    const val MAP = "M3 6.5 L9 4 L15 6.5 L21 4 V17.5 L15 20 L9 17.5 L3 20 Z M9 4 V17.5 M15 6.5 V20"
    const val MIC = "M12 3 a3 3 0 0 1 3 3 v5 a3 3 0 0 1 -6 0 v-5 a3 3 0 0 1 3 -3 Z M5.5 11.5 a6.5 6.5 0 0 0 13 0 M12 18 V21"
    const val MOON = "M20 14.5 A8.5 8.5 0 1 1 9.5 4 A6.8 6.8 0 0 0 20 14.5 Z"
    const val SUN = "M8 12 a4 4 0 1 0 8 0 a4 4 0 1 0 -8 0 M12 2.5 V4.5 M12 19.5 V21.5 M2.5 12 H4.5 M19.5 12 H21.5 M5.3 5.3 L6.7 6.7 M17.3 17.3 L18.7 18.7 M18.7 5.3 L17.3 6.7 M6.7 17.3 L5.3 18.7"
    const val SOUND = "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z M16.5 9 a4.5 4.5 0 0 1 0 6 M19 6.5 a8 8 0 0 1 0 11"
    const val MUTE = "M4 9.5 H8 L13 5 V19 L8 14.5 H4 Z M17 9.5 L22 14.5 M22 9.5 L17 14.5"
    const val HOME = "M4 11 L12 4 L20 11 M6 9.5 V20 H18 V9.5 M10 20 V14 H14 V20"
    const val WORK = "M4 8 H20 V19 H4 Z M9 8 V5 H15 V8 M4 13 H20"
    const val GEAR = "M10.11 5.16 L10.38 2.54 L13.62 2.54 L13.89 5.16 L15.50 5.82 L17.54 4.16 L19.84 6.46 L18.18 8.50 L18.84 10.11 L21.46 10.38 L21.46 13.62 L18.84 13.89 L18.18 15.50 L19.84 17.54 L17.54 19.84 L15.50 18.18 L13.89 18.84 L13.62 21.46 L10.38 21.46 L10.11 18.84 L8.50 18.18 L6.46 19.84 L4.16 17.54 L5.82 15.50 L5.16 13.89 L2.54 13.62 L2.54 10.38 L5.16 10.11 L5.82 8.50 L4.16 6.46 L6.46 4.16 L8.50 5.82 Z M8.9 12 a3.1 3.1 0 1 0 6.2 0 a3.1 3.1 0 1 0 -6.2 0"
    const val ARROW = "M12 3 L19 20 L12 16.2 L5 20 Z"
    const val ROUTE = "M6 21 V9 a4 4 0 0 1 8 0 V15 a4 4 0 0 0 4 4 M15 3 M18 19 V4 M14.5 7.5 L18 4 L21.5 7.5"
    const val STAR = "M12 3.5 L14.6 9 L20.6 9.7 L16.2 13.8 L17.4 19.8 L12 16.8 L6.6 19.8 L7.8 13.8 L3.4 9.7 L9.4 9 Z"
    const val CLOCK = "M3.5 12 a8.5 8.5 0 1 0 17 0 a8.5 8.5 0 1 0 -17 0 M12 7 V12 L15.5 14"
    const val PIN = "M12 21 C7 15 5 12.5 5 9.5 a7 7 0 0 1 14 0 C19 12.5 17 15 12 21 Z M9.7 9.5 a2.3 2.3 0 1 0 4.6 0 a2.3 2.3 0 1 0 -4.6 0"
}

/** An on-off switch, drawn by hand so that it looks the same on every phone. */
class Toggle(c: Context, private val onColor: Int, private val offColor: Int) : android.widget.CompoundButton(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var at = -1f
    init { isClickable = true; background = null; buttonDrawable = null }
    override fun onMeasure(w: Int, h: Int) { val d = resources.displayMetrics.density; setMeasuredDimension((52 * d).roundToInt(), (44 * d).roundToInt()) }
    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density; val to = if (isChecked) 1f else 0f
        if (at < 0) at = to; if (abs(at - to) > .02f) { at += (to - at) * .35f; postInvalidateOnAnimation() } else at = to
        p.color = if (isChecked) onColor else offColor; c.drawRoundRect(0f, 6 * d, 52 * d, 38 * d, 16 * d, 16 * d, p); p.color = Color.WHITE; c.drawCircle((16 + 20 * at) * d, 22 * d, 12 * d, p)
    }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"
}

/** The big arrow in the driving banner, drawn from Valhalla's manoeuvre number. */
class TurnView(c: Context) : View(c) {
    var type = 8; var exit = 0
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    fun set(ty: Int, ex: Int) { type = ty; exit = ex }

    override fun onDraw(c: Canvas) {
        c.scale(width / 58f, height / 58f); p.strokeWidth = 6.5f; p.alpha = 255
        fun head(x: Float, y: Float, deg: Double) { // arrow head pointing along deg, 0 = up
            val a = Math.toRadians(deg); val q = Path()
            for (s in listOf(-1, 1)) { val b = a + PI + s * 0.72; val px = x + 14 * sin(b).toFloat(); val py = y - 14 * cos(b).toFloat(); if (s == -1) { q.moveTo(px, py); q.lineTo(x, y) } else q.lineTo(px, py) }
            c.drawPath(q, p)
        }
        when (type) {
            4, 5, 6 -> { c.drawPath(PathParser.createPathFromPathData("M29 51 C18 38 14 32 14 24 a15 15 0 0 1 30 0 C44 32 40 38 29 51 Z M25 24 a4 4 0 1 0 8 0 a4 4 0 1 0 -8 0"), p) }
            26, 27 -> { c.drawCircle(29f, 27f, 15f, p); c.drawLine(29f, 42f, 29f, 53f, p); if (exit > 0) { t.textSize = 19f; c.drawText("$exit", 29f, 33.5f, t) } else head(44f, 24f, 0.0) }
            12, 13 -> { val r = type == 12; c.save(); if (r) c.scale(-1f, 1f, 29f, 29f); c.drawPath(PathParser.createPathFromPathData("M42 50 V22 a12 12 0 0 0 -24 0 V40"), p); head(18f, 42f, 180.0); c.restore() }
            28, 29 -> c.drawPath(PathParser.createPathFromPathData("M8 34 H50 L44 46 H14 Z M16 34 V22 H42 V34 M26 22 V12 H32 V22"), p)
            else -> {
                val a = when (type) { 9, 18, 20, 23, 37 -> 40.0; 10 -> 90.0; 11 -> 140.0; 14 -> -140.0; 15 -> -90.0; 16, 19, 21, 24, 38 -> -40.0; else -> 0.0 }
                if (a == 0.0) { c.drawLine(29f, 51f, 29f, 9f, p); head(29f, 8f, 0.0) }
                else {
                    val s = sign(a).toFloat(); val sx = 29f - 10f * s; val r = Math.toRadians(a)
                    if (abs(a) < 60) { p.alpha = 110; c.drawLine(sx, 34f, sx, 10f, p); p.alpha = 255 }
                    val bendY = if (abs(a) > 100) 18f else if (abs(a) > 60) 22f else 33f
                    val len = if (abs(a) > 100) 27f else if (abs(a) > 60) 25f else 30f
                    val ex = sx + len * sin(r).toFloat(); val ey = bendY - len * cos(r).toFloat()
                    val q = Path(); q.moveTo(sx, 51f); q.lineTo(sx, bendY + 7); q.quadTo(sx, bendY, sx + 7 * sin(r).toFloat(), bendY - 7 * cos(r).toFloat()); q.lineTo(ex, ey)
                    c.drawPath(q, p); head(ex, ey, a)
                }
            }
        }
    }
}

object Bitmaps {
    private fun make(w: Int, h: Int, f: (Canvas, Paint) -> Unit): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { f(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG)) }

    fun arrow(d: Float) = make((62 * d).toInt(), (62 * d).toInt()) { c, p ->
        c.scale(d, d); p.color = 0x33000000; c.drawCircle(31f, 32f, 30f, p); p.color = Color.WHITE; c.drawCircle(31f, 31f, 28f, p)
        p.color = 0xFF1D63E0.toInt(); c.drawPath(PathParser.createPathFromPathData("M31 11 L46 46 L31 38.5 L16 46 Z"), p)
    }
    fun dot(d: Float) = make((44 * d).toInt(), (44 * d).toInt()) { c, p ->
        c.scale(d, d); p.color = 0x383B82F6; c.drawCircle(22f, 22f, 22f, p); p.color = Color.WHITE; c.drawCircle(22f, 22f, 12f, p); p.color = 0xFF1D63E0.toInt(); c.drawCircle(22f, 22f, 8.5f, p)
    }
    fun pin(d: Float) = make((40 * d).toInt(), (50 * d).toInt()) { c, p ->
        c.scale(d, d); val s = PathParser.createPathFromPathData("M20 48 C15 32 4 27 4 17 a16 16 0 0 1 32 0 C36 27 25 32 20 48 Z")
        p.color = 0xFFD93A2B.toInt(); c.drawPath(s, p); p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 2f; c.drawPath(s, p); p.style = Paint.Style.FILL; c.drawCircle(20f, 17f, 6f, p)
    }
    fun by(d: Float) = make((44 * d).toInt(), (44 * d).toInt()) { c, p ->
        c.scale(d, d); p.color = 0x40FFFFFF; c.drawCircle(22f, 22f, 22f, p); p.style = Paint.Style.STROKE; p.color = 0xFF1B2430.toInt(); p.strokeWidth = 5f; c.drawCircle(22f, 22f, 15f, p); p.color = Color.WHITE; p.strokeWidth = 3f; c.drawCircle(22f, 22f, 15f, p)
    }
    /** Kilometres over minutes, with clear space at the sides so that it stands beside its line. */
    fun tag(d: Float, big: String, small: String, on: Boolean, bold: Typeface, plain: Typeface): Bitmap {
        val a = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = 16 * d }; val b = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = plain; textSize = 13 * d }
        val w = maxOf(a.measureText(big), b.measureText(small)) + 20 * d; val gap = 12 * d; val h = 46 * d
        return make((w + 2 * gap).toInt(), (h + 4 * d).toInt()) { c, p ->
            p.color = 0x40000000; c.drawRoundRect(gap, 3 * d, gap + w, h + 3 * d, 10 * d, 10 * d, p)
            p.color = if (on) 0xFF1D63E0.toInt() else 0xFFE1E7F0.toInt(); c.drawRoundRect(gap, 0f, gap + w, h, 10 * d, 10 * d, p)
            val ink = if (on) Color.WHITE else 0xFF1B2430.toInt(); a.color = ink; b.color = ink
            c.drawText(big, gap + 10 * d, 20 * d, a); c.drawText(small, gap + 10 * d, 37 * d, b)
        }
    }
    fun shield(d: Float) = make((20 * d).toInt(), (14 * d).toInt()) { c, p -> p.color = 0xFF2F6B4F.toInt(); c.drawRoundRect(0f, 0f, 20 * d, 14 * d, 3 * d, 3 * d, p) }
    private fun badge(d: Float, color: Long, path: String?) = make((20 * d).toInt(), (20 * d).toInt()) { c, p ->
        c.scale(d, d); p.color = Color.WHITE; c.drawCircle(10f, 10f, 10f, p); p.color = color.toInt(); c.drawCircle(10f, 10f, 8.8f, p)
        if (path != null) { p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; c.drawPath(PathParser.createPathFromPathData(path), p) }
        else { p.color = Color.WHITE; c.drawCircle(10f, 10f, 2.6f, p) }
    }
    fun pois(d: Float) = mapOf(
        "i-fuel" to badge(d, 0xFF2563C9, "M6 15 V6 H11 V15 Z M7.5 8.5 H9.5 M11 9 H13 V13 a1 1 0 0 0 2 0 V8.5 L13.5 7"),
        "i-park" to badge(d, 0xFF3A66D6, "M8 14.5 V5.8 H10.5 a2.6 2.6 0 0 1 0 5.2 H8"),
        "i-med" to badge(d, 0xFFD2453C, "M10 6 V14 M6 10 H14"),
        "i-food" to badge(d, 0xFFDB7A1F, "M7 5.5 V8 a1.4 1.4 0 0 0 2.8 0 V5.5 M8.4 9.4 V14.5 M12.6 14.5 V5.5 C11.6 6.6 11.4 8.6 11.6 10.3 H12.6"),
        "i-bed" to badge(d, 0xFFB0508F, "M5.5 14 V7 M5.5 12 H14.5 V14 M14.5 12 V10.6 a1.6 1.6 0 0 0 -1.6 -1.6 H8.5 V12"),
        "i-shop" to badge(d, 0xFF3F7FA8, "M6 8 H14 L13.3 14.5 H6.7 Z M8 8 a2 2 0 0 1 4 0"),
        "i-bus" to badge(d, 0xFF4A5B70, "M6.5 13 V6.5 a1 1 0 0 1 1 -1 H12.5 a1 1 0 0 1 1 1 V13 Z M6.5 10 H13.5 M7.8 14.6 V13 M12.2 14.6 V13"),
        "i-dot" to badge(d, 0xFF7A8794, null))
}
