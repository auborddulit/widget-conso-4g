package fr.auborddulit.widgetconso

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests sur de vraies réponses (anonymisées) des serveurs Bouygues et RED. */
class ParsersTest {
    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource(name)!!.readText()

    @Test
    fun bouygues_compteurPrincipal() {
        val r = BytelClient.parseConso(J.parse(fixture("bytel_conso.json")), 150.0, J.parseDateMs("2026-11-29")!!)
        // 79 287 863 500 octets = 73,84 Go ; 161 061 273 600 octets = 150 Go
        assertEquals(73.84, r.usedGo!!, 0.01)
        assertEquals(150.0, r.totalGo!!, 0.01)
        assertEquals("02/12", r.resetDate)
        assertEquals(J.parseDateMs("2026-11-02"), r.periodStart)
        assertEquals(J.parseDateMs("2026-12-02"), r.periodEnd)
        // Le 17/11 à minuit : 15 jours sur 30 écoulés
        assertEquals(0.5, r.elapsedFraction(J.parseDateMs("2026-11-17")!!)!!, 0.001)
        assertEquals(3, r.daysLeft(J.parseDateMs("2026-11-29")!!))
    }

    @Test
    fun red_forfaitPlusBonus() {
        val rep = JSONObject(fixture("red_conso.json")).getJSONObject("reponse")
        val r = RedClient.parseConso(rep, 130.0, J.parseDateMs("2026-11-29")!!)
        // 0 Mo / 130 Go + 909,38 Mo / bonus 20 Go
        assertEquals(909.38 / 1024, r.usedGo!!, 0.001)
        assertEquals(150.0, r.totalGo!!, 0.01)
        assertEquals("27/12", r.resetDate)
        // Remise à zéro le 27/12 (horodatage RED) ; début un mois avant
        assertEquals("27/12", J.formatDate(r.periodEnd))
        assertEquals("27/11", J.formatDate(r.periodStart))
    }

    @Test
    fun unites() {
        assertEquals(130.0, J.toGo(130.0, "gega"), 1e-9)
        assertEquals(0.5, J.toGo(512.0, "mega"), 1e-9)
        assertEquals(1.0, J.toGo(1073741824.0, "O"), 1e-9)
        assertEquals(true, J.isDataUnit("Mo"))
        assertEquals(false, J.isDataUnit("eur"))
        assertEquals(J.parseDateMs("2026-12-02"), J.parseDateMs("02/12/2026"))
    }

    @Test
    fun bouygues_jourDuRenouvellement() {
        // 02/12 à 17h30 : Bouygues renvoie encore 02/11 → 02/12 alors que le compteur est reparti à zéro
        val now = J.parseDateMs("2026-12-02")!! + (17 * 60 + 30) * 60_000L
        val r = BytelClient.parseConso(J.parse(fixture("bytel_conso.json")), 150.0, now)
        assertEquals(J.parseDateMs("2026-12-02"), r.periodStart)
        assertEquals(J.parseDateMs("2027-01-02"), r.periodEnd)
        assertEquals("02/01", r.resetDate)
        assertEquals(31, r.daysLeft(now))
        assertEquals(0.02, r.elapsedFraction(now)!!, 0.01) // repère au tout début de la barre
    }

    @Test
    fun red_apresRemiseAZero() {
        // RED annonce le 27/12 ; le 28/12 on passe à la période 27/12 → 27/01
        val rep = JSONObject(fixture("red_conso.json")).getJSONObject("reponse")
        val r = RedClient.parseConso(rep, 130.0, J.parseDateMs("2026-12-28")!!)
        assertEquals("27/01", J.formatDate(r.periodEnd))
        assertEquals("27/12", J.formatDate(r.periodStart))
        assertEquals("27/01", r.resetDate)
    }

    @Test
    fun periode_nonRecaleeAvantLaDate() {
        val (s, e, rolled) = J.currentPeriod(J.parseDateMs("2026-11-02"), J.parseDateMs("2026-12-02"), J.parseDateMs("2026-12-01")!!)
        assertEquals(false, rolled)
        assertEquals(J.parseDateMs("2026-11-02"), s)
        assertEquals(J.parseDateMs("2026-12-02"), e)
    }
}
