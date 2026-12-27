package kg.qubat.ev

import android.graphics.PointF
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import kotlin.math.abs

class PublicStationDirectoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun publicCatalogContainsRealLocationsAndNoSimulatedPorts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sites = loadPublicChargingSites(context)
        assertTrue(sites.size >= 35)
        assertEquals(sites.size, sites.map { it.id }.toSet().size)
        assertTrue(sites.map { it.network }.containsAll(PublicNetwork.entries))
        val alaArcha = sites.single { it.id == "spark-ala-archa" }
        assertEquals(listOf("1", "2", "3", "4", "5"), alaArcha.equipment.map { it.number })
        assertEquals(10, alaArcha.knownConnectorCount)
        assertEquals("S", alaArcha.mapStation().mapLabel)
        assertEquals("CH", PublicNetwork.CHARGE24.marker)
        assertTrue(sites.all {
            it.point.lat in 39.0..43.4 && it.point.lon in 69.0..80.5 &&
                it.source.startsWith("https://") && it.mapStation().connectors.isEmpty()
        })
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
        compose.onNodeWithTag("public-station-spark-ala-archa").assertIsDisplayed().performClick()
        compose.onNodeWithText("Открыть приложение оператора").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Маршрут в 2ГИС").performScrollTo().assertIsDisplayed()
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
            swipe(Offset(width * .40f, height * .43f), Offset(width * .69f, height * .43f), 400L)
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
        compose.onNodeWithText("Аппарат №5", useUnmergedTree = true).assertExists()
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
