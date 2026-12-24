package gr.ploigisi

import org.junit.Assert.assertEquals
import org.junit.Test

class PhraseTest {
    @Test fun editions() {
        val m = { i: String -> Maps(org.json.JSONObject("""{"format":1,"id":"$i","files":[]}""")) }
        assertEquals(true, m("2027-01-02-10").newerThan("2027-01-02-9")); assertEquals(false, m("2026-12-23-1").newerThan("2026-12-23-1")); assertEquals(true, m("2027-01-02-1").newerThan("2026-12-23-9")); assertEquals("Ιανουάριος 2027", Maps.label("2027-01-02-3"))
    }
    @Test fun sounds() {
        assertEquals("tsimiski", Sound.of("Τσιμισκή")); assertEquals("metiteranikosmo", Sound.of("Mediterranean Cosmos")); assertEquals(Sound.of("Χίλτον"), Sound.of("Hilton"))
        assertEquals(listOf("εγνατια", "120"), Sound.words("Εγνατία εκατόν είκοσι")); assertEquals(listOf("τσιμισκη", "45"), Sound.words("Τσιμισκή σαράντα πέντε")); assertEquals(listOf("σταδιου", "1", "105", "64"), Sound.words("Σταδίου 1, 105 64"))
        assertEquals(listOf("μισκη", "48"), Sound.words("μισκή48")); assertEquals(100.0, Sound.alike("larisa", "larisa"), .01)
    }
    @Test fun oneToOne() {
        assertEquals("Στρίψε δεξιά στην Τσιμισκή", Greek.fix("Στρίψτε δεξιά στη Τσιμισκή")); assertEquals("Μείνε αριστερά για να πάρεις τη ράμπα", Greek.fix("Μείνετε αριστερά για να πάρετε τη ράμπα")); assertEquals("Έφτασες στον προορισμό σου", Greek.fix("Φτάσατε στον προορισμό σας"))
    }
}
