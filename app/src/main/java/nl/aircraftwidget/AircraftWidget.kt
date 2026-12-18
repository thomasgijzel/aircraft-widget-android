package nl.aircraftwidget

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as UnitColorProvider
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val GROUND = ColorProvider(day = Color(0xFFE6EEFF), night = Color(0xFF22386A))
private val INK = ColorProvider(day = Color(0xFF111E3B), night = Color(0xFFECF2FE))
private val GRAY = ColorProvider(day = Color(0xFF4A5675), night = Color(0xFFC3CEE6))
private val ACCENT = ColorProvider(day = Color(0xFF1B3D9C), night = Color(0xFFADC7FF))
private val UP = ColorProvider(day = Color(0xFF14602A), night = Color(0xFF7BE39A))
private val DOWN = ColorProvider(day = Color(0xFF8E2F0E), night = Color(0xFFFFA27A))

private fun trendColor(t: Trend): UnitColorProvider = when (t) { Trend.UP -> UP; Trend.DOWN -> DOWN; Trend.LEVEL -> ACCENT }

class AircraftWidget : GlanceAppWidget() {
    companion object {
        val KEY_DATA = stringPreferencesKey("data")
        val KEY_ERROR = stringPreferencesKey("error")
        val KEY_MAP = longPreferencesKey("map")
        private val MEDIUM = DpSize(240.dp, 100.dp)
        private val LARGE = DpSize(240.dp, 250.dp)
    }

