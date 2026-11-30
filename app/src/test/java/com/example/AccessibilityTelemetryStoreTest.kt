package com.example

import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.data.telemetry.WindowMetadataSnapshot
import com.example.domain.OfferSource
import com.example.domain.ParsedOfferData
import com.example.domain.UberOfferParser
import com.example.service.ScreenshotDebouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AccessibilityTelemetryStoreTest {

    @Before
    fun setUp() {
        AccessibilityTelemetryStore.resetForTests()
    }

    @Test
    fun `preserves valid offer against empty weaker and stale OCR results even when preference is false`() {
        val fullOffer = UberOfferParser.parseFromRawLines(
            listOf(
                "UberX",
                "R$ 24,80",
                "4 min (1,2 km) até você",
                "18 min (10,4 km) de viagem",
                "Av. Paulista, 1578 - Bela Vista",
                "Rua Augusta, 2100 - Cerqueira César"
            ),
            OfferSource.ACCESSIBILITY
        )
        record(fullOffer, sequence = 10L, preserve = false)

        AccessibilityTelemetryStore.recordReferenceEvent(
            packageName = "com.aistudio.copilotodetector.vqxrmp",
            eventTypeName = "WINDOW_STATE_CHANGED",
            rootStrategy = "reference test",
            rootsCount = 1,
            rawNodes = emptyList(),
            processingTimeMs = 0.1,
            errorDetail = null
        )
        assertEquals("R$ 24,80", AccessibilityTelemetryStore.state.value.activeOffer.offerValue)

        record(UberOfferParser.parseFromRawLines(emptyList()), sequence = 11L, preserve = false)
        assertEquals("R$ 24,80", AccessibilityTelemetryStore.state.value.activeOffer.offerValue)
        assertTrue(AccessibilityTelemetryStore.state.value.isPreservedOffer)

        val weakerSameOffer = UberOfferParser.parseFromRawLines(listOf("R$ 24,80"), OfferSource.LOCAL_OCR)
        record(weakerSameOffer, sequence = 12L, preserve = false)
        assertEquals(7, AccessibilityTelemetryStore.state.value.activeOffer.parsedCount)

        val lateOlderOffer = UberOfferParser.parseFromRawLines(listOf("R$ 99,99"), OfferSource.LOCAL_OCR)
        record(lateOlderOffer, sequence = 9L, preserve = false)
        assertEquals("R$ 24,80", AccessibilityTelemetryStore.state.value.activeOffer.offerValue)

        val lastEventBeforeReset = AccessibilityTelemetryStore.state.value.lastEvent
        AccessibilityTelemetryStore.resetDiagnostics()
        val afterReset = AccessibilityTelemetryStore.state.value
        assertEquals("R$ 24,80", afterReset.activeOffer.offerValue)
        assertEquals(lastEventBeforeReset, afterReset.lastEvent)
        assertEquals(0L, afterReset.diagnostics.totalEvents)
    }

    @Test
    fun `records target window metadata in logs and snapshot`() {
        val window = WindowMetadataSnapshot(
            type = "TYPE_APPLICATION",
            layer = 4,
            packageName = "com.ubercab.driver",
            childCount = 2,
            accessibilityDataSensitive = true
        )
        AccessibilityTelemetryStore.recordWindowMetadata(listOf(window))

        assertEquals(listOf(window), AccessibilityTelemetryStore.state.value.windowMetadata)
        assertTrue(AccessibilityTelemetryStore.state.value.logs.first().message.contains("window.type=TYPE_APPLICATION"))
        assertTrue(AccessibilityTelemetryStore.state.value.logs.first().message.contains("accessibilityDataSensitive=true"))
    }

    @Test
    fun `screenshot debouncer suppresses rapid repeated captures`() {
        val debouncer = ScreenshotDebouncer(debounceMs = 1_500L)
        assertTrue(debouncer.tryAcquire(10_000L))
        assertFalse(debouncer.tryAcquire(10_200L))
        assertFalse(debouncer.tryAcquire(11_499L))
        assertTrue(debouncer.tryAcquire(11_500L))
    }

    private fun record(offer: ParsedOfferData, sequence: Long, preserve: Boolean) {
        AccessibilityTelemetryStore.recordAccessibilityEvent(
            packageName = "com.ubercab.driver",
            eventTypeName = "TEST",
            rootStrategy = "unit test",
            rootsCount = 0,
            rawNodes = emptyList(),
            parsedOffer = offer,
            readLatencyMs = 0.0,
            parserLatencyMs = 0.0,
            errorDetail = null,
            preserveLastValidOffer = preserve,
            throttleUiMs = 0,
            captureSequence = sequence
        )
    }
}
