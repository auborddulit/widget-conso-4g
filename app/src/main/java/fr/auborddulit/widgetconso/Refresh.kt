package fr.auborddulit.widgetconso

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object Refresher {
    private val lock = Any()

    /** Interroge les deux opérateurs puis met à jour le widget. Appel bloquant (réseau). */
    fun refreshAll(context: Context) = synchronized(lock) {
        val p = Prefs(context)
        refreshOne(context, p, Operator.BYTEL) { BytelClient.fetch(p) }
        refreshOne(context, p, Operator.RED) { RedClient.fetch(p) }
        ConsoWidgetProvider.updateAll(context)
    }

    private fun refreshOne(context: Context, p: Prefs, op: Operator, block: () -> ConsoResult) {
        val prev = p.loadResult(op) ?: ConsoResult()
        val r = try {
            block()
        } catch (e: NeedLoginException) {
            p.log(op, "Connexion requise : ${e.message}")
            prev.copy(error = e.message ?: "Reconnexion nécessaire")
        } catch (e: Exception) {
            p.log(op, "Erreur : ${e.javaClass.simpleName} ${e.message}")
            prev.copy(error = e.message ?: e.javaClass.simpleName)
        }
        p.saveResult(op, r)
        try {
            Alerts.process(context, p, op, r)
        } catch (e: Exception) {
            p.log(op, "Alerte non envoyée : ${e.message}")
        }
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Refresher.refreshAll(applicationContext)
        Result.success()
    }

    companion object {
        private const val PERIODIC = "conso_periodic"
        private const val NOW = "conso_now"

        private val netConstraint = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** Actualisation automatique, à la fréquence choisie dans l'apparence du widget. */
        fun schedule(context: Context) {
            val minutes = Prefs(context).refreshMinutes.toLong().coerceAtLeast(15)
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(netConstraint)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun refreshNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(netConstraint)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
