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
}
