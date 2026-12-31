package kg.qubat.ev

import android.graphics.PointF
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.time.Instant
import kotlin.math.abs
import org.json.JSONObject

class PublicStationDirectoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun publicCatalogContainsRealLocationsAndNoSimulatedPorts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sites = loadPublicChargingSites(context)
        assertTrue(sites.size >= 500)
        val charge24 = sites.filter { it.network == PublicNetwork.CHARGE24 }
        assertTrue(charge24.size >= 200)
        assertTrue(charge24.sumOf { it.equipment.size } >= 429)
        val asman = sites.single { it.title == "Асман (ниже)" }
        assertEquals(listOf("1", "2", "3", "4", "5"), asman.equipment.map { it.number })
        assertEquals(10, asman.knownConnectorCount)
        assertTrue(asman.equipment.all { it.powerKw == 80 })
        assertTrue(sites.count { it.network == PublicNetwork.SPARK } >= 200)
        assertTrue(sites.any { it.address?.contains("Ош") == true && it.knownConnectorCount != null })
        assertTrue(sites.any { it.address?.contains("Талас") == true && it.knownConnectorCount != null })
        assertEquals(sites.size, sites.map { it.id }.toSet().size)
        assertTrue(sites.map { it.network }.containsAll(PublicNetwork.entries))
        val alaArcha = sites.single { it.id == "spark-ala-archa" }
        assertEquals(listOf("1", "2", "3", "4", "5"), alaArcha.equipment.map { it.number })
        assertEquals(10, alaArcha.knownConnectorCount)
        assertEquals("S", alaArcha.mapStation().mapLabel)
        assertEquals(10, alaArcha.mapStation().mapConnectorCount)
        assertEquals(List(10) { MarkerAvailability.UNKNOWN }, markerStates(alaArcha.mapStation()))
        assertEquals("CH", PublicNetwork.CHARGE24.marker)
        val toktogul = sites.single { it.id == "charge24-yandex-2203625024" }
        assertEquals(8, toktogul.knownConnectorCount)
        assertEquals(4, toktogul.equipment.size)
        assertTrue(sites.all {
            it.point.lat in 39.0..43.4 && it.point.lon in 69.0..80.5 &&
                it.source.startsWith("https://") && it.mapStation().connectors.isEmpty()
        })
    }

    @Test fun allNetworksRespectBlockedDevicesAndPortAvailability() {
        val now = Instant.parse("2026-12-30T15:45:12Z")
        for (network in listOf("spark","weway","charge24","evion","tazatok","redpay")) {
            val data = JSONObject("""{"meta":{"$network":{"source":"snapshot","updatedAt":"$now"}},
              "stations":[{"id":"$network:1","blocked":true,"connectors":[{"status":"CHARGING","percentage":76}]},
              {"id":"$network:2","active":false,"connectors":[{"status":"AVAILABLE"}]},
              {"id":"$network:3","connectors":[{"status":"AVAILABLE","available":false},
              {"status":"AVAILABLE","available":true},{"status":"CHARGING","percentage":42}]},
              {"id":"$network:4","restricted":true,"connectors":[{"status":"AVAILABLE"}]}]}""")
            val m = parsePublicStationStatus(data, now)
            assertEquals(3, m.size)
            assertTrue(m.getValue("$network:1").single().percent == null)
            assertEquals("UNAVAILABLE", m.getValue("$network:1").single().state)
            assertEquals("UNAVAILABLE", m.getValue("$network:2").single().state)
            assertEquals(listOf("UNAVAILABLE","AVAILABLE","CHARGING"), m.getValue("$network:3").map { it.state })
            assertEquals(42, m.getValue("$network:3").last().percent)
            assertTrue(parsePublicStationStatus(data, now.plusSeconds(301)).isEmpty())
        }
    }

    @Test fun sparkCardJoinsByDeviceEvseAndConnectorWithoutChangingAvailability() {
        val now = Instant.parse("2026-12-31T15:11:05Z")
        val map = JSONObject("""{"meta":{"spark":{"source":"live","updatedAt":"$now"}},
            "sites":[{"devices":[
              {"id":"spark:one","sourceId":"one","connectors":[
                {"evseId":1,"connectorId":2,"status":"OCCUPIED","percentage":null},
                {"evseId":1,"connectorId":1,"status":"OCCUPIED"}]},
              {"id":"spark:two","sourceId":"two","connectors":[
                {"evseId":2,"connectorId":1,"status":"OCCUPIED"},
                {"evseId":1,"connectorId":2,"status":"AVAILABLE"}]},
              {"id":"spark:three","sourceId":"three","connectors":[
                {"evseId":1,"connectorId":1,"status":"OCCUPIED","chargingFinished":true},
                {"evseId":1,"connectorId":2,"status":"OCCUPIED","pending":true}]}
            ]}]}""")
        val site = PublicChargingSite("test","Кок-Жар",PublicNetwork.SPARK,null,null,
            GeoPoint(42.0,74.0),emptyList(),"https://tesla.bosh.kg/",
            listOf("one","two","three").map { PublicCharger(it,80,2,"spark:$it") })
            .withLivePorts(parsePublicStationStatus(map, now))
        assertEquals(listOf("one","two"), site.sparkRequests(now))
        val details = mapOf(
            "one" to parseSparkPercentages(JSONObject("""{"connectors":{
                "1:1":{"percentage":89},"1:2":{"percentage":90}}}""")),
            "two" to mapOf("1:1" to 99, "2:1" to 57, "1:2" to 80),
            "three" to mapOf("1:1" to 11, "1:2" to 12),
        )
        val card = site.withSparkPercentages(details, now)
        assertEquals(listOf(89,90,57,null,null,null), card.equipment.flatMap { it.ports }.map { it.percent })
        assertEquals(markerStates(site.mapStation()), markerStates(card.mapStation()))
        assertTrue(site.sparkRequests(now.plusSeconds(301)).isEmpty())
        assertTrue(site.withSparkPercentages(details,now.plusSeconds(301)).equipment
            .flatMap { it.ports }.all { it.percent == null })
        assertEquals(mapOf("1:1" to 0, "1:2" to 100), parseSparkPercentages(JSONObject("""
            {"connectors":{"1:1":{"percentage":0},"1:2":{"percentage":"100"},"2:1":{"percentage":null},
                "2:2":{"percentage":103},"3:1":{"percentage":-1},"3:2":{"percentage":""}}}
        """)))
    }

    @Test fun sparkOfflineOverridesStalePortStates() {
        val data = JSONObject("""{
          "meta":{"spark":{"source":"live","updatedAt":"2026-12-30T15:45:12Z"}},
          "stations":[{"id":"spark:10958","active":false,"connectors":[
            {"status":"AVAILABLE","available":false},{"status":"OCCUPIED","percentage":61}]},
            {"id":"spark:b","blocked":true,"connectors":[{"status":"AVAILABLE"}]},
            {"id":"spark:c","active":true,"connectors":[{"status":"AVAILABLE","available":false},
            {"status":"AVAILABLE","available":true},{"status":"OCCUPIED","available":false}]}]
        }""")
        val result = parsePublicStationStatus(data, Instant.parse("2026-12-30T15:45:15Z"))
        assertEquals(2, result.getValue("spark:10958").size)
        assertTrue(result.getValue("spark:10958").all { it.state == "UNAVAILABLE" && it.percent == null })
        assertEquals("UNAVAILABLE", result.getValue("spark:b").single().state)
        assertEquals(listOf("UNAVAILABLE","AVAILABLE","OCCUPIED"), result.getValue("spark:c").map { it.state })
    }

    @Test fun sparkAndEvionSnapshotsKeepOnlyReportedCharge() {
        val data = JSONObject("""{
          "meta":{"spark":{"source":"snapshot","updatedAt":"2026-12-30T15:25:00Z"},
                  "evion":{"source":"snapshot","updatedAt":"2026-12-30T15:25:00Z"}},
          "stations":[{"id":"spark:a","connectors":[{"status":"OCCUPIED","percentage":null}]},
                      {"id":"evion:b","connectors":[{"status":"UNKNOWN","ocppStatus":"Unavailable"},
                      {"status":"CHARGING","percentage":72},{"status":"UNKNOWN"}]}]
        }""")
        val now = Instant.parse("2026-12-30T15:25:30Z")
        val status = parsePublicStationStatus(data, now)
        val spark = status.getValue("spark:a").single()
        assertTrue(spark.snapshot && spark.state == "OCCUPIED" && spark.percent == null)
        val evion = status.getValue("evion:b")
        assertEquals(listOf("UNAVAILABLE", "CHARGING", "UNKNOWN"), evion.map { it.state })
        assertEquals(72, evion[1].percent)
        assertTrue(parsePublicStationStatus(data, now.plusSeconds(300)).isEmpty())
    }

    @Test fun statusAcceptsFreshPortsAndUsesNeutralMarkersForStaleData() {
        val snapshot = JSONObject("""{
            "meta": {
                "spark": {"source":"live", "updatedAt":"2026-12-27T09:00:00+00:00"},
                "weway": {"source":"live", "updatedAt":"2026-12-27T08:55:00+00:00"},
                "charge24": {"source":"snapshot", "updatedAt":"2026-12-27T09:01:00+00:00"}
            },
            "sites": [{"devices":[{"id":"spark:known", "connectors":[
                {"connectorId":1, "status":"AVAILABLE", "percentage":18},
                {"connectorId":2, "status":"CHARGING", "percentage":64}
            ]}]}],
            "stations": [
                {"id":"weway:old", "connectors":[{"status":"AVAILABLE"}]},
                {"id":"charge24:827", "connectors":[{"status":"CHARGING","percentage":76}]}
            ]
        }""")
        val now = Instant.parse("2026-12-27T09:02:00Z")
        val status = parsePublicStationStatus(snapshot, now)
        assertEquals(setOf("spark:known", "charge24:827"), status.keys)
        assertEquals(true, status.getValue("charge24:827").single().snapshot)
        assertEquals(76, status.getValue("charge24:827").single().percent)
        assertEquals(true, parsePublicStationStatus(snapshot, now.plusSeconds(241)).isEmpty())
        assertEquals(60_000L, PUBLIC_STATUS_REFRESH_MS)
        assertEquals(listOf(null, 64), status.getValue("spark:known").map { it.percent })
        val port = snapshot.getJSONArray("sites").getJSONObject(0).getJSONArray("devices")
            .getJSONObject(0).getJSONArray("connectors").getJSONObject(1)
        port.put("percentage", 65)
        assertEquals(65, parsePublicStationStatus(snapshot, now).getValue("spark:known")[1].percent)

        val site = PublicChargingSite("test", "Точка", PublicNetwork.SPARK, null, null,
            GeoPoint(42.0, 74.0), emptyList(), "https://tesla.bosh.kg/",
            listOf(PublicCharger("1", 80, 2, "spark:known")))
        assertEquals(listOf(MarkerAvailability.FREE, MarkerAvailability.OCCUPIED),
            markerStates(site.withLivePorts(status).mapStation()))
        assertEquals(List(2) { MarkerAvailability.UNKNOWN },
            markerStates(site.withLivePorts(parsePublicStationStatus(snapshot, now.plusSeconds(190))).mapStation()))
    }

    @Test fun missingStatusMarkerUsesBlueInsteadOfTheOfflinePalette() {
        val unknown = renderConnectorMarker(List(10) { MarkerAvailability.UNKNOWN }, label = "CH")
        val offline = renderConnectorMarker(List(10) { MarkerAvailability.UNAVAILABLE }, label = "CH")
        val colours = IntArray(MARKER_BITMAP_SIZE * MARKER_BITMAP_SIZE)

        unknown.getPixels(colours, 0, unknown.width, 0, 0, unknown.width, unknown.height)
        assertTrue(MarkerAvailability.UNKNOWN.argb in colours)
        assertTrue(MarkerAvailability.UNAVAILABLE.argb !in colours)
        offline.getPixels(colours, 0, offline.width, 0, 0, offline.width, offline.height)
        assertTrue(MarkerAvailability.UNAVAILABLE.argb in colours)
        assertTrue(MarkerAvailability.UNKNOWN.argb !in colours)
    }

    private fun withPublicMap(action: (ActivityScenario<MainActivity>) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("qubat_instrumentation", 0)
        preferences.edit().putBoolean("demo_driver_stations", false).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("launch-splash").fetchSemanticsNodes().isEmpty() }
                action(scenario)
            }
        } finally {
            preferences.edit().putBoolean("demo_driver_stations", true).commit()
        }
    }

    @Test fun standardLaunchFindsSparkAndOffersOperatorAndRoute() = withPublicMap {
        compose.onNodeWithText("Список", useUnmergedTree = true).performClick()
        compose.onNodeWithContentDescription("Поиск станции").performClick()
        compose.onNodeWithTag("station-search-field").performTextInput("Ала-Арча")
        // The park and the shopping centre both match this search on the national map.
        compose.onNodeWithTag("stations-list").performScrollToKey("spark-ala-archa")
        compose.onNodeWithTag("public-station-spark-ala-archa").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Перейти в Spark", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Перейти в Spark", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Маршрут в 2ГИС", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun stationSymbolFollowsDragAndOpensTheFiveApparatusSite() = withPublicMap { scenario ->
        val siteId = "spark-ala-archa"
        val site = loadPublicChargingSites(InstrumentationRegistry.getInstrumentation().targetContext)
            .single { it.id == siteId }
        val coordinate = LatLng(site.point.lat, site.point.lon)
        val mapNode = compose.onNodeWithTag("world-map")
        lateinit var mapView: MapView
        var map: MapLibreMap? = null
        scenario.onActivity { activity ->
            mapView = checkNotNull(findMapView(activity.window.decorView))
            mapView.getMapAsync { map = it }
        }
        compose.waitUntil(45_000) {
            compose.runOnIdle { map?.style?.getLayer(PUBLIC_STATION_LAYER) != null }
        }
        val native = compose.runOnIdle { requireNotNull(map) }
        compose.runOnIdle { native.moveCamera(CameraUpdateFactory.newLatLngZoom(coordinate, 15.0)) }

        fun markerAt(point: PointF): Boolean =
            native.queryRenderedFeatures(point, PUBLIC_STATION_LAYER)
                .any { it.getStringProperty(PUBLIC_STATION_ID) == siteId }

        compose.waitUntil(10_000) {
            compose.runOnIdle { markerAt(native.projection.toScreenLocation(coordinate)) }
        }
        val original = compose.runOnIdle { native.projection.toScreenLocation(coordinate) }
        mapNode.performTouchInput {
            // Keep the projected point clear of the map controls on compact displays.
            swipe(Offset(width * .38f, height * .43f), Offset(width * .62f, height * .43f), 400L)
        }
        compose.waitUntil(10_000) {
            compose.runOnIdle {
                val moved = native.projection.toScreenLocation(coordinate)
                abs(moved.x - original.x) > mapView.width * .15f && markerAt(moved) && !markerAt(original)
            }
        }
        val moved = compose.runOnIdle { native.projection.toScreenLocation(coordinate) }
        mapNode.performTouchInput { click(Offset(moved.x, moved.y)) }
        val equipmentTag = "public-equipment-$siteId"
        // The single-tap callback follows the double-tap detection window.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(equipmentTag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(equipmentTag, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Перейти в Spark", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun findMapView(view: View): MapView? {
        if (view is MapView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findMapView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
