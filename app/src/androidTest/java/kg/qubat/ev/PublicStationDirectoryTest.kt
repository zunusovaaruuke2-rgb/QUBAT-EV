package kg.qubat.ev

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PublicStationDirectoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun publicCatalogContainsRealLocationsAndNoSimulatedPorts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sites = loadPublicChargingSites(context)
        assertTrue(sites.size >= 35)
        assertEquals(sites.size, sites.map { it.id }.toSet().size)
        assertTrue(sites.map { it.network }.containsAll(PublicNetwork.entries))
        assertTrue(sites.all {
            it.point.lat in 39.0..43.4 && it.point.lon in 69.0..80.5 &&
                it.source.startsWith("https://") && it.mapStation().connectors.isEmpty()
        })
    }

    @Test fun standardLaunchFindsSparkAndOffersOperatorAndRoute() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("qubat_instrumentation", 0)
        preferences.edit().putBoolean("demo_driver_stations", false).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("launch-splash").fetchSemanticsNodes().isEmpty() }
                compose.onNodeWithText("Список", useUnmergedTree = true).performClick()
                compose.onNodeWithContentDescription("Поиск станции").performClick()
                compose.onNodeWithTag("station-search-field").performTextInput("Ала-Арча")
                compose.onNodeWithTag("public-station-spark-ala-archa").assertIsDisplayed().performClick()
                compose.onNodeWithText("Открыть приложение оператора").assertIsDisplayed()
                compose.onNodeWithText("Маршрут в 2ГИС").assertIsDisplayed()
            }
        } finally {
            preferences.edit().putBoolean("demo_driver_stations", true).commit()
        }
    }
}
