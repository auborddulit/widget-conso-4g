package fr.auborddulit.widgetconso

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Construit les RemoteViews du widget selon l'apparence choisie. */
object WidgetRenderer {

    /** Hauteur (dp) à partir de laquelle on affiche la ligne d'info sous chaque barre. */
    private const val EXPANDED_MIN_HEIGHT_DP = 100f

    private data class Palette(
        val bg: Int,
        val text: Int,
        val textSecondary: Int,
        val error: Int,
        val bytel: Int,
        val red: Int,
        val track: Int,
    )

    private fun operatorPalette(night: Boolean) = if (night) Palette(
        bg = 0xFF1B222C.toInt(), text = 0xFFFFFFFF.toInt(), textSecondary = 0xB3FFFFFF.toInt(),
        error = 0xFFFFB4AB.toInt(), bytel = 0xFF33B8E6.toInt(), red = 0xFFFF5A6A.toInt(),
        track = 0x33FFFFFF,
    ) else Palette(
        bg = 0xFFF7F9FC.toInt(), text = 0xFF1A1C1E.toInt(), textSecondary = 0xFF5C6168.toInt(),
        error = 0xFFB3261E.toInt(), bytel = 0xFF0090C8.toInt(), red = 0xFFE2001A.toInt(),
        track = 0x26808890,
    )

    /** Couleurs du téléphone (Material You), Android 12+. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun dynamicPalette(ctx: Context, night: Boolean): Palette {
        fun c(id: Int) = ctx.getColor(id)
        return if (night) Palette(
            bg = c(android.R.color.system_neutral1_900),
            text = c(android.R.color.system_neutral1_50),
            textSecondary = c(android.R.color.system_neutral2_200),
            error = 0xFFFFB4AB.toInt(),
            bytel = c(android.R.color.system_accent1_200),
            red = c(android.R.color.system_accent3_200),
            track = c(android.R.color.system_accent1_800),
        ) else Palette(
            bg = c(android.R.color.system_neutral1_50),
            text = c(android.R.color.system_neutral1_900),
            textSecondary = c(android.R.color.system_neutral2_700),
            error = 0xFFB3261E.toInt(),
            bytel = c(android.R.color.system_accent1_600),
            red = c(android.R.color.system_accent3_600),
            track = c(android.R.color.system_accent1_100),
        )
    }

    private fun palette(ctx: Context, p: Prefs, night: Boolean): Palette = when {
        p.widgetColorMode == ColorMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicPalette(ctx, night)
        p.widgetColorMode == ColorMode.CUSTOM ->
            operatorPalette(night).copy(bytel = p.bytelColor, red = p.redColor)
        else -> operatorPalette(night)
    }

    /** Même couleur à 35 % : remplissage "temps écoulé" de la barre. */
    private fun soft(color: Int) = (color and 0x00FFFFFF) or 0x59000000

    fun isNight(ctx: Context) =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun fmt(v: Double): String =
        if (v >= 100) String.format(Locale.FRANCE, "%.0f", v) else String.format(Locale.FRANCE, "%.1f", v)

