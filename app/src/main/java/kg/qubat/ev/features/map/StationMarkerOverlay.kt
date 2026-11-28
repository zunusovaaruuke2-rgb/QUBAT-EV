package kg.qubat.ev

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import kotlin.math.abs

/** Map-local drawing layer: native projection owns geography, this view owns only marker pixels.
 * Avoids depending on deprecated annotation sprites; camera movement does not recompose the app. */
internal class StationMarkerOverlay(context:Context):View(context) {
    var map:MapLibreMap?=null
    private class Entry(var station:Station,var key:String,var progress:Float,var bitmap:Bitmap) {
        var animation:ValueAnimator?=null
    }
    private val entries=linkedMapOf<String,Entry>()
    private val images=object:LinkedHashMap<String,Bitmap>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Bitmap>?)=size>64
    }
    private var selected=""
    init {setWillNotDraw(false);isClickable=false;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    internal fun markerIdentities()=entries.map{it.key to System.identityHashCode(it.value)}.toMap()
    internal fun bitmapFor(id:String)=entries[id]?.bitmap
    private fun image(station:Station,progress:Float):Bitmap {
        val frame=markerFrame(progress)
        return images.getOrPut("${markerStatusKey(station)}:$frame"){
            stationMarker(station,frame.toFloat()/MARKER_ANIMATION_FRAMES)
        }
    }
    fun update(stations:List<Station>,selectedId:String) {
        selected=selectedId
        val ids=stations.mapTo(hashSetOf()){it.id}
        entries.keys.filter{it !in ids}.toList().forEach{entries.remove(it)?.animation?.cancel()}
        stations.forEach{station->
            val target=if(station.id==selectedId)1f else 0f
            val key=stationMarkerKey(station,station.id==selectedId)
            val entry=entries.getOrPut(station.id){Entry(station,"",0f,image(station,0f))}
            entry.station=station
            if(entry.key!=key) {
                entry.animation?.cancel();entry.animation=null
                entry.key=key;entry.bitmap=image(station,entry.progress)
                if(abs(entry.progress-target)>.001f) {
                    var lastFrame=markerFrame(entry.progress)
                    entry.animation=ValueAnimator.ofFloat(entry.progress,target).apply{
                        duration=MARKER_ANIMATION_MS
                        interpolator=AccelerateDecelerateInterpolator()
                        addUpdateListener{animator->
                            entry.progress=animator.animatedValue as Float
                            val frame=markerFrame(entry.progress)
                            if(frame!=lastFrame && entries[station.id]===entry) {
                                entry.bitmap=image(entry.station,entry.progress)
                                lastFrame=frame;invalidate()
                            }
                        }
                        start()
                    }
                } else {
                    entry.progress=target;entry.bitmap=image(station,target)
                }
            }
        }
        invalidate()
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val native=map?:return
        fun draw(entry:Entry) {
            val point=native.projection.toScreenLocation(LatLng(entry.station.point.lat,entry.station.point.lon))
            val bitmap=entry.bitmap
            // Match Icon.getScale / native pixelRatio, including test/device density changes.
            val scale=markerDisplayScale(bitmap.density,resources.displayMetrics.density)
            val displayedWidth=bitmap.width*scale
            val displayedHeight=bitmap.height*scale
            val left=point.x-displayedWidth/2f
            val top=point.y-displayedHeight/2f
            if(left+displayedWidth<0 || top+displayedHeight<0 || left>width || top>height)return
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+displayedWidth,top+displayedHeight),null)
        }
        entries.forEach{(id,entry)->if(id!=selected)draw(entry)}
        entries[selected]?.let(::draw)
    }
    fun dispose() {
        entries.values.forEach{it.animation?.cancel()}
        entries.clear();images.clear();map=null
    }
}
