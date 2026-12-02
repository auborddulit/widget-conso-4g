package fr.auborddulit.widgetconso

import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

/**
 * Bouygues Telecom : API non officielle utilisée par l'espace client web.
 *
 * Connexion : l'utilisateur se connecte une fois dans une WebView (vraie page Bouygues,
 * donc captcha / double authentification gérés). On récupère le jeton OAuth2 renvoyé
 * dans l'URL de redirection. Ensuite, les cookies de session de la WebView permettent
 * de redemander un jeton en arrière-plan sans ressaisir le mot de passe.
 */
object BytelClient {
    const val CLIENT_ID = "a360.bouyguestelecom.fr"
    const val REDIRECT_URI = "https://www.bouyguestelecom.fr/mon-compte/"
    const val OAUTH = "https://oauth2.bouyguestelecom.fr"
    const val API = "https://api.bouyguestelecom.fr"

    data class Tokens(val access: String, val sub: String?, val expiresAt: Long)

    private fun rnd() = (1..32).map { ('A'..'Z').random() }.joinToString("")

    fun authorizeUrl(): String = Uri.parse("$OAUTH/authorize").buildUpon()
        .appendQueryParameter("client_id", CLIENT_ID)
        .appendQueryParameter("response_type", "id_token token")
        .appendQueryParameter("redirect_uri", REDIRECT_URI)
        .appendQueryParameter("nonce", rnd())
        .appendQueryParameter("state", rnd())
        .build().toString()

