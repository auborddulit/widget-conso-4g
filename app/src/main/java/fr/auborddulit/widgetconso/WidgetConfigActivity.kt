package fr.auborddulit.widgetconso

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider

/**
 * Apparence du widget. S'ouvre depuis l'app, à l'ajout du widget (Android < 12)
 * ou par appui long sur le widget (Android 12+). Les changements s'appliquent tout de suite.
 */
class WidgetConfigActivity : AppCompatActivity() {
    private lateinit var p: Prefs
    private lateinit var preview: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_widget_config)
        p = Prefs(this)

        // Lancé par le lanceur pour un widget : on valide d'emblée (réglages par défaut si on quitte)
        val widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        }

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        findViewById<NestedScrollView>(R.id.scroll).padForSystemBars()
        findViewById<MaterialButton>(R.id.btn_done).setOnClickListener { finish() }
        preview = findViewById(R.id.widget_preview)

        // Couleurs
        val colors = findViewById<MaterialButtonToggleGroup>(R.id.color_group)
        val dynamicOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        findViewById<MaterialButton>(R.id.color_dynamic).isEnabled = dynamicOk
        if (!dynamicOk) {
            findViewById<TextView>(R.id.color_hint).text =
                "Les couleurs du téléphone (Material You) demandent Android 12 ou plus."
        }
        colors.check(
            if (p.widgetColorMode == ColorMode.DYNAMIC && dynamicOk) R.id.color_dynamic else R.id.color_operator
        )
        colors.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.widgetColorMode = if (id == R.id.color_dynamic) ColorMode.DYNAMIC else ColorMode.OPERATOR
            applyChanges()
        }

        // Transparence
        val label = findViewById<TextView>(R.id.opacity_label)
        val slider = findViewById<Slider>(R.id.opacity_slider)
        slider.value = (p.widgetOpacity / 5 * 5).toFloat()
        slider.setLabelFormatter { "${it.toInt()} %" }
        label.text = "Opacité : ${p.widgetOpacity} %"
        slider.addOnChangeListener { _, value, _ ->
            p.widgetOpacity = value.toInt()
            label.text = "Opacité : ${value.toInt()} %"
            applyChanges()
        }

        // Format des chiffres
        val format = findViewById<MaterialButtonToggleGroup>(R.id.format_group)
        format.check(
            when (p.widgetFormat) {
                NumberFormat.USED -> R.id.fmt_used
                NumberFormat.REMAINING -> R.id.fmt_remaining
                NumberFormat.PERCENT -> R.id.fmt_percent
            }
        )
        format.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.widgetFormat = when (id) {
                R.id.fmt_remaining -> NumberFormat.REMAINING
                R.id.fmt_percent -> NumberFormat.PERCENT
                else -> NumberFormat.USED
            }
            applyChanges()
        }

        // Fréquence d'actualisation
        val freqs = mapOf(R.id.r30 to 30, R.id.r60 to 60, R.id.r180 to 180, R.id.r360 to 360)
        val refresh = findViewById<MaterialButtonToggleGroup>(R.id.refresh_group)
        refresh.check(freqs.entries.firstOrNull { it.value == p.refreshMinutes }?.key ?: R.id.r60)
        refresh.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.refreshMinutes = freqs[id] ?: 60
            RefreshWorker.schedule(this)
        }

        renderPreview()
    }

    private fun applyChanges() {
        ConsoWidgetProvider.updateAll(this)
        renderPreview()
    }

    private fun renderPreview() = WidgetPreview.render(this, preview)
}

/** Affiche le vrai widget (mêmes RemoteViews) dans un écran de l'app. */
object WidgetPreview {
    fun render(activity: AppCompatActivity, container: FrameLayout) {
        try {
            val rv = WidgetRenderer.build(activity, expanded = false, refreshing = false)
            val view = rv.apply(activity.applicationContext, container)
            container.removeAllViews()
            container.addView(view)
        } catch (e: Exception) {
            container.removeAllViews()
        }
    }
}
