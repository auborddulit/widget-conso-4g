package fr.auborddulit.widgetconso

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Locale

/** Alertes : 80 % / 95 % du forfait, conso plus rapide que le mois, reconnexion nécessaire. */
object Alerts {
    private const val CH_CONSO = "conso"
    private const val CH_LOGIN = "connexion"

    /** Écart minimal (en points de %) entre conso et temps écoulé pour l'alerte de rythme. */
    const val PACE_MARGIN = 0.05

    enum class Kind { T80, T95, PACE, LOGIN }

    data class Alert(val key: String, val kind: Kind, val title: String, val text: String)

    data class Settings(val thresholds: Boolean, val pace: Boolean, val login: Boolean)

    private fun fmt(v: Double) =
        if (v >= 100) String.format(Locale.FRANCE, "%.0f", v) else String.format(Locale.FRANCE, "%.1f", v)

    /**
     * Logique pure (testée) : alertes à envoyer pour ce résultat, sans répéter celles déjà
     * envoyées ([sent]). Une alerte de seuil ou de rythme part au plus une fois par période.
     */
    fun evaluate(
        op: Operator, name: String, r: ConsoResult, sent: Set<String>, s: Settings,
        now: Long = System.currentTimeMillis(),
    ): List<Alert> {
        val out = mutableListOf<Alert>()
        if (r.needsLogin) {
            val key = "${op.key}_login"
            if (s.login && key !in sent) {
                out += Alert(key, Kind.LOGIN, "$name : reconnexion nécessaire", "Touchez pour vous reconnecter dans Conso 4G.")
            }
            return out
        }
        val used = r.usedGo ?: return out
        val total = r.totalGo?.takeIf { it > 0 } ?: return out
        val frac = used / total
        val period = r.periodEnd ?: 0L
        val left = (total - used).coerceAtLeast(0.0)
        val days = r.daysLeft(now)
        val renew = buildString {
            r.resetDate?.let { append(" · renouvellement le $it") }
            if (days != null) append(" (J-$days)")
        }

        if (s.thresholds) {
            val k95 = "${op.key}_t95_$period"
            val k80 = "${op.key}_t80_$period"
            if (frac >= 0.95 && k95 !in sent) {
                out += Alert(k95, Kind.T95, "$name : forfait presque épuisé",
                    "${fmt(used)} Go sur ${fmt(total)} Go utilisés, il reste ${fmt(left)} Go$renew.")
            } else if (frac >= 0.80 && frac < 0.95 && k80 !in sent && k95 !in sent) {
                out += Alert(k80, Kind.T80, "$name : 80 % du forfait utilisé",
                    "${fmt(used)} Go sur ${fmt(total)} Go, il reste ${fmt(left)} Go$renew.")
            }
        }

        val elapsed = r.elapsedFraction(now)
        if (s.pace && elapsed != null && elapsed in 0.05..0.98 && frac - elapsed >= PACE_MARGIN && frac < 0.95) {
            val key = "${op.key}_pace_$period"
            if (key !in sent) {
                val perDay = if (days != null && days > 0) ", soit ${fmt(left / days)} Go par jour jusqu'au renouvellement" else ""
                out += Alert(key, Kind.PACE, "$name : conso plus rapide que le mois",
                    "${(frac * 100).toInt()} % du forfait utilisé alors que ${(elapsed * 100).toInt()} % du mois est écoulé. " +
                        "Il reste ${fmt(left)} Go$perDay.")
            }
        }
        return out
    }

    /** Clés à garder après ce résultat (on oublie l'alerte de reconnexion une fois reconnecté). */
    fun cleanSent(op: Operator, r: ConsoResult, sent: Set<String>, now: Long = System.currentTimeMillis()): Set<String> =
        sent.filterNot { key ->
            (key == "${op.key}_login" && !r.needsLogin && r.error == null) ||
                // périodes terminées depuis plus de 60 jours
                (key.substringAfterLast('_').toLongOrNull()?.let { it in 1 until now - 60L * 86_400_000 } == true)
        }.toSet()

    /** Appelé après chaque actualisation. */
    fun process(ctx: Context, p: Prefs, op: Operator, r: ConsoResult) {
        val name = if (op == Operator.BYTEL) p.bytelName else p.redName
        var sent = cleanSent(op, r, p.alertsSent)
        val alerts = evaluate(op, name, r, sent, Settings(p.alertThresholds, p.alertPace, p.alertLogin))
        for (a in alerts) {
            post(ctx, op.ordinal * 10 + a.kind.ordinal, if (a.kind == Kind.LOGIN) CH_LOGIN else CH_CONSO, a.title, a.text)
            sent = sent + a.key
            if (a.kind == Kind.T95) sent = sent + a.key.replace("_t95_", "_t80_")
        }
        p.alertsSent = sent
    }

    fun canNotify(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_CONSO, "Alertes de conso", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Seuils de 80 % et 95 %, conso plus rapide que le mois"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_LOGIN, "Connexion aux opérateurs", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Quand un opérateur demande de se reconnecter"
            }
        )
    }

    @SuppressLint("MissingPermission") // vérifiée par canNotify()
    private fun post(ctx: Context, id: Int, channel: String, title: String, text: String) {
        if (!canNotify(ctx)) return
        ensureChannels(ctx)
        val open = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 10 + id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_conso)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
