package fr.auborddulit.widgetconso

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var p: Prefs

    private lateinit var preview: FrameLayout
    private lateinit var bytelStatus: TextView
    private lateinit var bytelQuota: TextInputEditText
    private lateinit var bytelLine: TextInputEditText
    private lateinit var bytelLogin: MaterialButton
    private lateinit var redStatus: TextView
    private lateinit var redLogin: TextInputEditText
    private lateinit var redPassword: TextInputEditText
    private lateinit var redLine: TextInputEditText
    private lateinit var redQuota: TextInputEditText
    private lateinit var debugText: TextView
    private lateinit var refreshBtn: MaterialButton

    private lateinit var alertsStatus: TextView

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        renderAlertsStatus()
    }

    private val bytelLoginLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        p = Prefs(this)

        findViewById<NestedScrollView>(R.id.scroll).padForSystemBars()
        preview = findViewById(R.id.widget_preview)
        bytelStatus = findViewById(R.id.bytel_status)
        bytelQuota = findViewById(R.id.bytel_quota)
        bytelLine = findViewById(R.id.bytel_line)
        bytelLogin = findViewById(R.id.btn_bytel_login)
        redStatus = findViewById(R.id.red_status)
        redLogin = findViewById(R.id.red_login)
        redPassword = findViewById(R.id.red_password)
        redLine = findViewById(R.id.red_line)
        redQuota = findViewById(R.id.red_quota)
        debugText = findViewById(R.id.debug_text)
        refreshBtn = findViewById(R.id.btn_refresh)

        bytelQuota.setText(fmtQuota(p.bytelQuotaGo))
        bytelLine.setText(p.bytelLine)
        redLogin.setText(p.redLogin)
        redLine.setText(p.redLine)
        redQuota.setText(fmtQuota(p.redQuotaGo))
        updatePasswordHint()

        findViewById<MaterialButton>(R.id.btn_appearance).setOnClickListener {
            startActivity(Intent(this, WidgetConfigActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.btn_pin).setOnClickListener { pinWidget() }

        bytelLogin.setOnClickListener {
            save()
            bytelLoginLauncher.launch(Intent(this, BytelLoginActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.btn_bytel_logout).setOnClickListener {
            BytelClient.logout(p)
            p.saveResult(Operator.BYTEL, ConsoResult())
            ConsoWidgetProvider.updateAll(this)
            renderStatus()
            toast("Déconnecté de Bouygues")
        }
        refreshBtn.setOnClickListener { save(); refresh() }

        findViewById<MaterialButton>(R.id.btn_copy_debug).setOnClickListener {
            val cb = getSystemService(ClipboardManager::class.java)
            cb.setPrimaryClip(ClipData.newPlainText("Diagnostic Conso 4G", p.debugReport()))
            toast("Diagnostic copié")
        }
        findViewById<MaterialButton>(R.id.btn_share_debug).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Diagnostic Conso 4G")
                .putExtra(Intent.EXTRA_TEXT, p.debugReport())
            startActivity(Intent.createChooser(send, "Partager le diagnostic"))
        }
        findViewById<MaterialButton>(R.id.btn_clear_debug).setOnClickListener {
            p.clearDebug(); renderStatus()
        }
        val toggle = findViewById<TextView>(R.id.debug_toggle)
        toggle.setOnClickListener {
            val show = debugText.visibility != View.VISIBLE
            debugText.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) "Diagnostic  ▴" else "Diagnostic  ▾"
            renderStatus()
        }

        // Alertes
        alertsStatus = findViewById(R.id.alerts_status)
        alertsStatus.setOnClickListener {
            if (!Alerts.canNotify(this)) openNotificationSettings()
        }
        bindAlert(R.id.alert_thresholds, p.alertThresholds) { p.alertThresholds = it }
        bindAlert(R.id.alert_pace, p.alertPace) { p.alertPace = it }
        bindAlert(R.id.alert_login, p.alertLogin) { p.alertLogin = it }
        if (!p.notifAsked && anyAlertOn()) {
            p.notifAsked = true
            askNotifications()
        }

        RefreshWorker.schedule(this)
    }

    private fun anyAlertOn() = p.alertThresholds || p.alertPace || p.alertLogin

    private fun bindAlert(id: Int, initial: Boolean, save: (Boolean) -> Unit) {
        val sw = findViewById<MaterialSwitch>(id)
        sw.isChecked = initial
        sw.setOnCheckedChangeListener { _, on ->
            save(on)
            if (on) askNotifications()
            renderAlertsStatus()
        }
    }

    /** Android 13+ : permission demandée au moment où l'on active une alerte. */
    private fun askNotifications() {
        if (Alerts.canNotify(this)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }

    private fun renderAlertsStatus() {
        alertsStatus.text = when {
            !anyAlertOn() -> "Aucune alerte activée."
            Alerts.canNotify(this) -> "Une notification au plus par alerte et par mois."
            else -> "Notifications désactivées pour Conso 4G : touchez ici pour les autoriser."
        }
    }

    override fun onResume() {
        super.onResume()
        renderStatus()
        renderAlertsStatus()
        // Bouton "Ajouter à l'accueil" seulement si le lanceur le permet et qu'aucun widget n'est posé
        val mgr = getSystemService(AppWidgetManager::class.java)
        findViewById<MaterialButton>(R.id.btn_pin).visibility =
            if (mgr?.isRequestPinAppWidgetSupported == true && !ConsoWidgetProvider.hasWidgets(this)) View.VISIBLE
            else View.GONE
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    /** Ajout du widget en un geste (Android 8+), recommandé par Android. */
    private fun pinWidget() {
        val mgr = getSystemService(AppWidgetManager::class.java) ?: return
        val ok = mgr.requestPinAppWidget(ComponentName(this, ConsoWidgetProvider::class.java), null, null)
        if (!ok) toast("Votre écran d'accueil ne permet pas l'ajout direct : appui long → Widgets")
    }

    private fun fmtQuota(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

    private fun parseQuota(e: TextInputEditText, def: Double) =
        e.text.toString().replace(",", ".").trim().toDoubleOrNull()?.takeIf { it > 0 } ?: def

    private fun updatePasswordHint() {
        (redPassword.parent?.parent as? com.google.android.material.textfield.TextInputLayout)?.hint =
            if (p.redPassword != null) "Mot de passe (enregistré)" else "Mot de passe"
    }

    private fun save() {
        p.bytelQuotaGo = parseQuota(bytelQuota, 150.0)
        p.bytelLine = bytelLine.text.toString().trim()
        p.redQuotaGo = parseQuota(redQuota, 130.0)
        val newLogin = redLogin.text.toString().trim()
        val newPass = redPassword.text.toString()
        if (newLogin != p.redLogin || newPass.isNotEmpty()) {
            p.redToken = null // identifiants modifiés : nouveau jeton
        }
        p.redLogin = newLogin
        if (newPass.isNotEmpty()) {
            p.redPassword = newPass
            redPassword.setText("")
            updatePasswordHint()
        }
        p.redLine = redLine.text.toString().trim()
        ConsoWidgetProvider.updateAll(this)
    }

    private fun refresh() {
        refreshBtn.isEnabled = false
        refreshBtn.text = "Actualisation…"
        thread {
            Refresher.refreshAll(applicationContext)
            runOnUiThread {
                refreshBtn.isEnabled = true
                refreshBtn.text = "Enregistrer et actualiser"
                renderStatus()
            }
        }
    }

    private fun describe(op: Operator): String {
        val r = p.loadResult(op) ?: return "Pas encore de données"
        val sb = StringBuilder()
        if (r.usedGo != null) {
            sb.append(String.format(Locale.FRANCE, "%.2f Go utilisés sur %.0f Go", r.usedGo, r.totalGo ?: 0.0))
            r.resetDate?.let { sb.append(" · renouvellement le $it") }
            Forecast.endMarginGo(r)?.let { m ->
                sb.append(
                    if (m >= 0) String.format(Locale.FRANCE, "\nÀ ce rythme, il resterait environ %.0f Go au renouvellement", m)
                    else String.format(Locale.FRANCE, "\nÀ ce rythme, dépassement estimé de %.0f Go", -m)
                )
            }
            if (r.updatedAt > 0) {
                sb.append("\nMis à jour le ")
                    .append(SimpleDateFormat("dd/MM à HH:mm", Locale.FRANCE).format(Date(r.updatedAt)))
            }
        } else {
            sb.append("Pas encore de données")
        }
        r.error?.let { sb.append("\n⚠ ").append(it) }
        return sb.toString()
    }

    private fun renderStatus() {
        val connected = p.bytelAccessToken != null || p.bytelSub.isNotBlank()
        bytelStatus.text = (if (connected) "Connecté · " else "Non connecté · ") + describe(Operator.BYTEL)
        bytelLogin.text = if (connected) "Se reconnecter" else "Se connecter"
        redStatus.text = describe(Operator.RED)
        if (debugText.visibility == View.VISIBLE) debugText.text = p.debugReport()
        WidgetPreview.render(this, preview)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
