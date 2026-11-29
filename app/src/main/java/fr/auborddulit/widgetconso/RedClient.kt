package fr.auborddulit.widgetconso

import android.util.Base64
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

    private val dataRe = Regex("data|internet|go\\b", RegexOption.IGNORE_CASE)
    private val roamingRe = Regex("europe|etranger|étranger|international|roaming|monde",RegexOption.IGNORE_CASE)

    private fun consoGo(o: JSONObject?): Double? {
        if (o == null) return null
        val q = J.num(o.opt("quantite")) ?: J.num(o.opt("valeur")) ?: return null
        return J.toGo(q, o.optString("unite"))
    }

    fun parseConso(rep: JSONObject, quotaGo: Double): ConsoResult {
        data class Cand(val used: Double?, val total: Double?, val roaming: Boolean)

        val cands = mutableListOf<Cand>()
        J.walk(rep) { obj, ctx ->
            val jauge = obj.optJSONObject("jauge") ?: return@walk
            val ctxText = ctx.joinToString(" ").lowercase(Locale.ROOT)
            if (!dataRe.containsMatchIn(ctxText)) return@walk
            val min = consoGo(jauge.optJSONObject("min"))
            val max = consoGo(jauge.optJSONObject("max"))
            cands += Cand(min, max, roamingRe.containsMatchIn(ctxText))
        }
        // Repli : un compteur "conso" dans une rubrique Internet, sans jauge
        if (cands.isEmpty()) {
            J.walk(rep) { obj, ctx ->
                val c = obj.optJSONObject("conso") ?: return@walk
                val ctxText = ctx.joinToString(" ").lowercase(Locale.ROOT)
                if (!dataRe.containsMatchIn(ctxText)) return@walk
                cands += Cand(consoGo(c), null, roamingRe.containsMatchIn(ctxText))
            }
        }
        val best = cands.firstOrNull { !it.roaming && it.used != null }
            ?: cands.firstOrNull { it.used != null }
            ?: throw Exception("Conso data RED introuvable (voir journal)")

        var used = best.used!!
        var total = best.total?.takeIf { it > 0 } ?: quotaGo
        if (used > total && best.total != null) {
            // Jauge dans l'autre sens
            val tmp = used; used = total; total = tmp
        }
        return ConsoResult(
            usedGo = used,
            totalGo = total,
            resetDate = J.findResetDate(rep, listOf("dateFinPeriode")),
            updatedAt = System.currentTimeMillis(),
        )
    }
}
