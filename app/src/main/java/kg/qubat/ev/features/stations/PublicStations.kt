package kg.qubat.ev

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun PublicStationsList(
    sites: List<PublicChargingSite>,
    query: String,
    location: GeoPoint?,
    onQuery: (String) -> Unit,
    onFilters: () -> Unit,
    onSelect: (PublicChargingSite) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize()) {
        StationSearchControls(query, onQuery, onFilters, "Фильтры списка", title = "QUBAT EV")
        LazyColumn(
            Modifier.weight(1f).testTag("stations-list"),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (sites.isNotEmpty()) item {
                AppText("Площадок на карте: ${sites.size}", Modifier.padding(horizontal = 4.dp), color = Muted, fontSize = 12.sp)
            }
            if (sites.isEmpty()) item {
                Panel { AppText("Станции не найдены") }
            }
            items(sites, key = { it.id }) { site ->
                DepthSurface(
                    onClick = {
                        keyboard?.hide()
                        onSelect(site)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("public-station-${site.id}"),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceGreen,
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        PublicStationSummary(site, location)
                    }
                }
            }
            item { AppText("Данные площадок · Bosh Charge, OpenStreetMap и другие источники", color = Muted, fontSize = 11.sp) }
        }
    }
}

@Composable
internal fun PublicStationSummary(site: PublicChargingSite, location: GeoPoint? = null) {
    AppText(site.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    AppText(site.operatorLabel, color = Lime, fontSize = 13.sp)
    site.address?.let { AppText(it, color = Muted, fontSize = 13.sp) }
    val specs = listOfNotNull(
        site.equipment.size.takeIf { it > 0 }?.let { "Аппаратов $it" },
        site.knownConnectorCount?.let { "Разъёмов $it" },
    )
    if (specs.isNotEmpty()) AppText(specs.joinToString(" · "), color = Muted, fontSize = 12.sp)
    val ports = site.equipment.flatMap { it.ports }
    val reported = ports.count { markerAvailability(it.state) != MarkerAvailability.UNKNOWN }
    if (reported > 0) {
        if (ports.any { it.snapshot }) AppText("По снимку ${site.operatorLabel}", color = Muted, fontSize = 12.sp)
        val free = ports.count { it.state == "AVAILABLE" }
        AppText("Свободно: $free · Данные: $reported/${site.knownConnectorCount ?: ports.size}", color = Lime, fontSize = 12.sp)
    }
    location?.let { AppText(String.format(java.util.Locale.getDefault(), "%.1f км", distanceKm(it, site.point)), color = Muted, fontSize = 12.sp) }
}

@Composable
internal fun PublicStationEquipment(site: PublicChargingSite, showPorts: Boolean = false) {
    if (site.equipment.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag("public-equipment-${site.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (charger in site.equipment) {
            val specs = listOfNotNull(
                charger.powerKw?.let { "$it кВт" },
                charger.connectorCount?.let { "Разъёмов $it" },
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppText("Аппарат №${charger.number}", Modifier.weight(1f), fontSize = 13.sp)
                if (specs.isNotEmpty()) AppText(specs.joinToString(" · "), color = Muted, fontSize = 12.sp)
            }
            if (showPorts) {
                for (port in charger.ports) {
                    val charge = if (port.loadingPercent) " · Проверяем заряд…"
                        else port.percent?.let { " · Заряд $it%" }.orEmpty()
                    AppText("Разъём №${port.number} · ${port.label}$charge",
                        Modifier.padding(start = 8.dp), color = Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
internal fun PublicStationMapEquipment(
    site: PublicChargingSite,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    report: StatusResponse = StatusResponse(),
) {
    val reportedPorts = site.equipment.flatMap { it.ports }
        .filter { markerAvailability(it.state) != MarkerAvailability.UNKNOWN }
    val updatedAt = reportedPorts.maxOfOrNull { it.updatedAt }
    if (site.equipment.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 184.dp)
                .testTag("public-equipment-${site.id}").verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (charger in site.equipment) {
                Column(
                    Modifier.fillMaxWidth().background(Forest, RoundedCornerShape(13.dp)).padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val power = charger.powerKw?.let { " · $it кВт" }.orEmpty()
                    AppText("Аппарат №${charger.number}$power", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    if (charger.ports.isEmpty()) {
                        charger.connectorCount?.let { AppText("Разъёмов $it", color = Muted, fontSize = 12.sp) }
                    } else {
                        for (row in charger.ports.chunked(2)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (port in row) {
                                    Column(
                                        Modifier.weight(1f).background(SurfaceGreen, RoundedCornerShape(9.dp))
                                            .padding(horizontal = 7.dp, vertical = 5.dp),
                                    ) {
                                        AppText("Разъём ${port.number}", color = Muted, fontSize = 11.sp)
                                        val tint = androidx.compose.ui.graphics.Color(markerAvailability(port.state).argb)
                                        AppText(port.percent?.let { "$it%" } ?: port.label,
                                            color = tint, fontWeight = FontWeight.Bold,
                                            fontSize = if (port.percent == null) 14.sp else 20.sp)
                                        if (port.percent != null) AppText(port.label, color = Muted, fontSize = 12.sp)
                                        else if (port.loadingPercent) AppText("Проверяем заряд…", color = Muted, fontSize = 11.sp)
                                        else if (port.canReportCharge) AppText("Нет данных о заряде", color = Muted, fontSize = 11.sp)
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val status = when {
            refreshing -> "Обновляем статусы…"
            updatedAt != null -> {
                val time = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(updatedAt)
                if (reportedPorts.any { it.snapshot }) "Снимок на $time · проверка раз в минуту"
                else "BOSH · $time · раз в минуту"
            }
            report.error != null -> report.error
            site.network == PublicNetwork.CHARGE24 && report.chargeNote != null -> report.chargeNote
            else -> "Нет свежих данных от ${site.operatorLabel}"
        }
        AppText("v${BuildConfig.VERSION_NAME} · $status", Modifier.weight(1f), color = Muted, fontSize = 12.sp)
        if (site.equipment.any { it.liveId != null }) {
            PressIconButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.size(42.dp)) {
                AppIcon(Icons.Default.Refresh, "Обновить разъёмы", tint = Lime)
            }
        }
    }
}

@Composable
internal fun PublicOperatorButton(site: PublicChargingSite, onError: (String) -> Unit) {
    if (site.network.appId == null) return
    val context = LocalContext.current
    DepthButton(onClick = { openPublicOperator(context, site.network, onError) }, modifier = Modifier.fillMaxWidth()) {
        AppText("Перейти в ${site.operatorLabel}")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublicNetworkFilters(
    networks: List<PublicNetwork>,
    selected: PublicNetwork?,
    onNetwork: (PublicNetwork?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceGreen) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Title("Операторы")
            (listOf(null) + networks).forEach { network ->
                DepthChip(
                    selected = network == selected,
                    onClick = { onNetwork(network); onDismiss() },
                    label = { AppText(network?.label ?: "Все сети") },
                )
            }
        }
    }
}

@Composable
internal fun PublicStationDetails(site: PublicChargingSite, onDismiss: () -> Unit, message: (String) -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { AppText(site.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppText(site.operatorLabel, color = Lime)
                    site.address?.let { AppText(it) }
                    if (site.connectorTypes.isNotEmpty()) AppText(site.connectorTypes.joinToString(" · "), color = Muted)
                    if (site.equipment.isEmpty()) {
                        site.knownConnectorCount?.let { AppText("Разъёмов $it", color = Muted) }
                    }
                    PublicStationEquipment(site, showPorts = true)
                    if (site.equipment.none { it.ports.isNotEmpty() }) {
                        AppText("Текущий статус уточняйте у оператора.", color = Muted)
                    }
                    PressTextButton(onClick = { openPublicUrl(context, site.source, message) }) { AppText("Источник станции") }
                }
                PublicOperatorButton(site, message)
                DepthOutlinedButton(onClick = {
                    val point = site.point
                    val link = "https://2gis.kg/directions/tab/car/points/%7C${point.lon},${point.lat}"
                    openPublicUrl(context, link, message)
                }, modifier = Modifier.fillMaxWidth()) { AppText("Маршрут в 2ГИС") }
            }
        },
        confirmButton = { PressTextButton(onClick = onDismiss) { AppText("Закрыть") } },
    )
}
