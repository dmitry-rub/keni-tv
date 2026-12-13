package tv.keni.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SettingsActivity : Activity() {

    private var dark = true
    private var root: LinearLayout? = null

    private data class AppItem(val pkg: String, val label: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = getSharedPreferences("keni", MODE_PRIVATE)
        val test = intent.getStringExtra("keni_test")
        if (test != null && (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            val f = File(getExternalFilesDir(null), "keni-settings.json")
            if (test == "export") exportPrefs(android.net.Uri.fromFile(f)) else importPrefs(android.net.Uri.fromFile(f))
            finish(); return
        }
        dark = when (p.getString("theme_mode", "auto")) {
            "dark" -> true
            "light" -> false
            else -> { val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY); h < 7 || h >= 22 }
        }
        build()
    }

    private fun build() {
        val p = getSharedPreferences("keni", MODE_PRIVATE)
        val bg = if (dark) Color.parseColor("#08111F") else Color.parseColor("#F7FAFF")
        val fg = if (dark) Color.parseColor("#EAF2FF") else Color.parseColor("#10203A")
        val muted = if (dark) Color.parseColor("#93A7C4") else Color.parseColor("#5B6B82")
        val accent = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0E9F8A")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(24), dp(48), dp(24))
            setBackgroundColor(bg)
        }
        this.root = root
        root.addView(TextView(this).apply {
            text = "Настройки KENI TV"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
        })
        root.addView(TextView(this).apply {
            text = "Нажми BACK, чтобы вернуться"
            textSize = 14f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(14))
        })

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun section(title: String) {
            rows.addView(TextView(this).apply {
                text = title; textSize = 11f; letterSpacing = 0.16f
                setTextColor(accent); setPadding(dp(6), dp(14), 0, dp(4))
            })
        }
        section("ОФОРМЛЕНИЕ")
        rows.addView(row("Тема", when (p.getString("theme_mode", "auto")) {
            "dark" -> "Тёмная"; "light" -> "Светлая"; else -> "Авто (по времени)"
        }, fg, muted, accent) {
            val next = when (p.getString("theme_mode", "auto")) {
                "auto" -> "dark"; "dark" -> "light"; else -> "auto"
            }
            p.edit().putString("theme_mode", next).apply()
            bump(); recreate()
        })
        rows.addView(row("Размер иконок", "${p.getInt("icon_scale", 75)}%", fg, muted, accent) {
            AlertDialog.Builder(this).setTitle("Размер иконок")
                .setItems(arrayOf("60% — компактные", "75% — средние", "90% — крупные")) { _, i ->
                    p.edit().putInt("icon_scale", listOf(60, 75, 90)[i]).apply(); bump(); build()
                }.show()
        })
        rows.addView(row("Колонки", "${if (p.getInt("columns", 8) in listOf(6,8,10,12)) p.getInt("columns", 8) else 8}", fg, muted, accent) {
            val labels = arrayOf("6 — крупная", "8 — средняя", "10 — компактная", "12 — максимальная")
            val values = intArrayOf(6, 8, 10, 12)
            AlertDialog.Builder(this).setTitle("Колонки")
                .setItems(labels) { _, i ->
                    p.edit().putInt("columns", values[i]).apply(); bump(); build()
                }.show()
        })
        section("ПРИЛОЖЕНИЯ")
        rows.addView(row("Избранное", "${p.getStringSet("favorites", emptySet<String>())?.size ?: 0}", fg, muted, accent) {
            chooseFavorites(p)
        })
        rows.addView(row("Сортировка", when (p.getString("sort_mode", "favorites")) {
            "name" -> "По имени"; "manual" -> "Вручную"; else -> "Избранное сверху"
        }, fg, muted, accent) {
            AlertDialog.Builder(this).setTitle("Сортировка")
                .setItems(arrayOf("Избранное сверху", "По имени", "Вручную (перемещение)")) { _, i ->
                    p.edit().putString("sort_mode", listOf("favorites", "name", "manual")[i]).apply()
                    bump(); build()
                }.show()
        })
        rows.addView(row("Обои", "Пресет ${p.getInt("wallpaper", 0) + 1} / свой файл", fg, muted, accent) {
            val options = arrayOf("Пресет 1", "Пресет 2", "Пресет 3", "Пресет 4", "Выбрать файл", "Сбросить")
            AlertDialog.Builder(this).setTitle("Обои")
                .setItems(options) { _, i ->
                    if (i < 4) {
                        p.edit().putInt("wallpaper", i).remove("wallpaper_uri").apply()
                        bump(); build()
                    } else if (i == 4) {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                        startActivityForResult(intent, 42)
                    } else {
                        p.edit().putInt("wallpaper", 0).remove("wallpaper_uri").apply()
                        bump(); build()
                    }
                }.show()
        })
        rows.addView(row("Автозапуск", p.getString("autostart", "Выключен") ?: "Выключен", fg, muted, accent) {
            chooseAutostart(p)
        })
        rows.addView(row("Скрытые приложения", "${p.getStringSet("hidden", emptySet())?.size ?: 0}", fg, muted, accent) {
            chooseHidden(p)
        })
        section("ПОГОДА")
        rows.addView(row("Погода", if (p.getBoolean("weather_enabled", true)) "Включена" else "Выключена", fg, muted, accent) {
            p.edit().putBoolean("weather_enabled", !p.getBoolean("weather_enabled", true)).apply(); bump(); build()
        })
        rows.addView(row("Город", p.getString("weather_city", "Шелехов") ?: "Шелехов", fg, muted, accent) {
            AlertDialog.Builder(this).setTitle("Город")
                .setItems(WeatherRepo.cities.map { it.name }.toTypedArray()) { _, i ->
                    p.edit().putString("weather_city", WeatherRepo.cities[i].name).apply(); bump(); build()
                }.show()
        })
        rows.addView(row("Обновление погоды", "${p.getInt("weather_interval", 30)} мин", fg, muted, accent) {
            AlertDialog.Builder(this).setTitle("Интервал")
                .setItems(arrayOf("30 минут", "60 минут", "120 минут")) { _, i ->
                    p.edit().putInt("weather_interval", listOf(30, 60, 120)[i]).apply(); bump(); build()
                }.show()
        })
        section("СИСТЕМА")
        rows.addView(row("Пульт", "Спец. кнопки: сервис KENI", fg, muted, accent) {
            try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        })
        rows.addView(row("Диагностика", "CPU, RAM, SWAP, сеть", fg, muted, accent) {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        })
        rows.addView(row("Экспорт настроек", "Сохранить в JSON", fg, muted, accent) {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "keni-settings.json")
            }, 43)
        })
        rows.addView(row("Импорт настроек", "Загрузить из JSON", fg, muted, accent) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            }, 44)
        })
        rows.addView(row("Версия", "KENI TV 0.9.6 (build 27)", fg, muted, accent) {})
        rows.addView(row("Восстановить все скрытые", "Показать скрытые приложения", fg, muted, accent) {
            p.edit().remove("hidden").apply(); bump(); build()
        })
        rows.addView(row("Сброс настроек", "Вернуть по умолчанию", fg, muted, accent) {
            AlertDialog.Builder(this).setTitle("Сброс").setMessage("Сбросить тему, плитки, избранное и скрытые?")
                .setPositiveButton("Сбросить") { _, _ ->
                    p.edit().clear().apply()
                    bump()
                    recreate()
                }.setNegativeButton("Отмена", null).show()
        })

        rows.addView(android.widget.Space(this), LinearLayout.LayoutParams(1, dp(28)))
        val scroll = ScrollView(this).apply { addView(rows); clipToPadding = false; setPadding(0, 0, 0, dp(20)) }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun row(title: String, value: String, fg: Int, muted: Int, accent: Int, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = box(accent, false)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, has -> v.background = box(accent, has) }
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
            width = dp(360)
        })
        row.addView(TextView(this).apply {
            text = value
            textSize = 17f
            setTextColor(muted)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.setMargins(0, dp(5), 0, dp(5))
        row.layoutParams = params
        return row
    }

    private fun box(accent: Int, focused: Boolean): android.graphics.drawable.GradientDrawable {
        val d = android.graphics.drawable.GradientDrawable()
        d.cornerRadius = dp(16).toFloat()
        d.setColor(if (dark) Color.parseColor(if (focused) "#254A6B" else "#14243C")
                   else Color.parseColor(if (focused) "#C9E6FF" else "#FFFFFF"))
        d.setStroke(dp(if (focused) 5 else 1), if (focused) accent else
            (if (dark) Color.parseColor("#28405F") else Color.parseColor("#C9D8EA")))
        return d
    }

    private fun apps(): List<AppItem> {
        val pm = packageManager
        val found = LinkedHashMap<String, AppItem>()
        for (q in listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))) {
            try {
                for (ri in pm.queryIntentActivities(q, 0)) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg == packageName || found.containsKey(pkg)) continue
                    found[pkg] = AppItem(pkg, ri.loadLabel(pm).toString())
                }
            } catch (_: Exception) {
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    private fun chooseAutostart(p: android.content.SharedPreferences) {
        val list = apps()
        val labels = ArrayList<String>()
        labels.add("Выключен")
        list.forEach { labels.add(it.label) }
        AlertDialog.Builder(this).setTitle("Автозапуск при включении")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i == 0) p.edit().remove("autostart_name").remove("autostart").apply()
                else p.edit().putString("autostart", list[i - 1].pkg)
                    .putString("autostart_name", list[i - 1].label).apply()
                bump(); build()
            }.show()
    }

    private fun chooseFavorites(p: android.content.SharedPreferences) {
        val list = apps()
        val fav = p.getStringSet("favorites", emptySet<String>())?.toMutableSet() ?: mutableSetOf()
        val checked = BooleanArray(list.size) { list[it].pkg in fav }
        AlertDialog.Builder(this).setTitle("Избранное")
            .setMultiChoiceItems(list.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) fav.add(list[which].pkg) else fav.remove(list[which].pkg)
            }
            .setPositiveButton("Сохранить") { _, _ ->
                p.edit().putStringSet("favorites", fav).apply(); bump(); build()
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun chooseHidden(p: android.content.SharedPreferences) {
        val installed = apps()
        val hidden = p.getStringSet("hidden", emptySet())?.toMutableSet() ?: mutableSetOf()
        val list = installed.toMutableList()
        for (pkg in hidden) if (list.none { it.pkg == pkg }) list.add(AppItem(pkg, pkg))
        val checked = BooleanArray(list.size) { list[it].pkg in hidden }
        val labels = list.map { it.label }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Скрыть приложения")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) hidden.add(list[which].pkg) else hidden.remove(list[which].pkg)
            }
            .setPositiveButton("Сохранить") { _, _ ->
                p.edit().putStringSet("hidden", hidden).apply()
                bump(); build()
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun exportPrefs(uri: android.net.Uri) {
        val p = getSharedPreferences("keni", MODE_PRIVATE)
        val o = JSONObject()
        o.put("theme_mode", p.getString("theme_mode", "auto"))
        o.put("columns", p.getInt("columns", 4))
        o.put("wallpaper", p.getInt("wallpaper", 0))
        o.put("wallpaper_uri", p.getString("wallpaper_uri", "") ?: "")
        o.put("sort_mode", p.getString("sort_mode", "favorites"))
        o.put("autostart", p.getString("autostart", "") ?: "")
        o.put("order", p.getString("order", "") ?: "")
        o.put("last_focus", p.getString("last_focus", "") ?: "")
        val favSet: Set<String> = p.getStringSet("favorites", emptySet<String>()) ?: emptySet<String>()
        val hidSet: Set<String> = p.getStringSet("hidden", emptySet<String>()) ?: emptySet<String>()
        o.put("favorites", JSONArray(favSet.toList()))
        o.put("hidden", JSONArray(hidSet.toList()))
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(o.toString(2).toByteArray()) }
            Toast.makeText(this, "Настройки экспортированы", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { Toast.makeText(this, "Ошибка экспорта", Toast.LENGTH_SHORT).show() }
    }

    private fun importPrefs(uri: android.net.Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
            val o = JSONObject(text)
            val p = getSharedPreferences("keni", MODE_PRIVATE)
            val e = p.edit()
            if (o.has("theme_mode")) e.putString("theme_mode", o.getString("theme_mode"))
            if (o.has("columns")) e.putInt("columns", o.getInt("columns"))
            if (o.has("wallpaper")) e.putInt("wallpaper", o.getInt("wallpaper"))
            if (o.has("wallpaper_uri")) {
                val u = o.getString("wallpaper_uri")
                if (u.isNullOrBlank()) e.remove("wallpaper_uri") else e.putString("wallpaper_uri", u)
            }
            if (o.has("sort_mode")) e.putString("sort_mode", o.getString("sort_mode"))
            if (o.has("autostart")) e.putString("autostart", o.getString("autostart"))
            if (o.has("order")) e.putString("order", o.getString("order"))
            if (o.has("last_focus")) e.putString("last_focus", o.getString("last_focus"))
            for (key in listOf("favorites", "hidden")) {
                if (o.has(key)) {
                    val arr = o.getJSONArray(key); val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) set.add(arr.getString(i))
                    e.putStringSet(key, set)
                }
            }
            e.apply(); bump(); recreate()
            Toast.makeText(this, "Настройки импортированы", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { Toast.makeText(this, "Ошибка импорта", Toast.LENGTH_SHORT).show() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data?.data != null) {
            if (requestCode == 43) exportPrefs(data.data!!)
            if (requestCode == 44) importPrefs(data.data!!)
        }
        if (requestCode == 42 && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            getSharedPreferences("keni", MODE_PRIVATE).edit()
                .putString("wallpaper_uri", uri.toString()).apply()
            bump()
            build()
        }
    }

    private fun bump() {
        val p = getSharedPreferences("keni", MODE_PRIVATE)
        p.edit().putInt("rev", p.getInt("rev", 0) + 1).apply()
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
