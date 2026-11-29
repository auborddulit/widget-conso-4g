package fr.auborddulit.widgetconso

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var p: Prefs

    private lateinit var bytelStatus: TextView
    private lateinit var bytelQuota: EditText
    private lateinit var bytelLine: EditText
    private lateinit var redStatus: TextView
    private lateinit var redLogin: EditText
    private lateinit var redPassword: EditText
    private lateinit var redLine: EditText
    private lateinit var redQuota: EditText
    private lateinit var debugText: TextView
    private lateinit var refreshBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        p = Prefs(this)

        bytelStatus = findViewById(R.id.bytel_status)
        bytelQuota = findViewById(R.id.bytel_quota)
        bytelLine = findViewById(R.id.bytel_line)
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
        if (p.redPassword != null) redPassword.hint = "Mot de passe (enregistré)"

        findViewById<Button>(R.id.btn_bytel_login).setOnClickListener {
            save()
            startActivityForResult(Intent(this, BytelLoginActivity::class.java), REQ_BYTEL)
        }
        findViewById<Button>(R.id.btn_bytel_logout).setOnClickListener {
            BytelClient.logout(p)
            p.saveResult(Operator.BYTEL, ConsoResult())
            ConsoWidgetProvider.updateAll(this)
            renderStatus()
            toast("Déconnecté de Bouygues")
        }
        refreshBtn.setOnClickListener { save(); refresh() }
        findViewById<Button>(R.id.btn_copy_debug).setOnClickListener {
            val cb = getSystemService(ClipboardManager::class.java)
            cb.setPrimaryClip(ClipData.newPlainText("Diagnostic Widget Conso", p.debugReport()))
            toast("Diagnostic copié")
        }
        findViewById<Button>(R.id.btn_share_debug).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Diagnostic Widget Conso")
                .putExtra(Intent.EXTRA_TEXT, p.debugReport())
            startActivity(Intent.createChooser(send, "Partager le diagnostic"))
        }
        findViewById<Button>(R.id.btn_clear_debug).setOnClickListener {
            p.clearDebug(); renderStatus()
        }
        findViewById<View>(R.id.debug_toggle).setOnClickListener {
            debugText.visibility = if (debugText.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            renderStatus()
        }

        RefreshWorker.schedule(this)
        renderStatus()
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_BYTEL && resultCode == RESULT_OK) refresh()
    }

    private fun fmtQuota(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

    private fun parseQuota(e: EditText, def: Double) =
        e.text.toString().replace(",", ".").trim().toDoubleOrNull()?.takeIf { it > 0 } ?: def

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
            redPassword.hint = "Mot de passe (enregistré)"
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
            r.resetDate?.let { sb.append("\nRenouvellement le $it") }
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
        bytelStatus.text = (if (connected) "Connecté\n" else "Non connecté\n") + describe(Operator.BYTEL)
        redStatus.text = describe(Operator.RED)
        if (debugText.visibility == View.VISIBLE) debugText.text = p.debugReport()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_BYTEL = 42
    }
}
