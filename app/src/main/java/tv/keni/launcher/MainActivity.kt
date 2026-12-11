package tv.keni.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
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
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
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
    private lateinit var root: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var network: TextView
    private lateinit var favoritesHost: LinearLayout
    private lateinit var gridContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private var rowPx = 0
    private val chips = mutableListOf<Pair<String, TextView>>()
    private val apps = mutableListOf<AppEntry>()
    private val handler = Handler(Looper.getMainLooper())
    private var rev = 0
    private var lastFocus = ""
    private var currentRow = -1
    private val bannerCache = LruCache<String, Drawable>(12)
    private val bgNormal by lazy { tileDrawable(false, false) }
    private val bgFocus by lazy { tileDrawable(true, false) }
    private val bgFav by lazy { tileDrawable(false, true) }
    private val bgFavFocus by lazy { tileDrawable(true, true) }
    private val focusBorder by lazy { borderDrawable() }

    private data class AppEntry(
        val pkg: String,
        val label: String,
        val icon: Drawable,
        val banner: Drawable?,
        val component: ComponentName,
    )

    private val ticker = object : Runnable {
        override fun run() { updateClock(); updateNetwork(); handler.postDelayed(this, 30_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keni", MODE_PRIVATE)
        dark = isDarkNow()
        rev = prefs.getInt("rev", 0)
        lastFocus = prefs.getString("last_focus", "") ?: ""
        hideSystemUi()
        buildUi()
        loadApps()
        updateClock(); updateNetwork()
        handler.post(ticker)
        autostartIfNeeded()
    }

    override fun onResume() {
        super.onResume(); hideSystemUi()
        if (prefs.getInt("rev", 0) != rev) { recreate(); return }
        if (apps.isEmpty()) loadApps() else renderAll()
        updateNetwork()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi()
    }

    override fun onPause() {
        prefs.edit().putString("last_focus", lastFocus).apply()
        super.onPause()
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(20), dp(48), dp(16))
            background = backgroundDrawable()
        }
        setContentView(root)

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val timeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        clock = TextView(this).apply { textSize = 40f; typeface = Typeface.DEFAULT_BOLD; setTextColor(textColor()) }
        date = TextView(this).apply { textSize = 14f; setTextColor(mutedColor()); setPadding(dp(16), 0, 0, dp(6)) }
        timeBox.addView(clock); timeBox.addView(date)
        top.addView(timeBox)
        top.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        network = TextView(this).apply {
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(textColor()); setPadding(dp(12), dp(6), dp(12), dp(6))
            background = chipDrawable(false, false)
        }
        top.addView(network)
        top.addView(smallButton(themeIcon()) { cycleTheme() }, margin(dp(8)))
        top.addView(smallButton("⚙") { startActivity(Intent(this, SettingsActivity::class.java)) }, margin(dp(8)))
        root.addView(top, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        favoritesHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(favoritesHost, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, label) in listOf(
            "all" to "Все", "video" to "Видео", "tv" to "ТВ",
            "games" to "Игры", "favorites" to "Избранное")) {
            val chip = pill(label) { category = id; updateChips(); renderAll() }
            chips.add(id to chip)
            catRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(2), dp(8), dp(6))
            })
        }
        val hscroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(catRow, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(hscroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        gridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }
        scrollView = ScrollView(this).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = false; clipToPadding = false
            addView(gridContainer, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        footer.addView(pill("HDMI / Входы") { openHdmi() })
        footer.addView(pill("Диагностика") { startActivity(Intent(this, DiagnosticsActivity::class.java)) })
        footer.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(TextView(this).apply {
            text = "KENI TV"; textSize = 14f; letterSpacing = 0.16f; setTextColor(mutedColor())
        })
        root.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updateChips()
    }

    private fun pill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER
        setTextColor(textColor()); setPadding(dp(14), dp(7), dp(14), dp(7))
        background = chipDrawable(false, false)
        isFocusable = true; isFocusableInTouchMode = true
        setOnClickListener { onClick() }
        setOnFocusChangeListener { v, has -> v.background = chipDrawable(has, false) }
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView = pill(label, onClick).apply {
        textSize = 18f; setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    private fun updateChips() {
        for ((id, chip) in chips) {
            chip.background = chipDrawable(chip.hasFocus(), id == category)
            chip.setTextColor(if (id == category && dark) Color.parseColor("#04120A") else textColor())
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
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Моб."
            else -> "Сеть"
        }
        val online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        network.text = (if (online) "● " else "○ ") + text
        network.setTextColor(if (online) accentColor() else mutedColor())
    }

    private fun themeIcon(): String = when (prefs.getString("theme_mode", "auto")) {
        "dark" -> "☾"; "light" -> "☀"; else -> "A"
    }

    private fun cycleTheme() {
        val next = when (prefs.getString("theme_mode", "auto")) {
            "auto" -> "dark"; "dark" -> "light"; else -> "auto"
        }
        prefs.edit().putString("theme_mode", next).apply()
        bumpRev(); recreate()
    }

    // ---------------------------------------------------------------- apps

    private fun loadApps() {
        Thread {
            val pm = packageManager
            val found = LinkedHashMap<String, AppEntry>()
            var banners = 0
            for (query in listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))) {
                try {
                    for (ri in pm.queryIntentActivities(query, 0)) {
                        val pkg = ri.activityInfo.packageName
                        if (pkg == packageName || found.containsKey(pkg)) continue
                        if (pkg in setOf("com.android.tv.settings", "com.tcl.settings",
                                "com.android.settings", "com.google.android.tv.settings")) continue
                        val ai = ri.activityInfo
                        val appInfo = ai.applicationInfo
                        var banner: Drawable? = null
                        if (banners < 6) {
                            try {
                                val res = if (ai.banner != 0) ai.banner else appInfo.banner
                                if (res != 0) {
                                    banner = pm.getDrawable(pkg, res, appInfo)
                                    if (banner != null) { bannerCache.put(pkg, banner); banners++ }
                                }
                            } catch (_: Exception) {
                            }
                        }
                        found[pkg] = AppEntry(pkg, ri.loadLabel(pm).toString(),
                            ri.loadIcon(pm), banner, ComponentName(pkg, ai.name))
                    }
                } catch (_: Exception) {
                }
            }
            val counts = found.values.groupingBy { it.label }.eachCount()
            val list = found.values.map {
                if ((counts[it.label] ?: 0) > 1) {
                    val suffix = if (it.pkg.endsWith(".tv")) " TV" else " · " + it.pkg.substringAfterLast('.')
                    it.copy(label = it.label + suffix)
                } else it
            }.sortedBy { it.label.lowercase(Locale.getDefault()) }
            runOnUiThread { apps.clear(); apps.addAll(list); renderAll() }
        }.start()
    }

    private fun hidden(): MutableSet<String> =
        prefs.getStringSet("hidden", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun favorites(): MutableSet<String> =
        prefs.getStringSet("favorites", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun order(): MutableList<String> =
        prefs.getString("order", "")?.split('\n')?.filter { it.isNotBlank() }?.toMutableList()
            ?: mutableListOf()

    private fun saveOrder(list: List<String>) {
        prefs.edit().putString("order", list.joinToString("\n")).apply()
    }

    private fun sortedApps(): List<AppEntry> {
        val hidden = hidden(); val fav = favorites(); val mode = prefs.getString("sort_mode", "favorites")
        var list = apps.filter { it.pkg !in hidden }
        if (category != "all" && category != "favorites") list = list.filter { categoryOf(it.pkg) == category }
        if (category == "favorites") list = list.filter { it.pkg in fav }
        return when (mode) {
            "manual" -> {
                val idx = order().withIndex().associate { it.value to it.index }
                list.sortedBy { idx[it.pkg] ?: Int.MAX_VALUE }
            }
            "name" -> list.sortedBy { it.label.lowercase() }
            else -> list.sortedWith(compareByDescending<AppEntry> { it.pkg in fav }.thenBy { it.label.lowercase() })
        }
    }

    private fun renderAll() {
        renderFavorites()
        renderGrid()
    }

    private fun renderFavorites() {
        favoritesHost.removeAllViews()
        val fav = favorites()
        val list = apps.filter { it.pkg in fav }
        if (list.isEmpty()) return
        favoritesHost.addView(TextView(this).apply {
            text = "ИЗБРАННОЕ"; textSize = 11f; letterSpacing = 0.16f
            setTextColor(mutedColor()); setPadding(dp(4), 0, 0, dp(4))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (app in list.take(8)) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                isFocusable = true; isFocusableInTouchMode = true
                setPadding(dp(10), dp(5), dp(14), dp(5))
                background = bgFav
                setOnClickListener { launch(app) }
                setOnLongClickListener { showAppMenu(app); true }
                setOnFocusChangeListener { v, has -> v.background = if (has) bgFavFocus else bgFav }
            }
            tile.addView(ImageView(this).apply { setImageDrawable(app.icon); scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(dp(30), dp(30)))
            tile.addView(TextView(this).apply {
                text = app.label; textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(textColor()); setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(tile, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)).apply {
                setMargins(0, 0, dp(8), dp(4))
            })
        }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        favoritesHost.addView(hs, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun renderGrid() {
        gridContainer.removeAllViews()
        currentRow = -1
        val list = sortedApps()
        if (list.isEmpty()) {
            gridContainer.addView(TextView(this).apply {
                text = if (category == "favorites") "Избранное пусто: удерживай OK на плитке" else "Здесь пока нет приложений"
                textSize = 17f; setTextColor(mutedColor()); setPadding(dp(6), dp(24), 0, 0)
            })
            return
        }
        val columns = prefs.getInt("columns", 4).coerceIn(3, 5)
        val screenW = resources.displayMetrics.widthPixels
        var tileW = (screenW - dp(96) - dp(8) * columns) / columns
        if (columns == 3) tileW = minOf(tileW, dp(520))
        val tileH = tileW * 9 / 16
        rowPx = tileH + dp(8)
        var index = 0
        while (index < list.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            var col = 0
            while (col < columns && index < list.size) {
                val app = list[index++]
                row.addView(appTile(app, tileH, gridContainer.childCount), LinearLayout.LayoutParams(0, tileH, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
                col++
            }
            while (col < columns) {
                row.addView(Space(this), LinearLayout.LayoutParams(0, tileH, 1f))
                col++
            }
            gridContainer.addView(row)
        }
        scrollView.post {
            if (rowPx > 0) {
                scrollView.layoutParams.height = rowPx * 2
                scrollView.requestLayout()
            }
            scrollView.post {
                val last = lastFocus.ifBlank { null }
                var target: View? = null
                var targetRow = 0
                for (r in 0 until gridContainer.childCount) {
                    val rowView = gridContainer.getChildAt(r) as? LinearLayout ?: continue
                    for (i in 0 until rowView.childCount) {
                        val v = rowView.getChildAt(i)
                        if (last != null && v.tag == last) { target = v; targetRow = r }
                    }
                }
                val row = (target ?: (gridContainer.getChildAt(0) as? LinearLayout)?.getChildAt(0))
                if (target != null) scrollView.scrollTo(0, targetRow * rowPx)
                row?.requestFocus()
            }
        }
    }

    private fun appTile(app: AppEntry, tileH: Int, rowIndex: Int): View {
        val fav = app.pkg in favorites()
        val tile = FrameLayout(this).apply {
            isFocusable = true; isFocusableInTouchMode = true; tag = app.pkg
            background = if (fav) bgFav else bgNormal
            setOnClickListener { launch(app) }
            setOnLongClickListener { showAppMenu(app); true }
            setOnFocusChangeListener { v, has ->
                v.background = when { has && fav -> bgFavFocus; has -> bgFocus; fav -> bgFav; else -> bgNormal }
                if (has) {
                    lastFocus = app.pkg
                    if (rowIndex != currentRow) { currentRow = rowIndex; snapToRow(rowIndex) }
                }
            }
        }
        val showBanner = prefs.getString("appearance", "banners") == "banners" && app.banner != null
        if (showBanner) {
            tile.addView(ImageView(this).apply {
                setImageDrawable(app.banner)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            tile.addView(ImageView(this).apply {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(tileH * 45 / 100, tileH * 45 / 100, Gravity.CENTER))
            tile.addView(TextView(this).apply {
                text = (if (fav) "★ " else "") + app.label
                textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(textColor()); setPadding(dp(8), dp(4), dp(8), dp(4))
                setShadowLayer(5f, 0f, 1f, if (dark) Color.BLACK else Color.WHITE)
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        return tile
    }

    private fun snapToRow(row: Int) {
        if (rowPx <= 0) return
        val maxRow = maxOf(0, gridContainer.childCount - 2)
        scrollView.scrollTo(0, row.coerceIn(0, maxRow) * rowPx)
    }

    private fun showAppMenu(app: AppEntry) {
        val fav = app.pkg in favorites()
        val items = arrayOf(
            if (fav) "Убрать из избранного" else "В избранное",
            "Скрыть приложение",
            "Переместить влево",
            "Переместить вправо",
            "Открыть")
        AlertDialog.Builder(this).setTitle(app.label).setItems(items) { _, i ->
            when (i) {
                0 -> { val s = favorites(); if (fav) s.remove(app.pkg) else s.add(app.pkg); prefs.edit().putStringSet("favorites", s).apply() }
                1 -> { val s = hidden(); s.add(app.pkg); prefs.edit().putStringSet("hidden", s).apply() }
                2 -> move(app.pkg, -1)
                3 -> move(app.pkg, 1)
                4 -> launch(app)
            }
            bumpRev(); renderAll()
        }.show()
    }

    private fun move(pkg: String, delta: Int) {
        val list = order().ifEmpty { apps.map { it.pkg } }.toMutableList()
        for (p in apps.map { it.pkg }) if (p !in list) list.add(p)
        val i = list.indexOf(pkg); val j = (i + delta).coerceIn(0, list.size - 1)
        if (i >= 0 && i != j) { val t = list[i]; list[i] = list[j]; list[j] = t }
        saveOrder(list)
        prefs.edit().putString("sort_mode", "manual").apply()
    }

    private fun categoryOf(pkg: String): String {
        val p = pkg.lowercase(Locale.ROOT)
        return when {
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
            startActivity(Intent(Intent.ACTION_MAIN).apply { component = app.component; addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        } catch (_: Exception) { toast("Не удалось открыть ${app.label}") }
    }

    private fun launchPackage(pkg: String) {
        try { packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { startActivity(it) } } catch (_: Exception) {}
    }

    private fun autostartIfNeeded() {
        val pkg = prefs.getString("autostart", null) ?: return
        handler.postDelayed({ launchPackage(pkg) }, 5000)
    }

    private fun openHdmi() {
        for (intent in listOf(
            Intent().setComponent(ComponentName("com.tcl.suspension", "com.tcl.suspension.ui.main.MainActivity")),
            Intent().setComponent(ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")),
            Intent(Settings.ACTION_SETTINGS))) {
            try { startActivity(intent); return } catch (_: Exception) {}
        }
        toast("Не удалось открыть входы")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun bumpRev() { rev = prefs.getInt("rev", 0) + 1; prefs.edit().putInt("rev", rev).apply() }

    // ---------------------------------------------------------------- look

    private fun isDarkNow(): Boolean = when (prefs.getString("theme_mode", "auto")) {
        "dark" -> true
        "light" -> false
        else -> { val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); h < 7 || h >= 22 }
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    private fun textColor(): Int = if (dark) Color.parseColor("#F2F7FF") else Color.parseColor("#0B1526")
    private fun mutedColor(): Int = if (dark) Color.parseColor("#9DB0CC") else Color.parseColor("#4A5A70")
    private fun accentColor(): Int = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0B7A6B")

    private fun backgroundDrawable(): Drawable {
        prefs.getString("wallpaper_uri", null)?.let { uri ->
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (opts.outWidth / sample > 1920 || opts.outHeight / sample > 1080) sample *= 2
                val bmp = contentResolver.openInputStream(Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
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

    private fun tileDrawable(focused: Boolean, favorite: Boolean): GradientDrawable {
        val d = GradientDrawable(); d.cornerRadius = dp(18).toFloat()
        d.setColor(when {
            focused && dark -> Color.parseColor("#1B3554")
            focused -> Color.parseColor("#D8EBFF")
            dark -> Color.parseColor("#101B2C")
            else -> Color.parseColor("#FFFFFF")
        })
        d.setStroke(dp(if (focused) 4 else if (favorite) 2 else 1),
            if (focused || favorite) accentColor() else if (dark) Color.parseColor("#23344D") else Color.parseColor("#C7D3E2"))
        return d
    }

    private fun scaleBanner(d: Drawable?): Drawable? {
        if (d == null) return null
        return try {
            val w = d.intrinsicWidth; val h = d.intrinsicHeight
            if (w <= 0 || h <= 0) d else {
                val targetH = dp(220)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp); d.setBounds(0, 0, w, h); d.draw(c)
                val scaled = Bitmap.createScaledBitmap(bmp, w * targetH / h, targetH, true)
                BitmapDrawable(resources, scaled)
            }
        } catch (_: Exception) { d }
    }

    private fun borderDrawable(): GradientDrawable {
        val d = GradientDrawable(); d.cornerRadius = dp(18).toFloat()
        d.setColor(Color.TRANSPARENT); d.setStroke(dp(4), accentColor()); return d
    }

    private fun chipDrawable(focused: Boolean, selected: Boolean): GradientDrawable {
        val d = GradientDrawable(); d.cornerRadius = dp(20).toFloat()
        d.setColor(when { selected -> accentColor(); dark -> Color.parseColor("#101B2C"); else -> Color.parseColor("#FFFFFF") })
        if (focused && !selected) d.setStroke(dp(2), accentColor())
        else if (!selected) d.setStroke(dp(1), if (dark) Color.parseColor("#23344D") else Color.parseColor("#C7D3E2"))
        return d
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun margin(left: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(left, 0, 0, 0) }
}
