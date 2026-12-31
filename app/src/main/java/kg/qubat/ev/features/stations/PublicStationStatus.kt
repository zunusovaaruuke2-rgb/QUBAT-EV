package kg.qubat.ev

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToInt

internal data class SparkPortKey(val device: String, val connector: String)

internal data class PublicPort(
    val number: Int,
    val state: String,
    val percent: Int?,
    val updatedAt: Instant,
    val snapshot: Boolean = false,
    val sparkKey: SparkPortKey? = null,
    val loadingPercent: Boolean = false,
) {
    val canReportCharge: Boolean get() = state in chargeStates
    val label: String get() = when (state) {
        "AVAILABLE" -> "Свободен"
        "CHARGING" -> "Заряжается"
        "OCCUPIED" -> "Занят"
        "FINISHING" -> "Завершает зарядку"
        "PREPARING" -> "Подключён"
        "FAULTED", "OUTOFORDER", "OFFLINE", "UNAVAILABLE", "ERROR" -> "Недоступен"
        "RESERVED" -> "Забронирован"
        else -> "Статус неизвестен"
    }
}

private val chargeStates = setOf("CHARGING", "OCCUPIED", "FINISHING")
internal const val PUBLIC_STATUS_REFRESH_MS = 60_000L
internal const val PUBLIC_STATUS_RETRY_DELAY_MS = 3_000L
private const val PUBLIC_STATIONS_URL = "https://tesla.bosh.kg/api/stations"
private val PUBLIC_STATUS_MAX_AGE = Duration.ofMinutes(5)

internal data class StatusResponse(
    val ports: Map<String, List<PublicPort>>? = null,
    val error: String? = null,
    val chargeNote: String? = null,
)

private fun stationConnection(query: String, timeoutMs: Int) =
    (URL("$PUBLIC_STATIONS_URL?$query").openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        instanceFollowRedirects = false
        useCaches = false
        setRequestProperty("Cache-Control", "no-cache")
    }

internal fun fetchPublicStationStatus(): StatusResponse {
    val connection = stationConnection("view=map", 15_000)
    return try {
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) return StatusResponse(error = "Ошибка сервера HTTP $code")
        val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val meta = json.optJSONObject("meta") ?: return StatusResponse(error = "Ответ без данных сетей")
        val now = Instant.now()
        val ports = parsePublicStationStatus(json, now)
        val info = meta.optJSONObject("charge24")
        val stamp = runCatching { Instant.parse(info?.optString("updatedAt").orEmpty()) }.getOrNull()
        val note = when {
            info == null -> "В ответе нет Charge24"
            !info.isNull("error") -> "Ошибка источника Charge24"
            stamp == null -> "Нет времени обновления Charge24"
            stamp.isAfter(now.plusSeconds(30)) -> "Время источника впереди. Проверьте часы телефона"
            !isFreshPublicStatus(stamp, now) -> "Данные Charge24 старше 5 минут"
            else -> "Нет статуса этой точки · получено аппаратов CH: " + ports.keys.count { it.startsWith("charge24:") }
        }
        StatusResponse(ports, chargeNote = note)
    } catch (_: java.net.SocketTimeoutException) {
        StatusResponse(error = "Истекло время ожидания сервера")
    } catch (_: javax.net.ssl.SSLException) {
        StatusResponse(error = "Ошибка защищённого соединения")
    } catch (_: IOException) {
        StatusResponse(error = "Нет связи с сервером")
    } catch (_: JSONException) {
        StatusResponse(error = "Ошибка формата данных")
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
    val snapshots = mutableSetOf<String>()
    val freshOperators = buildMap {
        for (operator in meta.keys()) {
            val info = meta.optJSONObject(operator)
            if (info == null || !info.isNull("error")) continue
            if (info.optString("source") != "live") {
                if (operator !in setOf("charge24", "spark", "evion", "weway", "tazatok", "redpay") || info.optString("source") != "snapshot") continue
                snapshots.add(operator)
            }
            val updatedAt = try {
                Instant.parse(info.optString("updatedAt"))
            } catch (_: DateTimeParseException) {
                continue
            }
            if (isFreshPublicStatus(updatedAt, now)) put(operator, updatedAt)
        }
    }
    val devices = json.optJSONArray("stations").objects() +
        json.optJSONArray("sites").objects().flatMap { it.optJSONArray("devices").objects() }
    return buildMap {
        for (device in devices) {
            val id = device.optString("id")
            val operator = id.substringBefore(':').lowercase(Locale.ROOT)
            val updatedAt = freshOperators[operator] ?: continue
            if (device.optBoolean("restricted")) continue
            val deviceUnavailable =
                (!device.optBoolean("active", true) || device.optBoolean("blocked"))
            val ports = device.optJSONArray("connectors").objects().mapIndexed { index, connector ->
                val primary = connector.optString("status").uppercase(Locale.ROOT)
                val state = if (deviceUnavailable || (primary == "AVAILABLE" &&
                    !connector.optBoolean("available", true))) "UNAVAILABLE"
                else if (operator == "evion" && primary in setOf("", "UNKNOWN") &&
                    !connector.optBoolean("available") &&
                    connector.optString("ocppStatus").equals("Unavailable", ignoreCase = true)
                ) "UNAVAILABLE" else primary
                val endedOrPending = operator == "spark" &&
                    (connector.optBoolean("chargingFinished") || connector.optBoolean("pending"))
                val percent = connector.validPercent().takeIf { state in chargeStates && !endedOrPending }
                val sparkKey = if (operator == "spark" && state == "OCCUPIED" &&
                    !endedOrPending && percent == null
                ) sparkPortKey(device, connector) else null
                PublicPort(connector.optInt("connectorId", index + 1), state, percent, updatedAt,
                    operator in snapshots, sparkKey)
            }.sortedBy { it.number }
            if (ports.isNotEmpty()) put(id, ports)
        }
    }
}

