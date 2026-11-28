@file:Suppress("DEPRECATION")
package kg.qubat.ev

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.annotations.Marker
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

class StationMarkerTest {
    private val compose=createAndroidComposeRule<MainActivity>()
    private fun shell(command:String):String {
        val fd=InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use{it.readText().trim()}
    }
    private val cleanup=object:TestRule {
        override fun apply(base:Statement,description:Description)=object:Statement(){
            override fun evaluate(){
                val context=InstrumentationRegistry.getInstrumentation().targetContext
                val ui=context.getSharedPreferences("qubat_ui",0)
                val wallet=context.getSharedPreferences("qubat_demo_v1",0)
                val oldLanguage=ui.getString("language",null)
                val oldWallet=wallet.getString("state",null)
                val duration=shell("settings get global animator_duration_scale")
                ui.edit().putString("language","ru").commit()
                wallet.edit().remove("state").commit()
                shell("settings put global animator_duration_scale 1")
                try{base.evaluate()}finally{
                    ui.edit().apply{if(oldLanguage==null)remove("language")else putString("language",oldLanguage)}.commit()
                    wallet.edit().apply{if(oldWallet==null)remove("state")else putString("state",oldWallet)}.commit()
                    shell("settings put global animator_duration_scale ${duration.takeIf{it.toFloatOrNull()!=null}?:"0"}")
                }
            }
        }
    }
    @get:Rule val chain:RuleChain=RuleChain.outerRule(cleanup).around(compose)
    private fun findMap(view:View):MapView? {
        if(view is MapView)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)findMap(view.getChildAt(i))?.let{return it}
        return null
    }
    private fun nativeMap():Pair<MapView,MapLibreMap> {
        lateinit var view:MapView;var map:MapLibreMap?=null
        compose.waitUntil(45000){compose.onNodeWithTag("world-map").stateDescriptionOnMain().contains("карта загружена")}
        compose.runOnIdle{view=requireNotNull(findMap(compose.activity.window.decorView));view.getMapAsync{map=it}}
        compose.waitUntil(10000){map!=null}
        return view to requireNotNull(map)
    }
    private fun overlay()=requireNotNull(findStationMarkerOverlay(compose.activity.window.decorView))
    private fun iconMatches(map:MapLibreMap,site:Station,selected:Boolean):Boolean=compose.runOnIdle{
        overlay().bitmapFor(site.id)?.sameAs(stationMarker(site,selected))==true
    }
    private fun capture(name:String) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        SystemClock.sleep(350)
        saveNativeCalendarPreview(name.removeSuffix(".png"))
    }
    private fun visibleMarkerPixels():Boolean {
        val screenshot=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        var count=0
        for(y in 0 until screenshot.height step 2)for(x in 0 until screenshot.width step 2) {
            val color=screenshot.getPixel(x,y)
            if(color==MarkerAvailability.FREE.argb || color==MarkerAvailability.OCCUPIED.argb)count++
        }
        screenshot.recycle()
        return count>25
    }
    private fun saveMatrix(bitmap:Bitmap,name:String="map-marker-counts.png") {
        val bytes=java.io.ByteArrayOutputStream().use{stream->
            bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);stream.toByteArray()
        }
        chargeShell("mkdir -p /data/local/tmp/qubat-charging")
        val pipes=InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("dd of=/data/local/tmp/qubat-charging/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).use{it.write(bytes)}
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).use{it.readBytes()}
    }
    private fun rendererMatrix() {
        val counts=listOf(1,2,4,6,8,10,12,16,20,32,64)
        val sheet=Bitmap.createBitmap(800,counts.size*174,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet);canvas.drawColor(Color.rgb(242,247,246))
        val text=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(23,59,55);textSize=20f}
        counts.forEachIndexed{row,count->
            val states=List(count){MarkerAvailability.entries[it%4]}
            val normal=renderConnectorMarker(states)
            val selected=renderConnectorMarker(states,1f)
            assertEquals(146,normal.width);assertEquals(146,selected.width)
            assertEquals(146,normal.height);assertEquals(146,selected.height)
            markerSegments(states).forEach{segment->
                val angle=(segment.start+segment.sweep/2)*PI/180
                val x=((56+cos(angle)*38.5)*146/112).roundToInt()
                val y=((51+sin(angle)*38.5)*146/112).roundToInt()
                // At dense 64-port resolution sampling can touch antialiased boundaries;
                // exact palette checks use counts up to 20 with a full centre pixel.
                if(count<=20)assertEquals("Segment colour at $count ports",segment.color,normal.getPixel(x,y))
            }
            assertEquals(0,normal.getPixel(0,0))
            assertEquals(Color.rgb(23,59,55),normal.getPixel((83*146f/112).toInt(),(51*146f/112).toInt()))
            canvas.drawText("$count ports",10f,row*174f+30,text)
            canvas.drawBitmap(normal,135f,row*174f+10,null)
            canvas.drawBitmap(selected,320f,row*174f+10,null)
            canvas.drawBitmap(renderConnectorMarker(List(count){MarkerAvailability.UNAVAILABLE}),505f,row*174f+10,null)
        }
        saveMatrix(sheet)
    }
    @Test fun physicalSegmentsSelectionAnimationAndLiveStatusUpdates() {
        rendererMatrix()
        compose.waitUntil(10000){compose.onAllNodesWithTag("launch-splash").fetchSemanticsNodes().isEmpty()}
        val (view,map)=nativeMap()
        compose.waitUntil(10000){compose.runOnIdle{overlay().markerIdentities().size==DemoData.stations.size}}
        val a=DemoData.stations.first()
        compose.waitUntil(5000){iconMatches(map,a,false)}
        if(InstrumentationRegistry.getArguments().getString("qubatWidePreview")=="true") {
            compose.runOnIdle{map.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(LatLng(42.5,74.7),7.0))}
        }
        // Let asynchronous native map tiles finish before taking the device screenshot.
        SystemClock.sleep(2000)
        compose.waitUntil(10000){visibleMarkerPixels()}
        capture("map-markers-normal.png")
        val ids=compose.runOnIdle{overlay().markerIdentities()}
        val point=compose.runOnIdle{map.projection.toScreenLocation(LatLng(a.point.lat,a.point.lon))}
        val density=compose.activity.resources.displayMetrics.density
        val started=SystemClock.uptimeMillis()
        compose.onNodeWithTag("world-map").performTouchInput{click(Offset(point.x,point.y-26*density))}
        compose.waitUntil(10000){compose.onAllNodesWithTag("map-station-card").fetchSemanticsNodes().isNotEmpty()}
        compose.waitUntil(5000){iconMatches(map,a,true)}
        println("QUBAT_MARKER selection final after ${SystemClock.uptimeMillis()-started} ms including gesture/card/test synchronization; animation duration=${MARKER_ANIMATION_MS}")
        compose.runOnIdle{assertEquals(ids,overlay().markerIdentities())}
        capture("map-markers-selected.png")

        // Exercise the existing map with controlled connector updates, not another app or renderer.
        var sites by mutableStateOf(listOf(a,DemoData.stations.first{it.id=="demo-tokmok"}))
        var selected by mutableStateOf(a.id)
        compose.runOnUiThread{compose.activity.setContent{
            QubatTheme{AppLanguageProvider{
                WorldMap(sites,null,null,selected,Modifier.fillMaxSize(),0,0,0,0){selected=it.id}
            }}
        }}
        compose.waitForIdle()
        val (_,live)=nativeMap()
        compose.waitUntil(10000){compose.runOnIdle{overlay().markerIdentities().size==2}}
        val b=sites[1]
        compose.waitUntil(5000){iconMatches(live,a,true)}
        val liveIds=compose.runOnIdle{overlay().markerIdentities()}
        compose.runOnIdle{selected=b.id}
        compose.waitUntil(5000){iconMatches(live,a,false)&&iconMatches(live,b,true)}
        val untouched=compose.runOnIdle{requireNotNull(overlay().bitmapFor(b.id))}
        val changed=a.copy(chargers=a.chargers.mapIndexed{i,unit->
            if(i!=0)unit else unit.copy(connectors=unit.connectors.mapIndexed{j,port->if(j==0)port.copy(state=ConnectorState.CHARGING)else port})
        })
        compose.runOnIdle{sites=listOf(changed,b)}
        compose.waitUntil(5000){iconMatches(live,changed,false)}
        compose.runOnIdle{assertSame(untouched,overlay().bitmapFor(b.id));assertEquals(liveIds,overlay().markerIdentities())}
        // Interrupt an in-flight transition and verify no old frame can overwrite its final target.
        compose.runOnIdle{selected=changed.id}
        SystemClock.sleep(35)
        compose.runOnIdle{selected=b.id}
        compose.waitUntil(5000){iconMatches(live,changed,false)&&iconMatches(live,b,true)}
        compose.runOnIdle{assertEquals(liveIds,overlay().markerIdentities())}
    }
}