    /** Lit access_token / id_token dans le fragment (#...) d'une URL de redirection. */
    fun parseTokensFromUrl(url: String): Tokens? {
        val frag = url.substringAfter('#', "")
        if (!frag.contains("access_token=")) return null
        val params = frag.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to Uri.decode(it.substring(i + 1))
        }.toMap()
        val access = params["access_token"] ?: return null
        val sub = params["id_token"]?.let { jwtClaim(it, "sub") } ?: jwtClaim(access, "sub")
        val expiresIn = params["expires_in"]?.toLongOrNull() ?: 3600L
        return Tokens(access, sub, System.currentTimeMillis() + expiresIn * 1000)
    }

    fun jwtClaim(jwt: String, claim: String): String? = try {
        val payload = jwt.split('.')[1]
        val json = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
        JSONObject(json).optString(claim).ifBlank { null }
    } catch (e: Exception) {
        null
    }

    fun saveTokens(p: Prefs, t: Tokens) {
        p.bytelAccessToken = t.access
        p.bytelTokenExpiry = t.expiresAt
        t.sub?.let { p.bytelSub = it }
    }

    fun logout(p: Prefs) {
        p.bytelAccessToken = null
        p.bytelTokenExpiry = 0
        p.bytelSub = ""
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    /** Redemande un jeton avec les cookies de session (sans interaction). */
    private fun silentRefresh(p: Prefs): Tokens? {
        val cm = try { CookieManager.getInstance() } catch (e: Exception) { return null }
        var url = authorizeUrl()
        repeat(12) {
            val cookie = cm.getCookie(url)
            val headers = mutableMapOf("Accept" to "text/html,application/xhtml+xml,*/*")
            if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
            val r = Http.get(url, headers, follow = false)
            r.header("Set-Cookie").forEach { cm.setCookie(url, it) }
            val loc = r.location
            if (loc == null) {
                p.log(Operator.BYTEL, "Renouvellement silencieux : arrêt sur HTTP ${r.code} ($url)")
                return null
            }
            val next = URL(URL(url), loc).toString()
            parseTokensFromUrl(next)?.let {
                cm.flush()
                return it
            }
            url = next
        }
        return null
    }

    private fun validToken(p: Prefs, forceRefresh: Boolean): String {
        val current = p.bytelAccessToken
        if (!forceRefresh && current != null && System.currentTimeMillis() < p.bytelTokenExpiry - 60_000) {
            return current
        }
        val t = silentRefresh(p)
            ?: throw NeedLoginException("Reconnexion Bouygues nécessaire")
        saveTokens(p, t)
        p.log(Operator.BYTEL, "Nouveau jeton obtenu en arrière-plan")
        return t.access
    }

    private fun apiGet(p: Prefs, url: String): HttpResp {
        var r = Http.get(url, mapOf("Authorization" to "Bearer ${validToken(p, false)}"))
        if (r.code == 401 || r.code == 403) {
            r = Http.get(url, mapOf("Authorization" to "Bearer ${validToken(p, true)}"))
        }
        p.log(Operator.BYTEL, "GET $url -> HTTP ${r.code} ${r.body.take(300)}")
        if (r.code == 401 || r.code == 403) throw NeedLoginException("Reconnexion Bouygues nécessaire")
        if (r.code >= 400) throw Exception("Erreur Bouygues HTTP ${r.code}")
        return r
    }

    private fun personId(p: Prefs): String {
        p.bytelSub.takeIf { it.isNotBlank() }?.let { return it }
        // Jeton récupéré sans id_token : on demande l'identité au serveur OAuth2
        val r = apiGet(p, "$OAUTH/userinfo")
        val sub = (J.parse(r.body) as? JSONObject)?.optString("sub")?.ifBlank { null }
            ?: throw Exception("Identifiant client Bouygues introuvable")
        p.bytelSub = sub
        return sub
    }

    private fun digits(s: String) = s.filter { it.isDigit() }.takeLast(9)

    fun fetch(p: Prefs): ConsoResult {
        if (p.bytelAccessToken == null && p.bytelSub.isBlank()) {
            throw NeedLoginException("Non connecté à Bouygues")
        }
        val id = personId(p)
        val contrats = J.parse(apiGet(p, "$API/personnes/$id/contrats-signes").body)
        val items = (contrats as? JSONObject)?.optJSONArray("items")
            ?: (contrats as? JSONArray)
            ?: throw Exception("Réponse contrats Bouygues inattendue")

        val wanted = digits(p.bytelLine)
        var href: String? = null
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val link = item.optJSONObject("_links")?.optJSONObject("suiviConsoMobile")?.optString("href")
            if (link.isNullOrBlank()) continue
            val num = digits(item.optString("numeroTel"))
            if (wanted.isEmpty() || num == wanted) {
                href = link
                break
            }
        }
        if (href == null) throw Exception("Aucune ligne mobile Bouygues trouvée" + if (wanted.isNotEmpty()) " pour ce numéro" else "")

        val url = URL(URL("$API/"), href).toString()
        val body = apiGet(p, url).body
        p.saveRaw(Operator.BYTEL, body)
        return parseConso(J.parse(body), p.bytelQuotaGo)
    }

    fun parseConso(root: Any?, quotaGo: Double, now: Long = System.currentTimeMillis()): ConsoResult {
        val compteurs = J.findKey(root, "compteursConsoDATA")
        val obj: JSONObject? = when (compteurs) {
            is JSONArray -> pickMainCounter(
                (0 until compteurs.length()).mapNotNull { compteurs.optJSONObject(it) }
                    .filter { it.has("quantiteConsommee") }
            )
            is JSONObject -> compteurs
            else -> null
        } ?: J.findObjectWithKey(root, "quantiteConsommee")

        if (obj == null) throw Exception("Conso data Bouygues introuvable (voir journal)")
        val unit = obj.optString("unite").ifBlank { obj.optString("unit") }
        val used = J.num(obj.opt("quantiteConsommee"))?.let { J.toGo(it, unit) }
            ?: throw Exception("Quantité consommée Bouygues illisible")
        val total = J.num(obj.opt("quantiteTotale"))?.takeIf { it > 0 }?.let { J.toGo(it, unit) } ?: quotaGo
        val end = J.parseDateMs(J.findKey(root, "dateReinitialisation"))
        val start = J.parseDateMs(J.findKey(root, "dateDebutConso"))
        val (periodStart, periodEnd, rolled) = J.currentPeriod(start, end, now)
        return ConsoResult(
            usedGo = used,
            totalGo = total,
            resetDate = if (rolled) J.formatDate(periodEnd) else J.findResetDate(root, listOf("dateReinitialisation")),
            updatedAt = now,
            periodStart = periodStart,
            periodEnd = periodEnd,
        )
    }

    /**
     * Plusieurs compteurs possibles (ex. compteur "ADDITIONNELLE" Europe/DOM à 0).
     * On garde le compteur PRINCIPALE, sinon celui de plus haute priorité (1), sinon le plus gros.
     */
    private fun pickMainCounter(list: List<JSONObject>): JSONObject? =
        list.firstOrNull { it.optString("type").equals("PRINCIPALE", true) }
            ?: list.filter { it.has("priorite") }.minByOrNull { it.optInt("priorite", 99) }
            ?: list.maxByOrNull { J.num(it.opt("quantiteTotale")) ?: 0.0 }
}
