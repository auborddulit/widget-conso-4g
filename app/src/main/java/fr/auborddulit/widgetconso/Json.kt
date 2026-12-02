package fr.auborddulit.widgetconso

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Petits outils pour fouiller des réponses JSON dont la structure exacte peut changer. */
object J {
    fun parse(body: String): Any? = try {
        val t = body.trim()
        when {
            t.startsWith("{") -> JSONObject(t)
            t.startsWith("[") -> JSONArray(t)
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    /** Première valeur trouvée pour [key], n'importe où dans l'arbre. */
    fun findKey(node: Any?, key: String): Any? {
        when (node) {
            is JSONObject -> {
                if (node.has(key)) return node.get(key)
                for (k in node.keys()) findKey(node.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until node.length()) findKey(node.opt(i), key)?.let { return it }
        }
        return null
    }

    /** Premier objet qui contient la clé [key]. */
    fun findObjectWithKey(node: Any?, key: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                if (node.has(key)) return node
                for (k in node.keys()) findObjectWithKey(node.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until node.length()) findObjectWithKey(node.opt(i), key)?.let { return it }
        }
        return null
    }

    /**
     * Parcourt tous les objets. [context] contient les "code"/"titre"/"libelle" des objets parents
     * (utile pour savoir si on est dans une rubrique "Internet" ou "Europe").
     */
    fun walk(node: Any?, context: List<String> = emptyList(), visit: (JSONObject, List<String>) -> Unit) {
        when (node) {
            is JSONObject -> {
                val own = listOf("code", "titre", "libelle", "nom", "type")
                    .mapNotNull { k -> (node.opt(k) as? String)?.takeIf { it.isNotBlank() } }
                val ctx = context + own
                visit(node, ctx)
                for (k in node.keys()) {
                    val v = node.opt(k)
                    if (v is JSONObject || v is JSONArray) walk(v, ctx + k, visit)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), context, visit)
        }
    }

    fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.replace(",", ".").replace(Regex("[^0-9.\\-]"), "").toDoubleOrNull()
        else -> null
    }

    private val dataUnits = setOf(
        "o", "octet", "octets", "b",
        "ko", "kb", "kio", "kilo",
        "mo", "mb", "mio", "mega",
        "go", "gb", "gio", "giga", "gega",
        "to", "tb", "tio", "tera",
    )

    /** Vrai si l'unité est une quantité de données (et pas des euros, des dates…). */
    fun isDataUnit(unit: String?): Boolean = (unit ?: "").trim().lowercase(Locale.ROOT) in dataUnits

    /**
     * Convertit une quantité en Go (1 Go = 1024 Mo, comme les opérateurs).
     * Gère "Go", "GB", "giga", "gega" (sic, SFR), "mega", "O" (octets, Bouygues)…
     */
    fun toGo(value: Double, unit: String?): Double {
        val u = (unit ?: "").trim().lowercase(Locale.ROOT)
        return when (u.firstOrNull()) {
            't' -> value * 1024
            'g' -> value
            'm' -> value / 1024
            'k' -> value / (1024.0 * 1024)
            else -> value / (1024.0 * 1024 * 1024) // octets
        }
    }

    /** Cherche une date de renouvellement / fin de période et la renvoie au format jj/mm. */
    fun findResetDate(root: Any?, preferredKeys: List<String> = emptyList()): String? {
        for (k in preferredKeys) formatDate(findKey(root, k))?.let { return it }
        var found: String? = null
        walk(root) { obj, _ ->
            if (found != null) return@walk
            for (k in obj.keys()) {
                val lk = k.lowercase(Locale.ROOT)
                if (lk.contains("date") &&
                    (lk.contains("renouvel") || lk.contains("fin") || lk.contains("prochain") || lk.contains("reinit"))
                ) {
                    formatDate(obj.opt(k))?.let { found = it; return@walk }
                }
            }
        }
        return found
    }

    /** Date (ISO "2026-12-02", "02/12/2026" ou horodatage) en ms, minuit heure de Paris. */
    fun parseDateMs(v: Any?): Long? {
        val tz = java.util.TimeZone.getTimeZone("Europe/Paris")
        fun ymd(y: Int, m: Int, d: Int): Long = java.util.Calendar.getInstance(tz).apply {
            clear(); set(y, m - 1, d, 0, 0, 0)
        }.timeInMillis
        return when (v) {
            is Number -> v.toLong().let { if (it in 1 until 10_000_000_000L) it * 1000 else it }.takeIf { it > 0 }
            is String -> {
                Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(v)?.let { m ->
                    val (y, mo, d) = m.destructured
                    return ymd(y.toInt(), mo.toInt(), d.toInt())
                }
                Regex("(\\d{2})/(\\d{2})/(\\d{4})").find(v)?.let { m ->
                    val (d, mo, y) = m.destructured
                    return ymd(y.toInt(), mo.toInt(), d.toInt())
                }
                v.toDoubleOrNull()?.let { parseDateMs(it.toLong()) }
            }
            else -> null
        }
    }

    /** Un mois avant [endMs] (périodes mensuelles des forfaits). */
    fun oneMonthBefore(endMs: Long): Long = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Paris")).apply {
        timeInMillis = endMs
        add(java.util.Calendar.MONTH, -1)
    }.timeInMillis

    /**
     * Période en cours, recalée si la date de renouvellement annoncée est déjà passée.
     * Le jour du renouvellement, les opérateurs remettent le compteur à zéro mais renvoient
     * parfois encore les dates de la période précédente : on avance alors d'un mois.
     * Renvoie (début, fin, recalée ?).
     */
    fun currentPeriod(start: Long?, end: Long?, now: Long): Triple<Long?, Long?, Boolean> {
        if (end == null) return Triple(start, null, false)
        var s: Long = start ?: oneMonthBefore(end)
        var e: Long = end
        var rolled = false
        var guard = 0
        while (e <= now && guard++ < 24) {
            s = e
            e = oneMonthAfter(e)
            rolled = true
        }
        return Triple(s, e, rolled)
    }

    fun oneMonthAfter(ms: Long): Long = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Paris")).apply {
        timeInMillis = ms
        add(java.util.Calendar.MONTH, 1)
    }.timeInMillis

    fun formatDate(v: Any?): String? {
        when (v) {
            is Number -> {
                val ms = v.toLong().let { if (it < 10_000_000_000L) it * 1000 else it }
                if (ms <= 0) return null
                return SimpleDateFormat("dd/MM", Locale.FRANCE)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("Europe/Paris") }
                    .format(Date(ms))
            }
            is String -> {
                Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(v)?.let { m ->
                    return "${m.groupValues[3]}/${m.groupValues[2]}"
                }
                Regex("(\\d{2})/(\\d{2})/(\\d{2,4})").find(v)?.let { m ->
                    return "${m.groupValues[1]}/${m.groupValues[2]}"
                }
                v.toLongOrNull()?.let { return formatDate(it) }
            }
        }
        return null
    }
}
