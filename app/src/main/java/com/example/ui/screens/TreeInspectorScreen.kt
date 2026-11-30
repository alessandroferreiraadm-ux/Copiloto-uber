package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.telemetry.OcrCaptureSnapshot
import com.example.data.telemetry.RealEventSnapshot

private enum class TreeTab(val label: String) {
    TEXTS("Textos (node.text)"),
    DESCRIPTIONS("Descrições"),
    IDENTIFIERS("Identificadores")
}

private enum class TreeSource(val label: String) {
    LAST_EVENT("Último evento"),
    LAST_OCR("Último OCR")
}

@Composable
fun TreeInspectorScreen(
    lastEvent: RealEventSnapshot,
    lastOcrCapture: OcrCaptureSnapshot,
    onTestOfflineParser: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(TreeTab.TEXTS) }
    var selectedSource by remember { mutableStateOf(TreeSource.LAST_EVENT) }
    var showParserTester by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 880.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = "C. LEITURA DA ÁRVORE (DADOS BRUTOS)",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (selectedSource == TreeSource.LAST_EVENT) {
                    "Nós lidos: ${lastEvent.nodesRead} • Textos: ${lastEvent.textCount} • Descrições: ${lastEvent.descriptionCount} • Raiz: ${lastEvent.rootStrategy}"
                } else {
                    "Captura: ${lastOcrCapture.timestampFormatted} • Linhas: ${lastOcrCapture.lineCount} • Origem: ${lastOcrCapture.source}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TreeSource.entries.forEach { source ->
                    FilterChip(
                        selected = selectedSource == source,
                        onClick = { selectedSource = source },
                        label = {
                            val count = if (source == TreeSource.LAST_EVENT) lastEvent.textCount else lastOcrCapture.lineCount
                            Text("${source.label} ($count)")
                        },
                        modifier = Modifier.testTag("tree_source_${source.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedSource == TreeSource.LAST_EVENT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TreeTab.entries.forEach { tab ->
                        val count = when (tab) {
                            TreeTab.TEXTS -> lastEvent.extractedTexts.size
                            TreeTab.DESCRIPTIONS -> lastEvent.extractedDescriptions.size
                            TreeTab.IDENTIFIERS -> lastEvent.nodeIdentifiers.size
                        }
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = { Text("${tab.label} ($count)") },
                            modifier = Modifier.testTag("tree_tab_${tab.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            val itemsList = if (selectedSource == TreeSource.LAST_OCR) {
                lastOcrCapture.lines
            } else {
                when (selectedTab) {
                    TreeTab.TEXTS -> lastEvent.extractedTexts
                    TreeTab.DESCRIPTIONS -> lastEvent.extractedDescriptions
                    TreeTab.IDENTIFIERS -> lastEvent.nodeIdentifiers
                }
            }

            if (itemsList.isEmpty()) {
                val emptyMessage = if (selectedSource == TreeSource.LAST_OCR) {
                    "Nenhuma captura OCR foi registrada ainda."
                } else {
                    when (selectedTab) {
                        TreeTab.TEXTS -> "Nenhum text bruto extraído neste evento."
                        TreeTab.DESCRIPTIONS -> "Nenhuma contentDescription, hintText ou stateDescription extraída neste evento."
                        TreeTab.IDENTIFIERS -> "Nenhum viewIdResourceName / nó exposto neste evento."
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountTree,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = emptyMessage,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(itemsList) { index, line ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "#${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showParserTester = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .testTag("test_parser_fab")
        ) {
            Icon(
                imageVector = Icons.Filled.Science,
                contentDescription = "Testar parser com texto"
            )
        }
    }

    if (showParserTester) {
        TestParserDialog(
            onDismiss = { showParserTester = false },
            onRunTest = { text ->
                onTestOfflineParser(text)
                showParserTester = false
            }
        )
    }
}

@Composable
private fun TestParserDialog(
    onDismiss: () -> Unit,
    onRunTest: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Testar Parser (Entrada Manual)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Cole linhas brutas de uma tela de oferta para validar os parsers de valor, distância, tempo e endereço.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Linhas brutas da árvore") },
                    placeholder = { Text("Ex: R$ 24,80\n4 min (1,2 km)\n18 min (10,4 km)\nAv. Paulista, 1000\nRua Augusta, 500") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag("offline_parser_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onRunTest(input) },
                enabled = input.isNotBlank(),
                modifier = Modifier.testTag("run_offline_parser_button")
            ) {
                Text("Executar Parser")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
