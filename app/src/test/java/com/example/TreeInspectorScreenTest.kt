package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.telemetry.OcrCaptureSnapshot
import com.example.data.telemetry.RealEventSnapshot
import com.example.ui.screens.TreeInspectorScreen
import com.example.ui.theme.CopilotoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TreeInspectorScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `tree screen shows saved OCR capture separately from latest empty accessibility event`() {
        val ocrLines = (1..20).map { "linha OCR reconhecida $it" }
        composeTestRule.setContent {
            CopilotoTheme {
                TreeInspectorScreen(
                    lastEvent = RealEventSnapshot(
                        eventTypeName = "WINDOW_CONTENT_CHANGED",
                        nodesRead = 0,
                        textCount = 0,
                        extractedTexts = emptyList()
                    ),
                    lastOcrCapture = OcrCaptureSnapshot(
                        timestampFormatted = "30/11 02:18:19",
                        lines = ocrLines,
                        lineCount = ocrLines.size,
                        source = "OCR Local / ML Kit"
                    ),
                    onTestOfflineParser = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("tree_source_last_event").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tree_source_last_ocr").performClick()
        composeTestRule.onNodeWithText("Captura: 30/11 02:18:19 • Linhas: 20 • Origem: OCR Local / ML Kit")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("linha OCR reconhecida 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("linha OCR reconhecida 2").assertIsDisplayed()

        composeTestRule.onNodeWithTag("tree_source_last_event").performClick()
        composeTestRule.onNodeWithText("Nenhum text bruto extraído neste evento.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tree_source_last_ocr").performClick()
        composeTestRule.onNodeWithText("linha OCR reconhecida 1").assertIsDisplayed()
    }
}
