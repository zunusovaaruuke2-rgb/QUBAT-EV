package kg.qubat.ev

import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.maps.android.compose.*

@Composable fun CountryMap(stations:List<Station>,city:String?,location:GeoPoint?,selectedId:String,
    modifier:Modifier=Modifier,focusRequest:Int=0,zoomRequest:Int=0,locationFocus:Int=0,stationFocus:Int=0,onSelect:(Station)->Unit) {
    if(!BuildConfig.MAPS_CONFIGURED) {
        WorldMap(stations,city,location,selectedId,modifier,focusRequest,zoomRequest,locationFocus,stationFocus,onSelect)
        return
    }
    val centre=DemoData.cities.firstOrNull {it.name==city}?.point
    val camera=rememberCameraPositionState {position=CameraPosition.fromLatLngZoom(LatLng(41.5,74.7),5f)}
    LaunchedEffect(city) {camera.position=CameraPosition.fromLatLngZoom(centre?.let {LatLng(it.lat,it.lon)} ?: LatLng(41.5,74.7),if(centre!=null)11f else 5f)}
    LaunchedEffect(locationFocus) {if(locationFocus>0) location?.let {camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(it.lat,it.lon),15.5f))}}
    LaunchedEffect(stationFocus) {if(stationFocus>0) stations.firstOrNull {it.id==selectedId}?.let {camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(it.point.lat,it.point.lon),15f))}}
    LaunchedEffect(focusRequest) {if(focusRequest>0)camera.position=CameraPosition.fromLatLngZoom(LatLng(41.5,74.7),5f)}
    var previousZoom by remember {mutableIntStateOf(zoomRequest)}
    LaunchedEffect(zoomRequest) {
        if(previousZoom!=zoomRequest)camera.animate(if(zoomRequest>previousZoom)CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut())
        previousZoom=zoomRequest
    }
    var loaded by remember {mutableStateOf(false)}
    Box(modifier) {
        GoogleMap(modifier=Modifier.matchParentSize(),cameraPositionState=camera,contentPadding=PaddingValues(top=82.dp,bottom=230.dp),
            properties=MapProperties(minZoomPreference=0f,maxZoomPreference=21f,mapStyleOptions=if(!LocalNight.current) null else MapStyleOptions("""[{"elementType":"geometry","stylers":[{"color":"#16372b"}]},{"elementType":"labels.text.fill","stylers":[{"color":"#b9cfbd"}]},{"elementType":"labels.text.stroke","stylers":[{"color":"#173428"}]},{"featureType":"water","elementType":"geometry","stylers":[{"color":"#153f59"}]},{"featureType":"landscape.man_made","elementType":"geometry","stylers":[{"color":"#456175"},{"visibility":"on"}]},{"featureType":"road","elementType":"geometry","stylers":[{"color":"#7d9baf"}]}]""")),
            uiSettings=MapUiSettings(mapToolbarEnabled=false,zoomControlsEnabled=false,scrollGesturesEnabled=true,zoomGesturesEnabled=true),onMapLoaded={loaded=true}) {
            stations.forEach { s -> key(s.id) {
                val progress by animateFloatAsState(if(s.id==selectedId)1f else 0f,tween(MARKER_ANIMATION_MS.toInt()),label="station-marker-selection")
                val frame=markerFrame(progress)
                val state=remember(s.id){MarkerState(position=LatLng(s.point.lat,s.point.lon))}
                LaunchedEffect(s.point){state.position=LatLng(s.point.lat,s.point.lon)}
                Marker(state=state,icon=remember(markerStatusKey(s),frame) {
                    BitmapDescriptorFactory.fromBitmap(stationMarker(s,frame.toFloat()/MARKER_ANIMATION_FRAMES))
                },title=if(s.mapLabel==null) "ДЕМО · ${s.city}" else s.title,
                    snippet=if(s.mapLabel==null) "${s.availableConnectors} из ${s.connectorCount} свободно" else s.city,
                    onClick={onSelect(s);true})
            }}
            location?.let {Marker(state=remember(it) {MarkerState(position=LatLng(it.lat,it.lon))},title="Вы здесь",anchor=androidx.compose.ui.geometry.Offset(.5f,.5f),icon=remember {BitmapDescriptorFactory.fromBitmap(userLocationMarker())})}
        }
        if(!loaded) DepthSurface(modifier=Modifier.align(Alignment.TopStart).padding(top=90.dp,start=16.dp),color=SurfaceGreen) {AppText("Загрузка карты… Проверьте сеть и ключ",modifier=Modifier.padding(10.dp),fontSize=11.sp)}
    }
}
