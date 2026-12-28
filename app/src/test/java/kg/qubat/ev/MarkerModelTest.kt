package kg.qubat.ev

import org.junit.Assert.*
import org.junit.Test

class MarkerModelTest {
    @Test fun mapsCurrentStatesWithoutChangingChargingOrInventingReservations() {
        assertEquals(0xFF25BB7D.toInt(),markerAvailability("FREE").argb)
        listOf("CONNECTED","CHARGING","COMPLETED").forEach{assertEquals(MarkerAvailability.OCCUPIED,markerAvailability(it))}
        assertEquals(0xFFEF594D.toInt(),markerAvailability("CHARGING").argb)
        assertEquals(0xFFF5A43D.toInt(),markerAvailability("RESERVED").argb)
        listOf("ERROR","OFFLINE","FAULTED","OUTOFORDER","UNAVAILABLE").forEach{assertEquals(MarkerAvailability.UNAVAILABLE,markerAvailability(it))}
        listOf("UNKNOWN","","UNRECOGNIZED").forEach{assertEquals(MarkerAvailability.UNKNOWN,markerAvailability(it))}
        assertEquals(0xFF96A0AA.toInt(),markerAvailability("ERROR").argb)
    }
    @Test fun supportsRequestedCountsAndLargeLocationsWithEqualPositiveSegments() {
        listOf(1,2,4,6,8,10,12,16,20,32,64,128).forEach{count->
            val states=List(count){MarkerAvailability.entries[it%4]}
            val parts=markerSegments(states)
            assertEquals(count,parts.size)
            val step=360f/count
            val gap=step-parts.first().sweep
            assertTrue(gap>0f && parts.first().sweep>0f)
            assertEquals(360f,parts.sumOf{it.sweep.toDouble()}.toFloat()+gap*count,.001f)
            parts.zipWithNext().forEach{(a,b)->assertEquals(step,b.start-a.start,.001f)}
            assertEquals(states.map{it.argb},parts.map{it.color})
        }
        assertTrue(markerSegments(emptyList()).isEmpty())
    }
    @Test fun fourTwoPortApparatusesProduceEightPhysicalSegmentsAndOnlyOneChangesColour() {
        val ports=(1..8).map{Connector("p$it",if(it%2==1)1 else 2,ConnectorState.FREE)}
        val site=Station("site","City","Site",GeoPoint(0.0,0.0),
            ports.chunked(2).mapIndexed{i,p->Charger("unit$i",i+1,p)})
        assertEquals(4,site.chargerCount)
        assertEquals(8,markerSegments(markerStates(site)).size)
        val changed=site.copy(chargers=site.chargers.mapIndexed{i,unit->
            if(i!=2)unit else unit.copy(connectors=unit.connectors.mapIndexed{j,port->if(j==0)port.copy(state=ConnectorState.CHARGING) else port})
        })
        assertNotEquals(stationMarkerKey(site,false),stationMarkerKey(changed,false))
        assertEquals(listOf(4),markerStates(site).zip(markerStates(changed)).mapIndexedNotNull{i,pair->if(pair.first!=pair.second)i else null})
    }
    @Test fun animationKeepsTheNormalSizeAndShrinksToEightyPercent() {
        assertEquals(1f,markerDisplayScale(480,3f),.00001f)
        assertEquals(1f/3f,markerDisplayScale(480,1f),.00001f)
        assertEquals(2f,markerDisplayScale(0,2f),.00001f)
        assertEquals(146,MARKER_BITMAP_SIZE)
        assertEquals(200L,MARKER_ANIMATION_MS)
        assertEquals(1f,markerScale(0f),.00001f)
        assertEquals(.8f,markerScale(1f),.00001f)
        assertEquals(.9f,markerScale(.5f),.00001f)
        assertEquals(1f,markerScale(-2f),.00001f)
        assertEquals(.8f,markerScale(2f),.00001f)
        assertEquals(0,markerFrame(0f))
        assertEquals(MARKER_ANIMATION_FRAMES,markerFrame(1f))
    }
}
