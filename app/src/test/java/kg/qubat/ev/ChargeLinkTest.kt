package kg.qubat.ev

import org.junit.Assert.*
import org.junit.Test

class ChargeLinkTest {
    private val station = "demo-bishkek"
    private val connector = "demo-bishkek-unit-2-port-1"

    @Test fun parsesStationAndExactPort() {
        val link = ChargeLink.parse("qubatev://charge?station=$station&connector=$connector")
        assertEquals(ChargeLink(station, connector), link)
        assertTrue(link!!.isKnown(DemoData.stations))
        assertEquals(link, ChargeLink.parse(link.asUri()))
        assertEquals(link, ChargeLink.parse("qubatev://charge/?connector=$connector&station=$station"))
    }

    @Test fun stationOnlyDoesNotInventAPort() {
        val link = ChargeLink.parse("qubatev://charge?station=$station")!!
        assertNull(link.connectorId)
        assertTrue(link.isKnown(DemoData.stations))
    }

    @Test fun rejectsUnknownOrMismatchedCatalogIds() {
        assertFalse(ChargeLink("3", null).isKnown(DemoData.stations))
        assertFalse(ChargeLink(station, "demo-osh-unit-1-port-1").isKnown(DemoData.stations))
        assertFalse(ChargeLink(station, "$station-unit-99-port-1").isKnown(DemoData.stations))
    }

    @Test fun rejectsMalformedAndActionParameters() {
        val invalid = listOf(
            null, "", "https://charge?station=$station", "qubatev://other?station=$station",
            "qubatev://user@charge?station=$station", "qubatev://charge:80?station=$station",
            "qubatev://charge/other?station=$station", "qubatev://charge?station=$station#fragment",
            "qubatev://charge", "qubatev://charge?connector=$connector",
            "qubatev://charge?station=", "qubatev://charge?station=$station&",
            "qubatev://charge?station=$station&station=demo-osh",
            "qubatev://charge?station=$station&connector=$connector&connector=$connector",
            "qubatev://charge?station=$station&start=true", "qubatev://charge?station=$station&price=0",
            "qubatev://charge?station=demo%2Dbishkek",
            "qubatev://charge?station=" + "a".repeat(97)
        )
        invalid.forEach { assertNull(it, ChargeLink.parse(it)) }
    }
}
