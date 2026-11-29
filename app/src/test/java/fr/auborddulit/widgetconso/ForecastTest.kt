package fr.auborddulit.widgetconso

import org.junit.Assert.assertEquals
import org.junit.Test

class ForecastTest {
    private val start = J.parseDateMs("2026-11-02")!!
    private val end = J.parseDateMs("2026-12-02")!! // 30 jours

    private fun r(used: Double) = ConsoResult(usedGo = used, totalGo = 150.0, periodStart = start, periodEnd = end)
    private fun at(day: String) = J.parseDateMs(day)!!

    @Test
    fun finDeMois_rythmeReel() {
        // 73,8 Go en 27 jours (cas Bouygues du 29/11) : fin estimée ≈ 82,7 Go → +67
        assertEquals(67.3, Forecast.endMarginGo(r(73.84), at("2026-11-29"))!!, 0.2)
    }

    @Test
    fun depassement_negatif() {
        // 145 Go en 27 jours → fin estimée ≈ 161 Go → −11
        assertEquals(-11.0, Forecast.endMarginGo(r(145.0), at("2026-11-29"))!!, 0.2)
    }

    @Test
    fun debutDeMois_rythmeRegulier() {
        // 0,9 Go en 2 jours (cas RED) : surtout le rythme régulier → +17,6 (et non +136)
        assertEquals(17.6, Forecast.endMarginGo(r(0.9), at("2026-11-04"))!!, 0.2)
    }

    @Test
    fun rythmeParfait_zero() {
        // 75 Go à mi-période, exactement le rythme régulier → 0
        assertEquals(0.0, Forecast.endMarginGo(r(75.0), at("2026-11-17"))!!, 0.01)
    }

    @Test
    fun goParJour() {
        // 76,2 Go restants sur 3 jours
        assertEquals(25.4, Forecast.perDayGo(r(73.8), at("2026-11-29"))!!, 0.05)
    }

    @Test
    fun texteAffiche() {
        val now = at("2026-11-29")
        fun t(used: Double, mode: SecondNumber, f: NumberFormat) = WidgetRenderer.secondText(r(used), 150.0, mode, f, now)
        assertEquals("+67" to false, t(73.84, SecondNumber.MARGIN, NumberFormat.USED))
        assertEquals("+45 %" to false, t(73.84, SecondNumber.MARGIN, NumberFormat.PERCENT))
        assertEquals("−11" to true, t(145.0, SecondNumber.MARGIN, NumberFormat.USED))
        assertEquals("−7 %" to true, t(145.0, SecondNumber.MARGIN, NumberFormat.PERCENT))
        assertEquals("25,4 Go/j" to false, t(73.8, SecondNumber.PER_DAY, NumberFormat.USED))
        assertEquals("J-3" to false, t(73.8, SecondNumber.DAYS, NumberFormat.USED))
        assertEquals(null, t(73.8, SecondNumber.NONE, NumberFormat.USED))
    }
}
