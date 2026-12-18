package nl.aircraftwidget

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One aircraft in the air, as the widget shows it. */
data class Plane(
    val id: String,
    val callsign: String,
    val type: String,
    val altFt: Int,
    val speedKt: Int?,
    val track: Int,
    val trend: Trend,
    val lat: Double,
    val lon: Double,
    val km: Double,
    val bearing: Int,
)

enum class Trend(val word: String, val arrow: String) { UP("stijgt", "↗"), DOWN("daalt", "↘"), LEVEL("kruist", "→") }

/** What the widget draws: the time of the positions, where you were, and the nearest aircraft (nearest first). */
data class Snapshot(val at: Long, val meLat: Double, val meLon: Double, val planes: List<Plane>, val total: Int) {
    fun toJson(): String = JSONObject().apply {
        put("at", at); put("meLat", meLat); put("meLon", meLon); put("total", total)
        put("planes", JSONArray().apply {
            planes.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id); put("cs", p.callsign); put("type", p.type); put("alt", p.altFt)
                    put("kt", p.speedKt ?: -1); put("trk", p.track); put("trend", p.trend.name)
                    put("lat", p.lat); put("lon", p.lon); put("km", p.km); put("brg", p.bearing)
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(s: String?): Snapshot? = try {
            if (s.isNullOrEmpty()) null else JSONObject(s).let { o ->
                val arr = o.getJSONArray("planes")
                Snapshot(o.getLong("at"), o.getDouble("meLat"), o.getDouble("meLon"),
                    (0 until arr.length()).map { i ->
                        val p = arr.getJSONObject(i)
                        Plane(p.getString("id"), p.getString("cs"), p.optString("type"), p.getInt("alt"),
                            p.getInt("kt").takeIf { it >= 0 }, p.getInt("trk"), Trend.valueOf(p.getString("trend")),
                            p.getDouble("lat"), p.getDouble("lon"), p.getDouble("km"), p.getInt("brg"))
                    }, o.optInt("total", arr.length()))
            }
        } catch (e: Exception) {
            null
        }
    }
}

object Geo {
    private fun rad(d: Double) = Math.toRadians(d)

    fun distanceKm(a: Double, b: Double, c: Double, d: Double): Double {
        val x = sin(rad(c - a) / 2).let { it * it } + cos(rad(a)) * cos(rad(c)) * sin(rad(d - b) / 2).let { it * it }
        return 12742 * asin(sqrt(x))
    }

    fun bearing(a: Double, b: Double, c: Double, d: Double): Int {
        val y = sin(rad(d - b)) * cos(rad(c))
        val x = cos(rad(a)) * sin(rad(c)) - sin(rad(a)) * cos(rad(c)) * cos(rad(d - b))
        return ((Math.toDegrees(atan2(y, x)) + 360) % 360).roundToInt()
    }

    private val COMPASS = listOf("N", "NO", "O", "ZO", "Z", "ZW", "W", "NW")
    private val ARROWS = listOf("↑", "↗", "→", "↘", "↓", "↙", "←", "↖")
    fun compass(bearing: Int) = COMPASS[((bearing + 22) / 45) % 8]
    fun arrow(bearing: Int) = ARROWS[((bearing + 22) / 45) % 8]
}

object AdsbSource {
    private const val SOURCE = "https://api.adsb.lol/v2/point/"

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "AircraftWidget/1.0 (Android)")
        c.setRequestProperty("Accept", "application/json")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code van adsb.lol")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Aircraft within 40 nautical miles, nearest 12 in the air. One retry after a short pause. */
    fun fetch(lat: Double, lon: Double): Snapshot {
        val url = SOURCE + String.format(Locale.US, "%.2f/%.2f/40", lat, lon)
        val body = try { get(url) } catch (e: Exception) { Thread.sleep(1500); get(url) }
        val root = JSONObject(body)
        val ac = root.getJSONArray("ac")
        val all = (0 until ac.length()).mapNotNull { i ->
            val a = ac.getJSONObject(i)
            if (!a.has("lat") || !a.has("lon")) return@mapNotNull null
            val alt = a.opt("alt_baro")
            if (alt !is Number) return@mapNotNull null   // "ground" or missing: not in the air
            val pLat = a.getDouble("lat")
            val pLon = a.getDouble("lon")
            val rate = when {
                a.has("baro_rate") -> a.optDouble("baro_rate", 0.0)
                a.has("geom_rate") -> a.optDouble("geom_rate", 0.0)
                else -> 0.0
            }
            val hex = a.optString("hex")
            Plane(
                id = hex,
                callsign = a.optString("flight").trim().ifEmpty { a.optString("r").ifEmpty { hex.uppercase() } },
                type = a.optString("t"),
                altFt = (alt.toDouble() / 100).roundToInt() * 100,
                speedKt = if (a.has("gs")) a.getDouble("gs").roundToInt() else null,
                track = a.optDouble("track", a.optDouble("true_heading", 0.0)).roundToInt(),
                trend = if (rate > 300) Trend.UP else if (rate < -300) Trend.DOWN else Trend.LEVEL,
                lat = pLat, lon = pLon,
                km = Geo.distanceKm(lat, lon, pLat, pLon),
                bearing = Geo.bearing(lat, lon, pLat, pLon),
            )
        }.sortedBy { it.km }
        val now = root.optLong("now", System.currentTimeMillis()).let { if (it < 1_000_000_000_000L) it * 1000 else it }
        return Snapshot(now, lat, lon, all.take(12), all.size)
    }
}
