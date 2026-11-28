package kg.qubat.ev

import android.view.View
import android.view.ViewGroup

internal fun findStationMarkerOverlay(view:View):StationMarkerOverlay? {
    if(view is StationMarkerOverlay)return view
    if(view is ViewGroup)for(i in 0 until view.childCount)
        findStationMarkerOverlay(view.getChildAt(i))?.let{return it}
    return null
}