    // Exact: the real size of the widget, so the map grows with it.
    override val sizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            val snap = Snapshot.fromJson(prefs[KEY_DATA])
            val error = prefs[KEY_ERROR]
            val mapStamp = prefs[KEY_MAP] ?: 0L
            Content(snap, error, mapStamp)
        }
    }

    @Composable
    private fun Content(snap: Snapshot?, error: String?, mapStamp: Long) {
        val size = LocalSize.current
        val ctx = LocalContext.current
        val p = snap?.planes?.firstOrNull()
        Box(GlanceModifier.fillMaxSize().background(GROUND).padding(14.dp)) {
            when {
                p == null -> Empty(snap, error)
                size.height >= LARGE.height && size.width >= LARGE.width -> Large(ctx, snap, p, error, mapStamp)
                size.width >= MEDIUM.width -> Medium(snap, p, error)
                else -> Small(snap, p)
            }
        }
    }

    // ---- parts ----

    private fun dist(km: Double) = if (km < 10) String.format(Locale("nl", "NL"), "%.1f km", km) else "${km.roundToInt()} km"
    private fun alt(ft: Int) = NumberFormat.getIntegerInstance(Locale("nl", "NL")).format(ft) + " ft"
    private fun speed(kt: Int?) = if (kt == null) "—" else "$kt kt"
    private fun time(ms: Long) = SimpleDateFormat("HH:mm", Locale("nl", "NL")).format(Date(ms))
    private fun where(p: Plane) = "${dist(p.km)} ${Geo.compass(p.bearing)} ${Geo.arrow(p.bearing)}"

    private fun open(p: Plane) = actionStartActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://globe.adsbexchange.com/?icao=${p.id}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    @Composable
    private fun T(s: String, size: Int, bold: Boolean = false, color: UnitColorProvider = INK, maxLines: Int = 1) =
        Text(s, style = TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = maxLines)

    @Composable
    private fun Refresh() = Image(
        ImageProvider(R.drawable.ic_refresh), contentDescription = "Vernieuwen",
        modifier = GlanceModifier.size(32.dp).padding(4.dp).clickable(actionRunCallback<RefreshCallback>()),
    )

    @Composable
    private fun Edge(t: Trend, height: Int) =
        Box(GlanceModifier.width(5.dp).height(height.dp).cornerRadius(3.dp).background(trendColor(t))) {}

    @Composable
    private fun Empty(snap: Snapshot?, error: String?) {
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth()) {
                T("Dichtstbij vliegtuig", 15, color = GRAY)
                Spacer(GlanceModifier.defaultWeight())
                Refresh()
            }
            Spacer(GlanceModifier.defaultWeight())
            T(if (snap != null) "Geen vliegtuig" else "Zoeken…", 22, bold = true)
            T(error ?: if (snap != null) "in de lucht binnen 75 km" else "Live posities via ADS-B", 13, color = GRAY, maxLines = 2)
        }
    }

    @Composable
    private fun Small(snap: Snapshot, p: Plane) {
        Row(GlanceModifier.fillMaxSize().clickable(open(p))) {
            Edge(p.trend, 120)
            Spacer(GlanceModifier.width(8.dp))
            Column(GlanceModifier.fillMaxHeight()) {
                T(p.callsign, 17, bold = true)
                T(where(p), 13, color = GRAY)
                Spacer(GlanceModifier.defaultWeight())
                T(alt(p.altFt), 15, bold = true)
                T("${speed(p.speedKt)} ${p.trend.arrow}", 13, color = trendColor(p.trend))
                T(time(snap.at), 13, color = GRAY)
            }
        }
    }

    @Composable
    private fun Hero(snap: Snapshot, p: Plane, error: String?, big: Boolean) {
        Row(GlanceModifier.fillMaxWidth()) {
            Edge(p.trend, if (big) 96 else 104)
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight().clickable(open(p))) {
                T(error ?: "${where(p)} · ${time(snap.at)}", 13, color = GRAY)
                Row(verticalAlignment = Alignment.Bottom) {
                    T(p.callsign, if (big) 24 else 28, bold = true)
                    if (p.type.isNotEmpty()) { Spacer(GlanceModifier.width(6.dp)); T(p.type, 13, color = GRAY) }
                }
                Spacer(GlanceModifier.height(4.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    Cell("Hoogte", alt(p.altFt), INK, GlanceModifier.defaultWeight())
                    Cell("Snelheid", speed(p.speedKt), INK, GlanceModifier.defaultWeight())
                    Cell("Verticaal", "${p.trend.word} ${p.trend.arrow}", trendColor(p.trend), GlanceModifier.defaultWeight())
                }
            }
            Refresh()
        }
    }

    @Composable
    private fun Cell(label: String, value: String, color: UnitColorProvider, modifier: GlanceModifier) {
        Column(modifier) {
            T(label, 12, color = GRAY)
            T(value, 14, bold = true, color = color)
        }
    }

    @Composable
    private fun Medium(snap: Snapshot, p: Plane, error: String?) = Hero(snap, p, error, big = false)

    @Composable
    private fun Large(ctx: Context, snap: Snapshot, p: Plane, error: String?, mapStamp: Long) {
        val size = LocalSize.current
        val file = File(ctx.filesDir, UpdateWorker.MAP_FILE)
        val map = if (mapStamp > 0 && file.exists()) BitmapFactory.decodeFile(file.path) else null
        // Room inside the 14 dp padding, below the strip of the nearest aircraft (about 96 dp) and a gap.
        val inner = size.height.value - 28 - 96 - 10
        // The square map takes the room, keeping 2 lines for the next aircraft below it; it is never cut.
        val side = if (map != null) minOf(size.width.value - 28, inner - 8 - 2 * 26).coerceAtLeast(100f) else 0f
        val n = ((inner - (if (map != null) side + 8 else 0f)) / 26).toInt().coerceIn(0, snap.planes.size - 1)
        Column(GlanceModifier.fillMaxSize()) {
            Hero(snap, p, error, big = true)
            Spacer(GlanceModifier.height(10.dp))
            if (map != null) {
                Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        ImageProvider(map), contentDescription = "Kaart met jou en het vliegtuig",
                        contentScale = ContentScale.Fit,
                        modifier = GlanceModifier.size(side.dp).cornerRadius(14.dp).clickable(open(p)),
                    )
                }
                Spacer(GlanceModifier.height(8.dp))
            }
            // The next aircraft, as many as fit.
            snap.planes.drop(1).take(n).forEach { q -> Line(q) }
        }
    }

    @Composable
    private fun Line(q: Plane) {
        Row(GlanceModifier.fillMaxWidth().height(26.dp).clickable(open(q)), verticalAlignment = Alignment.CenterVertically) {
            Edge(q.trend, 18)
            Spacer(GlanceModifier.width(8.dp))
            Box(GlanceModifier.width(84.dp)) { T(q.callsign, 13, bold = true) }
            Box(GlanceModifier.defaultWeight()) { T("${alt(q.altFt)} ${q.trend.arrow}", 13, color = GRAY) }
            T(where(q), 13, bold = true)
        }
    }
}

class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        UpdateWorker.refreshNow(context)
    }
}

class AircraftWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AircraftWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        UpdateWorker.schedule(context)
        UpdateWorker.refreshNow(context)
    }

    override fun onUpdate(context: Context, appWidgetManager: android.appwidget.AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        UpdateWorker.schedule(context)
    }
}
