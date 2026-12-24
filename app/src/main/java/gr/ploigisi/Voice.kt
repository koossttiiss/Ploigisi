package gr.ploigisi

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlin.math.max

/** What a spoken phrase asks for. */
sealed class Ask {
    object Yes : Ask(); object No : Ask(); object Stop : Ask()
    class Near(val kind: String) : Ask()
    /** [raw] keeps the words as heard, for matching by sound. */
    class Go(val words: String, val raw: String) : Ask()
}

object Phrase {
    private val kinds = listOf(
        Regex("βενζιν\\S*|πρατηρι\\S*|καυσιμ\\S*") to "Βενζινάδικο", Regex("παρκινγκ|παρκιν|παρκαρ\\S*|parking|σταθμευσ\\S*") to "Πάρκινγκ",
        Regex("φαρμακει\\S*") to "Φαρμακείο", Regex("σουπερ ?μαρκετ|supermarket|super market") to "Σούπερ μάρκετ", Regex("ατμ|atm") to "ΑΤΜ",
        Regex("νοσοκομει\\S*") to "Νοσοκομείο", Regex("φορτιστ\\S*|φορτιση\\S*|φορτισω") to "Φόρτιση αυτοκινήτου",
        Regex("εστιατορι\\S*|ταβερν\\S*") to "Εστιατόριο", Regex("καφε|καφετερι\\S*") to "Καφέ", Regex("φουρν\\S*|αρτοποι\\S*") to "Φούρνος", Regex("τουαλετ\\S*") to "Τουαλέτες")
    private val kindSounds = listOf("βενζινάδικο" to "Βενζινάδικο", "βενζίνη" to "Βενζινάδικο", "πάρκινγκ" to "Πάρκινγκ", "φαρμακείο" to "Φαρμακείο", "σούπερ μάρκετ" to "Σούπερ μάρκετ", "νοσοκομείο" to "Νοσοκομείο", "εστιατόριο" to "Εστιατόριο", "τουαλέτα" to "Τουαλέτες").map { (a, b) -> Sound.of(a) to b }
    private val yes = Regex("^(ναι( \\S+){0,2}|οκ|οκει|ok|okay|ενταξει|βεβαια|φυσικα|παμε|ξεκινα|ξεκινησε|αμε|εναρξη|σωστα|μαλιστα|yes)$")
    private val no = Regex("^(οχι|ακυρο|ακυρωση|ακυρωσε|αστο|ασε|αφησε|μη|no)( .*)?$")
    private val stop = Regex("^(σταματα|σταματησε|τερματισε|τελος|κλεισε)( (την|τη|τησ))?( (πλοηγηση|διαδρομη|διαδρομησ|οδηγηση))?$")
    private val lead = Regex("^(ε|λοιπον|γεια|παρακαλω|τωρα|θελω|θα ηθελα|μπορεισ|θα|να|με|μασ|μου|πηγαινε|πηγαινετε|παω|παμε|πασ|παρε|φερε|οδηγησε|οδηγα|πλοηγηση|διαδρομη|βρεσ|βρειτε|ψαξε|αναζητησε|αναζητηση|δειξε|δωσε|δωσ|ανοιξε|προορισμοσ|που ειναι|που εχει|εχει|υπαρχει|ενα|εναν|μια|καποιο|καποιον|καποια|κανενα|καμια|κοντινο|κοντινοτερο|κοντινη|κοντινοτερη|πλησιεστερο|πλησιεστερη|πιο|κοντα|το|τον|την|τη|τα|τουσ|τισ|ο|η|οι|στο|στον|στην|στη|στα|στουσ|στισ|σε|προσ|για|μεχρι|ωσ) ")
    private val tail = Regex(" (παρακαλω|τωρα|εδω|κοντα|κοντα μου|εδω κοντα|πιο κοντα|γρηγορα|σε παρακαλω|κοντινο|κοντινη)$")

