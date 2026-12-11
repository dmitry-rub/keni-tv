package tv.keni.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * KENI TV — минималистичный нативный лаунчер для Android TV.
 * Без интернета, без аналитики, без фоновых сервисов.
 */
class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var dark = true
    private var category = "all"

    private lateinit var root: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var gridContainer: LinearLayout
    private val chips = mutableListOf<Pair<String, TextView>>()
    private val apps = mutableListOf<AppEntry>()
    private val handler = Handler(Looper.getMainLooper())

    private data class AppEntry(
        val pkg: String,
        val label: String,
        val icon: Drawable,
        val component: ComponentName,
    )

    private val ticker = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keni", MODE_PRIVATE)
        dark = prefs.getBoolean("dark", true)
        hideSystemUi()
        buildUi()
        loadApps()
        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        if (apps.isEmpty()) loadApps()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(34), dp(24), dp(34), dp(20))
            background = backgroundDrawable()
        }
        setContentView(root)

        // header: clock + date + theme
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val timeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clock = TextView(this).apply {
            textSize = 54f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor())
        }
        date = TextView(this).apply {
            textSize = 17f
            setTextColor(mutedColor())
        }
        timeBox.addView(clock)
        timeBox.addView(date)
        header.addView(timeBox)
        header.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(pill(if (dark) "☀  Светлая" else "☾  Тёмная") {
            dark = !dark
            prefs.edit().putBoolean("dark", dark).apply()
            recreate()
        })
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // category chips
        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cats = listOf(
            "all" to "Все",
            "video" to "Видео",
            "tv" to "ТВ",
            "games" to "Игры",
            "settings" to "Настройки",
        )
        for ((id, label) in cats) {
            val chip = pill(label) {
                category = id
                updateChips()
                renderApps()
            }
            chips.add(id to chip)
            catRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(0), dp(10), dp(10), dp(10))
            })
        }
        val hscroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(catRow)
        }
        root.addView(hscroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // app grid
        gridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(gridContainer, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // footer
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        footer.addView(pill("HDMI / Входы") { openHdmi() })
        footer.addView(pill("Настройки") { openSettings() })
        footer.addView(pill("Обновить список") { loadApps() })
        footer.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(TextView(this).apply {
            text = "KENI TV"
            textSize = 15f
            setTextColor(mutedColor())
            letterSpacing = 0.12f
        })
        root.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        updateChips()
        updateClock()
    }

    private fun pill(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(textColor())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = chipDrawable(false, false)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, has ->
                v.background = chipDrawable(has, false)
            }
        }
    }

    private fun updateChips() {
        for ((id, chip) in chips) {
            chip.background = chipDrawable(chip.hasFocus(), id == category)
        }
    }

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale("ru", "RU")).format(now)
    }

    // ---------------------------------------------------------------- apps

    private fun loadApps() {
        Thread {
            val pm = packageManager
            val found = LinkedHashMap<String, AppEntry>()
            val queries = listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            )
            for (query in queries) {
                try {
                    for (ri in pm.queryIntentActivities(query, 0)) {
                        val pkg = ri.activityInfo.packageName
                        if (pkg == packageName || found.containsKey(pkg)) continue
                        found[pkg] = AppEntry(
                            pkg = pkg,
                            label = ri.loadLabel(pm).toString(),
                            icon = ri.loadIcon(pm),
                            component = ComponentName(pkg, ri.activityInfo.name),
                        )
                    }
                } catch (_: Exception) {
                    // пропускаем категорию
                }
            }
            val list = found.values.sortedBy { it.label.lowercase(Locale.getDefault()) }
            runOnUiThread {
                apps.clear()
                apps.addAll(list)
                renderApps()
            }
        }.start()
    }

    private fun renderApps() {
        gridContainer.removeAllViews()
        val tiles = mutableListOf<View>()

        if (category == "settings") {
            tiles.add(specialTile("Настройки Android", android.R.drawable.ic_menu_manage) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            })
            tiles.add(specialTile("Приложения", android.R.drawable.ic_menu_manage) {
                startActivity(Intent(Settings.ACTION_APPLICATION_SETTINGS))
            })
            tiles.add(specialTile("HDMI / Входы", android.R.drawable.ic_menu_view) { openHdmi() })
        }

        for (app in apps) {
            if (category != "all" && categoryOf(app.pkg) != category) continue
            tiles.add(appTile(app))
        }

        if (tiles.isEmpty()) {
            gridContainer.addView(TextView(this).apply {
                text = "Здесь пока нет приложений"
                textSize = 18f
                setTextColor(mutedColor())
                setPadding(dp(8), dp(30), dp(8), dp(8))
            })
            return
        }

        val columns = 4
        var index = 0
        while (index < tiles.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            var col = 0
            while (col < columns && index < tiles.size) {
                val tile = tiles[index++]
                row.addView(tile, LinearLayout.LayoutParams(0, dp(168), 1f).apply {
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                })
                col++
            }
            while (col < columns) {
                row.addView(Space(this), LinearLayout.LayoutParams(0, dp(168), 1f))
                col++
            }
            gridContainer.addView(row)
        }

        gridContainer.post {
            (gridContainer.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.requestFocus()
        }
    }

    private fun appTile(app: AppEntry): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(10), dp(12), dp(10), dp(10))
            background = tileDrawable(false)
            setOnClickListener { launch(app) }
            setOnFocusChangeListener { v, has ->
                v.background = tileDrawable(has)
                v.scaleX = if (has) 1.035f else 1f
                v.scaleY = if (has) 1.035f else 1f
            }
        }
        val icon = ImageView(this).apply {
            setImageDrawable(app.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        tile.addView(icon, LinearLayout.LayoutParams(dp(54), dp(54)))
        tile.addView(TextView(this).apply {
            text = app.label
            textSize = 16f
            gravity = Gravity.CENTER
            maxLines = 2
            setTextColor(textColor())
            setPadding(0, dp(8), 0, 0)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return tile
    }

    private fun specialTile(label: String, iconRes: Int, onClick: () -> Unit): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(10), dp(12), dp(10), dp(10))
            background = tileDrawable(false)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, has ->
                v.background = tileDrawable(has)
                v.scaleX = if (has) 1.035f else 1f
                v.scaleY = if (has) 1.035f else 1f
            }
        }
        tile.addView(ImageView(this).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(54), dp(54)))
        tile.addView(TextView(this).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER
            maxLines = 2
            setTextColor(textColor())
            setPadding(0, dp(8), 0, 0)
        })
        return tile
    }

    private fun categoryOf(pkg: String): String {
        val p = pkg.lowercase(Locale.ROOT)
        return when {
            p.contains("settings") -> "settings"
            p.contains("youtube") || p.contains("kinopoisk") || p.contains("okko") ||
                p.contains("ivi") || p.contains("start") || p.contains("rutube") ||
                p.contains("vk") || p.contains("premier") || p.contains("zona") ||
                p.contains("netflix") || p.contains("amazon") || p.contains("ttktv") ||
                p.contains("tv1") || p.contains("rt.video") || p.contains("more.tv") ||
                p.contains("wink") || p.contains("amediateka") -> "video"
            p.contains("tcl.tv") || p.contains("tvinput") || p.contains("dtv") ||
                p.contains("live") || p.contains("tuner") -> "tv"
            p.contains("game") -> "games"
            else -> "other"
        }
    }

    private fun launch(app: AppEntry) {
        try {
            startActivity(Intent(Intent.ACTION_MAIN).apply {
                component = app.component
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            toast("Не удалось открыть ${app.label}")
        }
    }

    private fun openSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        } catch (_: Exception) {
            toast("Настройки недоступны")
        }
    }

    private fun openHdmi() {
        val candidates = listOf(
            Intent().setComponent(ComponentName(
                "com.tcl.suspension", "com.tcl.suspension.ui.main.InputActivity")),
            Intent().setComponent(ComponentName(
                "com.android.tv.settings", "com.android.tv.settings.TvSettingsActivity")),
            Intent().setComponent(ComponentName(
                "com.android.tv.settings", "com.android.tv.settings.MainSettings")),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
                // пробуем следующий
            }
        }
        toast("Не удалось открыть входы")
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- look

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    private fun textColor(): Int = if (dark) Color.parseColor("#EAF2FF") else Color.parseColor("#10203A")
    private fun mutedColor(): Int = if (dark) Color.parseColor("#93A7C4") else Color.parseColor("#5B6B82")
    private fun accentColor(): Int = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0E9F8A")

    private fun backgroundDrawable(): GradientDrawable {
        val colors = if (dark) intArrayOf(
            Color.parseColor("#08111F"), Color.parseColor("#10233F"), Color.parseColor("#08111F")
        ) else intArrayOf(
            Color.parseColor("#F7FAFF"), Color.parseColor("#DCE8F7"), Color.parseColor("#F7FAFF")
        )
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun tileDrawable(focused: Boolean): GradientDrawable {
        val d = GradientDrawable()
        d.cornerRadius = dp(20).toFloat()
        d.setColor(
            when {
                dark && focused -> Color.parseColor("#1E3A5C")
                dark -> Color.parseColor("#14243C")
                focused -> Color.parseColor("#DCEEFF")
                else -> Color.parseColor("#FFFFFF")
            }
        )
        d.setStroke(dp(if (focused) 3 else 1), if (focused) accentColor() else
            (if (dark) Color.parseColor("#28405F") else Color.parseColor("#C9D8EA")))
        return d
    }

    private fun chipDrawable(focused: Boolean, selected: Boolean): GradientDrawable {
        val d = GradientDrawable()
        d.cornerRadius = dp(22).toFloat()
        val base = when {
            selected -> accentColor()
            dark -> Color.parseColor("#14243C")
            else -> Color.parseColor("#FFFFFF")
        }
        d.setColor(base)
        if (focused && !selected) {
            d.setStroke(dp(2), accentColor())
        } else if (!selected) {
            d.setStroke(dp(1), if (dark) Color.parseColor("#28405F") else Color.parseColor("#C9D8EA"))
        }
        return d
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