private fun isFreshPublicStatus(updatedAt: Instant, now: Instant): Boolean {
    val age = Duration.between(updatedAt, now)
    return age >= Duration.ofSeconds(-30) && age <= PUBLIC_STATUS_MAX_AGE
}

internal fun retainFreshPublicStationStatus(status: Map<String, List<PublicPort>>, now: Instant) =
    status.filterValues { ports -> ports.firstOrNull()?.let { isFreshPublicStatus(it.updatedAt, now) } == true }

internal fun PublicChargingSite.withLivePorts(status: Map<String, List<PublicPort>>): PublicChargingSite {
    if (equipment.none { it.liveId in status }) return this
    return copy(equipment = equipment.map { charger ->
        val ports = status[charger.liveId] ?: return@map charger
        // Keep the full equipment count consistent across the marker and the details.
        charger.copy(connectorCount = maxOf(charger.connectorCount ?: 0, ports.size), ports = ports)
    })
}

// A Spark map row identifies a socket, but its percentage comes from the device card.
private fun sparkPortKey(device: JSONObject, port: JSONObject): SparkPortKey? {
    val source = device.optString("sourceId").takeIf { it.isNotBlank() && it != "null" } ?: return null
    val evse = port.optString("evseId").toIntOrNull() ?: return null
    val connector = port.optString("connectorId").toIntOrNull() ?: return null
    return SparkPortKey(source, "$evse:$connector")
}

private fun JSONObject.validPercent(): Int? = optDouble("percentage")
    .takeIf { it in 0.0..100.0 }?.roundToInt()

internal fun parseSparkPercentages(json: JSONObject): Map<String, Int> {
    val connectors = json.optJSONObject("connectors") ?: return emptyMap()
    return buildMap {
        for (key in connectors.keys()) {
            val percent = connectors.optJSONObject(key)?.validPercent() ?: continue
            put(key, percent)
        }
    }
}

internal fun fetchSparkPercentages(sourceId: String): Map<String, Int> {
    val connection = stationConnection("sparkCard=" + URLEncoder.encode(sourceId, "UTF-8"), 5_000)
    return try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return emptyMap()
        connection.inputStream.bufferedReader().use { parseSparkPercentages(JSONObject(it.readText())) }
    } catch (_: IOException) {
        emptyMap()
    } catch (_: JSONException) {
        emptyMap()
    } finally {
        connection.disconnect()
    }
}

internal fun PublicChargingSite.sparkRequests(now: Instant): List<String> {
    if (network != PublicNetwork.SPARK) return emptyList()
    return equipment.flatMap { it.ports }.mapNotNull { port ->
        port.sparkKey?.device?.takeIf { isFreshPublicStatus(port.updatedAt, now) }
    }.distinct()
}

internal fun PublicChargingSite.withSparkPercentages(
    details: Map<String, Map<String, Int>>,
    now: Instant,
): PublicChargingSite {
    if (network != PublicNetwork.SPARK) return this
    return copy(equipment = equipment.map { charger ->
        charger.copy(ports = charger.ports.map { port ->
            val key = port.sparkKey
            if (key == null || port.state != "OCCUPIED" || !isFreshPublicStatus(port.updatedAt, now)) port
            else port.copy(
                percent = details[key.device]?.get(key.connector),
                loadingPercent = key.device !in details,
            )
        })
    })
}