    // Short answers by sound: our own engine may write "Akiro" or "- Όχι." for them.
    private val yesSounds = listOf("ναι", "ναι ναι", "ναι παμε", "ναι ξεκινα", "παμε", "φυγαμε", "ξεκινα", "ξεκιναμε", "ξεκινησε", "οκει", "εντάξει", "βεβαια", "σωστα", "μαλιστα").map { Sound.of(it) }
    private val noSounds = listOf("οχι", "οχι οχι", "ακυρο", "ακυρωση", "ακυρωσε", "αστο", "αφησε το").map { Sound.of(it) }
    private fun letters(t: String) = Sound.words(t).filterNot { it.all { c -> c.isDigit() } }
    fun answer(t: String): Ask? {
        val w = letters(t); if (w.isEmpty() || w.size > 3) return null
        val q = Sound.of(w.joinToString(" ")).ifEmpty { return null }
        val y = yesSounds.maxOf { Sound.alike(q, it) }; val n = noSounds.maxOf { Sound.alike(q, it) }
        return if (max(y, n) < 74 || kotlin.math.abs(y - n) < 12) null else if (y > n) Ask.Yes else Ask.No
    }
    /** "το πρώτο", "δεύτερο", "τρία": the place in a list, from 0. */
    fun which(t: String): Int? {
        val w = Sound.words(t); w.firstOrNull { it.length == 1 && it[0] in '1'..'3' }?.let { if (w.size <= 2) return it.toInt() - 1 }
        val q = Sound.of(letters(t).filterNot { it == "το" || it == "τη" || it == "την" || it == "τον" }.joinToString(" "))
        return listOf("πρωτο", "δευτερο", "τριτο").map { Sound.alike(q, Sound.of(it)) }.withIndex().maxByOrNull { it.value }?.takeIf { it.value >= 72 }?.index
    }
    /** Does it begin the way people ask to go somewhere? */
    fun request(t: String) = letters(t).let { w -> w.size > 1 && w[0] in setOf("πηγαινε", "παμε", "πασ", "παω", "βρεσ", "βρε", "θελω", "οδηγησε", "ψαξε", "δειξε", "οχι", "ξεκινα", "στο", "στη", "στην", "στον", "στα", "στουσ") }

    /** @param asked true when the app has just put a yes-or-no question. */
    fun read(text: String, asked: Boolean): Ask? {
        var s = Search.norm(text); if (s.isEmpty()) return null
        if (asked) answer(text)?.let { return it }
        if (no.matches(s) || answer(text) is Ask.No) return Ask.No
        if (stop.matches(s)) return Ask.Stop
        if (asked && yes.matches(s)) return Ask.Yes
        s = "$s "
        while (true) { val n = s.replaceFirst(lead, ""); if (n == s || n.isBlank()) break; s = n }
        s = s.trim()
        while (true) { val n = s.replaceFirst(tail, ""); if (n == s || n.isBlank()) break; s = n }
        for ((r, k) in kinds) if (r.matches(s)) return Ask.Near(k)
        // The same by sound, for words our own engine wrote a little wrong.
        Sound.of(s).let { q -> kindSounds.map { (w, k) -> Sound.alike(q, w) to k }.maxByOrNull { it.first }?.takeIf { it.first >= 86 }?.let { return Ask.Near(it.second) } }
        return if (s.length < 2) null else Ask.Go(s, text)
    }
}

/** One short listen at a time, with the phone's own speech recognition; offline Greek is tried first. */
class Voice(private val c: Context) {
    private var r: SpeechRecognizer? = null
    var on = false; private set
    val there get() = SpeechRecognizer.isRecognitionAvailable(c)

    fun listen(partial: (String) -> Unit, end: (List<String>, String?) -> Unit) = run(true, partial, end)

    private fun run(offline: Boolean, partial: (String) -> Unit, end: (List<String>, String?) -> Unit) {
        stop(); on = true
        val s = SpeechRecognizer.createSpeechRecognizer(c); r = s
        s.setRecognitionListener(object : RecognitionListener {
            private fun finish(l: List<String>, e: String?) { if (r !== s) return; stop(); end(l, e) }
            override fun onResults(b: Bundle?) = finish(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList(), null)
            override fun onPartialResults(b: Bundle?) { if (r === s) b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) partial(it) } }
            override fun onError(e: Int) {
                Log.w("Ploigisi", "speech error $e offline=$offline")
                if (r !== s) return
                // No offline Greek on this phone: let the recogniser use the network, if there is one.
                if (offline && e !in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, SpeechRecognizer.ERROR_AUDIO)) { run(false, partial, end); return }
                finish(emptyList(), when (e) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Δεν σε άκουσα"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Δώσε άδεια για το μικρόφωνο"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, 11, 12, 13 -> "Για να σε καταλαβαίνω χωρίς ίντερνετ, κατέβασε τη φωνή από το γρανάζι, μία φορά με Wi‑Fi"
                    else -> "Το μικρόφωνο δεν ξεκίνησε. Δοκίμασε ξανά"
                })
            }
            override fun onReadyForSpeech(b: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        try {
            s.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "el-GR").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline))
        } catch (e: Exception) { Log.e("Ploigisi", "speech", e); stop(); end(emptyList(), "Η αναγνώριση ομιλίας δεν υπάρχει σε αυτό το κινητό") }
    }

    fun stop() { on = false; val s = r; r = null; try { s?.cancel(); s?.destroy() } catch (_: Exception) {} }
}
