package nl.aircraftwidget

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** A small setup screen: allow location (also in the background), and refresh the widget. */
class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 15f; setPadding(0, pad / 2, 0, pad) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(0xFFE6EEFF.toInt())
            addView(TextView(context).apply { text = getString(R.string.app_name); textSize = 26f; setTextColor(0xFF111E3B.toInt()) })
            addView(TextView(context).apply {
                textSize = 15f
                setTextColor(0xFF4A5675.toInt())
                text = "Deze app toont het dichtstbijzijnde vliegtuig in de lucht in een widget op je startscherm, " +
                    "met een kaart in de grote maat. Houd je startscherm ingedrukt, kies Widgets en zoek \"Dichtstbij vliegtuig\"."
            })
            addView(status)
            addView(button("1. Locatie toestaan") {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            })
            addView(button("2. Locatie altijd toestaan (voor de widget)") {
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
                } else {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                }
            })
            addView(button("Widget nu verversen") { UpdateWorker.refreshNow(this@MainActivity); status.text = "Bezig met verversen…" })
        }
        setContentView(root)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    override fun onResume() {
        super.onResume()
        val fg = UpdateWorker.hasLocation(this)
        val bg = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        status.text = when {
            !fg -> "Locatie: nog niet toegestaan."
            !bg -> "Locatie: alleen tijdens gebruik. Kies bij stap 2 \"Altijd toestaan\", anders gebruikt de widget je laatst bekende plek."
            else -> "Locatie: altijd toegestaan. Klaar!"
        }
        if (fg) {
            UpdateWorker.schedule(this)
            UpdateWorker.refreshNow(this)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        onResume()
    }
}
