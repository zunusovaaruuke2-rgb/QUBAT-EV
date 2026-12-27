package kg.qubat.ev

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale

internal data class PublicPort(val number: Int, val state: String, val percent: Int?) {
    val label: String get() = when (state) {
        "AVAILABLE" -> "Свободен"
        "CHARGING" -> "Заряжается"
        "OCCUPIED" -> "Занят"
        "FINISHING" -> "Завершает зарядку"
        "PREPARING" -> "Подключён"
        "FAULTED", "OUTOFORDER", "UNAVAILABLE" -> "Недоступен"
        "RESERVED" -> "Забронирован"
        else -> "Статус неизвестен"
    }
}

internal const val PUBLIC_STATUS_REFRESH_MS = 60_000L
private const val PUBLIC_STATUS_URL = "https://tesla.bosh.kg/api/stations?view=map"
private val PUBLIC_STATUS_MAX_AGE = Duration.ofMinutes(5)

internal fun fetchPublicStationStatus(): Map<String, List<PublicPort>> {
    val connection = (URL(PUBLIC_STATUS_URL).openConnection() as HttpURLConnection).apply {
        connectTimeout = 7_000
        readTimeout = 7_000
        instanceFollowRedirects = false
    }
    return try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return emptyMap()
        val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        parsePublicStationStatus(json, Instant.now())
    } catch (_: IOException) {
        emptyMap()
    } catch (_: JSONException) {
        emptyMap()
    } finally {
        connection.disconnect()
    }
}

private fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull(::optJSONObject)
}

internal fun parsePublicStationStatus(json: JSONObject, now: Instant): Map<String, List<PublicPort>> {
    val meta = json.optJSONObject("meta") ?: return emptyMap()
    val freshOperators = meta.keys().asSequence().filter { operator ->
        val info = meta.optJSONObject(operator)
        if (info?.optString("source") != "live") return@filter false
        val updatedAt = try {
            Instant.parse(info.getString("updatedAt"))
        } catch (_: DateTimeParseException) {
            return@filter false
        } catch (_: JSONException) {
            return@filter false
        }
        val age = Duration.between(updatedAt, now)
        age >= Duration.ofSeconds(-30) && age <= PUBLIC_STATUS_MAX_AGE
    }.toSet()
    val devices = json.optJSONArray("stations").objects() +
        json.optJSONArray("sites").objects().flatMap { it.optJSONArray("devices").objects() }
    return buildMap {
        for (device in devices) {
            val id = device.optString("id")
            val operator = id.substringBefore(':').lowercase(Locale.ROOT)
            if (operator !in freshOperators || device.optBoolean("restricted")) continue
            val ports = device.optJSONArray("connectors").objects().mapIndexed { index, connector ->
                val state = connector.optString("status").uppercase(Locale.ROOT)
                val percent = connector.optInt("percentage", -1).takeIf {
                    it in 0..100 && state in setOf("CHARGING", "OCCUPIED", "FINISHING")
                }
                PublicPort(connector.optInt("connectorId", index + 1), state, percent)
            }
            if (ports.isNotEmpty()) put(id, ports)
        }
    }
}

internal fun PublicChargingSite.withLivePorts(status: Map<String, List<PublicPort>>): PublicChargingSite {
    if (equipment.none { it.liveId in status }) return this
    return copy(equipment = equipment.map { charger ->
        val ports = status[charger.liveId] ?: return@map charger
        // Keep the full equipment count consistent across the marker and the details.
        charger.copy(connectorCount = maxOf(charger.connectorCount ?: 0, ports.size), ports = ports)
    })
}
