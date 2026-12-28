package kg.qubat.ev

/** Map presentation only; charging states, reservations and billing are not changed here. */
internal enum class MarkerAvailability(val argb:Int) {
    FREE(0xFF25BB7D.toInt()), OCCUPIED(0xFFEF594D.toInt()),
    RESERVED(0xFFF5A43D.toInt()), UNAVAILABLE(0xFF96A0AA.toInt()),
    UNKNOWN(0xFF83ADD3.toInt())
}
internal const val MARKER_BITMAP_SIZE=146
internal const val MARKER_ANIMATION_MS=200L
internal const val MARKER_ANIMATION_FRAMES=12
internal const val MARKER_SELECTED_SCALE=.8f
internal data class MarkerSegment(val start:Float,val sweep:Float,val color:Int)

internal fun markerAvailability(stateName:String):MarkerAvailability=when(stateName) {
    "FREE","AVAILABLE"->MarkerAvailability.FREE
    "CONNECTED","CHARGING","COMPLETED","BUSY","OCCUPIED","FINISHING","PREPARING"->MarkerAvailability.OCCUPIED
    "RESERVED","RESERVING"->MarkerAvailability.RESERVED
    "OFFLINE","UNAVAILABLE","FAULTED","OUTOFORDER","ERROR"->MarkerAvailability.UNAVAILABLE
    else->MarkerAvailability.UNKNOWN
}
internal fun markerStates(station:Station):List<MarkerAvailability> {
    if(station.mapLabel==null) return station.connectors.map { markerAvailability(it.state.name) }
    return List(station.mapConnectorCount ?: 0) { index ->
        markerAvailability(station.mapConnectorStates.getOrNull(index).orEmpty())
    }
}
internal fun markerSegments(states:List<MarkerAvailability>):List<MarkerSegment> {
    if(states.isEmpty())return emptyList()
    val step=360f/states.size
    val gap=minOf(3f,step*.16f)
    return states.mapIndexed{index,status->MarkerSegment(-90f+index*step+gap/2,step-gap,status.argb)}
}
internal fun markerScale(progress:Float)=1f-(1f-MARKER_SELECTED_SCALE)*progress.coerceIn(0f,1f)
internal fun markerFrame(progress:Float)=kotlin.math.round(progress.coerceIn(0f,1f)*MARKER_ANIMATION_FRAMES).toInt()
internal fun markerStatusKey(station:Station)=station.mapLabel?.let {"$it:"}.orEmpty()+markerStates(station).joinToString(""){it.ordinal.toString()}
internal fun stationMarkerKey(station:Station,selected:Boolean)=markerStatusKey(station)+":"+if(selected)MARKER_ANIMATION_FRAMES else 0

// Native Icon uses bitmap density as its scale and the map's display density as pixelRatio.
internal fun markerDisplayScale(bitmapDensity:Int,viewDensity:Float)=viewDensity/(if(bitmapDensity>0)bitmapDensity/160f else 1f)