    private fun time(ms: Long) = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(ms))

    private fun isLoginError(e: String) = ConsoResult(error = e).needsLogin

    fun valueText(used: Double?, total: Double, format: NumberFormat): String {
        if (used == null) return "— Go"
        return when (format) {
            NumberFormat.USED -> "${fmt(used)}/${fmt(total)} Go"
            NumberFormat.REMAINING -> "${fmt((total - used).coerceAtLeast(0.0))} Go restants"
            NumberFormat.PERCENT ->
                if (total > 0) "${String.format(Locale.FRANCE, "%.0f", used / total * 100)} %" else "— %"
        }
    }

    private fun signed(v: Double, decimals: Boolean): String {
        val a = Math.abs(v)
        val n = if (decimals && a < 10) String.format(Locale.FRANCE, "%.1f", a) else String.format(Locale.FRANCE, "%.0f", a)
        return when {
            n.trim('0', ',').isEmpty() -> "0"
            v < 0 -> "−$n" // vrai signe moins
            else -> "+$n"
        }
    }

    /**
     * Deuxième nombre à droite. Renvoie le texte et s'il est négatif (affiché en rouge).
     * La marge suit le format choisi : en Go, ou en % du forfait si les chiffres sont en %.
     */
    fun secondText(
        r: ConsoResult?, total: Double, mode: SecondNumber, format: NumberFormat,
        now: Long = System.currentTimeMillis(),
    ): Pair<String, Boolean>? {
        if (r == null || r.usedGo == null || total <= 0) return null
        return when (mode) {
            SecondNumber.NONE -> null
            SecondNumber.MARGIN -> {
                val m = Forecast.endMarginGo(r, now) ?: return null
                if (format == NumberFormat.PERCENT) "${signed(m / total * 100, false)} %" to (m < 0)
                else signed(m, true) to (m < 0)
            }
            SecondNumber.PER_DAY -> Forecast.perDayGo(r, now)?.let { "${fmt(it)} Go/j" to false }
            SecondNumber.DAYS -> r.daysLeft(now)?.let { "J-$it" to false }
        }
    }

    /** Vue responsive : Android 12+ choisit lui-même la disposition selon la taille. */
    fun forWidget(ctx: Context, mgr: AppWidgetManager, id: Int, refreshing: Boolean): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return RemoteViews(
                mapOf(
                    SizeF(180f, 40f) to build(ctx, expanded = false, refreshing = refreshing),
                    SizeF(180f, EXPANDED_MIN_HEIGHT_DP) to build(ctx, expanded = true, refreshing = refreshing),
                )
            )
        }
        val minH = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        return build(ctx, expanded = minH >= EXPANDED_MIN_HEIGHT_DP, refreshing = refreshing)
    }

    fun build(ctx: Context, expanded: Boolean, refreshing: Boolean): RemoteViews {
        val p = Prefs(ctx)
        val v = RemoteViews(ctx.packageName, if (expanded) R.layout.widget_expanded else R.layout.widget_compact)
        val day = palette(ctx, p, night = false)
        val night = palette(ctx, p, night = true)
        val now = if (isNight(ctx)) night else day

        fun color(viewId: Int, method: String, pick: (Palette) -> Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) v.setColorInt(viewId, method, pick(day), pick(night))
            else v.setInt(viewId, method, pick(now))
        }

        /** Teinte d'une barre secondaire (repère, barre du temps), Android 12+. */
        fun tint(id: Int, method: String, pick: (Palette) -> Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            v.setColorStateList(id, method, ColorStateList.valueOf(pick(day)), ColorStateList.valueOf(pick(night)))
        }

        fun barColors(barId: Int, pick: (Palette) -> Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return // < Android 12 : couleurs du drawable
            v.setColorStateList(
                barId, "setProgressTintList",
                ColorStateList.valueOf(pick(day)), ColorStateList.valueOf(pick(night))
            )
            v.setColorStateList(
                barId, "setSecondaryProgressTintList",
                ColorStateList.valueOf(soft(pick(day))), ColorStateList.valueOf(soft(pick(night)))
            )
            v.setColorStateList(
                barId, "setProgressBackgroundTintList",
                ColorStateList.valueOf(day.track), ColorStateList.valueOf(night.track)
            )
        }

        // Fond : couleur + opacité
        color(R.id.bg, "setColorFilter") { it.bg }
        v.setInt(R.id.bg, "setImageAlpha", (p.widgetOpacity * 255 / 100).coerceIn(0, 255))

        val marker = p.timeMarker

        fun fill(
            op: Operator, name: String, nameId: Int, barId: Int, tickId: Int, timeId: Int,
            valueId: Int, extraId: Int, infoId: Int, quota: Double, accent: (Palette) -> Int,
        ) {
            val r = p.loadResult(op)
            val used = r?.usedGo
            val total = r?.totalGo ?: quota
            val err = r?.error

            val progress = if (used != null && total > 0) ((used / total) * 1000).toInt().coerceIn(0, 1000) else 0
            v.setProgressBar(barId, 1000, progress, false)
            // Temps écoulé depuis le début du forfait : repère, barre fine ou teinte claire
            val elapsed = r?.elapsedFraction()
            val elapsedLevel = ((elapsed ?: 0.0) * 1000).toInt().coerceIn(0, 1000)
            v.setInt(barId, "setSecondaryProgress", if (marker == TimeMarker.TINT) elapsedLevel else 0)
            val showTick = marker == TimeMarker.TICK && elapsed != null
            v.setViewVisibility(tickId, if (showTick) View.VISIBLE else View.INVISIBLE)
            v.setProgressBar(tickId, 1000, elapsedLevel.coerceAtLeast(1), false)
            tint(tickId, "setProgressTintList") { it.text }
            val showTime = marker == TimeMarker.BAR && elapsed != null
            v.setViewVisibility(timeId, if (showTime) View.VISIBLE else View.GONE)
            v.setProgressBar(timeId, 1000, elapsedLevel, false)
            tint(timeId, "setProgressTintList") { it.textSecondary }
            tint(timeId, "setProgressBackgroundTintList") { it.track }
            v.setTextViewText(nameId, name)
            val days = r?.daysLeft()

            var value = when {
                err != null && isLoginError(err) && used == null -> "À connecter"
                err != null && isLoginError(err) -> "À reconnecter"
                else -> valueText(used, total, p.widgetFormat)
            }
            if (refreshing) value = "⟳ $value"
            else if (err != null && !isLoginError(err)) value = "⚠ $value"
            v.setTextViewText(valueId, value)
            color(valueId, "setTextColor") { if (err != null) it.error else it.text }
            color(nameId, "setTextColor", accent)
            barColors(barId, accent)

            // Deuxième nombre : couleur d'accent, rouge seulement si la marge est négative
            val second = if (err != null && isLoginError(err)) null
            else secondText(r, total, p.secondNumber, p.widgetFormat)
            if (second == null) {
                v.setViewVisibility(extraId, View.GONE)
            } else {
                v.setViewVisibility(extraId, View.VISIBLE)
                v.setTextViewText(extraId, second.first)
                color(extraId, "setTextColor") { if (second.second) it.error else accent(it) }
            }

            v.setContentDescription(
                barId,
                "$name : " + (if (used != null) "${fmt(used)} gigaoctets utilisés sur ${fmt(total)}" else "pas de données") +
                    (if (days != null && elapsed != null) ", ${(elapsed * 100).toInt()} % du mois écoulé, renouvellement dans $days jours" else "") +
                    (r?.let { Forecast.endMarginGo(it) }?.let { m ->
                        if (m >= 0) ", il resterait environ ${fmt(m)} gigaoctets au renouvellement"
                        else ", dépassement estimé de ${fmt(-m)} gigaoctets"
                    } ?: "") +
                    (err?.let { ". $it" } ?: "")
            )

            if (expanded) {
                val info = when {
                    err != null -> err
                    r != null && r.updatedAt > 0 -> buildString {
                        r.resetDate?.let { append("Renouv. le $it") }
                        if (days != null) append(" (J-$days)")
                        if (r.resetDate != null || days != null) append(" · ")
                        append("màj ${time(r.updatedAt)}")
                    }
                    else -> "Ouvrez l'app pour configurer"
                }
                v.setTextViewText(infoId, info)
                color(infoId, "setTextColor") { if (err != null) it.error else it.textSecondary }
            }
        }

        fill(
            Operator.BYTEL, p.bytelName, R.id.bytel_name, R.id.bytel_bar, R.id.bytel_tick, R.id.bytel_time,
            R.id.bytel_value, R.id.bytel_extra, R.id.bytel_info, p.bytelQuotaGo,
        ) { it.bytel }
        fill(
            Operator.RED, p.redName, R.id.red_name, R.id.red_bar, R.id.red_tick, R.id.red_time,
            R.id.red_value, R.id.red_extra, R.id.red_info, p.redQuotaGo,
        ) { it.red }

        // Toucher le widget : actualiser. Toucher un nom d'opérateur : ouvrir l'app.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val refresh = Intent(ctx, ConsoWidgetProvider::class.java).setAction(ConsoWidgetProvider.ACTION_REFRESH)
        val refreshPi = PendingIntent.getBroadcast(ctx, 0, refresh, flags)
        v.setOnClickPendingIntent(R.id.content, refreshPi)
        val openPi = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), flags)
        v.setOnClickPendingIntent(R.id.bytel_name, openPi)
        v.setOnClickPendingIntent(R.id.red_name, openPi)
        return v
    }
}
