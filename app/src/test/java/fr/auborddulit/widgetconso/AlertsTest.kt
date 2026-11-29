package fr.auborddulit.widgetconso

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {
    private val all = Alerts.Settings(thresholds = true, pace = true, login = true)
    private val start = J.parseDateMs("2026-11-02")!!
    private val end = J.parseDateMs("2026-12-02")!!

    private fun result(used: Double, error: String? = null) = ConsoResult(
        usedGo = used, totalGo = 150.0, resetDate = "02/12", updatedAt = 1,
        error = error, periodStart = start, periodEnd = end,
    )

    private fun kinds(r: ConsoResult, now: String, sent: Set<String> = emptySet()) =
        Alerts.evaluate(Operator.BYTEL, "Bouygues", r, sent, all, J.parseDateMs(now)!!).map { it.kind }

    @Test
    fun seuil80_uneSeuleFois() {
        // 121/150 = 81 %, 90 % du mois écoulé : seuil 80 %, pas d'alerte de rythme
        val alerts = Alerts.evaluate(Operator.BYTEL, "Bouygues", result(121.0), emptySet(), all, J.parseDateMs("2026-11-29")!!)
        assertEquals(listOf(Alerts.Kind.T80), alerts.map { it.kind })
        assertEquals(emptyList<Alerts.Kind>(), kinds(result(121.0), "2026-11-29", alerts.map { it.key }.toSet()))
    }

    @Test
    fun seuil95_remplace80() {
        assertEquals(listOf(Alerts.Kind.T95), kinds(result(144.0), "2026-11-29"))
    }

    @Test
    fun rythme() {
        // 50 % utilisé alors que 30 % du mois est écoulé (9 jours sur 30)
        val alerts = Alerts.evaluate(Operator.BYTEL, "Bouygues", result(75.0), emptySet(), all, J.parseDateMs("2026-11-11")!!)
        assertEquals(listOf(Alerts.Kind.PACE), alerts.map { it.kind })
        assertTrue(alerts[0].text.contains("Go par jour"))
        // 30 % utilisé, 30 % écoulé : pas d'alerte
        assertEquals(emptyList<Alerts.Kind>(), kinds(result(45.0), "2026-11-11"))
    }

    @Test
    fun reconnexion_puisOubliee() {
        val needLogin = result(10.0, error = "Reconnexion Bouygues nécessaire")
        val alerts = Alerts.evaluate(Operator.BYTEL, "Bouygues", needLogin, emptySet(), all)
        assertEquals(listOf(Alerts.Kind.LOGIN), alerts.map { it.kind })
        val sent = alerts.map { it.key }.toSet()
        // une fois reconnecté, l'alerte pourra repartir la prochaine fois
        assertEquals(emptySet<String>(), Alerts.cleanSent(Operator.BYTEL, result(10.0), sent))
    }

    @Test
    fun desactivees() {
        val none = Alerts.Settings(false, false, false)
        assertEquals(0, Alerts.evaluate(Operator.RED, "RED", result(149.0), emptySet(), none).size)
    }
}
