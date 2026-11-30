package com.example

import com.example.domain.UberOfferParser
import com.example.domain.OfferSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UberOfferParserTest {

    @Test
    fun `parses full Brazilian Uber Driver offer card`() {
        val lines = listOf(
            "UberX",
            "R$ 24,80",
            "R$ 2,38/km",
            "4 min (1,2 km) até você",
            "18 min (10,4 km) de viagem",
            "Av. Paulista, 1578 - Bela Vista",
            "Rua Augusta, 2100 - Cerqueira César"
        )

        val parsed = UberOfferParser.parseFromRawLines(lines)
        assertEquals("R$ 24,80", parsed.offerValue)
        assertEquals("1,2 km", parsed.pickupDistance)
        assertEquals("10,4 km", parsed.tripDistance)
        assertEquals("4 min", parsed.pickupTime)
        assertEquals("18 min", parsed.tripTime)
        assertEquals("Av. Paulista, 1578 - Bela Vista", parsed.origin)
        assertEquals("Rua Augusta, 2100 - Cerqueira César", parsed.destination)
        assertEquals(7, parsed.parsedCount)
        assertTrue(parsed.missingFieldReasons.isEmpty())
    }

    @Test
    fun `reports missing fields when tree has zero readable lines`() {
        val parsed = UberOfferParser.parseFromRawLines(emptyList())
        assertEquals(0, parsed.parsedCount)
        assertEquals(7, parsed.missingFieldReasons.size)
    }

    @Test
    fun `parses Brazilian total explicit rate additional and service category`() {
        val parsed = UberOfferParser.parseFromRawLines(
            listOf(
                "Exclusivo",
                "R$ 22,57",
                "Est. de R$1,10/km",
                "+R$ 2,25 incluído",
                "4 min (1,2 km) até você",
                "18 min (10,4 km) de viagem"
            ),
            OfferSource.LOCAL_OCR
        )

        assertEquals("R$ 22,57", parsed.offerValue)
        assertEquals("R$ 1,10/km", parsed.ratePerKm)
        assertEquals("+R$ 2,25", parsed.additionalValue)
        assertEquals("Exclusivo", parsed.serviceCategory)
        assertEquals("1,2 km", parsed.pickupDistance)
        assertEquals("10,4 km", parsed.tripDistance)
        assertEquals("4 min", parsed.pickupTime)
        assertEquals("18 min", parsed.tripTime)
        assertEquals(OfferSource.LOCAL_OCR, parsed.source)
    }

    @Test
    fun `derives rate per kilometer and recognizes UberX and Black`() {
        val uberX = UberOfferParser.parseFromRawLines(listOf("UberX", "R$ 16,02", "15 min (8,0 km) de viagem"))
        val black = UberOfferParser.parseFromRawLines(listOf("Black", "R$ 30,00"))

        assertEquals("UberX", uberX.serviceCategory)
        assertEquals("R$ 2,00/km", uberX.ratePerKm)
        assertTrue(uberX.ratePerKmIsDerived)
        assertEquals("Black", black.serviceCategory)
    }
}
