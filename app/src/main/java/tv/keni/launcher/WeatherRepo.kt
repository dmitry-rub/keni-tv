package tv.keni.launcher

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WeatherRepo {

    data class City(val name: String, val lat: Double, val lon: Double)
    data class Hour(val time: String, val temp: Int, val code: Int, val precip: Int)
    data class Day(val date: String, val min: Int, val max: Int, val code: Int, val precip: Int)
    data class Data(
        val city: String, val temp: Int, val code: Int, val desc: String,
        val feels: Int, val humidity: Int, val wind: Int, val precip: Int,
        val updated: Long, val hourly: List<Hour>, val daily: List<Day>,
    )

    val cities = listOf(
        City("Шелехов", 52.213, 104.100),
        City("Иркутск", 52.286, 104.280),
        City("Москва", 55.755, 37.617),
        City("Санкт-Петербург", 59.939, 30.316),
        City("Новосибирск", 55.030, 82.920),
        City("Владивосток", 43.116, 131.885),
        City("Красноярск", 56.009, 92.872),
        City("Улан-Удэ", 51.834, 107.584),
    )

    fun cityByName(name: String?): City = cities.firstOrNull { it.name == name } ?: cities[0]

    fun load(context: Context): Data? {
        val raw = context.getSharedPreferences("keni", Context.MODE_PRIVATE)
            .getString("weather_json", null) ?: return null
        return try { parse(JSONObject(raw)) } catch (_: Exception) { null }
    }

    fun updated(context: Context): Long =
        context.getSharedPreferences("keni", Context.MODE_PRIVATE).getLong("weather_ts", 0L)

    fun refresh(context: Context, cityName: String?, callback: (Data?) -> Unit) {
        val city = cityByName(cityName)
        Thread {
            val data = try { fetch(city) } catch (_: Exception) { null }
            if (data != null) {
                val p = context.getSharedPreferences("keni", Context.MODE_PRIVATE)
                p.edit().putString("weather_json", toJson(data))
                    .putLong("weather_ts", data.updated)
                    .putString("weather_last_text", "${data.city} ${data.temp}° ${icon(data.code)}").apply()
            }
            callback(data)
        }.start()
    }

    private fun fetch(city: City): Data {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${city.lat}&longitude=${city.lon}" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,precipitation_probability" +
            "&hourly=temperature_2m,weather_code,precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=6"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "KENI-TV/0.9")
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return parse(JSONObject(body), city.name)
    }

    private fun parse(root: JSONObject, cityName: String? = null): Data {
        val cur = root.getJSONObject("current")
        val code = cur.optInt("weather_code", 0)
        val temp = cur.optDouble("temperature_2m", 0.0).toInt()
        val hourly = mutableListOf<Hour>()
        val h = root.optJSONObject("hourly")
        if (h != null) {
            val times = h.getJSONArray("time")
            val temps = h.getJSONArray("temperature_2m")
            val codes = h.getJSONArray("weather_code")
            val prec = h.optJSONArray("precipitation_probability")
            val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date())
            for (i in 0 until minOf(times.length(), 24)) {
                val t = times.getString(i)
                if (t < now) continue
                hourly.add(Hour(t.substringAfter('T'), temps.getDouble(i).toInt(), codes.getInt(i),
                    prec?.optInt(i, 0) ?: 0))
                if (hourly.size >= 12) break
            }
        }
        val daily = mutableListOf<Day>()
        val d = root.optJSONObject("daily")
        if (d != null) {
            val dates = d.getJSONArray("time")
            val maxs = d.getJSONArray("temperature_2m_max")
            val mins = d.getJSONArray("temperature_2m_min")
            val codes = d.getJSONArray("weather_code")
            val prec = d.optJSONArray("precipitation_probability_max")
            for (i in 0 until minOf(dates.length(), 5)) {
                daily.add(Day(dates.getString(i), mins.getDouble(i).toInt(), maxs.getDouble(i).toInt(),
                    codes.getInt(i), prec?.optInt(i, 0) ?: 0))
            }
        }
        return Data(
            city = cityName ?: "Город",
            temp = temp, code = code, desc = describe(code),
            feels = cur.optDouble("apparent_temperature", temp.toDouble()).toInt(),
            humidity = cur.optInt("relative_humidity_2m", 0),
            wind = cur.optDouble("wind_speed_10m", 0.0).toInt(),
            precip = cur.optInt("precipitation_probability", 0),
            updated = System.currentTimeMillis(), hourly = hourly, daily = daily,
        )
    }

    private fun toJson(d: Data): String = JSONObject().apply {
        put("city", d.city); put("temp", d.temp); put("code", d.code); put("desc", d.desc)
        put("feels", d.feels); put("humidity", d.humidity); put("wind", d.wind)
        put("precip", d.precip); put("updated", d.updated)
        put("hourly", org.json.JSONArray().apply {
            d.hourly.forEach { put(JSONObject().apply { put("time", it.time); put("temp", it.temp); put("code", it.code); put("precip", it.precip) }) }
        })
        put("daily", org.json.JSONArray().apply {
            d.daily.forEach { put(JSONObject().apply { put("date", it.date); put("min", it.min); put("max", it.max); put("code", it.code); put("precip", it.precip) }) }
        })
    }.toString()

    fun describe(code: Int): String = when (code) {
        0 -> "Ясно"; 1 -> "Преимущественно ясно"; 2 -> "Переменная облачность"; 3 -> "Пасмурно"
        45, 48 -> "Туман"; 51, 53, 55 -> "Морось"; 56, 57 -> "Ледяная морось"
        61, 63, 65 -> "Дождь"; 66, 67 -> "Ледяной дождь"; 71, 73, 75 -> "Снег"
        77 -> "Снежные зёрна"; 80, 81, 82 -> "Ливень"; 85, 86 -> "Снегопад"
        95 -> "Гроза"; 96, 99 -> "Гроза с градом"; else -> "Погода"
    }

    fun icon(code: Int): String = when (code) {
        0 -> "☀"; 1, 2 -> "⛅"; 3 -> "☁"; 45, 48 -> "🌫"
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "🌧"
        71, 73, 75, 77, 85, 86 -> "❄"; 95, 96, 99 -> "⛈"; else -> "🌤"
    }

    fun time(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
}
