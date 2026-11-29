package fr.auborddulit.widgetconso

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ConsoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, buildViews(context, refreshing = false)) }
        RefreshWorker.schedule(context)
    }

    override fun onEnabled(context: Context) {
        RefreshWorker.schedule(context)
        RefreshWorker.refreshNow(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            render(context, refreshing = true)
            RefreshWorker.refreshNow(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "fr.auborddulit.widgetconso.REFRESH"

        fun updateAll(context: Context) = render(context, refreshing = false)

        private fun render(context: Context, refreshing: Boolean) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ConsoWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildViews(context, refreshing)
            ids.forEach { mgr.updateAppWidget(it, views) }
        }

        private fun fmt(v: Double): String =
            if (v >= 100) String.format(Locale.FRANCE, "%.0f", v) else String.format(Locale.FRANCE, "%.1f", v)

        private fun time(ms: Long) = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(ms))

        fun buildViews(context: Context, refreshing: Boolean): RemoteViews {
            val p = Prefs(context)
            val v = RemoteViews(context.packageName, R.layout.widget_conso)

            fun fill(op: Operator, valueId: Int, barId: Int, infoId: Int, quota: Double) {
                val r = p.loadResult(op)
                val used = r?.usedGo
                val total = r?.totalGo ?: quota
                if (used == null) {
                    v.setTextViewText(valueId, "— / ${fmt(total)} Go")
                    v.setProgressBar(barId, 1000, 0, false)
                } else {
                    v.setTextViewText(valueId, "${fmt(used)} / ${fmt(total)} Go")
                    val progress = if (total > 0) ((used / total) * 1000).toInt().coerceIn(0, 1000) else 0
                    v.setProgressBar(barId, 1000, progress, false)
                }
                val info = when {
                    r?.error != null -> "⚠ ${r?.error}"
                    r != null && r.updatedAt > 0 -> buildString {
                        r.resetDate?.let { append("Renouv. le $it · ") }
                        append("màj ${time(r.updatedAt)}")
                    }
                    else -> "Ouvrez l'app pour configurer"
                }
                v.setTextViewText(infoId, info)
                v.setTextColor(infoId, if (r?.error != null) 0xFFFFB4A9.toInt() else 0xB3FFFFFF.toInt())
            }

            fill(Operator.BYTEL, R.id.bytel_value, R.id.bytel_bar, R.id.bytel_info, p.bytelQuotaGo)
            fill(Operator.RED, R.id.red_value, R.id.red_bar, R.id.red_info, p.redQuotaGo)
            v.setTextViewText(R.id.status, if (refreshing) "Actualisation…" else "↻")

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val refresh = Intent(context, ConsoWidgetProvider::class.java).setAction(ACTION_REFRESH)
            v.setOnClickPendingIntent(R.id.bars, PendingIntent.getBroadcast(context, 0, refresh, flags))
            v.setOnClickPendingIntent(R.id.status, PendingIntent.getBroadcast(context, 1, refresh, flags))
            val open = Intent(context, MainActivity::class.java)
            v.setOnClickPendingIntent(R.id.title, PendingIntent.getActivity(context, 2, open, flags))
            return v
        }
    }
}
