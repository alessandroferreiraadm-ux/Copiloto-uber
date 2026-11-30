package com.example.ui.screens

import android.util.TypedValue
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.telemetry.ReferenceTestSnapshot
import com.example.domain.SystemAuthStatus
import com.example.ui.theme.LocalCockpitColors
import java.util.Locale

object ReferenceExpectedContent {
    const val TITLE = "Oferta Referência Copiloto"
    const val VALUE = "R$ 32,50"
    const val PICKUP = "6 min (2,4 km) até embarque"
    const val TRIP = "14 min (8,5 km) de viagem"
    const val ORIGIN = "Av. Brasil, 500 - Centro"
    const val DESTINATION = "Rua das Flores, 120 - Jardim"
    const val CONTENT_DESCRIPTION =
        "Cartão de teste controlado com valor trinta e dois reais e cinquenta centavos"
    const val BADGE_DESCRIPTION = "Selo de elemento controlado de referência"
}

@Composable
fun ReferenceScreen(
    authStatus: SystemAuthStatus,
    referenceTest: ReferenceTestSnapshot,
    onSetReferenceActive: (Boolean) -> Unit,
    onResetReferenceTest: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        onSetReferenceActive(true)
        onDispose {
            onSetReferenceActive(false)
        }
    }

    val cockpitColors = LocalCockpitColors.current
    val ptBrLocale = remember { Locale.forLanguageTag("pt-BR") }
    var nativeContainerRef by remember { mutableStateOf<LinearLayout?>(null) }

    val textColorArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val secondaryColorArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val accentColorArgb = MaterialTheme.colorScheme.primary.toArgb()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 880.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reference_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar para Bancada"
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TELA CONTROLADA DE REFERÊNCIA",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Etapa 2 • Comprovação da árvore de acessibilidade",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (referenceTest.isApproved) {
                        cockpitColors.safe.copy(alpha = 0.2f)
                    } else {
                        cockpitColors.caution.copy(alpha = 0.2f)
                    }
                ) {
                    Text(
                        text = if (referenceTest.isApproved) "APROVADO" else "AGUARDANDO",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (referenceTest.isApproved) cockpitColors.safe else cockpitColors.caution,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (!authStatus.isEnabledInSystemSettings) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                    ),
                    border = BorderStroke(1.dp, cockpitColors.caution)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Serviço de Acessibilidade inativo",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Para capturar esta tela controlada no aparelho real, habilite o serviço Copiloto Detector em Acessibilidade.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Abrir Acessibilidade")
                        }
                    }
                }
            }

            // Controlled Android View Hierarchy with real resource IDs, texts & contentDescriptions
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "CONTEÚDO CONHECIDO EXIBIDO NA TELA",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reference_native_container"),
                        factory = { ctx ->
                            LinearLayout(ctx).apply {
                                id = R.id.ref_root_container
                                orientation = LinearLayout.VERTICAL
                                contentDescription = ReferenceExpectedContent.CONTENT_DESCRIPTION
                                importantForAccessibility = LinearLayout.IMPORTANT_FOR_ACCESSIBILITY_YES

                                fun makeTv(
                                    viewId: Int,
                                    label: String,
                                    sizeSp: Float,
                                    color: Int,
                                    desc: String? = null
                                ): TextView = TextView(ctx).apply {
                                    id = viewId
                                    text = label
                                    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
                                    setTextColor(color)
                                    if (desc != null) contentDescription = desc
                                    setPadding(0, 4, 0, 4)
                                }

                                addView(makeTv(R.id.ref_offer_title, ReferenceExpectedContent.TITLE, 14f, accentColorArgb))
                                addView(makeTv(R.id.ref_offer_value, ReferenceExpectedContent.VALUE, 24f, textColorArgb))
                                addView(makeTv(R.id.ref_offer_pickup, ReferenceExpectedContent.PICKUP, 14f, textColorArgb))
                                addView(makeTv(R.id.ref_offer_trip, ReferenceExpectedContent.TRIP, 14f, textColorArgb))
                                addView(makeTv(R.id.ref_offer_origin, ReferenceExpectedContent.ORIGIN, 14f, secondaryColorArgb))
                                addView(makeTv(R.id.ref_offer_destination, ReferenceExpectedContent.DESTINATION, 14f, secondaryColorArgb))
                                addView(
                                    makeTv(
                                        R.id.ref_offer_badge,
                                        "ID: ref_offer_badge",
                                        12f,
                                        accentColorArgb,
                                        ReferenceExpectedContent.BADGE_DESCRIPTION
                                    )
                                )
                                nativeContainerRef = this
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                nativeContainerRef?.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("trigger_reference_event_button")
                        ) {
                            Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Disparar Evento")
                        }
                        OutlinedButton(
                            onClick = onResetReferenceTest,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reset_reference_test_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Limpar teste", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Zerar")
                        }
                    }
                }
            }

            // 8 Required Diagnostic Measurements
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "MEDIÇÃO DA ACESSIBILIDADE NA REFERÊNCIA",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    RefMetricRow("1. Evento recebido", "${referenceTest.eventsReceived} (${referenceTest.lastEventType})")
                    RefMetricRow("2. Raiz disponível", if (referenceTest.rootAvailable) "SIM (${referenceTest.rootStrategy})" else "NÃO")
                    RefMetricRow("3. Árvore disponível", if (referenceTest.treeAvailable) "SIM" else "NÃO")
                    RefMetricRow("4. Quantidade de nós", "${referenceTest.nodesCount}")
                    RefMetricRow("5. Textos encontrados", "${referenceTest.textsFound.size}")
                    RefMetricRow("6. Descrições encontradas", "${referenceTest.descriptionsFound.size}")
                    RefMetricRow("7. Erros de leitura", "${referenceTest.readErrorsCount} (${referenceTest.lastReadError})")
                    RefMetricRow("8. Tempo de processamento", String.format(ptBrLocale, "%.2fms", referenceTest.processingTimeMs))
                    RefMetricRow("Resultado", referenceTest.captureResult)
                }
            }

            // Side-by-side comparison: Expected vs Captured
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "COMPARAÇÃO: EXIBIDO VS CAPTURADO",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    ComparisonCheckRow(
                        label = "Título conhecido",
                        expected = ReferenceExpectedContent.TITLE,
                        found = referenceTest.textsFound.any { it.contains(ReferenceExpectedContent.TITLE) }
                    )
                    ComparisonCheckRow(
                        label = "Valor numérico",
                        expected = ReferenceExpectedContent.VALUE,
                        found = referenceTest.textsFound.any { it.contains(ReferenceExpectedContent.VALUE) }
                    )
                    ComparisonCheckRow(
                        label = "Distância/Tempo embarque",
                        expected = ReferenceExpectedContent.PICKUP,
                        found = referenceTest.textsFound.any { it.contains("2,4 km") }
                    )
                    ComparisonCheckRow(
                        label = "Origem / Destino",
                        expected = "${ReferenceExpectedContent.ORIGIN} / ${ReferenceExpectedContent.DESTINATION}",
                        found = referenceTest.textsFound.any { it.contains("Av. Brasil") } &&
                            referenceTest.textsFound.any { it.contains("Rua das Flores") }
                    )
                    ComparisonCheckRow(
                        label = "Descrição de acessibilidade",
                        expected = ReferenceExpectedContent.BADGE_DESCRIPTION,
                        found = referenceTest.descriptionsFound.any {
                            it.contains("Cartão de teste controlado") || it.contains("elemento controlado")
                        }
                    )
                    ComparisonCheckRow(
                        label = "Identificadores (viewIdResourceName)",
                        expected = "ref_offer_value / ref_offer_origin",
                        found = referenceTest.identifiersFound.any { it.contains("ref_offer_value") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun RefMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}

@Composable
private fun ComparisonCheckRow(
    label: String,
    expected: String,
    found: Boolean
) {
    val cockpitColors = LocalCockpitColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (found) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = if (found) "Capturado" else "Não capturado",
            tint = if (found) cockpitColors.safe else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp).padding(top = 2.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "$label — ${if (found) "CAPTURADO" else "Aguardando"}",
                style = MaterialTheme.typography.labelMedium,
                color = if (found) cockpitColors.safe else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Esperado: $expected",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
