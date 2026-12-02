package fr.auborddulit.widgetconso

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * RED by SFR : API non officielle utilisée par l'application "RED & Moi".
 * Basée sur le projet open source sfrmobile-api (github.com/maelgangloff/sfrmobile-api).
 */
object RedClient {
    private const val TOKEN_URL = "https://www.sfr.fr/cas/services/rest/3.2/createToken.json"
    private const val CONSO_URL = "https://selfcare-webservices.sfr.fr/infoconso-mobile-mid/rest/smartphones/4.0/conso/"
    private const val APP_SECRET = "REDETMoiAndroidV1:android2019"
    private const val TOKEN_DURATION_S = 86_400L

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /** Numéro au format 06XXXXXXXX. */
    fun normalizeLine(s: String): String {
        val d = s.filter { it.isDigit() }
        return when {
            d.startsWith("33") && d.length == 11 -> "0" + d.substring(2)
            d.length == 9 -> "0$d"
            else -> d
        }
    }

    private fun login(p: Prefs): String {
        val user = p.redLogin.trim()
        val pass = p.redPassword
        if (user.isEmpty() || pass.isNullOrEmpty()) throw NeedLoginException("Identifiants RED à saisir")
        val r = Http.get(
            "$TOKEN_URL?duration=$TOKEN_DURATION_S",
            mapOf(
                "Authorization" to "Basic ${b64("$user:$pass")}",
                "secret" to "Basic ${b64(APP_SECRET)}",
            )
        )
        p.log(Operator.RED, "Connexion -> HTTP ${r.code} ${r.body.take(300)}")
        val json = J.parse(r.body) as? JSONObject
        val ct = json?.optJSONObject("createToken") ?: json
        val token = ct?.optString("token")?.ifBlank { null }
        if (token == null) {
            val msg = ct?.optString("message")?.ifBlank { null }
                ?: ct?.optString("code")?.ifBlank { null }
                ?: "HTTP ${r.code}"
            if (r.code == 401 || r.code == 403 || r.code == 200) {
                throw NeedLoginException("Connexion RED refusée : $msg")
            }
            throw Exception("Connexion RED impossible : $msg")
        }
        p.redToken = token
        p.redTokenExpiry = System.currentTimeMillis() + (TOKEN_DURATION_S - 600) * 1000
        return token
    }

    private fun token(p: Prefs, force: Boolean): String {
        val t = p.redToken
        if (!force && t != null && System.currentTimeMillis() < p.redTokenExpiry) return t
        return login(p)
    }

    fun fetch(p: Prefs): ConsoResult {
        val line = normalizeLine(p.redLine)
        if (line.length != 10) throw Exception("Numéro de ligne RED à saisir")
        val url = CONSO_URL + URLEncoder.encode(line, "UTF-8")

        var r = Http.get(url, mapOf("casauthenticationtoken" to token(p, false)))
        if (r.code == 401 || r.code == 403) {
            r = Http.get(url, mapOf("casauthenticationtoken" to token(p, true)))
        }
        p.log(Operator.RED, "GET conso -> HTTP ${r.code} ${r.body.take(300)}")
        if (r.code >= 400) throw Exception("Erreur RED HTTP ${r.code}")
        p.saveRaw(Operator.RED, r.body)

        val root = J.parse(r.body) as? JSONObject ?: throw Exception("Réponse RED illisible")
        val rep = root.optJSONObject("reponse") ?: root
        return parseConso(rep, p.redQuotaGo)
    }


    private val dataRe = Regex("data|internet", RegexOption.IGNORE_CASE)
    private val roamingRe = Regex("europe|etranger|étranger|international|roaming|monde", RegexOption.IGNORE_CASE)

