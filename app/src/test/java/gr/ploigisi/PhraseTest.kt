package gr.ploigisi

import org.junit.Assert.assertEquals
import org.junit.Test

class PhraseTest {
    private fun s(t: String, asked: Boolean = false) = when (val a = Phrase.read(t, asked)) { null -> "-"; is Ask.Yes -> "ναι"; is Ask.No -> "όχι"; is Ask.Stop -> "τέλος"; is Ask.Near -> "κοντά ${a.kind}"; is Ask.Go -> a.words }

    @Test fun places() {
        assertEquals("σανη", s("Πήγαινέ με στη Σάνη")); assertEquals("σανη", s("θέλω να πάω στη Σάνη παρακαλώ")); assertEquals("λευκο πυργο", s("πάμε στον Λευκό Πύργο"))
        assertEquals("τσιμισκη 45", s("Τσιμισκή 45")); assertEquals("θεσσαλονικη", s("οδήγησέ με προς τη Θεσσαλονίκη")); assertEquals("ikea", s("που είναι το IKEA"))
        assertEquals("ωραιοκαστρο", s("Ωραιόκαστρο")); assertEquals("νεουσ επιβατεσ", s("στους Νέους Επιβάτες")); assertEquals("πλατεια αριστοτελουσ", s("πλατεία Αριστοτέλους"))
        assertEquals("νοσοκομειο παπανικολαου", s("νοσοκομείο Παπανικολάου")); assertEquals("παμε", s("πάμε"))
    }
    @Test fun kinds() {
        assertEquals("κοντά Βενζινάδικο", s("βρες βενζινάδικο")); assertEquals("κοντά Βενζινάδικο", s("Βρες μου ένα κοντινό βενζινάδικο")); assertEquals("κοντά Βενζινάδικο", s("θέλω βενζίνη"))
        assertEquals("κοντά Πάρκινγκ", s("πού έχει πάρκινγκ εδώ κοντά")); assertEquals("κοντά Φαρμακείο", s("το πιο κοντινό φαρμακείο")); assertEquals("κοντά Σούπερ μάρκετ", s("σούπερ μάρκετ"))
        assertEquals("κοντά Νοσοκομείο", s("πήγαινέ με στο πλησιέστερο νοσοκομείο"))
    }
    @Test fun answers() {
        assertEquals("ναι", s("ναι", true)); assertEquals("ναι", s("Ναι ξεκίνα", true)); assertEquals("ναι", s("πάμε", true)); assertEquals("όχι", s("όχι ευχαριστώ", true))
        assertEquals("σανη", s("πάμε στη Σάνη", true)); assertEquals("τέλος", s("σταμάτα την πλοήγηση")); assertEquals("όχι", s("άκυρο")); assertEquals("-", s("  "))
    }
    @Test fun editions() {
        val m = { i: String -> Maps(org.json.JSONObject("""{"format":1,"id":"$i","files":[]}""")) }
        assertEquals(true, m("2027-01-02-10").newerThan("2027-01-02-9")); assertEquals(false, m("2026-12-23-1").newerThan("2026-12-23-1")); assertEquals(true, m("2027-01-02-1").newerThan("2026-12-23-9")); assertEquals("Ιανουάριος 2027", Maps.label("2027-01-02-3"))
    }
    @Test fun heardAnswers() {
        for (t in listOf("-0. Ναι.", "Πáme.".replace("á", "a"), "Ξεκίνησα.", "Ξεκίνα.", "Ναι, πάμε")) assertEquals(t, "ναι", s(t, true))
        for (t in listOf("- Όχι.", "Akiro.", "А, Киро.", "Όχι, όχι")) assertEquals(t, "όχι", s(t, true))
        assertEquals("κοντά Βενζινάδικο", s("Βρες μου ένα βεζινάδικο.")); assertEquals(1, Phrase.which("το δεύτερο")); assertEquals(0, Phrase.which("Το πρώτο.")); assertEquals(null, Phrase.which("Λάρισα"))
    }
    @Test fun sounds() {
        assertEquals("tsimiski", Sound.of("Τσιμισκή")); assertEquals("metiteranikosmo", Sound.of("Mediterranean Cosmos")); assertEquals(Sound.of("Χίλτον"), Sound.of("Hilton"))
        assertEquals(listOf("εγνατια", "120"), Sound.words("Εγνατία εκατόν είκοσι")); assertEquals(listOf("τσιμισκη", "45"), Sound.words("Τσιμισκή σαράντα πέντε")); assertEquals(listOf("σταδιου", "1", "105", "64"), Sound.words("Σταδίου 1, 105 64"))
        assertEquals(listOf("μισκη", "48"), Sound.words("μισκή48")); assertEquals(100.0, Sound.alike("larisa", "larisa"), .01)
    }
    @Test fun oneToOne() {
        assertEquals("Στρίψε δεξιά στην Τσιμισκή", Greek.fix("Στρίψτε δεξιά στη Τσιμισκή")); assertEquals("Μείνε αριστερά για να πάρεις τη ράμπα", Greek.fix("Μείνετε αριστερά για να πάρετε τη ράμπα")); assertEquals("Έφτασες στον προορισμό σου", Greek.fix("Φτάσατε στον προορισμό σας"))
    }
    @Test fun lights() {
        val la = DoubleArray(5) { 40.6300 + it * .0005 }; val lo = DoubleArray(5) { 22.95 }
        fun step(t: Int, a: Int) = Step(t, "Στρίψε δεξιά στην Α", "Στρίψε δεξιά", "Στρίψε δεξιά στην Α.", "", a, a, 1.0, 1.0, "", 0)
        val r = Route(la, lo, listOf(step(1, 0), step(10, 2), step(10, 3), step(4, 4)), 60.0, false, Lights(doubleArrayOf(40.63092, 40.6312), doubleArrayOf(22.95, 22.9503)))
        assertEquals("Στο φανάρι, στρίψε δεξιά στην Α", r.steps[1].text); assertEquals(true, r.steps[1].light); assertEquals(false, r.steps[2].light); assertEquals(false, r.steps[3].light)
    }
}
