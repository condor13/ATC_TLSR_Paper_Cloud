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
        val url = String.format(
            Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code",
            loc.latitude, loc.longitude,
        )
        return try {
            val con = URL(url).openConnection() as HttpURLConnection
            con.connectTimeout = 10_000
            con.readTimeout = 10_000
            val text = con.inputStream.bufferedReader().use { it.readText() }
            con.disconnect()
            parseWeather(text)
        } catch (e: Exception) {
            Log.w(tag, "weather: $e")
            null
        }
    }

    companion object {
        fun parseWeather(json: String): Weather? = runCatching {
            val cur = JSONObject(json).getJSONObject("current")
            Weather(Icons.forWeatherCode(cur.getInt("weather_code")), Math.round(cur.getDouble("temperature_2m")).toInt())
        }.getOrNull()

        fun formatEvent(title: String, begin: Long, now: Long): String {
            val a = Calendar.getInstance().apply { timeInMillis = now }
            val b = Calendar.getInstance().apply { timeInMillis = begin }
            val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            val time = SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.ENGLISH).format(Date(begin))
            return "$time ${title.trim()}"
        }
    }
}
