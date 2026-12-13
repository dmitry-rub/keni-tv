package tv.keni.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var dark = true
    private var category = "all"
    private var page = 0
    private var tileSize = 0
    private var cellWidth = 0
    private var pageSize = 0
    private var cols = 8

    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var weather: TextView
    private lateinit var network: TextView
    private lateinit var favoritesHost: LinearLayout
    private lateinit var gridHost: LinearLayout
    private lateinit var pageInfo: TextView
    private lateinit var prevBtn: TextView
    private lateinit var nextBtn: TextView
    private val chips = mutableListOf<Pair<String, TextView>>()
    private val apps = mutableListOf<AppEntry>()
    private val handler = Handler(Looper.getMainLooper())
    private var rev = 0
    private var lastFocus = ""
    private var loading = true

    private data class AppEntry(val pkg: String, val label: String, val icon: Drawable, val component: ComponentName)

    private val ticker = object : Runnable {
        override fun run() { updateClock(); updateNetwork(); updateWeather(); handler.postDelayed(this, 60_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keni", MODE_PRIVATE)
        dark = isDarkNow()
        rev = prefs.getInt("rev", 0)
        lastFocus = prefs.getString("last_focus", "") ?: ""
        cols = normalizeColumns(prefs.getInt("columns", 8))
        hideSystemUi()
        buildUi()
        loadApps()
        updateClock(); updateNetwork(); updateWeather()
        handler.post(ticker)
        autostartIfNeeded()
    }

    override fun onResume() {
        super.onResume(); hideSystemUi()
        if (prefs.getInt("rev", 0) != rev) { recreate(); return }
        if (apps.isEmpty()) loadApps() else { cols = normalizeColumns(prefs.getInt("columns", 8)); renderPage() }
        updateNetwork(); updateWeather()
    }

    override fun onPause() {
        prefs.edit().putString("last_focus", lastFocus).apply()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi() }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(18), dp(48), dp(14))
            background = backgroundDrawable()
        }
        setContentView(root)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val timeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        clock = TextView(this).apply { textSize = 38f; typeface = Typeface.DEFAULT_BOLD; setTextColor(textColor()) }
        date = TextView(this).apply { textSize = 13f; setTextColor(mutedColor()); setPadding(dp(14), 0, 0, dp(5)) }
        timeBox.addView(clock); timeBox.addView(date)
        top.addView(timeBox)
        top.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        weather = TextView(this).apply {
            textSize = 13f; setTextColor(textColor()); setPadding(dp(10), dp(6), dp(10), dp(6))
            background = chipDrawable(false, false)
            setOnClickListener { startActivity(Intent(this@MainActivity, WeatherActivity::class.java)) }
        }
        top.addView(weather)
        network = TextView(this).apply {
            textSize = 13f; setTextColor(textColor()); setPadding(dp(10), dp(6), dp(10), dp(6))
            background = chipDrawable(false, false)
        }
        top.addView(network, margin(dp(8)))
        top.addView(small(themeIcon()) { cycleTheme() }, margin(dp(8)))
        top.addView(small("⚙") { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }, margin(dp(8)))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        favoritesHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(favoritesHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, label) in listOf("all" to "Все", "video" to "Видео", "tv" to "ТВ", "games" to "Игры", "favorites" to "Избранное")) {
            val chip = pill(label) { category = id; page = 0; updateChips(); renderPage() }
            chips.add(id to chip)
            catRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(4), dp(8), dp(4))
            })
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(catRow)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        gridHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.TOP }
        root.addView(gridHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        footer.addView(pill("HDMI / Входы") { openHdmi() })
        footer.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        prevBtn = pill("‹") { changePage(-1) }
        pageInfo = TextView(this).apply {
            textSize = 14f; setTextColor(mutedColor()); gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
        }
        nextBtn = pill("›") { changePage(1) }
        footer.addView(prevBtn); footer.addView(pageInfo); footer.addView(nextBtn)
        footer.addView(TextView(this).apply {
            text = "KENI TV"; textSize = 13f; letterSpacing = 0.14f; setTextColor(mutedColor()); setPadding(dp(18), 0, 0, 0)
        })
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updateChips()

        renderFavorites()
        gridHost.post { layoutPage() }
    }

    private fun renderFavorites() {
        favoritesHost.removeAllViews()
        val fav = favorites()
        val list = apps.filter { it.pkg in fav && it.pkg !in hidden() }
        if (list.isEmpty()) return
        favoritesHost.addView(TextView(this).apply {
            text = "ИЗБРАННОЕ"; textSize = 10f; letterSpacing = 0.16f
            setTextColor(mutedColor()); setPadding(dp(4), 0, 0, dp(2))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (app in list.take(8)) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                isFocusable = true; isFocusableInTouchMode = true
                setPadding(dp(8), dp(3), dp(12), dp(3))
                background = chipDrawable(false, false)
                setOnClickListener { launch(app) }
                setOnLongClickListener { menu(app); true }
                setOnFocusChangeListener { v, has -> v.background = chipDrawable(has, false) }
            }
            chip.addView(ImageView(this).apply { setImageDrawable(app.icon); scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(dp(26), dp(26)))
            chip.addView(TextView(this).apply {
                text = app.label; textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(textColor()); setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                setMargins(0, 0, dp(8), dp(2))
            })
        }
        favoritesHost.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
    }

    private fun normalizeColumns(v: Int) = if (v in listOf(6, 8, 10, 12)) v else 8

    private fun layoutPage() {
        if (gridHost.height <= 0 || gridHost.width <= 0) return
        cols = normalizeColumns(prefs.getInt("columns", 8))
        val gap = dp(4)
        cellWidth = (gridHost.width - gap * (cols + 1)) / cols
        val maxH = (gridHost.height - gap * 4) / 3
        val labelH = if (cols >= 10) dp(26) else dp(18)
        val scale = prefs.getInt("icon_scale", 75).coerceIn(50, 100) / 100f
        tileSize = minOf((cellWidth * scale).toInt(), maxH - labelH).coerceAtLeast(dp(36))
        pageSize = cols * 3
        renderPage()
    }

    private fun renderPage() {
        if (pageSize == 0) { gridHost.post { layoutPage() }; return }
        gridHost.removeAllViews()
        val list = visibleApps()
        if (list.isEmpty()) {
            gridHost.addView(TextView(this).apply {
                text = if (loading) "Загрузка приложений…" else if (category == "favorites") "Избранное пусто: удерживай OK на плитке" else "Здесь пока нет приложений"
                textSize = 16f; setTextColor(mutedColor())
            }); return
        }
        val pages = maxOf(1, (list.size + pageSize - 1) / pageSize)
        page = page.coerceIn(0, pages - 1)
        pageInfo.text = "${page + 1} / $pages"
        prevBtn.alpha = if (page > 0) 1f else 0.35f
        nextBtn.alpha = if (page < pages - 1) 1f else 0.35f
        val start = page * pageSize
        val items = list.subList(start, minOf(start + pageSize, list.size))
        val gap = dp(4)
        val labelH = if (cols >= 10) dp(26) else dp(18)
        var index = 0
        while (index < items.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            var col = 0
            while (col < cols && index < items.size) {
                row.addView(tile(items[index++]), LinearLayout.LayoutParams(cellWidth, tileSize + labelH).apply {
                    setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
                })
                col++
            }
            while (col < cols) {
                row.addView(Space(this), LinearLayout.LayoutParams(cellWidth, tileSize + labelH))
                col++
            }
            gridHost.addView(row)
        }
        gridHost.post {
            val target = lastFocus
            var focusView: View? = null
            for (r in 0 until gridHost.childCount) {
                val row = gridHost.getChildAt(r) as? LinearLayout ?: continue
                for (i in 0 until row.childCount) {
                    val v = row.getChildAt(i)
                    if (v.tag == target) focusView = v
                }
            }
            focusView?.requestFocus() ?: (gridHost.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.requestFocus()
        }
    }

    private fun tile(app: AppEntry): View {
        val fav = app.pkg in favorites()
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true; isFocusableInTouchMode = true; tag = app.pkg
            setOnClickListener { launch(app) }
            setOnLongClickListener { menu(app); true }
        }
        val iconBox = FrameLayout(this)
        iconBox.addView(ImageView(this).apply {
            setImageDrawable(app.icon); scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        t.addView(iconBox, LinearLayout.LayoutParams(tileSize, tileSize))
        val label = TextView(this).apply {
            text = (if (fav) "★ " else "") + app.label
            textSize = if (cols >= 10) 9f else 11f
            maxLines = if (cols >= 10) 2 else 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER; setTextColor(textColor())
        }
        t.addView(label, LinearLayout.LayoutParams(cellWidth - dp(4), if (cols >= 10) dp(26) else dp(18)))
        t.setOnFocusChangeListener { _, has ->
            iconBox.background = if (has) focusBox() else null
            label.setTextColor(if (has) accentColor() else textColor())
            if (has) lastFocus = app.pkg
        }
        t.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (app == visibleApps().lastOrNull()) { changePage(1); true } else false
                KeyEvent.KEYCODE_DPAD_LEFT -> if (app == visibleApps().firstOrNull()) { changePage(-1); true } else false
                else -> false
            } else false
        }
        return t
    }

    private fun focusBox() = GradientDrawable().apply {
        cornerRadius = dp(6).toFloat()
        setColor(Color.TRANSPARENT)
        setStroke(dp(3), accentColor())
    }

    private fun visibleApps(): List<AppEntry> {
        val hidden = hidden(); val fav = favorites(); val mode = prefs.getString("sort_mode", "favorites")
        var list = apps.filter { it.pkg !in hidden }
        if (category == "favorites") list = list.filter { it.pkg in fav }
        else if (category != "all") list = list.filter { categoryOf(it.pkg) == category }
        return when (mode) {
            "manual" -> { val order = order(); list.sortedBy { order.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } } }
            "name" -> list.sortedBy { it.label.lowercase() }
            else -> list.sortedWith(compareByDescending<AppEntry> { it.pkg in fav }.thenBy { it.label.lowercase() })
        }
    }

    private fun changePage(delta: Int) {
        val count = maxOf(1, (visibleApps().size + pageSize - 1) / pageSize)
        val next = (page + delta).coerceIn(0, count - 1)
        if (next != page) { page = next; renderPage() }
    }

    private fun loadApps() {
        loading = true
        Thread {
            val pm = packageManager
            val found = LinkedHashMap<String, AppEntry>()
            for (q in listOf(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))) {
                try {
                    for (ri in pm.queryIntentActivities(q, 0)) {
                        val pkg = ri.activityInfo.packageName
                        if (pkg == packageName || found.containsKey(pkg)) continue
                        if (pkg in setOf("com.android.tv.settings", "com.tcl.settings", "com.android.settings")) continue
                        found[pkg] = AppEntry(pkg, ri.loadLabel(pm).toString(), scaleIcon(ri.loadIcon(pm)),
                            ComponentName(pkg, ri.activityInfo.name))
                    }
                } catch (_: Exception) {}
            }
            val counts = found.values.groupingBy { it.label }.eachCount()
            val list = found.values.map {
                if ((counts[it.label] ?: 0) > 1) it.copy(label = it.label +
                    (if (it.pkg.endsWith(".tv")) " TV" else " · " + it.pkg.substringAfterLast('.'))) else it
            }.sortedBy { it.label.lowercase() }
            runOnUiThread { apps.clear(); apps.addAll(list); loading = false; layoutPage() }
        }.start()
    }

    private fun menu(app: AppEntry) {
        val fav = app.pkg in favorites()
        val items = arrayOf("Открыть", if (fav) "Убрать из избранного" else "В избранное",
            "Скрыть", "Переместить влево", "Переместить вправо", "Информация", "Удалить приложение")
        AlertDialog.Builder(this).setTitle(app.label).setItems(items) { _, i ->
            when (i) {
                0 -> launch(app)
                1 -> { val s = favorites(); if (fav) s.remove(app.pkg) else s.add(app.pkg); prefs.edit().putStringSet("favorites", s).apply() }
                2 -> { val s = hidden(); s.add(app.pkg); prefs.edit().putStringSet("hidden", s).apply(); page = 0 }
                3 -> move(app.pkg, -1)
                4 -> move(app.pkg, 1)
                5 -> openInfo(app.pkg)
                6 -> uninstall(app)
            }
            bumpRev(); renderFavorites(); gridHost.post { layoutPage() }
        }.show()
    }

    private fun uninstall(app: AppEntry) {
        if (app.pkg == packageName || app.pkg in CRITICAL) { toast("Удаление запрещено"); return }
        val ai = try { packageManager.getApplicationInfo(app.pkg, 0) } catch (_: Exception) { null }
        if (ai != null && (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) {
            AlertDialog.Builder(this).setTitle(app.label)
                .setMessage("Системное приложение нельзя удалить. Можно открыть информацию и настройки.")
                .setPositiveButton("Информация") { _, _ -> openInfo(app.pkg) }
                .setNegativeButton("Закрыть", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Удалить «${app.label}»?")
            .setMessage("Откроется системное подтверждение Android. Приложение и его данные будут удалены.")
            .setPositiveButton("Удалить") { _, _ ->
                try {
                    startActivityForResult(Intent(Intent.ACTION_UNINSTALL_PACKAGE,
                        Uri.parse("package:${app.pkg}")).apply {
                        putExtra(Intent.EXTRA_RETURN_RESULT, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }, 91)
                } catch (_: Exception) {
                    try {
                        startActivityForResult(Intent(Intent.ACTION_DELETE,
                            Uri.parse("package:${app.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 91)
                    } catch (_: Exception) { toast("Удаление недоступно") }
                }
            }
            .setNegativeButton("Отмена", null).show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 91) {
            val installed = packageManager.getInstalledPackages(0).map { it.packageName }.toSet()
            val still = apps.firstOrNull { it.pkg !in installed }
            if (still == null) toast("Удаление отменено")
            val f = favorites(); f.retainAll(installed); val h = hidden(); h.retainAll(installed)
            val o = order().filter { it in installed }
            prefs.edit().putStringSet("favorites", f).putStringSet("hidden", h)
                .putString("order", o.joinToString("\n")).apply()
            apps.removeAll { it.pkg !in installed }
            renderFavorites(); gridHost.post { layoutPage() }
        }
    }

    private fun move(pkg: String, delta: Int) {
        val list = order().ifEmpty { apps.map { it.pkg } }.toMutableList()
        for (p in apps.map { it.pkg }) if (p !in list) list.add(p)
        val i = list.indexOf(pkg); val j = (i + delta).coerceIn(0, list.size - 1)
        if (i >= 0 && i != j) { val t = list[i]; list[i] = list[j]; list[j] = t }
        prefs.edit().putString("order", list.joinToString("\n")).putString("sort_mode", "manual").apply()
    }

    private fun openInfo(pkg: String) {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
        catch (_: Exception) { toast("Информация недоступна") }
    }

    private fun categoryOf(pkg: String): String {
        val p = pkg.lowercase(Locale.ROOT)
        return when {
            p.contains("youtube") || p.contains("kinopoisk") || p.contains("okko") || p.contains("ivi") ||
                p.contains("start") || p.contains("rutube") || p.contains("vk") || p.contains("premier") ||
                p.contains("zona") || p.contains("netflix") || p.contains("amazon") || p.contains("ttktv") ||
                p.contains("tv1") || p.contains("rt.video") || p.contains("wink") -> "video"
            p.contains("tcl.tv") || p.contains("tvinput") || p.contains("dtv") || p.contains("live") -> "tv"
            p.contains("game") -> "games"
            else -> "other"
        }
    }

    private fun launch(app: AppEntry) {
        try { startActivity(Intent(Intent.ACTION_MAIN).apply { component = app.component; addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }) }
        catch (_: Exception) { toast("Не удалось открыть ${app.label}") }
    }

    private fun launchPackage(pkg: String) {
        try { packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { startActivity(it) } } catch (_: Exception) {}
    }

    private fun autostartIfNeeded() {
        val pkg = prefs.getString("autostart", null) ?: return
        handler.postDelayed({ launchPackage(pkg) }, 5000)
    }

    private fun openHdmi() {
        for (i in listOf(Intent().setComponent(ComponentName("com.tcl.suspension", "com.tcl.suspension.ui.main.MainActivity")),
            Intent().setComponent(ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")),
            Intent(Settings.ACTION_SETTINGS))) {
            try { startActivity(i); return } catch (_: Exception) {}
        }
        toast("Не удалось открыть входы")
    }

    private fun updateWeather() {
        if (!prefs.getBoolean("weather_enabled", true)) { weather.visibility = View.GONE; return }
        weather.visibility = View.VISIBLE
        val d = WeatherRepo.load(this)
        if (d != null) weather.text = "${d.city} ${d.temp}° ${WeatherRepo.icon(d.code)}"
        else {
            val last = prefs.getString("weather_last_text", null)
            weather.text = if (!last.isNullOrBlank()) last else "Погода"
        }
        val interval = prefs.getInt("weather_interval", 30).coerceAtLeast(30) * 60_000L
        if (d == null || System.currentTimeMillis() - WeatherRepo.updated(this) > interval) {
            WeatherRepo.refresh(this, prefs.getString("weather_city", "Шелехов")) { data ->
                if (data != null) runOnUiThread {
                    weather.text = "${data.city} ${data.temp}° ${WeatherRepo.icon(data.code)}"
                    prefs.edit().putString("weather_last_text", weather.text.toString()).apply()
                }
            }
        }
    }

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale("ru", "RU")).format(now)
    }

    private fun updateNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val text = when {
            caps == null -> "Нет сети"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            else -> "Сеть"
        }
        val online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        network.text = (if (online) "● " else "○ ") + text
        network.setTextColor(if (online) accentColor() else mutedColor())
    }

    private fun hidden(): MutableSet<String> = prefs.getStringSet("hidden", emptySet<String>())?.toMutableSet() ?: mutableSetOf()
    private fun favorites(): MutableSet<String> = prefs.getStringSet("favorites", emptySet<String>())?.toMutableSet() ?: mutableSetOf()
    private fun order(): List<String> = prefs.getString("order", "")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    private fun themeIcon() = when (prefs.getString("theme_mode", "auto")) { "dark" -> "☾"; "light" -> "☀"; else -> "A" }
    private fun cycleTheme() {
        val next = when (prefs.getString("theme_mode", "auto")) { "auto" -> "dark"; "dark" -> "light"; else -> "auto" }
        prefs.edit().putString("theme_mode", next).apply(); bumpRev(); recreate()
    }

    private fun pill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER
        setTextColor(textColor()); setPadding(dp(12), dp(6), dp(12), dp(6))
        background = chipDrawable(false, false)
        isFocusable = true; isFocusableInTouchMode = true
        setOnClickListener { onClick() }
        setOnFocusChangeListener { v, has -> v.background = chipDrawable(has, false) }
    }

    private fun small(label: String, onClick: () -> Unit): TextView = pill(label, onClick).apply {
        textSize = 18f; setPadding(dp(10), dp(3), dp(10), dp(3))
    }

    private fun updateChips() {
        for ((id, chip) in chips) {
            chip.background = chipDrawable(chip.hasFocus(), id == category)
            chip.setTextColor(if (id == category && dark) Color.parseColor("#04120A") else textColor())
        }
    }

    private fun scaleIcon(d: Drawable?): Drawable {
        if (d == null) return android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        return try {
            val w = d.intrinsicWidth.coerceAtLeast(1); val h = d.intrinsicHeight.coerceAtLeast(1)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp); d.setBounds(0, 0, w, h); d.draw(c)
            BitmapDrawable(resources, android.graphics.Bitmap.createScaledBitmap(bmp, 160, 160, true))
        } catch (_: Exception) { d }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun bumpRev() { rev = prefs.getInt("rev", 0) + 1; prefs.edit().putInt("rev", rev).apply() }

    private fun isDarkNow(): Boolean = when (prefs.getString("theme_mode", "auto")) {
        "dark" -> true; "light" -> false
        else -> { val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); h < 7 || h >= 22 }
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    private fun textColor() = if (dark) Color.parseColor("#F2F7FF") else Color.parseColor("#0B1526")
    private fun mutedColor() = if (dark) Color.parseColor("#9DB0CC") else Color.parseColor("#4A5A70")
    private fun accentColor() = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0B7A6B")

    private fun backgroundDrawable(): Drawable {
        prefs.getString("wallpaper_uri", null)?.let { uri ->
            try {
                val bmp = contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) return BitmapDrawable(resources, bmp)
            } catch (_: Exception) {}
        }
        val preset = prefs.getInt("wallpaper", 0)
        val colors = when (preset) {
            1 -> if (dark) intArrayOf(Color.parseColor("#0A1020"), Color.parseColor("#1A2A44"), Color.parseColor("#0A1020")) else intArrayOf(Color.parseColor("#F2F5FA"), Color.parseColor("#DCE6F3"), Color.parseColor("#F2F5FA"))
            2 -> if (dark) intArrayOf(Color.parseColor("#0B1512"), Color.parseColor("#173A2E"), Color.parseColor("#0B1512")) else intArrayOf(Color.parseColor("#F3FAF6"), Color.parseColor("#D9EDE3"), Color.parseColor("#F3FAF6"))
            3 -> if (dark) intArrayOf(Color.parseColor("#160F1E"), Color.parseColor("#342040"), Color.parseColor("#160F1E")) else intArrayOf(Color.parseColor("#FAF6FF"), Color.parseColor("#E9DDF4"), Color.parseColor("#FAF6FF"))
            else -> if (dark) intArrayOf(Color.parseColor("#070D18"), Color.parseColor("#0F1E33"), Color.parseColor("#070D18")) else intArrayOf(Color.parseColor("#F2F5FA"), Color.parseColor("#E2EAF4"), Color.parseColor("#F2F5FA"))
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun tileDrawable(focused: Boolean, fav: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(18).toFloat()
        setColor(when { focused && dark -> Color.parseColor("#1B3554"); focused -> Color.parseColor("#D8EBFF"); dark -> Color.parseColor("#101B2C"); else -> Color.parseColor("#FFFFFF") })
        setStroke(dp(if (focused) 4 else if (fav) 2 else 1),
            if (focused || fav) accentColor() else if (dark) Color.parseColor("#23344D") else Color.parseColor("#C7D3E2"))
    }

    private fun chipDrawable(focused: Boolean, selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(20).toFloat()
        setColor(when { selected -> accentColor(); dark -> Color.parseColor("#101B2C"); else -> Color.parseColor("#FFFFFF") })
        if (focused && !selected) setStroke(dp(2), accentColor())
        else if (!selected) setStroke(dp(1), if (dark) Color.parseColor("#23344D") else Color.parseColor("#C7D3E2"))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun margin(l: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(l, 0, 0, 0) }

    companion object {
        private val CRITICAL = setOf(
            "com.android.systemui", "com.android.settings", "com.android.tv.settings",
            "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
            "com.google.android.packageinstaller", "com.google.android.permissioncontroller",
            "com.android.shell", "com.android.bluetooth", "com.android.providers.settings",
            "tv.keni.launcher")
    }
}
