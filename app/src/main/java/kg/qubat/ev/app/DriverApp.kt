package kg.qubat.ev

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.maps.android.compose.*
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private enum class Tab(val label: String,val icon: ImageVector) {
    HOME("Карта",Icons.Default.Map), STATIONS("Список",Icons.Default.List), CHARGE("Зарядка",Icons.Default.PlayArrow), WALLET("Кошелёк",Icons.Default.AccountBox), PROFILE("Профиль",Icons.Default.Person)
}
@Composable internal fun QubatDriverApp(vm:ChargingViewModel,partnerLabel:String?,onPartner:()->Unit,onPartnerDemo:()->Unit) {
    DriverDiscountProvider { QubatDriverContent(vm,partnerLabel,onPartner,onPartnerDemo) }
}
@Composable private fun QubatDriverContent(vm:ChargingViewModel,partnerLabel:String?,onPartner:()->Unit,onPartnerDemo:()->Unit) {
    val discounts=LocalDriverDiscounts.current
    val demoStations=LocalDemoDriverStations.current
    val state by vm.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(Tab.HOME.name) }
    val tab=Tab.valueOf(tabName)
    var selectedId by rememberSaveable { mutableStateOf(DemoData.stations.first().id) }
    var selectedConnectorId by rememberSaveable {mutableStateOf<String?>(null)}
    var requireExplicitConnector by rememberSaveable {mutableStateOf(false)}
    var focusedConnectorId by rememberSaveable {mutableStateOf<String?>(null)}
    var addingVehicle by rememberSaveable {mutableStateOf(false)}
    androidx.activity.compose.BackHandler(addingVehicle) {addingVehicle=false;tabName=Tab.CHARGE.name}
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val city:String?=null
    var minPower by rememberSaveable { mutableIntStateOf(0) }
    var statusName by rememberSaveable { mutableStateOf<String?>(null) }
    var location by remember { mutableStateOf<GeoPoint?>(null) }
    var locating by remember { mutableStateOf(false) }
    var locationMessage by remember { mutableStateOf("Местоположение не определено") }
    var locationFocus by remember {mutableIntStateOf(0)}
    var waitingForLocationFocus by remember {mutableStateOf(false)}
    var refiningLocation by remember {mutableStateOf(false)}
    val context=LocalContext.current
    var publicNetwork by rememberSaveable { mutableStateOf<PublicNetwork?>(null) }
    var publicFilters by rememberSaveable { mutableStateOf(false) }
    var mapCardId by remember { mutableStateOf<String?>(null) }
    var publicDetailId by rememberSaveable { mutableStateOf<String?>(null) }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var publicDirectory by remember(context) { mutableStateOf(emptyList<PublicChargingSite>()) }
    LaunchedEffect(context,demoStations) {
        publicDirectory = if (demoStations) emptyList() else withContext(Dispatchers.IO) {
            loadPublicChargingSites(context)
        }
    }
    val showingDirectory = !demoStations && (tab == Tab.HOME || tab == Tab.STATIONS)
    var publicStatus by remember { mutableStateOf(emptyMap<String,List<PublicPort>>()) }
    val publicRefreshRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    var lastReport by remember { mutableStateOf(StatusResponse()) }
    var refreshCycle by remember { mutableIntStateOf(0) }
    var publicRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle, showingDirectory) {
        if (!showingDirectory) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                while (true) {
                    publicRefreshRequests.tryReceive()
                    publicRefreshing = true
                    val startedAt = android.os.SystemClock.elapsedRealtime()
                    val fresh = withContext(Dispatchers.IO) { fetchPublicStationStatus() }
                    lastReport = fresh.copy(ports = null)
                    publicStatus = fresh.ports ?: retainFreshPublicStationStatus(publicStatus, Instant.now())
                    refreshCycle++
                    publicRefreshing = false
                    delay(PUBLIC_STATUS_RETRY_DELAY_MS)
                    val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
                    withTimeoutOrNull(PUBLIC_STATUS_REFRESH_MS - elapsed) {
                        publicRefreshRequests.receive()
                    }
                }
            } finally {
                publicStatus = emptyMap()
                publicRefreshing = false
            }
        }
    }
    val publicSites = remember(publicDirectory, publicStatus) {
        publicDirectory.map { it.withLivePorts(publicStatus) }
    }
    val byId = remember(publicSites) { publicSites.associateBy { it.id } }
    val openSite = (publicDetailId ?: mapCardId)?.let(byId::get)
    val sparkCard = rememberSparkCard(
        openSite?.takeIf { showingDirectory && it.network == PublicNetwork.SPARK },
        refreshCycle, publicRefreshing || lastReport.error != null,
    )
    val publicById = remember(byId, sparkCard) {
        if (sparkCard == null) byId else byId + (sparkCard.id to sparkCard)
    }
    val publicVisible=remember(publicSites,publicNetwork,query,location) {
        val filteredSites=publicSites.filter {(publicNetwork==null || it.network==publicNetwork) && it.matches(query)}
        location?.let {point->filteredSites.sortedBy {distanceKm(point,it.point)}} ?: filteredSites
    }
    val publicMapSites=remember(publicVisible) {publicVisible.map(PublicChargingSite::mapStation)}
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(tab) { keyboard?.hide() }
    val scope=rememberCoroutineScope()
    val snackbar=remember { SnackbarHostState() }
    fun message(text:String) { scope.launch { snackbar.showSnackbar(text) } }
    val tracker=remember(context,lifecycle) {
        ForegroundLocation(context,lifecycle,onFix={fix->
            location=GeoPoint(fix.latitude,fix.longitude)
            if(waitingForLocationFocus || (refiningLocation && fix.accuracy<=100f)) {locationFocus++;waitingForLocationFocus=false}
            if(fix.accuracy<=100f) refiningLocation=false
        },onState={busy,text->locating=busy;locationMessage=text})
    }
    DisposableEffect(tracker) {onDispose {tracker.close()}}
    fun locate() {waitingForLocationFocus=true;refiningLocation=true;tracker.request()}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if(result.values.any { it }) locate() else { locationMessage="Разрешите доступ к геопозиции в настройках приложения."; locating=false }
    }
    fun askLocation() {
        if(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
    }
    LaunchedEffect(tracker) {
        if(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate()
    }
    val chargingPercents=state.charges.associate{it.session.connectorId to demoBatteryPercent(it.progress.energyKwh)}
    val stations=remember(chargingPercents,state.completedConnectorIds) {
        DemoData.stations.map {it.withConnectorSessions(chargingPercents,state.completedConnectorIds)}
    }
    val filtered=remember(stations,query,city,minPower,statusName) {filterStations(stations,query,city,minPower,statusName?.let { StationStatus.valueOf(it) })}
    val visible=remember(filtered,location) {location?.let { p -> filtered.sortedBy { distanceKm(p,it.point) } } ?: filtered}
    val selected=stations.first { it.id==selectedId }
    fun openConnector(site:Station,port:Connector) {
        if(state.charges.any{it.session.connectorId==port.id}) {
            addingVehicle=false;focusedConnectorId=null;tabName=Tab.CHARGE.name
        } else if(port.state==ConnectorState.CONNECTED) {
            if(state.charges.size>=ChargingEngine.MAX_CARS) {message("Уже заряжаются два автомобиля");return}
            selectedId=site.id;selectedConnectorId=port.id;requireExplicitConnector=false;addingVehicle=state.active
            focusedConnectorId=null;tabName=Tab.CHARGE.name
        } else focusedConnectorId=port.id
    }
    val chargeInbox=LocalChargeLinks.current
    val delivery=chargeInbox?.pending
    LaunchedEffect(delivery) {
        val event=delivery ?: return@LaunchedEffect
        val link=event.target
        val site=stations.firstOrNull {it.id==link.stationId}
        if(site==null || !link.isKnown(stations)) {
            chargeInbox?.consume(event)
            message("Ссылка зарядки недействительна")
            return@LaunchedEffect
        }
        // The link selects a target; it never invokes vm.start(), stop(), or payment.
        focusedConnectorId=null
        detailId=null
        tabName=Tab.CHARGE.name
        when {
            state.charges.any {it.session.connectorId==link.connectorId} -> addingVehicle=false
            state.charges.size>=ChargingEngine.MAX_CARS -> {
                addingVehicle=false
                message("Уже заряжаются два автомобиля")
            }
            else -> {
                selectedId=site.id
                selectedConnectorId=link.connectorId
                requireExplicitConnector=link.connectorId==null
                addingVehicle=state.active
            }
        }
        chargeInbox?.consume(event)
    }
    run {
        Scaffold(modifier=Modifier.imePadding(),containerColor=Forest,snackbarHost={ SnackbarHost(snackbar) {data->Snackbar {AppText(data.visuals.message)}} },bottomBar={
            NavigationBar(modifier=Modifier.depthFrame(RoundedCornerShape(topStart=18.dp,topEnd=18.dp),SurfaceGreen,0.dp,fill=false),containerColor=SurfaceGreen) { Tab.entries.forEach { item -> PressNavigationBarItem(selected=tab==item,onClick={tabName=item.name},icon={AppIcon(item.icon,item.label)},label={AppText(item.label,fontSize=11.sp,maxLines=1)},colors=NavigationBarItemDefaults.colors(indicatorColor=MaterialTheme.colorScheme.primary.copy(alpha=.15f),selectedIconColor=Lime,selectedTextColor=Lime,unselectedIconColor=Muted,unselectedTextColor=Muted)) } }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).pageOpening(tab)) {
                if(tab==Tab.HOME && !demoStations) {
                    MapHome(publicMapSites,query,location,locationFocus,locating,locationMessage,0,null,
                        onQuery={query=it},onCity={},onPower={},onStatus={},onLocate={askLocation()},
                        onDetail={publicDetailId=it.id},onConnector={_,_->},
                        publicSites=publicById,onPublicFilters={publicFilters=true},
                        onPublicCardChanged={mapCardId=it},
                        publicRefreshing=publicRefreshing, statusReport=lastReport,
                        onPublicRefresh={publicRefreshRequests.trySend(Unit)}, onPublicMessage=::message)
                } else if(tab==Tab.STATIONS && !demoStations) {
                    PublicStationsList(publicVisible,query,location,{query=it},{publicFilters=true}) {publicDetailId=it.id}
                } else if(tab==Tab.HOME) {
                    MapHome(visible,query,location,locationFocus,locating,locationMessage,minPower,statusName,
                        onQuery={query=it},
                        onCity={},onPower={minPower=it},onStatus={statusName=it},onLocate={askLocation()},
                        onDetail={detailId=it.id;selectedId=it.id},onConnector=::openConnector)
                } else if(tab==Tab.STATIONS) {
                    StationsList(visible,query,city,minPower,statusName,location,
                        onQuery={query=it},onCity={},onPower={minPower=it},onStatus={statusName=it},
                        onDetail={detailId=it.id},onConnector=::openConnector)
                } else if(tab==Tab.WALLET) {
                    WalletContent(state.availableBalanceMinor,state.active,state.history) {amount,method->vm.topUp(amount,method)}
                } else if(tab==Tab.PROFILE) {
                    ProfileContent(state.availableBalanceMinor,partnerLabel=partnerLabel,onPartner=onPartner,onPartnerDemo=onPartnerDemo) {tabName=Tab.WALLET.name}
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                        BrandMark(44.dp)
                        Column(Modifier.weight(1f).padding(start=12.dp)) {
                            AppText("QUBAT EV",fontWeight=FontWeight.Black,fontSize=21.sp,letterSpacing=2.sp)
                            AppText("Энергия для всего Кыргызстана",color=Muted,fontSize=11.sp,lineHeight=14.sp,maxLines=2)
                        }
                        ThemeToggle()
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.3f))
                    Column(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp),
                    ) {
                        if(!demoStations && !state.active) {
                            Panel {
                                AppText("Выберите зарядную станцию",fontWeight=FontWeight.Bold)
                                AppText("Откройте карточку станции и перейдите в приложение её оператора.",color=Muted)
                                DepthButton(onClick={tabName=Tab.STATIONS.name}) {AppText("Найти станцию")}
                            }
                        } else {
                            val station=selected
                            val chosenPort=station.connectors.firstOrNull {it.id==selectedConnectorId}
                                ?: if(requireExplicitConnector) null else station.connectors.firstOrNull {it.state==ConnectorState.CONNECTED}
                            ChargeContent(station,chosenPort,state,addingVehicle,
                                onChoose={selectedId=station.id;selectedConnectorId=it.id;requireExplicitConnector=false},
                                onStart={
                                    val rate=discounts[station.id]?.rateMinor ?: station.tariffMinor
                                    if(demoStations && vm.start(station,chosenPort?.id,rate)) {
                                        selectedConnectorId=chosenPort?.id
                                        addingVehicle=false
                                    } else message("Не удалось начать: проверьте тариф, подключение и учебный баланс")
                                },
                                onStop={id->vm.stop(id)},
                                onRelease={chosenPort?.let {vm.releaseConnector(it.id)}},
                                onStations={tabName=Tab.STATIONS.name},
                                onAddVehicle={addingVehicle=demoStations;selectedConnectorId=null;requireExplicitConnector=false;query="";minPower=0;statusName=null;tabName=Tab.STATIONS.name},
                                onCancel={addingVehicle=false})
                        }
                    }
                }
            }
            if(publicFilters) {
                val networks=remember(publicSites) { PublicNetwork.entries.filter {network->publicSites.any {it.network==network}} }
                PublicNetworkFilters(networks,publicNetwork,{publicNetwork=it}) {publicFilters=false}
            }
            publicDetailId?.let(publicById::get)?.let {site->
                PublicStationDetails(site,{publicDetailId=null},::message)
            }
            if(demoStations) focusedConnectorId?.let {id->
                val site=stations.firstOrNull {s->s.connectors.any {it.id==id}}
                val port=site?.connectors?.firstOrNull {it.id==id}
                if(site!=null && port!=null) AlertDialog(modifier=Modifier.depthFrame(RoundedCornerShape(28.dp),MaterialTheme.colorScheme.surfaceContainerHigh,3.dp,fill=false),onDismissRequest={focusedConnectorId=null},
                    title={AppText("Аппарат ${site.chargerNumber(id)} · разъём ${port.number}")},
                    text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        AppText(port.state.title,color=Color(port.state.argb),fontWeight=FontWeight.Bold,modifier=Modifier.testTag("connector-dialog-state"))
                        AppText("${site.city} · ${site.title}")
                        AppText("GB/T DC · 80 кВт · "+driverRateLabel(discounts[site.id]?.rateMinor?:site.tariffMinor),color=Muted,fontSize=13.sp)
                        DriverDiscountBadge(site.id)
                        port.percent?.let {AppText("Демо-уровень заряда: $it%",color=Color(port.state.argb))}
                        AppText(when(port.state) {
                            ConnectorState.FREE -> "Разъём свободен. Подключите кабель перед запуском."
                            ConnectorState.CONNECTED -> "Автомобиль подключён и ожидает запуска зарядки."
                            ConnectorState.CHARGING -> "Идёт демонстрационная зарядка. Разъём занят."
                            ConnectorState.COMPLETED -> "Сеанс завершён. Разъём ещё не освобождён."
                            ConnectorState.ERROR -> "Демонстрационная ошибка разъёма. Запуск недоступен."
                            ConnectorState.OFFLINE -> "Разъём недоступен."
                        },color=Muted,fontSize=13.sp)
                    }},confirmButton={
                        if(id in state.completedConnectorIds) PressTextButton(onClick={vm.releaseConnector(id);focusedConnectorId=null}) {AppText("Освободить разъём")}
                    },dismissButton={PressTextButton(onClick={focusedConnectorId=null}) {AppText("Закрыть")}})
            }
            if(demoStations) detailId?.let { id ->
                val s=stations.first {it.id==id}
                AlertDialog(modifier=Modifier.depthFrame(RoundedCornerShape(28.dp),MaterialTheme.colorScheme.surfaceContainerHigh,3.dp,fill=false),onDismissRequest={detailId=null},title={AppText("${s.city} · ДЕМО")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    AppText(s.title,fontWeight=FontWeight.Bold);AppText("${s.status.title} · ${s.availableConnectors} из ${s.connectorCount} мест свободно\n80 кВт на место · GB/T DC")
                    DriverDiscountPrice(s.id)
                    AppText("Вымышленная станция у центра города. По этим координатам зарядной станции может не быть. Маршрут — только для проверки интерфейса.",color=Amber)
                    AppText("${s.point.lat}, ${s.point.lon}",color=Muted)
                    DepthOutlinedButton(onClick={openRoute(context,s,::message)},modifier=Modifier.fillMaxWidth()) {AppText("Учебный маршрут · 2ГИС")}
                    PressTextButton(onClick={openGoogleRoute(context,s,::message)}) {AppText("Открыть маршрут в Google Maps")}
                }},confirmButton={PressTextButton(onClick={selectedId=s.id;selectedConnectorId=null;requireExplicitConnector=false;addingVehicle=state.active && state.charges.size<ChargingEngine.MAX_CARS;detailId=null;tabName=Tab.CHARGE.name}) {AppText("К зарядке")}},dismissButton={PressTextButton(onClick={detailId=null}){AppText("Закрыть")}})
            }
        }
    }
}

// Both the map and the list can open the same site. Share one load per visible card.
// Tying results to the site and map refresh prevents cross-site and previous-session data.
@Composable
private fun rememberSparkCard(
    site: PublicChargingSite?,
    cycle: Int,
    paused: Boolean,
): PublicChargingSite? {
    if (site == null) return null
    var details by remember(site, cycle) { mutableStateOf(emptyMap<String, Map<String, Int>>()) }
    LaunchedEffect(site, cycle, paused) {
        if (paused) return@LaunchedEffect
        for (pair in site.sparkRequests(Instant.now()).chunked(2)) {
            coroutineScope {
                for (sourceId in pair) launch {
                    val percentages = withContext(Dispatchers.IO) { fetchSparkPercentages(sourceId) }
                    details = details + (sourceId to percentages)
                }
            }
        }
    }
    if (paused && details.isEmpty()) return null
    return remember(site, cycle, details) { site.withSparkPercentages(details, Instant.now()) }
}
