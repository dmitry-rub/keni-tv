package tv.keni.launcher

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale

class DiagnosticsActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val values = LinkedHashMap<String, TextView>()
    private var lastCpuTotal = 0L
    private var lastCpuIdle = 0L

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = getSharedPreferences("keni", MODE_PRIVATE).getBoolean("dark", true)
        val bg = if (dark) Color.parseColor("#08111F") else Color.parseColor("#F7FAFF")
        val fg = if (dark) Color.parseColor("#EAF2FF") else Color.parseColor("#10203A")
        val muted = if (dark) Color.parseColor("#93A7C4") else Color.parseColor("#5B6B82")
        val accent = if (dark) Color.parseColor("#4DE2C5") else Color.parseColor("#0E9F8A")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(24), dp(48), dp(24))
            setBackgroundColor(bg)
        }
        root.addView(TextView(this).apply {
            text = "Диагностика"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
        })
        root.addView(TextView(this).apply {
            text = "Обновляется только на этой странице"
            textSize = 14f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(12))
        })

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (key in listOf("CPU", "RAM", "SWAP", "Накопитель", "Температура", "Сеть", "Аптайм", "Разрешение")) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, dp(9))
            }
            row.addView(TextView(this).apply {
                text = key
                textSize = 16f
                setTextColor(muted)
                width = dp(190)
            })
            val value = TextView(this).apply {
                text = "…"
                textSize = 17f
                setTextColor(fg)
            }
            row.addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            values[key] = value
            rows.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(rows) }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(TextView(this).apply {
            text = "Нажми BACK, чтобы вернуться"
            textSize = 14f
            setTextColor(accent)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    private fun refresh() {
        val mem = File("/proc/meminfo").readLines().mapNotNull {
            val p = it.split(":")
            if (p.size == 2) p[0].trim() to p[1].trim().split(Regex("\\s+"))[0].toLongOrNull() else null
        }.toMap()
        val total = (mem["MemTotal"] ?: 0) / 1024
        val avail = (mem["MemAvailable"] ?: 0) / 1024
        values["RAM"]?.text = "${avail} МБ свободно из ${total} МБ (${pct(avail, total)}%)"

        val swapTotal = (mem["SwapTotal"] ?: 0) / 1024
        val swapFree = (mem["SwapFree"] ?: 0) / 1024
        values["SWAP"]?.text = if (swapTotal == 0L) "нет"
        else "${swapTotal - swapFree} МБ занято из $swapTotal МБ"

        val cpu = cpuUsage()
        values["CPU"]?.text = if (cpu < 0) "н/д" else "$cpu% (${Runtime.getRuntime().availableProcessors()} ядра)"

        val stat = StatFs(filesDir.path)
        val free = stat.availableBytes / 1048576
        val all = stat.totalBytes / 1048576
        values["Накопитель"]?.text = "$free МБ свободно из $all МБ"

        values["Температура"]?.text = temperature()

        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        values["Сеть"]?.text = when {
            caps == null -> "нет подключения"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val rssi = try { wifi?.connectionInfo?.rssi } catch (_: Exception) { null }
                "Wi-Fi" + if (rssi != null) " · $rssi дБм" else ""
            }
            else -> "подключено"
        }

        val up = SystemClock.elapsedRealtime() / 1000
        values["Аптайм"]?.text = "${up / 86400} д ${(up % 86400) / 3600} ч ${(up % 3600) / 60} мин"
        values["Разрешение"]?.text = "${resources.displayMetrics.widthPixels}×${resources.displayMetrics.heightPixels}"
    }

    private fun cpuUsage(): Int {
        val line = try {
            File("/proc/stat").readLines().firstOrNull { it.startsWith("cpu ") } ?: return -1
        } catch (_: Exception) {
            return -1
        }
        val parts = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return 0
        val idle = parts[3] + (parts.getOrNull(4) ?: 0)
        val total = parts.sum()
        val dTotal = total - lastCpuTotal
        val dIdle = idle - lastCpuIdle
        lastCpuTotal = total
        lastCpuIdle = idle
        if (dTotal <= 0) return 0
        return ((dTotal - dIdle) * 100 / dTotal).toInt().coerceIn(0, 100)
    }

    private fun temperature(): String {
        val temps = mutableListOf<Float>()
        for (i in 0..15) {
            try {
                val t = File("/sys/class/thermal/thermal_zone$i/temp").readText().trim().toFloat()
                temps.add(if (t > 1000) t / 1000 else t)
            } catch (_: Exception) {
            }
        }
        if (temps.isEmpty()) return "н/д"
        return String.format(Locale.US, "%.1f °C", temps.maxOrNull())
    }

    private fun pct(v: Long, total: Long): Long = if (total == 0L) 0 else v * 100 / total
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
