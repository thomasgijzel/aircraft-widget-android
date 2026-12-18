package nl.aircraftwidget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws a 512 x 512 px map from 2 x 2 Esri street map tiles (no key needed), at the closest zoom
 * at which both you and the nearest aircraft fit with a margin, with the other aircraft as dots.
 */
object MapRenderer {
    private const val SIZE = 512
    private const val PAD = 40.0
    private const val NAVY = 0xFF1B3D9C.toInt()

    private data class Px(val x: Double, val y: Double)

    private fun world(lat: Double, lon: Double, z: Int): Px {
        val n = 256.0 * (1 shl z)
        val s = sin(Math.toRadians(max(-85.0, min(85.0, lat))))
        return Px((lon + 180) / 360 * n, (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * n)
    }

    /** The first tile of a 2-tile block that holds lo..hi with the margin, or null. */
    private fun place(lo: Double, hi: Double): Int? {
        val t = Math.floorDiv((lo - PAD).toLong(), 256L).toInt()
        return if (hi + PAD <= (t + 2) * 256.0) t else null
    }

    private fun tile(z: Int, x: Int, y: Int): Bitmap? = try {
        val url = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "AircraftWidget/1.0 (Android)")
        try {
            if (c.responseCode in 200..299) c.inputStream.use { BitmapFactory.decodeStream(it) } else null
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    fun render(snap: Snapshot): Bitmap? {
        val p = snap.planes.firstOrNull() ?: return null
        var z = 16
        var tx: Int? = null
        var ty: Int? = null
        var a = world(snap.meLat, snap.meLon, z)
        var b = world(p.lat, p.lon, z)
        while (z >= 3) {
            a = world(snap.meLat, snap.meLon, z)
            b = world(p.lat, p.lon, z)
            tx = place(min(a.x, b.x), max(a.x, b.x))
            ty = place(min(a.y, b.y), max(a.y, b.y))
            if (tx != null && ty != null) break
            z--
        }
        if (tx == null || ty == null) return null
        val n = 1 shl z
        val ty0 = max(0, min(n - 2, ty))

        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(0xFFE8EEF5.toInt())
        var tiles = 0
        for (i in 0..1) for (j in 0..1) {
            val t = tile(z, ((tx + i) % n + n) % n, ty0 + j) ?: continue
            cv.drawBitmap(t, null, RectF(i * 256f, j * 256f, i * 256f + 256f, j * 256f + 256f), null)
            tiles++
        }
        if (tiles == 0) return null

        fun at(q: Px) = Px(q.x - tx * 256.0, q.y - ty0 * 256.0)
        val me = at(a)
        val pl = at(b)

        // The other aircraft as small dots.
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NAVY }
        snap.planes.drop(1).forEach { q ->
            val o = at(world(q.lat, q.lon, z))
            if (o.x in 6.0..(SIZE - 6.0) && o.y in 6.0..(SIZE - 6.0)) cv.drawCircle(o.x.toFloat(), o.y.toFloat(), 6f, dot)
        }
        // A dashed line from you to the aircraft.
        val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = NAVY; style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
            pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
        }
        cv.drawLine(me.x.toFloat(), me.y.toFloat(), pl.x.toFloat(), pl.y.toFloat(), dash)
        // You: a blue dot with a white ring.
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        cv.drawCircle(me.x.toFloat(), me.y.toFloat(), 14f, white)
        cv.drawCircle(me.x.toFloat(), me.y.toFloat(), 9f, dot)
        // The aircraft: an airplane on a white disc, turned to its track.
        cv.drawCircle(pl.x.toFloat(), pl.y.toFloat(), 26f, white)
        cv.save()
        cv.translate(pl.x.toFloat(), pl.y.toFloat())
        cv.rotate(p.track.toFloat())
        cv.drawPath(plane(), dot)
        cv.restore()
        // Attribution.
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111E3B.toInt(); textSize = 20f }
        val label = "Kaart © Esri"
        val w = text.measureText(label)
        cv.drawRoundRect(RectF(10f, SIZE - 42f, 10f + w + 16f, SIZE - 12f), 8f, 8f, Paint(white).apply { alpha = 230 })
        cv.drawText(label, 18f, SIZE - 20f, text)
        return bmp
    }

    /** An airplane pointing up, about 36 px long, centered on 0,0. */
    private fun plane() = Path().apply {
        moveTo(0f, -18f)
        cubicTo(2f, -18f, 2.6f, -15f, 2.6f, -12f)
        lineTo(2.6f, -4f); lineTo(16f, 4f); lineTo(16f, 8f); lineTo(2.6f, 4f)
        lineTo(2.6f, 11f); lineTo(7f, 15f); lineTo(7f, 18f); lineTo(0f, 16f)
        lineTo(-7f, 18f); lineTo(-7f, 15f); lineTo(-2.6f, 11f); lineTo(-2.6f, 4f)
        lineTo(-16f, 8f); lineTo(-16f, 4f); lineTo(-2.6f, -4f); lineTo(-2.6f, -12f)
        cubicTo(-2.6f, -15f, -2f, -18f, 0f, -18f)
        close()
    }
}
