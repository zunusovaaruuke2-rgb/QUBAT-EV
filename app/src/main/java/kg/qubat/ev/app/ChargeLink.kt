package kg.qubat.ev

import java.net.URI

/** A navigation request only. No payment or start command is accepted from a URL. */
internal data class ChargeLink(val stationId: String, val connectorId: String?) {
    fun isKnown(stations: List<Station>): Boolean =
        stations.any { it.id == stationId && (connectorId == null || it.connectors.any { port -> port.id == connectorId }) }

    fun asUri(): String = "qubatev://charge?station=$stationId" +
        (connectorId?.let { "&connector=$it" } ?: "")

    companion object {
        private val idPattern = Regex("[a-z0-9-]{1,96}")

        fun parse(raw: String?): ChargeLink? {
            if (raw == null || raw.length > 256) return null
            val uri = runCatching { URI(raw) }.getOrNull() ?: return null
            if (uri.scheme != "qubatev" || uri.rawAuthority != "charge" ||
                (uri.rawPath != "" && uri.rawPath != "/") || uri.rawFragment != null) return null
            val query = uri.rawQuery ?: return null
            val fields = mutableMapOf<String, String>()
            for (part in query.split('&')) {
                val index = part.indexOf('=')
                if (index <= 0) return null
                val key = part.substring(0, index)
                val value = part.substring(index + 1)
                if (key !in setOf("station", "connector") || !idPattern.matches(value) ||
                    fields.put(key, value) != null) return null
            }
            return ChargeLink(fields["station"] ?: return null, fields["connector"])
        }
    }
}
