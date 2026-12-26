package kg.qubat.ev

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

internal class ChargeLinkDelivery(val target: ChargeLink)
internal class ChargeLinkInbox {
    var pending by mutableStateOf<ChargeLinkDelivery?>(null)
        private set

    fun offer(target: ChargeLink) { pending = ChargeLinkDelivery(target) }
    fun consume(delivery: ChargeLinkDelivery) {
        if (pending === delivery) pending = null
    }
}
internal val LocalChargeLinks = staticCompositionLocalOf<ChargeLinkInbox?> { null }
internal val LocalDemoDriverStations = staticCompositionLocalOf { false }

/** Android entry point. Navigation lives in DriverApp; screens live in features/. */
class MainActivity : ComponentActivity() {
    private val chargeLinks = ChargeLinkInbox()
    private val demoStations by lazy {
        BuildConfig.DEBUG && getSharedPreferences("qubat_instrumentation", MODE_PRIVATE)
            .getBoolean("demo_driver_stations", false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) acceptChargeLink(intent)
        else if (demoStations) ChargeLink.parse(savedInstanceState.getString("pending_charge_link"))
            ?.takeIf { it.isKnown(DemoData.stations) }?.let(chargeLinks::offer)
        setContent {
            CompositionLocalProvider(LocalChargeLinks provides chargeLinks, LocalDemoDriverStations provides demoStations) {
                QubatTheme { AppLanguageProvider { QubatLaunch() } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptChargeLink(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_charge_link", chargeLinks.pending?.target?.asUri())
        super.onSaveInstanceState(outState)
    }

    private fun acceptChargeLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val target = ChargeLink.parse(intent.dataString)
        if (!demoStations || target == null || !target.isKnown(DemoData.stations)) {
            Toast.makeText(this, "Ссылка зарядки недействительна", Toast.LENGTH_SHORT).show()
            return
        }
        chargeLinks.offer(target)
    }
}
