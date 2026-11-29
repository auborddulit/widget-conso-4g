package fr.auborddulit.widgetconso

/**
 * Estimation de la marge au renouvellement (Go restants, négatif = dépassement).
 *
 * Le rythme supposé pour les jours restants mélange deux rythmes selon l'avancée du mois e :
 *   rythme = e × rythme réel (conso / jours écoulés) + (1 − e) × rythme régulier (forfait / jours de la période)
 * En début de mois on se fie surtout au rythme régulier (peu de recul), en fin de mois au rythme réel.
 */
object Forecast {
    private const val DAY = 86_400_000.0

    fun endMarginGo(r: ConsoResult, now: Long = System.currentTimeMillis()): Double? {
        val used = r.usedGo ?: return null
        val total = r.totalGo?.takeIf { it > 0 } ?: return null
        val start = r.periodStart ?: return null
        val end = r.periodEnd ?: return null
        if (end <= start) return null

        val periodDays = (end - start) / DAY
        val elapsedDays = ((now - start) / DAY).coerceIn(0.0, periodDays)
        val daysLeft = periodDays - elapsedDays
        val e = elapsedDays / periodDays

        val regular = total / periodDays
        val actual = if (elapsedDays > 0.01) used / elapsedDays else regular
        val rate = e * actual + (1 - e) * regular
        return total - (used + daysLeft * rate)
    }

    /** Go utilisables par jour d'ici au renouvellement. */
    fun perDayGo(r: ConsoResult, now: Long = System.currentTimeMillis()): Double? {
        val used = r.usedGo ?: return null
        val total = r.totalGo?.takeIf { it > 0 } ?: return null
        val end = r.periodEnd ?: return null
        val daysLeft = (end - now) / DAY
        if (daysLeft <= 0) return null
        return (total - used).coerceAtLeast(0.0) / daysLeft.coerceAtLeast(1.0)
    }
}
