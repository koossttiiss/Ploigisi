package gr.ploigisi

import kotlin.math.*

/** Cuts one phrase out of a stream of sound: waits for a voice, ends after a short silence. */
class Cutter(private val pause: Int = 42) {
    private var before = 0f; private var floor = 0.0; private var smooth = 0.0; private val last = DoubleArray(100); private var seen = 0; private var loud = 0; private var quiet = 0
    var talking = false; private set
    var from = 0; private set       // sample where the phrase starts
    var upTo = 0; private set
    /** Returns true when the phrase is over. */
    fun add(f: FloatArray, n: Int): Boolean {
        // Car noise is a low rumble: differences between neighbours keep the voice and drop most of it.
        var s = 0.0; for (i in 0 until n) { val d = f[i] - .95f * before; before = f[i]; s += d * d }
        smooth = if (seen == 0) sqrt(s / n) else smooth * .5 + sqrt(s / n) * .5; val e = smooth
        // The usual level of the last two seconds; it stands still while someone speaks.
        if (!talking) { last[seen % last.size] = e; val k = min(seen + 1, last.size); floor = last.copyOf(k).also { it.sort() }[k / 6] }
        seen++
        val on = e > max(.0018, floor * (if (talking) 1.4 else 1.75))
        if (!talking) {
            loud = if (on) loud + 1 else max(0, loud - 1)
            if (loud >= 5) { talking = true; from = max(0, (seen - loud - 18) * FRAME); quiet = 0; upTo = seen * FRAME }
        } else if (on) { quiet = 0; upTo = seen * FRAME } else quiet++
        return talking && quiet >= pause
    }
    val waited get() = seen * FRAME / RATE.toDouble()
    companion object { const val RATE = 16000; const val FRAME = 320 } // 20 ms
}
