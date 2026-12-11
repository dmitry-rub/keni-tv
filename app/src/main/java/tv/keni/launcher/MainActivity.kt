package tv.keni.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var dark = true
    private var category = "all"

    private lateinit var root: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var network: TextView
    private lateinit var bannerHost: LinearLayout
    private lateinit var gridContainer: LinearLayout
    private val chips = mutableListOf<Pair<String, TextView>>()
    private val apps = mutableListOf<AppEntry>()
    private val handler = Handler(Looper.getMainLooper())
    private var rev = 0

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

    private val netTicker = object : Runnable {
        override fun run() {
            updateNetwork()
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keni", MODE_PRIVATE)
        dark = prefs.getBoolean("dark", true)
        rev = prefs.getInt("rev", 0)
        hideSystemUi()
        buildUi()
        loadApps()
        updateClock()
        updateNetwork()
        handler.post(ticker)
        handler.post(netTicker)
        autostartIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        if (prefs.getInt("rev", 0) != rev) {
            recreate()
            return
        }
        updateNetwork()
        if (apps.isEmpty()) loadApps() else renderApps()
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
            setPadding(dp(40), dp(26), dp(40), dp(18))
            background = backgroundDrawable()
        }
        setContentView(root)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val timeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clock = TextView(this).apply {
            textSize = 58f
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

        network = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(textColor())
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = chipDrawable(false, false)
        }
        header.addView(network, marginLp(dp(8)))
        header.addView(pill(if (dark) "☀" else "☾") {
            dark = !dark
            prefs.edit().putBoolean("dark", dark).apply()
            bumpRev()
            recreate()
        }, marginLp(dp(8)))
        header.addView(pill("Настройки") { startActivity(Intent(this, SettingsActivity::class.java)) }, marginLp(dp(8)))
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        bannerHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(bannerHost, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cats = listOf(
            "all" to "Все",
            "video" to "Видео",
            "tv" to "ТВ",
            "games" to "Игры",
            "favorites" to "Избранное",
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
                setMargins(dp(0), dp(10), dp(10), dp(8))
            })
        }
        val hscroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(catRow)
        }
        root.addView(hscroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        gridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(16))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(gridContainer, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        footer.addView(pill("HDMI / Входы") { openHdmi() })
        footer.addView(pill("Настройки") { startActivity(Intent(this, SettingsActivity::class.java)) })
        footer.addView(pill("Диагностика") { startActivity(Intent(this, DiagnosticsActivity::class.java)) })
        footer.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(TextView(this).apply {
            text = "KENI TV"
            textSize = 15f
            letterSpacing = 0.14f
            setTextColor(mutedColor())
        })
        root.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        updateChips()
    }

    private fun pill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(textColor())
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = chipDrawable(false, false)
        isFocusable = true
        isFocusableInTouchMode = true
        setOnClickListener { onClick() }
        setOnFocusChangeListener { v, has -> v.background = chipDrawable(has, false) }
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
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Моб. сеть"
            else -> "Сеть"
        }
        val online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        network.text = (if (online) "● " else "○ ") + text
        network.setTextColor(if (online) accentColor() else mutedColor())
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

    private fun hidden(): MutableSet<String> =
        prefs.getStringSet("hidden", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun favorites(): MutableSet<String> =
        prefs.getStringSet("favorites", emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun visibleApps(): List<AppEntry> {
        val hidden = hidden()
        val fav = favorites()
        var list = apps.filter { it.pkg !in hidden }
        list = when (category) {
            "favorites" -> list.filter { it.pkg in fav }
            "all" -> list
            else -> list.filter { categoryOf(it.pkg) == category }
        }
        return if (prefs.getBoolean("sort_fav", true)) {
            list.sortedWith(compareByDescending<AppEntry> { it.pkg in fav }.thenBy { it.label.lowercase() })
        } else {
            list.sortedBy { it.label.lowercase() }
        }
    }

    private fun renderApps() {
        gridContainer.removeAllViews()
        bannerHost.removeAllViews()
        val list = visibleApps()
        if (category == "all" && list.isNotEmpty()) {
            bannerHost.addView(bannerTile(list.first()), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(126)).apply {
                setMargins(0, dp(6), 0, dp(4))
            })
        }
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
        for (app in list) tiles.add(appTile(app))
        if (tiles.isEmpty()) {
            gridContainer.addView(TextView(this).apply {
                text = if (category == "favorites") "Избранное пусто: удерживай OK на плитке" else "Здесь пока нет приложений"
                textSize = 18f
                setTextColor(mutedColor())
                setPadding(dp(8), dp(30), dp(8), dp(8))
            })
            return
        }
        val columns = prefs.getInt("columns", 4).coerceIn(3, 5)
        val tileHeight = when (columns) {
            3 -> 176
            5 -> 128
            else -> 152
        }
        var index = 0
        while (index < tiles.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            var col = 0
            while (col < columns && index < tiles.size) {
                row.addView(tiles[index++], LinearLayout.LayoutParams(0, dp(tileHeight), 1f).apply {
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                })
                col++
            }
            while (col < columns) {
                row.addView(Space(this), LinearLayout.LayoutParams(0, dp(tileHeight), 1f))
                col++
            }
            gridContainer.addView(row)
        }
        gridContainer.post {
            (gridContainer.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.requestFocus()
        }
    }

    private fun bannerTile(app: AppEntry): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = true
        isFocusableInTouchMode = true
        setPadding(dp(24), dp(14), dp(24), dp(14))
        background = bannerDrawable(false)
        setOnClickListener { launch(app) }
        setOnFocusChangeListener { v, has ->
            v.background = bannerDrawable(has)
            v.scaleX = if (has) 1.01f else 1f
            v.scaleY = if (has) 1.01f else 1f
        }
        addView(ImageView(this@MainActivity).apply {
            setImageDrawable(app.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(74), dp(74)))
        val textBox = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, 0, 0)
        }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "РЕКОМЕНДУЕМ"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(if (dark) Color.parseColor("#9FF3E4") else Color.parseColor("#0B6B5D"))
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = app.label
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor())
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Нажми OK, чтобы открыть"
            textSize = 14f
            setTextColor(mutedColor())
        })
        addView(textBox)
    }

    private fun appTile(app: AppEntry): View {
        val fav = app.pkg in favorites()
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(10), dp(12), dp(10), dp(10))
            background = tileDrawable(false, fav)
            setOnClickListener { launch(app) }
            setOnLongClickListener {
                val set = favorites()
                if (set.contains(app.pkg)) set.remove(app.pkg) else set.add(app.pkg)
                prefs.edit().putStringSet("favorites", set).apply()
                bumpRev()
                toast(if (app.pkg in set) "В избранном: ${app.label}" else "Убрано из избранного")
                renderApps()
                true
            }
            setOnFocusChangeListener { v, has ->
                v.background = tileDrawable(has, fav)
                v.scaleX = if (has) 1.055f else 1f
                v.scaleY = if (has) 1.055f else 1f
                v.elevation = if (has) dp(10).toFloat() else 0f
            }
        }
        tile.addView(ImageView(this).apply {
            setImageDrawable(app.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(54), dp(54)))
        tile.addView(TextView(this).apply {
            text = (if (fav) "★ " else "") + app.label
            textSize = 16f
            gravity = Gravity.CENTER
            maxLines = 2
            setTextColor(textColor())
            setPadding(0, dp(8), 0, 0)
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return tile
    }

    private fun specialTile(label: String, iconRes: Int, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(10), dp(12), dp(10), dp(10))
            background = tileDrawable(false, false)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, has ->
                v.background = tileDrawable(has, false)
                v.scaleX = if (has) 1.055f else 1f
                v.scaleY = if (has) 1.055f else 1f
            }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(54), dp(54)))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 16f
                gravity = Gravity.CENTER
                maxLines = 2
                setTextColor(textColor())
                setPadding(0, dp(8), 0, 0)
            })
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
        } catch (_: Exception) {
            toast("Не удалось открыть ${app.label}")
        }
    }

    private fun launchPackage(pkg: String) {
        try {
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (_: Exception) {
        }
    }

    private fun autostartIfNeeded() {
        val pkg = prefs.getString("autostart", null) ?: return
        handler.postDelayed({ launchPackage(pkg) }, 5000)
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun openHdmi() {
        val candidates = listOf(
            Intent().setComponent(ComponentName(
                "com.tcl.suspension", "com.tcl.suspension.ui.main.MainActivity")),
            Intent().setComponent(ComponentName(
                "com.android.tv.settings", "com.android.tv.settings.MainSettings")),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        toast("Не удалось открыть входы")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun bumpRev() {
        rev = prefs.getInt("rev", 0) + 1
        prefs.edit().putInt("rev", rev).apply()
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

    private fun backgroundDrawable(): Drawable {
        prefs.getString("wallpaper_uri", null)?.let { uri ->
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                var sample = 1
                while (opts.outWidth / sample > 1920 || opts.outHeight / sample > 1080) sample *= 2
                val decode = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = contentResolver.openInputStream(android.net.Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it, null, decode)
                }
                if (bmp != null) return BitmapDrawable(resources, bmp)
            } catch (_: Exception) {
            }
        }
        val preset = prefs.getInt("wallpaper", 0)
        val colors = when (preset) {
            1 -> if (dark) intArrayOf(Color.parseColor("#0B132B"), Color.parseColor("#1C2541"), Color.parseColor("#0B132B"))
                 else intArrayOf(Color.parseColor("#F3F7FF"), Color.parseColor("#DCE7F7"), Color.parseColor("#F3F7FF"))
            2 -> if (dark) intArrayOf(Color.parseColor("#101820"), Color.parseColor("#1F3B32"), Color.parseColor("#101820"))
                 else intArrayOf(Color.parseColor("#F4FBF6"), Color.parseColor("#DDF1E4"), Color.parseColor("#F4FBF6"))
            3 -> if (dark) intArrayOf(Color.parseColor("#1A1024"), Color.parseColor("#3B1F3F"), Color.parseColor("#1A1024"))
                 else intArrayOf(Color.parseColor("#FBF5FF"), Color.parseColor("#EEDFF6"), Color.parseColor("#FBF5FF"))
            else -> if (dark) intArrayOf(Color.parseColor("#08111F"), Color.parseColor("#10233F"), Color.parseColor("#08111F"))
                    else intArrayOf(Color.parseColor("#F7FAFF"), Color.parseColor("#DCE8F7"), Color.parseColor("#F7FAFF"))
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun tileDrawable(focused: Boolean, favorite: Boolean): GradientDrawable {
        val d = GradientDrawable()
        d.cornerRadius = dp(20).toFloat()
        d.setColor(
            when {
                focused && dark -> Color.parseColor("#1E3A5C")
                focused -> Color.parseColor("#DCEEFF")
                dark -> Color.parseColor("#14243C")
                else -> Color.parseColor("#FFFFFF")
            }
        )
        d.setStroke(
            dp(if (focused) 4 else if (favorite) 2 else 1),
            if (focused || favorite) accentColor()
            else if (dark) Color.parseColor("#28405F") else Color.parseColor("#C9D8EA")
        )
        return d
    }

    private fun bannerDrawable(focused: Boolean): GradientDrawable {
        val colors = if (dark) intArrayOf(
            Color.parseColor(if (focused) "#1E4B5A" else "#163744"),
            Color.parseColor("#0E2233")
        ) else intArrayOf(
            Color.parseColor(if (focused) "#C9F3EA" else "#E3F7F2"),
            Color.parseColor("#F7FBFF")
        )
        val d = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors)
        d.cornerRadius = dp(24).toFloat()
        d.setStroke(dp(if (focused) 4 else 1), accentColor())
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
        if (focused && !selected) d.setStroke(dp(2), accentColor())
        else if (!selected) d.setStroke(dp(1), if (dark) Color.parseColor("#28405F") else Color.parseColor("#C9D8EA"))
        return d
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun marginLp(left: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(left, 0, 0, 0)
        }
}
