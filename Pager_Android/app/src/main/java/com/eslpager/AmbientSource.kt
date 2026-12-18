package com.eslpager

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.BatteryManager
import android.provider.CalendarContract
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Collects what the pager's clock screen shows next to the time: phone battery,
 * next calendar event and the weather. Pushes it whenever it changes.
 */
class AmbientSource(private val context: Context, private val prefs: Prefs, private val push: (Ambient) -> Unit) {
    private val tag = "Ambient"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _value = MutableStateFlow(Ambient())
    val value: StateFlow<Ambient> = _value.asStateFlow()

    private var phoneBattery: Int? = null
    private var weather: Weather? = null
    private var weatherAtMs = 0L

    fun start() {
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level < 0) return
                val pct = level * 100 / scale
                val old = phoneBattery
                // the pager only needs coarse steps; every percent would cost refreshes
                if (old == null || kotlin.math.abs(pct - old) >= 5 || (pct <= Protocol.BATTERY_LOW) != (old <= Protocol.BATTERY_LOW)) {
                    phoneBattery = pct
                    refresh(fetchWeather = false)
                }
            }
        }, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        scope.launch {
            while (true) {
                refreshNow(fetchWeather = true)
                delay(15 * 60_000L)
            }
        }
    }

    /** Settings changed or a permission was granted. */
    fun refresh(fetchWeather: Boolean = true) {
        scope.launch { refreshNow(fetchWeather) }
    }

    private fun refreshNow(fetchWeather: Boolean) {
        val s = prefs.value
        if (s.weather && fetchWeather && System.currentTimeMillis() - weatherAtMs > 30 * 60_000L) {
            fetchWeather()?.let { weather = it; weatherAtMs = System.currentTimeMillis() }
        }
        val a = Ambient(
            phoneBattery = if (s.phoneBattery) phoneBattery else null,
            weather = if (s.weather) weather else null,
            event = if (s.calendar) nextEvent() else null,
        )
        if (a != _value.value) {
            _value.value = a
            push(a)
        }
    }

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Next event in the coming 24 h that has not started yet ("14:30 Standup", "Tue 09:00 Dentist"). */
    private fun nextEvent(): String? {
        if (!granted(Manifest.permission.READ_CALENDAR)) return null
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + 24 * 3600_000L)
        }.build()
        val cols = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY)
        return try {
            context.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(0) ?: continue
                    val begin = c.getLong(1)
                    if (c.getInt(2) != 0 || begin < now) continue
                    return@use formatEvent(title, begin, now)
                }
                null
            }
        } catch (e: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchWeather(): Weather? {
        if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time } ?: return null
        // about 1 km precision is plenty for the weather
        val url = String.format(Locale.US, WEATHER_URL, loc.latitude, loc.longitude)
        return try {
            val con = URL(url).openConnection() as HttpURLConnection
            con.connectTimeout = 10_000
            con.readTimeout = 10_000
            val text = con.inputStream.bufferedReader().use { it.readText() }
            con.disconnect()
            parseWeather(text, loc.latitude)
        } catch (e: Exception) {
            Log.w(tag, "weather: $e")
            null
        }
    }

    companion object {
        const val WEATHER_URL = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code,cloud_cover," +
            "wind_speed_10m,wind_direction_10m,wind_gusts_10m,visibility,snow_depth" +
            "&hourly=precipitation_probability&daily=sunrise,sunset,temperature_2m_min,temperature_2m_max,uv_index_max" +
            "&timezone=auto&forecast_days=1"

        /** Open-Meteo answer to the clock screen weather and the pet scene. */
        fun parseWeather(json: String, latitude: Double = 50.0, nowMs: Long = System.currentTimeMillis()): Weather? = runCatching {
            val root = JSONObject(json)
            val cur = root.getJSONObject("current")
            val code = cur.getInt("weather_code")
            val temp = Math.round(cur.getDouble("temperature_2m")).toInt()
            val scene = runCatching { parseScene(root, latitude, nowMs) }.getOrNull()
            Weather(Icons.forWeatherCode(code), temp, scene)
        }.getOrNull()

        private fun parseScene(root: JSONObject, latitude: Double, nowMs: Long): Scene {
            val cur = root.getJSONObject("current")
            val daily = root.getJSONObject("daily") // only the full request makes a scene
            fun d(name: String): Double? = daily?.optJSONArray(name)?.let { if (it.length() > 0 && !it.isNull(0)) it.getDouble(0) else null }
            fun dayMinutes(name: String): Int = daily?.optJSONArray(name)?.optString(0)?.let { minutesOf(it) } ?: 0
            fun c(name: String): Double? = if (cur.has(name) && !cur.isNull(name)) cur.getDouble(name) else null
            val (kind, intensity) = Sky.forWeatherCode(cur.getInt("weather_code"))
            val wind = c("wind_speed_10m") ?: 0.0
            // the direction the wind comes from; the scene wants where it blows to
            val from = Math.toRadians(c("wind_direction_10m") ?: 0.0)
            val windX = Math.round(-wind * Math.sin(from)).toInt()
            // rain chance: the worst of the next three hours
            var chance = 0
            root.optJSONObject("hourly")?.let { h ->
                val times = h.optJSONArray("time")
                val probs = h.optJSONArray("precipitation_probability")
                val nowHour = cur.optString("time").take(13)
                if (times != null && probs != null) {
                    val start = (0 until times.length()).firstOrNull { times.getString(it).take(13) >= nowHour } ?: 0
                    for (i in start until minOf(start + 3, probs.length())) if (!probs.isNull(i)) chance = maxOf(chance, probs.getInt(i))
                }
            }
            val month = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.MONTH) // 0 = Jan
            return Scene(
                kind = kind,
                intensity = intensity,
                cloud = (c("cloud_cover") ?: 0.0).toInt(),
                windKmh = Math.round(wind).toInt(),
                gustKmh = Math.round(c("wind_gusts_10m") ?: wind).toInt(),
                windX = windX,
                feelsC = Math.round(c("apparent_temperature") ?: c("temperature_2m") ?: 15.0).toInt(),
                humidity = (c("relative_humidity_2m") ?: 50.0).toInt(),
                visibility100m = ((c("visibility") ?: 25500.0) / 100).toInt().coerceIn(0, 255),
                sunriseMin = dayMinutes("sunrise"),
                sunsetMin = dayMinutes("sunset"),
                minC = d("temperature_2m_min")?.let { Math.round(it).toInt() },
                maxC = d("temperature_2m_max")?.let { Math.round(it).toInt() },
                rainChance = chance,
                uv = Math.round(d("uv_index_max") ?: 0.0).toInt(),
                snowCm = Math.round((c("snow_depth") ?: 0.0) * 100).toInt(),
                moonAge = moonAge(nowMs),
                season = season(month, latitude),
                isDay = (c("is_day") ?: 1.0) != 0.0,
            )
        }

        /** "2026-12-18T07:54" -> minutes after midnight. */
        fun minutesOf(iso: String): Int? {
            val t = iso.substringAfter('T', "")
            if (t.length < 5) return null
            return t.substring(0, 2).toIntOrNull()?.let { h -> t.substring(3, 5).toIntOrNull()?.let { h * 60 + it } }
        }

        /** Days since the last new moon, 0..29 (mean synodic month from the new moon of 2000-01-06 18:14 UTC). */
        fun moonAge(nowMs: Long): Int {
            val days = (nowMs - 947182440000L) / 86_400_000.0
            val age = ((days % 29.530588853) + 29.530588853) % 29.530588853
            return age.toInt().coerceIn(0, 29)
        }

        /** Meteorological seasons, flipped south of the equator: 0 spring, 1 summer, 2 autumn, 3 winter. */
        fun season(month0: Int, latitude: Double): Int {
            val north = ((month0 + 10) / 3) % 4 // Mar..May = 0
            return if (latitude >= 0) north else (north + 2) % 4
        }

        fun formatEvent(title: String, begin: Long, now: Long): String {
            val a = Calendar.getInstance().apply { timeInMillis = now }
            val b = Calendar.getInstance().apply { timeInMillis = begin }
            val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            val time = SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.ENGLISH).format(Date(begin))
            return "$time ${title.trim()}"
        }
    }
}
