package kg.qubat.ev

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray

internal enum class PublicNetwork(val label: String, val marker: String, val appId: String? = null) {
    SPARK("Spark", "S", "kg.spark.main"),
    CHARGE24("Charge24", "CH", "com.pay24.charge24"),
    WEWAY("WeWay", "W", "tech.weway.app.kg"),
    TAZATOK("TazaTok", "T", "com.aits.tazatok"),
    EVION("EVION", "E", "kg.evion.app"),
    REDPAY("RED Petroleum · RedPay", "R", "kg.redpay"),
    EVOX("EVOX", "X", "com.evox.app"),
    IT_CHARGE("IT Charge", "IT"),
    OTHER("Другие", "•")
}

internal data class PublicCharger(
    val number: String,
    val powerKw: Int?,
    val connectorCount: Int?,
    val liveId: String? = null,
    val ports: List<PublicPort> = emptyList(),
)

internal data class PublicChargingSite(
    val id: String,
    val title: String,
    val network: PublicNetwork,
    val operator: String?,
    val address: String?,
    val point: GeoPoint,
    val connectorTypes: List<String>,
    val source: String,
    val equipment: List<PublicCharger>,
    val reportedConnectorCount: Int? = null,
) {
    val operatorLabel: String get() = if (network == PublicNetwork.OTHER) operator ?: "Оператор не указан" else network.label
    val knownConnectorCount: Int?
        get() = equipment.takeIf { it.isNotEmpty() && it.all { charger -> charger.connectorCount != null } }
            ?.sumOf { requireNotNull(it.connectorCount) } ?: reportedConnectorCount

    // Directory ports describe third-party availability without entering the charging workflow.
    fun mapStation() = Station(id, address.orEmpty(), title, point, emptyList(), powerKw = 0,
        tariffMinor = 0, connector = "", mapLabel = network.marker,
        mapConnectorCount = knownConnectorCount,
        mapConnectorStates = equipment.flatMap { charger ->
            List(charger.connectorCount ?: 0) { charger.ports.getOrNull(it)?.state.orEmpty() }
        }.sorted())

    fun matches(query: String): Boolean {
        val searchable = normalized(listOfNotNull(title, operatorLabel, address).joinToString(" "))
        return normalized(query).split(Regex("\\s+")).all { it in searchable }
    }
}

internal fun loadPublicChargingSites(context: Context): List<PublicChargingSite> {
    val assets = listOf("charging-sites-bosh.json", "charging-sites-operators.json", "charging-sites-osm.json")
    return assets.flatMap { file ->
        val json = context.assets.open(file).bufferedReader().use { JSONArray(it.readText()) }
        (0 until json.length()).map { index ->
            val row = json.getJSONObject(index)
            val types = row.optJSONArray("connectors")
            val equipment = row.optJSONArray("equipment")
            PublicChargingSite(
                id = row.getString("id"),
                title = row.getString("title"),
                network = PublicNetwork.valueOf(row.getString("network")),
                operator = row.optString("operator").takeIf(String::isNotBlank),
                address = row.optString("address").takeIf(String::isNotBlank),
                point = GeoPoint(row.getDouble("lat"), row.getDouble("lon")),
                connectorTypes = if (types == null) emptyList() else (0 until types.length()).map { types.getString(it) },
                source = row.getString("source"),
                reportedConnectorCount = row.optInt("connectorCount").takeIf { it > 0 },
                equipment = if (equipment == null) emptyList() else (0 until equipment.length()).map { unit ->
                    val charger = equipment.getJSONObject(unit)
                    PublicCharger(
                        number = charger.getString("number"),
                        powerKw = charger.optInt("powerKw").takeIf { it > 0 },
                        connectorCount = charger.optInt("connectorCount").takeIf { it > 0 },
                        liveId = charger.optString("liveId").takeIf(String::isNotBlank),
                    )
                },
            )
        }
    }.fold(mutableListOf<PublicChargingSite>()) { sites, site ->
        val duplicate = sites.any { candidate ->
            candidate.id == site.id ||
                (site.source.startsWith("https://www.openstreetmap.org/") &&
                    (site.network == candidate.network || site.network == PublicNetwork.OTHER && site.operator == null) &&
                    distanceKm(candidate.point, site.point) < 0.030)
        }
        if (!duplicate) sites.add(site)
        sites
    }
}

internal fun openPublicOperator(context: Context, network: PublicNetwork, onError: (String) -> Unit) {
    val appId = network.appId ?: return
    val installedApp = context.packageManager.getLaunchIntentForPackage(appId)
    if (installedApp != null && runCatching { context.startActivity(installedApp) }.isSuccess) return
    openPublicUrl(context, "https://play.google.com/store/apps/details?id=$appId", onError)
}

internal fun openPublicUrl(context: Context, url: String, onError: (String) -> Unit) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { onError("Не удалось открыть ссылку") }
}
