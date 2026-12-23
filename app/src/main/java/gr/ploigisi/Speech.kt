package gr.ploigisi

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.*

/** Our own Greek speech recognition, which needs no network. The engine is fetched once and kept on the phone. */
object Speech {
    private fun home(c: Context) = c.noBackupFilesDir
    private fun dir(c: Context, id: String) = File(home(c), "speech-$id")
    fun current(c: Context): String? = File(home(c), "speech.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { File(dir(c, it), "encoder.onnx").length() > 0 }
    fun apply(c: Context, m: Maps, from: File, progress: (Int) -> Unit) {
        val d = dir(c, m.id)
        try { Data.write(d, m.parts, progress) { File(from, it.name).inputStream() } } catch (e: Exception) { d.deleteRecursively(); throw e }
        val t = File(home(c), "speech.tmp"); t.writeText(m.id); check(t.renameTo(File(home(c), "speech.txt")))
        work.execute { drop(); home(c).listFiles()?.forEach { if (it.name.startsWith("speech-") && it.name != "speech-${m.id}") it.deleteRecursively() } }
    }
    fun remove(c: Context) = work.execute { drop(); File(home(c), "speech.txt").delete(); home(c).listFiles()?.forEach { if (it.name.startsWith("speech-")) it.deleteRecursively() } }

    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: OfflineRecognizer? = null
    private val idle = Runnable { work.execute { drop() } }
    private fun drop() { engine?.release(); engine = null }

    private fun load(c: Context): OfflineRecognizer? {
        engine?.let { return it }
        val d = dir(c, current(c) ?: return null); val t = SystemClock.uptimeMillis()
        val m = OfflineModelConfig().apply {
            transducer = OfflineTransducerModelConfig().apply { encoder = "$d/encoder.onnx"; decoder = "$d/decoder.onnx"; joiner = "$d/joiner.onnx" }
            tokens = "$d/tokens.txt"; modelType = "nemo_transducer"; numThreads = max(2, min(4, Runtime.getRuntime().availableProcessors() / 2)); debug = false
        }
        engine = OfflineRecognizer(null, OfflineRecognizerConfig().apply { modelConfig = m; featConfig = FeatureConfig(16000, 128, 0f) })
        Log.i("Ploigisi", "SPEECH ready in ${SystemClock.uptimeMillis() - t}ms")
        return engine
    }
    /** Phones with plenty of memory get the engine ready early, so that the first answer is quick too. */
    fun warm(c: Context) {
        val a = c.applicationContext; val i = ActivityManager.MemoryInfo(); a.getSystemService(ActivityManager::class.java).getMemoryInfo(i)
        if (i.totalMem > 5_500_000_000 && !i.lowMemory) work.execute { try { load(a) } catch (e: Throwable) { Log.e("Ploigisi", "speech", e) } }
        rest()
    }
    /** The engine takes about 1 GB of memory, so it is let go when nobody has spoken for a while. */
    private fun rest() { main.removeCallbacks(idle); main.postDelayed(idle, 10 * 60_000L) }
    fun free() { main.removeCallbacks(idle); work.execute { drop() } }

    private const val RATE = Cutter.RATE
    private const val FRAME = Cutter.FRAME

    private var round = 0
    /** Listens for one phrase. [state] is told when the talking ends and the thinking starts. [feed] replaces the microphone in tests. */
    @SuppressLint("MissingPermission")
    fun listen(ctx: Context, feed: FloatArray?, state: () -> Unit, end: (String, String?) -> Unit) {
        val c = ctx.applicationContext; val me = ++round; rest()
        fun over(t: String, e: String?) = main.post { if (me == round) end(t, e) }
        if (feed == null && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { over("", "Δώσε άδεια για το μικρόφωνο"); return }
        work.execute { try { load(c) } catch (e: Throwable) { Log.e("Ploigisi", "speech", e) } } // gets ready while the person speaks
        Thread {
            val all = FloatArray(RATE * 12); var n = 0; val cut = Cutter(); val f = FloatArray(FRAME); var mic: AudioRecord? = null
            try {
                if (feed == null) {
                    mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, max(RATE, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)))
                    check(mic.state == AudioRecord.STATE_INITIALIZED); mic.startRecording()
                }
                while (me == round && n + FRAME <= all.size) {
                    if (mic != null) { var g = 0; while (g < FRAME) { val r = mic.read(f, g, FRAME - g, AudioRecord.READ_BLOCKING); check(r > 0) { "mic $r" }; g += r } }
                    else for (i in 0 until FRAME) f[i] = feed!!.getOrElse(n + i) { 0f }
                    System.arraycopy(f, 0, all, n, FRAME); n += FRAME
                    if (cut.add(f, FRAME)) break
                    if (!cut.talking && cut.waited > 7) break
                }
            } catch (e: Throwable) { Log.e("Ploigisi", "mic", e); over("", "Το μικρόφωνο δεν ξεκίνησε. Δοκίμασε ξανά"); return@Thread }
            finally { try { mic?.stop() } catch (_: Exception) {}; mic?.release() }
            if (me != round) return@Thread
            if (!cut.talking) { over("", "Δεν σε άκουσα"); return@Thread }
            main.post { if (me == round) state() }
            val a = cut.from; val b = min(n, cut.upTo + RATE / 5); val lead = RATE * 2 / 5
            var top = .01f; for (i in a until b) top = max(top, abs(all[i]))
            val s = FloatArray(lead + b - a + RATE / 2); for (i in a until b) s[lead + i - a] = all[i] / top * .7f
            work.execute {
                try {
                    val t = SystemClock.uptimeMillis(); val r = load(c) ?: error("no engine"); val st = r.createStream()
                    val x = try { st.acceptWaveform(s, RATE); r.decode(st); r.getResult(st).text } finally { st.release() }
                    Log.i("Ploigisi", "SPEECH ${"%.1f".format(java.util.Locale.ROOT, (b - a) / RATE.toDouble())}s in ${SystemClock.uptimeMillis() - t}ms: $x"); over(x.trim(), if (x.isBlank()) "Δεν σε άκουσα" else null)
                } catch (e: Throwable) { Log.e("Ploigisi", "speech", e); over("", "Η φωνή δεν δούλεψε. Δοκίμασε ξανά") }
            }
        }.start()
    }
    fun stop() { round++ }
}
