package gr.ploigisi

import kotlin.math.*

object Geo {
    fun dist(a: Double, b: Double, c: Double, d: Double): Double {
        val x = Math.toRadians(d - b) * cos(Math.toRadians((a + c) / 2)); val y = Math.toRadians(c - a)
        return hypot(x, y) * 6371008.8
    }
    fun bearing(a: Double, b: Double, c: Double, d: Double): Double {
        val x = (d - b) * cos(Math.toRadians((a + c) / 2)); val y = c - a
        return (Math.toDegrees(atan2(x, y)) + 360) % 360
    }
    fun turn(from: Double, to: Double) = ((to - from + 540) % 360) - 180

    fun meters(m: Double) = when {
        m < 30 -> "Τώρα"
        m < 300 -> "${(m / 10).roundToInt() * 10} μ."
        m < 975 -> "${(m / 50).roundToInt() * 50} μ."
        m < 9950 -> String.format(java.util.Locale("el"), "%.1f χλμ.", m / 1000)
        else -> "${(m / 1000).roundToInt()} χλμ."
    }
    fun spoken(m: Double): String = when {
        m < 975 -> { val s = if (m < 300) 10 else 50; "${(m / s).roundToInt() * s} μέτρα" }
        else -> { val k = (m / 500).roundToInt() / 2.0
            when { k == 1.0 -> "ένα χιλιόμετρο"; k % 1 == 0.0 -> "${k.toInt()} χιλιόμετρα"; k == 1.5 -> "ενάμισι χιλιόμετρο"; else -> "${k.toInt()},5 χιλιόμετρα" } }
    }
    /** Kilometres of a whole trip, exact enough to compare two of them. */
    fun trip(m: Double) = if (m in 975.0..99950.0) String.format(java.util.Locale("el"), "%.1f χλμ.", m / 1000) else meters(maxOf(30.0, m))
    fun duration(s: Double): String {
        val m = max(1, (s / 60).roundToInt())
        return if (m == 1) "1 λεπτό" else if (m < 60) "$m λεπτά" else "${m / 60} ${if (m / 60 == 1) "ώρα" else "ώρες"}" + when (m % 60) { 0 -> ""; 1 -> " 1 λεπτό"; else -> " ${m % 60} λεπτά" }
    }

    fun durationSpoken(s: Double): String {
        val m = max(1, (s / 60).roundToInt()); val h = m / 60; val r = m % 60
        val a = when (h) { 0 -> ""; 1 -> "μία ώρα"; else -> "$h ώρες" }; val b = when (r) { 0 -> ""; 1 -> "ένα λεπτό"; else -> "$r λεπτά" }
        return listOf(a, b).filter { it.isNotEmpty() }.joinToString(" και ")
    }

    /** True when the sun is down at this place and moment. */
    fun isNight(lat: Double, lon: Double, now: Long = System.currentTimeMillis()): Boolean {
        val d = now / 86400000.0 + 2440587.5 - 2451545.0
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val l = Math.toRadians(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439)
        val ra = atan2(cos(e) * sin(l), cos(l)); val dec = asin(sin(e) * sin(l))
        val h = Math.toRadians((18.697374558 + 24.06570982441908 * d) % 24 * 15 + lon) - ra
        val p = Math.toRadians(lat)
        return sin(p) * sin(dec) + cos(p) * cos(dec) * cos(h) < sin(Math.toRadians(-3.0))
    }
}
