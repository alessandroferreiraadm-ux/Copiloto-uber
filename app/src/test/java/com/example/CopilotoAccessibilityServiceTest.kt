package com.example

import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.service.CopilotoAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CopilotoAccessibilityServiceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AccessibilityTelemetryStore.resetForTests()
        AccessibilityTelemetryStore.clearLogs()
        AccessibilityTelemetryStore.resetDiagnostics()
        AccessibilityTelemetryStore.resetReferenceTest()
        AccessibilityTelemetryStore.setReferenceModeActive(false)
        AccessibilityTelemetryStore.setServiceConnected(false)
    }

    @Test
    fun `service lifecycle updates connection state safely`() {
        val controller = Robolectric.buildService(CopilotoAccessibilityService::class.java)
        val service = controller.create().get()

        // Invoke protected onServiceConnected via reflection to simulate Android system bind
        val onConnected = CopilotoAccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
        onConnected.isAccessible = true
        onConnected.invoke(service)

        assertTrue(AccessibilityTelemetryStore.state.value.serviceConnected)

        service.onInterrupt()
        assertFalse(AccessibilityTelemetryStore.state.value.serviceConnected)

        onConnected.invoke(service)
        assertTrue(AccessibilityTelemetryStore.state.value.serviceConnected)

        service.onUnbind(Intent())
        assertFalse(AccessibilityTelemetryStore.state.value.serviceConnected)

        controller.destroy()
        assertFalse(AccessibilityTelemetryStore.state.value.serviceConnected)
    }

    @Test
    fun `handles missing root gracefully and records timestamped error`() {
        val service = Robolectric.buildService(CopilotoAccessibilityService::class.java).create().get()
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED).apply {
            packageName = "com.ubercab.driver"
        }

        service.onAccessibilityEvent(event)

        val state = AccessibilityTelemetryStore.state.value
        assertEquals(1L, state.diagnostics.totalEvents)
        assertEquals(0L, state.diagnostics.rootsIdentified)
        assertEquals(1L, state.diagnostics.errors)
        assertEquals(1L, state.diagnostics.discarded)
        assertEquals("Evento sem raiz acessível", state.diagnostics.lastReadError)
        assertTrue(state.diagnostics.alerts.any { it.contains("Evento sem raiz acessível") && it.contains("com.ubercab.driver") })
    }

    @Test
    fun `traverses controlled reference tree extracts texts descriptions and viewIds without double recycle`() {
        AccessibilityTelemetryStore.setReferenceModeActive(true)
        val service = Robolectric.buildService(CopilotoAccessibilityService::class.java).create().get()

        val root = AccessibilityNodeInfo.obtain().apply {
            packageName = context.packageName
            className = "android.widget.LinearLayout"
            viewIdResourceName = "${context.packageName}:id/ref_root_container"
            contentDescription = "Cartão de teste controlado com valor trinta e dois reais e cinquenta centavos"
            isVisibleToUser = true
        }

        val childTitle = AccessibilityNodeInfo.obtain().apply {
            packageName = context.packageName
            className = "android.widget.TextView"
            viewIdResourceName = "${context.packageName}:id/ref_offer_title"
            text = "Oferta Referência Copiloto"
            isVisibleToUser = true
        }
        val childValue = AccessibilityNodeInfo.obtain().apply {
            packageName = context.packageName
            className = "android.widget.TextView"
            viewIdResourceName = "${context.packageName}:id/ref_offer_value"
            text = "R$ 32,50"
            isVisibleToUser = true
        }
        val childBadge = AccessibilityNodeInfo.obtain().apply {
            packageName = context.packageName
            className = "android.widget.TextView"
            viewIdResourceName = "${context.packageName}:id/ref_offer_badge"
            text = "ID: ref_offer_badge"
            contentDescription = "Selo de elemento controlado de referência"
            isVisibleToUser = true
        }

        shadowOf(root).addChild(childTitle)
        shadowOf(root).addChild(childValue)
        shadowOf(root).addChild(childBadge)

        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = context.packageName
        }
        shadowOf(event).setSourceNode(childValue)

        service.onAccessibilityEvent(event)

        val ref = AccessibilityTelemetryStore.state.value.referenceTest
        assertEquals(1L, ref.eventsReceived)
        assertTrue(ref.rootAvailable)
        assertTrue(ref.treeAvailable)
        assertEquals(4, ref.nodesCount)
        assertTrue(ref.textsFound.contains("Oferta Referência Copiloto"))
        assertTrue(ref.textsFound.contains("R$ 32,50"))
        assertTrue(ref.descriptionsFound.any { it.contains("Selo de elemento controlado") })
        assertTrue(ref.identifiersFound.any { it.contains("ref_offer_value") })
        assertEquals(0L, ref.readErrorsCount)
        assertTrue(ref.isApproved)
    }

    @Test
    fun `extracts uber offer fields and preserves all 7 parser slots with telemetry counters`() {
        val service = Robolectric.buildService(CopilotoAccessibilityService::class.java).create().get()

        val root = AccessibilityNodeInfo.obtain().apply {
            packageName = "com.ubercab.driver"
            className = "android.widget.FrameLayout"
            isVisibleToUser = true
        }

        val lines = listOf(
            "R$ 28,40",
            "5 min (1,5 km) até você",
            "16 min (9,2 km) de viagem",
            "Av. Paulista, 900 - Bela Vista",
            "Rua Consolação, 1200 - Consolação"
        )
        lines.forEachIndexed { idx, line ->
            val tv = AccessibilityNodeInfo.obtain().apply {
                packageName = "com.ubercab.driver"
                className = "android.widget.TextView"
                viewIdResourceName = "com.ubercab.driver:id/offer_line_$idx"
                text = line
                isVisibleToUser = true
            }
            shadowOf(root).addChild(tv)
        }

        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED).apply {
            packageName = "com.ubercab.driver"
        }
        shadowOf(event).setSourceNode(root)

        service.onAccessibilityEvent(event)

        val state = AccessibilityTelemetryStore.state.value
        assertEquals(1L, state.diagnostics.totalEvents)
        assertEquals(1L, state.diagnostics.rootsIdentified)
        assertEquals(1L, state.diagnostics.treesTraversed)
        assertEquals(6L, state.diagnostics.totalNodesFound)
        assertEquals(5L, state.diagnostics.totalTextsCaptured)
        assertEquals("com.ubercab.driver", state.diagnostics.lastSourcePackage)
        assertEquals(7, state.activeOffer.parsedCount)
        assertEquals("R$ 28,40", state.activeOffer.offerValue)
        assertEquals("1,5 km", state.activeOffer.pickupDistance)
        assertEquals("9,2 km", state.activeOffer.tripDistance)
        assertEquals("5 min", state.activeOffer.pickupTime)
        assertEquals("16 min", state.activeOffer.tripTime)
        assertEquals("Av. Paulista, 900 - Bela Vista", state.activeOffer.origin)
        assertEquals("Rua Consolação, 1200 - Consolação", state.activeOffer.destination)
    }
}
