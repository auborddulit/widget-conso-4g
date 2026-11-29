package fr.auborddulit.widgetconso

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connexion Bouygues dans la vraie page de l'opérateur.
 * On capte le jeton soit dans l'URL de redirection, soit dans l'en-tête
 * "Authorization: Bearer" des appels faits par l'espace client.
 */
class BytelLoginActivity : AppCompatActivity() {
    private val done = AtomicBoolean(false)
    private lateinit var prefs: Prefs

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bytel_login)
        prefs = Prefs(this)

        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val progress = findViewById<LinearProgressIndicator>(R.id.progress)

        val web = findViewById<WebView>(R.id.web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Certains sites refusent les WebView : on se présente comme Chrome mobile
        web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "")

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                checkUrl(request.url.toString())

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
                checkUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                checkUrl(url)
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (host.endsWith("api.bouyguestelecom.fr")) {
                    val auth = request.requestHeaders.entries
                        .firstOrNull { it.key.equals("Authorization", true) }?.value
                    if (auth != null && auth.startsWith("Bearer ", true)) {
                        val token = auth.substring(7).trim()
                        val sub = BytelClient.jwtClaim(token, "sub")
                        finishWith(BytelClient.Tokens(token, sub, System.currentTimeMillis() + 50 * 60_000L))
                    }
                }
                return null
            }
        }
        prefs.log(Operator.BYTEL, "Ouverture de la page de connexion")
        web.loadUrl(BytelClient.authorizeUrl())
    }

    private fun checkUrl(url: String): Boolean {
        val t = BytelClient.parseTokensFromUrl(url) ?: return false
        finishWith(t)
        return true
    }

    private fun finishWith(t: BytelClient.Tokens) {
        if (!done.compareAndSet(false, true)) return
        BytelClient.saveTokens(prefs, t)
        prefs.log(Operator.BYTEL, "Connexion réussie (identifiant client ${if (t.sub != null) "trouvé" else "à récupérer"})")
        CookieManager.getInstance().flush()
        runOnUiThread {
            Toast.makeText(this, "Connecté à Bouygues", Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK)
            finish()
        }
    }
}
