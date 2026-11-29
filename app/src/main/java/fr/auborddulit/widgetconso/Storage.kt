package fr.auborddulit.widgetconso

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Operator(val key: String, val label: String) {
    BYTEL("bytel", "Bouygues"),
    RED("red", "RED by SFR"),
}

enum class ColorMode { OPERATOR, DYNAMIC, CUSTOM }

enum class NumberFormat { USED, REMAINING, PERCENT }

/** Deuxième nombre à droite : marge estimée au renouvellement, Go par jour, jours restants. */
enum class SecondNumber { MARGIN, PER_DAY, DAYS, NONE }

/** Affichage du temps écoulé du forfait dans le widget. */
enum class TimeMarker { TICK, BAR, TINT, NONE }

/** Dernier état connu pour un opérateur. Les valeurs sont conservées en cas d'erreur. */
data class ConsoResult(
    val usedGo: Double? = null,
    val totalGo: Double? = null,
    val resetDate: String? = null,
    val updatedAt: Long = 0L,
    val error: String? = null,
    /** Début et fin (renouvellement) de la période en cours, en ms. */
    val periodStart: Long? = null,
    val periodEnd: Long? = null,
) {
    /** Part du mois déjà écoulée (0..1), ou null si la période est inconnue. */
    fun elapsedFraction(now: Long = System.currentTimeMillis()): Double? {
        val s = periodStart ?: return null
        val e = periodEnd ?: return null
        if (e <= s) return null
        return ((now - s).toDouble() / (e - s)).coerceIn(0.0, 1.0)
    }

    /** Jours restants avant le renouvellement. */
    fun daysLeft(now: Long = System.currentTimeMillis()): Int? {
        val e = periodEnd ?: return null
        return Math.ceil((e - now) / 86_400_000.0).toInt().coerceAtLeast(0)
    }

    fun toJson(): String = JSONObject().apply {
        usedGo?.let { put("used", it) }
        totalGo?.let { put("total", it) }
        resetDate?.let { put("reset", it) }
        put("updatedAt", updatedAt)
        error?.let { put("error", it) }
        periodStart?.let { put("start", it) }
        periodEnd?.let { put("end", it) }
    }.toString()

    companion object {
        fun fromJson(s: String?): ConsoResult? {
            if (s.isNullOrBlank()) return null
            return try {
                val o = JSONObject(s)
                ConsoResult(
                    usedGo = if (o.has("used")) o.getDouble("used") else null,
                    totalGo = if (o.has("total")) o.getDouble("total") else null,
                    resetDate = o.optString("reset").ifBlank { null },
                    updatedAt = o.optLong("updatedAt"),
                    error = o.optString("error").ifBlank { null },
                    periodStart = if (o.has("start")) o.getLong("start") else null,
                    periodEnd = if (o.has("end")) o.getLong("end") else null,
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

class NeedLoginException(msg: String) : Exception(msg)

private val LOGIN_ERROR = Regex("connexion|connecté|identifiant", RegexOption.IGNORE_CASE)

/** Vrai si l'erreur demande une (re)connexion de l'utilisateur. */
val ConsoResult.needsLogin: Boolean get() = error?.let { LOGIN_ERROR.containsMatchIn(it) } == true

/** Chiffrement AES-GCM avec une clé stockée dans l'Android Keystore (mot de passe, jetons). */
object SecureBox {
    private const val ALIAS = "widgetconso_secret_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return b64(c.iv) + ":" + b64(ct)
    }

    fun decrypt(s: String): String? = try {
        val parts = s.split(":")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(parts[0])))
        String(c.doFinal(unb64(parts[1])), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("conso", Context.MODE_PRIVATE)

    private fun getSecret(k: String): String? = sp.getString(k, null)?.let { SecureBox.decrypt(it) }
    private fun setSecret(k: String, v: String?) {
        sp.edit().apply {
            if (v.isNullOrEmpty()) remove(k) else putString(k, SecureBox.encrypt(v))
        }.apply()
    }

    private fun str(k: String, def: String = "") = sp.getString(k, def) ?: def
    private fun putStr(k: String, v: String) = sp.edit().putString(k, v).apply()

    // --- Bouygues ---
    var bytelQuotaGo: Double
        get() = sp.getFloat("bytel_quota", 150f).toDouble()
        set(v) = sp.edit().putFloat("bytel_quota", v.toFloat()).apply()
    var bytelLine: String
        get() = str("bytel_line")
        set(v) = putStr("bytel_line", v)
    var bytelSub: String
        get() = str("bytel_sub")
        set(v) = putStr("bytel_sub", v)
    var bytelAccessToken: String?
        get() = getSecret("bytel_token")
        set(v) = setSecret("bytel_token", v)
    var bytelTokenExpiry: Long
        get() = sp.getLong("bytel_token_exp", 0)
        set(v) = sp.edit().putLong("bytel_token_exp", v).apply()

    // --- RED by SFR ---
    var redQuotaGo: Double
        get() = sp.getFloat("red_quota", 130f).toDouble()
        set(v) = sp.edit().putFloat("red_quota", v.toFloat()).apply()
    var redLogin: String
        get() = str("red_login")
        set(v) = putStr("red_login", v)
    var redPassword: String?
        get() = getSecret("red_password")
        set(v) = setSecret("red_password", v)
    var redLine: String
        get() = str("red_line")
        set(v) = putStr("red_line", v)
    var redToken: String?
        get() = getSecret("red_token")
        set(v) = setSecret("red_token", v)
    var redTokenExpiry: Long
        get() = sp.getLong("red_token_exp", 0)
        set(v) = sp.edit().putLong("red_token_exp", v).apply()

    // --- Apparence du widget ---
    var widgetColorMode: ColorMode
        get() = runCatching { ColorMode.valueOf(str("w_colors", ColorMode.OPERATOR.name)) }.getOrDefault(ColorMode.OPERATOR)
        set(v) = putStr("w_colors", v.name)
    /** Opacité du fond, 0 à 100 %. */
    var widgetOpacity: Int
        get() = sp.getInt("w_opacity", 90)
        set(v) = sp.edit().putInt("w_opacity", v.coerceIn(0, 100)).apply()
    var widgetFormat: NumberFormat
        get() = runCatching { NumberFormat.valueOf(str("w_format", NumberFormat.USED.name)) }.getOrDefault(NumberFormat.USED)
        set(v) = putStr("w_format", v.name)
    var bytelName: String
        get() = str("w_name_bytel").ifBlank { "Bouygues" }
        set(v) = putStr("w_name_bytel", v.trim())
    var redName: String
        get() = str("w_name_red").ifBlank { "RED" }
        set(v) = putStr("w_name_red", v.trim())
    /** Couleurs imposées (mode Perso). */
    var bytelColor: Int
        get() = sp.getInt("w_color_bytel", 0xFF0090C8.toInt())
        set(v) = sp.edit().putInt("w_color_bytel", v).apply()
    var redColor: Int
        get() = sp.getInt("w_color_red", 0xFFE2001A.toInt())
        set(v) = sp.edit().putInt("w_color_red", v).apply()
    var secondNumber: SecondNumber
        get() = runCatching { SecondNumber.valueOf(str("w_second", SecondNumber.MARGIN.name)) }.getOrDefault(SecondNumber.MARGIN)
        set(v) = putStr("w_second", v.name)
    var timeMarker: TimeMarker
        get() = runCatching { TimeMarker.valueOf(str("w_time", TimeMarker.TICK.name)) }.getOrDefault(TimeMarker.TICK)
        set(v) = putStr("w_time", v.name)
    var refreshMinutes: Int
        get() = sp.getInt("refresh_min", 60)
        set(v) = sp.edit().putInt("refresh_min", v).apply()

    // --- Alertes ---
    var alertThresholds: Boolean
        get() = sp.getBoolean("alert_thresholds", true)
        set(v) = sp.edit().putBoolean("alert_thresholds", v).apply()
    var alertPace: Boolean
        get() = sp.getBoolean("alert_pace", true)
        set(v) = sp.edit().putBoolean("alert_pace", v).apply()
    var alertLogin: Boolean
        get() = sp.getBoolean("alert_login", true)
        set(v) = sp.edit().putBoolean("alert_login", v).apply()
    /** Permission de notification déjà demandée une fois au démarrage. */
    var notifAsked: Boolean
        get() = sp.getBoolean("notif_asked", false)
        set(v) = sp.edit().putBoolean("notif_asked", v).apply()
    var alertsSent: Set<String>
        get() = sp.getStringSet("alerts_sent", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("alerts_sent", v).apply()

    // --- Résultats ---
    fun loadResult(op: Operator): ConsoResult? = ConsoResult.fromJson(sp.getString("result_${op.key}", null))
    fun saveResult(op: Operator, r: ConsoResult) = sp.edit().putString("result_${op.key}", r.toJson()).apply()

    // --- Journal de diagnostic ---
    fun log(op: Operator, msg: String) {
        val time = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(Date())
        val arr = try { JSONArray(str("debug_log", "[]")) } catch (e: Exception) { JSONArray() }
        arr.put("[$time] ${op.label} : ${Redact.clean(msg).take(1500)}")
        val trimmed = JSONArray()
        val start = maxOf(0, arr.length() - 40)
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        putStr("debug_log", trimmed.toString())
    }

    fun saveRaw(op: Operator, body: String) = putStr("raw_${op.key}", Redact.clean(body).take(30000))

    fun debugReport(): String {
        val sb = StringBuilder()
        val arr = try { JSONArray(str("debug_log", "[]")) } catch (e: Exception) { JSONArray() }
        sb.append("=== Journal ===\n")
        for (i in 0 until arr.length()) sb.append(arr.getString(i)).append('\n')
        for (op in Operator.entries) {
            sb.append("\n=== Dernière réponse conso ${op.label} ===\n")
            sb.append(str("raw_${op.key}", "(aucune)")).append('\n')
        }
        return sb.toString()
    }

    fun clearDebug() {
        sp.edit().remove("debug_log").remove("raw_bytel").remove("raw_red").apply()
    }
}

/** Masque les jetons et mots de passe avant d'écrire dans le journal. */
object Redact {
    private val patterns = listOf(
        Regex("(access_token|id_token|token|code)=([^&#\\s\"]+)", RegexOption.IGNORE_CASE) to "$1=***",
        Regex("(Bearer\\s+)[A-Za-z0-9._\\-]+", RegexOption.IGNORE_CASE) to "$1***",
        Regex("(\"token\"\\s*:\\s*\")[^\"]+(\")", RegexOption.IGNORE_CASE) to "$1***$2",
    )

    fun clean(s: String): String = patterns.fold(s) { acc, (re, rep) -> re.replace(acc, rep) }
}
