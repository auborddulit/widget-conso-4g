package fr.auborddulit.widgetconso

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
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
    private lateinit var bytelPicker: ColorPicker
    private lateinit var redPicker: ColorPicker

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
            when {
                p.widgetColorMode == ColorMode.DYNAMIC && dynamicOk -> R.id.color_dynamic
                p.widgetColorMode == ColorMode.CUSTOM -> R.id.color_custom
                else -> R.id.color_operator
            }
        )
        colors.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.widgetColorMode = when (id) {
                R.id.color_dynamic -> ColorMode.DYNAMIC
                R.id.color_custom -> ColorMode.CUSTOM
                else -> ColorMode.OPERATOR
            }
            updateCustomVisibility()
            applyChanges()
        }

        // Noms et couleurs perso
        bindName(R.id.bytel_name_input, p.bytelName.takeIf { it != "Bouygues" } ?: "") { p.bytelName = it }
        bindName(R.id.red_name_input, p.redName.takeIf { it != "RED" } ?: "") { p.redName = it }
        bytelPicker = ColorPicker(
            findViewById(R.id.bytel_swatches), findViewById(R.id.bytel_hex), p.bytelColor
        ) { p.bytelColor = it; applyChanges() }
        redPicker = ColorPicker(
            findViewById(R.id.red_swatches), findViewById(R.id.red_hex), p.redColor
        ) { p.redColor = it; applyChanges() }
        updateCustomVisibility()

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

        // Deuxième nombre
        val secondIds = mapOf(
            SecondNumber.MARGIN to R.id.s_margin, SecondNumber.PER_DAY to R.id.s_day,
            SecondNumber.DAYS to R.id.s_days, SecondNumber.NONE to R.id.s_none,
        )
        val secondHint = findViewById<TextView>(R.id.second_hint)
        fun describeSecond(m: SecondNumber) {
            secondHint.text = when (m) {
                SecondNumber.MARGIN -> "Ce qu'il vous resterait au renouvellement à ce rythme (en Go, ou en % si les chiffres sont en %). Négatif et en rouge : dépassement prévu. " +
                    "L'estimation suit surtout le rythme régulier du forfait en début de mois, puis votre rythme réel."
                SecondNumber.PER_DAY -> "Ce que vous pouvez consommer chaque jour jusqu'au renouvellement."
                SecondNumber.DAYS -> "Le nombre de jours avant le renouvellement."
                SecondNumber.NONE -> "Pas de deuxième nombre."
            }
        }
        val secondGroup = findViewById<MaterialButtonToggleGroup>(R.id.second_group)
        secondGroup.check(secondIds.getValue(p.secondNumber))
        describeSecond(p.secondNumber)
        secondGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val m = secondIds.entries.first { it.value == id }.key
            p.secondNumber = m
            describeSecond(m)
            applyChanges()
        }

        // Temps écoulé du forfait
        val timeIds = mapOf(
            TimeMarker.TICK to R.id.t_tick, TimeMarker.BAR to R.id.t_bar,
            TimeMarker.TINT to R.id.t_tint, TimeMarker.NONE to R.id.t_none,
        )
        val timeHint = findViewById<TextView>(R.id.time_hint)
        fun describeTime(m: TimeMarker) {
            timeHint.text = when (m) {
                TimeMarker.TICK -> "Un trait marque la date du jour dans la barre : si la conso le dépasse, vous consommez plus vite que le mois."
                TimeMarker.BAR -> "Une fine barre sous chaque barre de conso montre la part du mois écoulée : comparez les deux longueurs."
                TimeMarker.TINT -> "La partie claire de chaque barre montre le temps écoulé du forfait."
                TimeMarker.NONE -> "Pas d'indication du temps écoulé."
            }
        }
        val timeGroup = findViewById<MaterialButtonToggleGroup>(R.id.time_group)
        timeGroup.check(timeIds.getValue(p.timeMarker))
        describeTime(p.timeMarker)
        timeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val m = timeIds.entries.first { it.value == id }.key
            p.timeMarker = m
            describeTime(m)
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

    private fun updateCustomVisibility() {
        val custom = p.widgetColorMode == ColorMode.CUSTOM
        val vis = if (custom) View.VISIBLE else View.GONE
        findViewById<View>(R.id.bytel_color_box).visibility = vis
        findViewById<View>(R.id.red_color_box).visibility = vis
        findViewById<View>(R.id.names_hint).visibility = if (custom) View.GONE else View.VISIBLE
    }

    private fun bindName(id: Int, initial: String, save: (String) -> Unit) {
        val field = findViewById<EditText>(id)
        field.setText(initial)
        field.addTextChangedListener(object : SimpleWatcher() {
            override fun afterTextChanged(s: Editable?) {
                save(s?.toString() ?: "")
                applyChanges()
            }
        })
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

abstract class SimpleWatcher : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
}

/** Rangée de pastilles de couleur + champ #RRGGBB, synchronisés. */
class ColorPicker(
    private val row: LinearLayout,
    private val hex: EditText,
    initial: Int,
    private val onPick: (Int) -> Unit,
) {
    companion object {
        val PALETTE = listOf(
            0xFF0090C8 to "Bleu Bouygues", 0xFFE2001A to "Rouge RED", 0xFF1E88E5 to "Bleu",
            0xFF3949AB to "Indigo", 0xFF8E24AA to "Violet", 0xFFD81B60 to "Rose",
            0xFFF4511E to "Orange", 0xFFFFB300 to "Ambre", 0xFF7CB342 to "Vert clair",
            0xFF2E7D32 to "Vert", 0xFF00897B to "Turquoise", 0xFF6D4C41 to "Marron",
            0xFF546E7A to "Gris bleu", 0xFF212121 to "Noir", 0xFFFAFAFA to "Blanc",
        ).map { it.first.toInt() to it.second }

        fun toHex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    }

    private var current = initial
    private var updating = false
    private val swatches = mutableListOf<Pair<View, Int>>()

    init {
        val ctx = row.context
        val d = ctx.resources.displayMetrics.density
        val size = (36 * d).toInt()
        val margin = (6 * d).toInt()
        for ((color, name) in PALETTE) {
            val v = View(ctx)
            v.layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(margin, margin, margin, margin) }
            v.contentDescription = name
            v.isClickable = true
            v.isFocusable = true
            v.setOnClickListener { select(color, fromHex = false) }
            row.addView(v)
            swatches += v to color
        }
        hex.addTextChangedListener(object : SimpleWatcher() {
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val t = s?.toString()?.trim()?.removePrefix("#") ?: return
                if (t.length == 6) t.toLongOrNull(16)?.let { select((0xFF000000 or it).toInt(), fromHex = true) }
            }
        })
        select(initial, fromHex = false, notify = false)
    }

    private fun select(color: Int, fromHex: Boolean, notify: Boolean = true) {
        current = color
        val d = row.context.resources.displayMetrics.density
        val ring = if (isDark(row)) Color.WHITE else Color.BLACK
        for ((v, c) in swatches) {
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                if (c == color) setStroke((3 * d).toInt(), ring)
                else setStroke((1 * d).toInt(), 0x33000000)
            }
            v.isSelected = c == color
        }
        if (!fromHex) {
            updating = true
            hex.setText(toHex(color))
            updating = false
        }
        if (notify) onPick(color)
    }

    private fun isDark(v: View) =
        (v.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
}
