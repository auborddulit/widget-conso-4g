package fr.auborddulit.widgetconso

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle

class ConsoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, WidgetRenderer.forWidget(context, manager, it, refreshing = false)) }
        RefreshWorker.schedule(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        // Redimensionnement (utile avant Android 12, qui gère seul les tailles)
        manager.updateAppWidget(id, WidgetRenderer.forWidget(context, manager, id, refreshing = false))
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

        fun hasWidgets(context: Context): Boolean = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, ConsoWidgetProvider::class.java)).isNotEmpty()

        private fun render(context: Context, refreshing: Boolean) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ConsoWidgetProvider::class.java))
            ids.forEach { mgr.updateAppWidget(it, WidgetRenderer.forWidget(context, mgr, it, refreshing)) }
        }
    }
}
