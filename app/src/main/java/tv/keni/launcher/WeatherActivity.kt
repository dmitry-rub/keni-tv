package tv.keni.launcher

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class WeatherActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var updated: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = getSharedPreferences("keni", MODE_PRIVATE).getString("theme_mode", "auto") != "light"
        val bg = if (dark) Color.parseColor("#08111F") else Color.parseColor("#F2F5FA")
        val fg = if (dark) Color.parseColor("#F2F7FF") else Color.parseColor("#0B1526")
        val muted = if (dark) Color.parseColor("#9DB0CC") else Color.parseColor("#4A5A70")
        val accent = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0B7A6B")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(24), dp(48), dp(24))
            setBackgroundColor(bg)
        }
        root.addView(TextView(this).apply {
            text = "Погода"; textSize = 30f; typeface = Typeface.DEFAULT_BOLD; setTextColor(fg)
        })
        updated = TextView(this).apply { textSize = 13f; setTextColor(muted); setPadding(0, dp(2), 0, dp(10)) }
        root.addView(updated)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(body("Обновить", accent) { refresh(true) })
        root.addView(TextView(this).apply {
            text = "Нажми BACK, чтобы вернуться"; textSize = 13f; setTextColor(accent)
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
        })
        setContentView(root)
        show(WeatherRepo.load(this))
        if (System.currentTimeMillis() - WeatherRepo.updated(this) > intervalMs()) refresh(false)
    }

    private fun intervalMs(): Long =
        getSharedPreferences("keni", MODE_PRIVATE).getInt("weather_interval", 30).coerceAtLeast(30) * 60_000L

    private fun refresh(force: Boolean) {
        val p = getSharedPreferences("keni", MODE_PRIVATE)
        if (!force && System.currentTimeMillis() - p.getLong("weather_ts", 0L) < intervalMs()) return
        updated.text = "Обновление…"
        WeatherRepo.refresh(this, p.getString("weather_city", "Шелехов")) { data ->
            handler.post { show(data); if (data == null) updated.text = "Нет сети · показаны последние данные" }
        }
    }

    private fun show(d: WeatherRepo.Data?) {
        content.removeAllViews()
        if (d == null) {
            content.addView(TextView(this).apply {
                text = "Нет данных. Проверь интернет и нажми «Обновить»."
                textSize = 18f; setTextColor(Color.GRAY)
            })
            return
        }
        val fg = textColor()
        val muted = mutedColor()
        val accent = accentColor()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply { text = WeatherRepo.icon(d.code); textSize = 64f })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
        box.addView(TextView(this).apply { text = "${d.temp}°C"; textSize = 52f; typeface = Typeface.DEFAULT_BOLD; setTextColor(fg) })
        box.addView(TextView(this).apply { text = "${d.city} · ${d.desc}"; textSize = 18f; setTextColor(muted) })
        top.addView(box)
        content.addView(top)
        content.addView(TextView(this).apply {
            text = "Ощущается ${d.feels}°C · Влажность ${d.humidity}% · Ветер ${d.wind} км/ч · Осадки ${d.precip}%"
            textSize = 15f; setTextColor(muted); setPadding(0, dp(8), 0, dp(14))
        })
        updated.text = "Обновлено ${WeatherRepo.time(d.updated)}"

        content.addView(section("Ближайшие часы", accent))
        val hours = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (h in d.hourly) {
            hours.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = chip(accent)
                addView(TextView(this@WeatherActivity).apply { text = h.time; textSize = 12f; setTextColor(muted) })
                addView(TextView(this@WeatherActivity).apply { text = WeatherRepo.icon(h.code); textSize = 22f })
                addView(TextView(this@WeatherActivity).apply { text = "${h.temp}°"; textSize = 16f; setTextColor(fg) })
                addView(TextView(this@WeatherActivity).apply { text = "${h.precip}%"; textSize = 11f; setTextColor(muted) })
            }, LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(8), 0) })
        }
        content.addView(HorizontalScrollView(this).apply { addView(hours) })

        content.addView(section("5 дней", accent))
        for (day in d.daily) {
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = chip(accent)
                addView(TextView(this@WeatherActivity).apply { text = day.date; textSize = 15f; setTextColor(muted); width = dp(150) })
                addView(TextView(this@WeatherActivity).apply { text = WeatherRepo.icon(day.code); textSize = 20f; width = dp(50) })
                addView(TextView(this@WeatherActivity).apply { text = "${day.min}…${day.max}°"; textSize = 17f; setTextColor(fg) })
                addView(TextView(this@WeatherActivity).apply { text = "  ${day.precip}%"; textSize = 13f; setTextColor(muted) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(6)) })
        }
    }

    private fun section(title: String, accent: Int) = TextView(this).apply {
        text = title; textSize = 14f; letterSpacing = 0.12f; setTextColor(accent)
        setPadding(0, dp(16), 0, dp(6))
    }

    private fun chip(accent: Int) = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = dp(14).toFloat(); setColor(if (isDark()) Color.parseColor("#101B2C") else Color.WHITE)
        setStroke(dp(1), if (isDark()) Color.parseColor("#23344D") else Color.parseColor("#C7D3E2"))
    }

    private fun body(text: String, accent: Int) = TextView(this).apply {
        this.text = text; textSize = 16f; gravity = Gravity.CENTER
        setTextColor(if (isDark()) Color.parseColor("#04120A") else Color.WHITE)
        setBackgroundColor(accent); setPadding(dp(16), dp(10), dp(16), dp(10))
        isFocusable = true; isFocusableInTouchMode = true
        setOnClickListener { refresh(true) }
    }

    override fun onPause() { handler.removeCallbacksAndMessages(null); super.onPause() }
    private fun isDark() = getSharedPreferences("keni", MODE_PRIVATE).getString("theme_mode", "auto") != "light"
    private fun textColor() = if (isDark()) Color.parseColor("#F2F7FF") else Color.parseColor("#0B1526")
    private fun mutedColor() = if (isDark()) Color.parseColor("#9DB0CC") else Color.parseColor("#4A5A70")
    private fun accentColor() = if (isDark()) Color.parseColor("#4DE2C5") else Color.parseColor("#0B7A6B")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