    /** Quantité de données en Go, ou null si l'unité n'est pas une unité de données. */
    private fun valGo(o: JSONObject?): Double? {
        if (o == null) return null
        val unit = o.optString("unite")
        if (!J.isDataUnit(unit)) return null
        val q = J.num(o.opt("quantite")) ?: J.num(o.opt("valeur")) ?: return null
        return J.toGo(q, unit)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** Tous les "items" d'une zone, sous-zones comprises. */
    private fun itemsOf(zone: JSONObject): List<JSONObject> =
        zone.optJSONArray("items").objects() + zone.optJSONArray("sousZones").objects().flatMap { itemsOf(it) }

    private fun isDataItem(item: JSONObject): Boolean {
        val label = item.optString("code") + " " + item.optString("titre")
        if (dataRe.containsMatchIn(label)) return true
        return item.optJSONArray("encours").objects().any {
            it.optJSONObject("jauge")?.optString("categorie").equals("DATA", true)
        }
    }

    /**
     * Lit un item "Internet mobile" : conso et plafond viennent du texte
     * "<conso> / <plafond> utilisé(s)". La jauge ne donne que le plafond (max)
     * et le pourcentage consommé (seuil) ; son "min" vaut toujours 0.
     */
    private fun itemUsage(item: JSONObject): Pair<Double?, Double?> {
        var used: Double? = null
        var total: Double? = null
        var pct: Double? = null
        for (e in item.optJSONArray("encours").objects()) {
            for (v in e.optJSONObject("texte")?.optJSONArray("valeurs").objects()) {
                val nom = v.optString("nom").lowercase(Locale.ROOT)
                when {
                    nom.contains("conso") -> valGo(v)?.let { used = it }
                    nom.contains("plafond") -> valGo(v)?.let { total = it }
                }
            }
            e.optJSONObject("jauge")?.let { j ->
                if (total == null) total = valGo(j.optJSONObject("max"))
                pct = J.num(j.opt("seuil"))
            }
        }
        val t = total
        val p = pct
        if (used == null && t != null && p != null) used = t * p / 100
        if (used == null) used = valGo(item.optJSONObject("conso"))
        return used to total
    }

    /**
     * Additionne toutes les enveloppes Internet "En France" (forfait + bonus éventuels),
     * en ignorant la rubrique "Depuis l'international" qui répète les mêmes compteurs.
     */
    fun parseConso(rep: JSONObject, quotaGo: Double, now: Long = System.currentTimeMillis()): ConsoResult {
        val zones = rep.optJSONArray("zones").objects()
        val france = zones.filter {
            it.optString("code").equals("EN_FRANCE", true) ||
                (it.optString("titre").contains("France", true) && !roamingRe.containsMatchIn(it.optString("titre")))
        }.ifEmpty {
            zones.filter { z -> !roamingRe.containsMatchIn(z.optString("code") + " " + z.optString("titre")) }
        }

        var used = 0.0
        var total = 0.0
        var found = false
        for (item in france.flatMap { itemsOf(it) }.filter { isDataItem(it) }) {
            if (item.optBoolean("illimite")) continue
            val (u, t) = itemUsage(item)
            if (u == null && t == null) continue
            u?.let { used += it; found = true }
            t?.let { total += it }
        }
        if (!found) throw Exception("Conso data RED introuvable (voir journal)")

        val (label, endMs) = resetInfo(rep, now)
        val (periodStart, periodEnd, rolled) = J.currentPeriod(null, endMs, now)
        return ConsoResult(
            usedGo = used,
            totalGo = if (total > 0) total else quotaGo,
            resetDate = if (rolled) J.formatDate(periodEnd) else label,
            updatedAt = now,
            periodStart = periodStart,
            periodEnd = periodEnd,
        )
    }

    /**
     * "Votre forfait sera remis à zéro le 27/12" : libellé jj/mm + horodatage (ms).
     * dateFinPeriode est souvent périmée, elle ne sert qu'en dernier recours.
     */
    private fun resetInfo(rep: JSONObject, now: Long): Pair<String?, Long?> {
        for (r in rep.optJSONArray("reinitialisationForfait").objects()) {
            for (v in r.optJSONObject("texte")?.optJSONArray("valeurs").objects()) {
                if (!v.optString("nom").contains("raz", true)) continue
                val ms = J.parseDateMs(v.opt("compteur")) ?: J.parseDateMs(J.num(v.opt("quantite"))?.toLong())
                val label = Regex("\\d{2}/\\d{2}").find(v.optString("libelle"))?.value
                    ?: J.formatDate(ms)
                if (label != null || ms != null) return label to ms
            }
        }
        val end = J.parseDateMs(rep.opt("dateFinPeriode"))?.takeIf { it > now - 86_400_000L }
        return J.findResetDate(rep, listOf("dateFinPeriode")) to end
    }
}
