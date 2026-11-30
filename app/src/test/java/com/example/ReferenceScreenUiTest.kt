package com.example

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.domain.RawNodeInfo
import com.example.domain.SystemAuthStatus
import com.example.ui.screens.ReferenceScreen
import com.example.ui.theme.CopilotoTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReferenceScreenUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        AccessibilityTelemetryStore.resetReferenceTest()
    }

    @Test
    fun `reference screen displays expected content and updates comparison on capture`() {
        composeTestRule.setContent {
            val telemetry by AccessibilityTelemetryStore.state.collectAsStateWithLifecycle()
            CopilotoTheme {
                ReferenceScreen(
                    authStatus = SystemAuthStatus(
                        isEnabledInSystemSettings = true,
                        isServiceConnected = true
                    ),
                    referenceTest = telemetry.referenceTest,
                    onSetReferenceActive = AccessibilityTelemetryStore::setReferenceModeActive,
                    onResetReferenceTest = AccessibilityTelemetryStore::resetReferenceTest,
                    onOpenAccessibilitySettings = {},
                    onBack = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("TELA CONTROLADA DE REFERÊNCIA").assertIsDisplayed()
        composeTestRule.onNodeWithText("AGUARDANDO").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trigger_reference_event_button").performScrollTo().assertIsDisplayed()

        // Simulate real captured reference tree
        AccessibilityTelemetryStore.recordReferenceEvent(
            packageName = "com.aistudio.copilotodetector.vqxrmp",
            eventTypeName = "WINDOW_CONTENT_CHANGED",
            rootStrategy = "windows(1)",
            rootsCount = 1,
            rawNodes = listOf(
                RawNodeInfo(
                    text = "Oferta Referência Copiloto",
                    contentDescription = "Cartão de teste controlado com valor trinta e dois reais e cinquenta centavos",
                    viewIdResourceName = "com.aistudio.copilotodetector.vqxrmp:id/ref_offer_title"
                ),
                RawNodeInfo(
                    text = "R$ 32,50",
                    contentDescription = null,
                    viewIdResourceName = "com.aistudio.copilotodetector.vqxrmp:id/ref_offer_value"
                ),
                RawNodeInfo(
                    text = "6 min (2,4 km) até embarque",
                    contentDescription = null,
                    viewIdResourceName = "com.aistudio.copilotodetector.vqxrmp:id/ref_offer_pickup"
                ),
                RawNodeInfo(
                    text = "Av. Brasil, 500 - Centro",
                    contentDescription = null,
                    viewIdResourceName = "com.aistudio.copilotodetector.vqxrmp:id/ref_offer_origin"
                ),
                RawNodeInfo(
                    text = "Rua das Flores, 120 - Jardim",
                    contentDescription = "Selo de elemento controlado de referência",
                    viewIdResourceName = "com.aistudio.copilotodetector.vqxrmp:id/ref_offer_destination"
                )
            ),
            processingTimeMs = 1.25,
            errorDetail = null
        )

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("APROVADO").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("SIM (windows(1))").performScrollTo().assertIsDisplayed()
    }
}
