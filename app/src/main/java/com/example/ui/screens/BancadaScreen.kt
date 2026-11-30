package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.WorkbenchSettings
import com.example.data.telemetry.ReferenceTestSnapshot
import com.example.data.telemetry.TelemetryState
import com.example.domain.SystemAuthStatus
import com.example.ui.theme.LocalCockpitColors
import java.util.Locale

@Composable
fun BancadaScreen(
    authStatus: SystemAuthStatus,
    telemetry: TelemetryState,
    settings: WorkbenchSettings,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenReferenceScreen: () -> Unit,
    onCopyFullReport: () -> Unit,
    onResetDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cockpitColors = LocalCockpitColors.current
    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 700.dp

        Column(
            modifier = Modifier
                .widthIn(max = 980.dp)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WorkbenchHeaderBanner(
                authStatus = authStatus,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onCopyFullReport = onCopyFullReport,
                onResetDiagnostics = onResetDiagnostics
            )

            if (!authStatus.isEnabledInSystemSettings) {
                AccessibilityActivationBanner(onOpenAccessibilitySettings = onOpenAccessibilitySettings)
            }

            ReferenceTestEntryCard(
                referenceTest = telemetry.referenceTest,
                onOpenReferenceScreen = onOpenReferenceScreen
            )

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SectionAServiceStateCard(authStatus = authStatus, settings = settings)
                        SectionBLastRealEventCard(telemetry = telemetry)
                        SectionFDiagnosticsCard(telemetry = telemetry)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SectionDParsedOfferCard(telemetry = telemetry, cockpitColorsSafe = cockpitColors.safe)
                        SectionEMissingFieldsCard(telemetry = telemetry)
                    }
                }
            } else {
                SectionAServiceStateCard(authStatus = authStatus, settings = settings)
                SectionBLastRealEventCard(telemetry = telemetry)
                SectionDParsedOfferCard(telemetry = telemetry, cockpitColorsSafe = cockpitColors.safe)
                SectionEMissingFieldsCard(telemetry = telemetry)
                SectionFDiagnosticsCard(telemetry = telemetry)
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun WorkbenchHeaderBanner(
    authStatus: SystemAuthStatus,
    onOpenAccessibilitySettings: () -> Unit,
    onCopyFullReport: () -> Unit,
    onResetDiagnostics: () -> Unit
) {
    val cockpitColors = LocalCockpitColors.current
    val isLive = authStatus.isEnabledInSystemSettings && authStatus.isServiceConnected

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_cockpit_banner),
            contentDescription = "Cabeçalho da bancada Copiloto Detector",
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "COPILOTO DETECTOR",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Bancada Experimental • Somente Leitura",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isLive) cockpitColors.safe.copy(alpha = 0.2f) else cockpitColors.caution.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, if (isLive) cockpitColors.safe else cockpitColors.caution)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Visibility,
                                contentDescription = null,
                                tint = if (isLive) cockpitColors.safe else cockpitColors.caution,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isLive) "ATIVA" else "PARADA",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLive) cockpitColors.safe else cockpitColors.caution
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onOpenAccessibilitySettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_accessibility_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccessibilityNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Acessibilidade")
                    }

                    FilledTonalButton(
                        onClick = onCopyFullReport,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("copy_report_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copiar Relatório")
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    IconButton(
                        onClick = onResetDiagnostics,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reset_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reiniciar contadores",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReferenceTestEntryCard(
    referenceTest: ReferenceTestSnapshot,
    onOpenReferenceScreen: () -> Unit
) {
    val cockpitColors = LocalCockpitColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (referenceTest.isApproved) cockpitColors.safe else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Science,
                contentDescription = null,
                tint = if (referenceTest.isApproved) cockpitColors.safe else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Etapa 2 • Tela Controlada de Referência",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = if (referenceTest.eventsReceived > 0) {
                        "${referenceTest.captureResult} (${referenceTest.textsFound.size} textos, ${referenceTest.descriptionsFound.size} desc.)"
                    } else {
                        "Comprove a leitura da árvore em elementos conhecidos antes dos testes no Uber."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(
                onClick = onOpenReferenceScreen,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("open_reference_screen_button")
            ) {
                Text("Abrir Teste")
            }
        }
    }
}

@Composable
private fun AccessibilityActivationBanner(onOpenAccessibilitySettings: () -> Unit) {
    val cockpitColors = LocalCockpitColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)),
        border = BorderStroke(1.dp, cockpitColors.caution)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Serviço de Acessibilidade inativo no Android",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = "Ative \"Copiloto Detector (Somente Leitura)\" nas configurações de Acessibilidade para ler eventos da Tela de Referência e de com.ubercab.driver.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Button(
                onClick = onOpenAccessibilitySettings,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("activate_service_cta")
            ) {
                Text("Ativar nas Configurações")
            }
        }
    }
}

@Composable
private fun SectionAServiceStateCard(
    authStatus: SystemAuthStatus,
    settings: WorkbenchSettings
) {
    val cockpitColors = LocalCockpitColors.current
    SectionCard(title = "A. ESTADO DO SERVIÇO") {
        KeyValueRow(
            label = "Autorização no Android",
            value = authStatus.authLabel,
            valueColor = if (authStatus.isEnabledInSystemSettings) cockpitColors.safe else cockpitColors.danger
        )
        KeyValueRow(
            label = "Alvo (${authStatus.targetApp.packageName})",
            value = authStatus.targetLabel,
            valueColor = if (authStatus.targetApp.isInstalled) cockpitColors.telemetry else cockpitColors.caution
        )
        KeyValueRow(
            label = "Modo de captura",
            value = buildString {
                append(if (settings.inspectAllWindows) "Multi-janela (windows[])" else "Janela ativa")
                if (settings.includeNotImportantViews) append(" + nós ocultos")
            }
        )
    }
}

@Composable
private fun SectionBLastRealEventCard(telemetry: TelemetryState) {
    val last = telemetry.lastEvent
    val cockpitColors = LocalCockpitColors.current
    val statusColor = when {
        last.processingState.startsWith("Oferta") -> cockpitColors.safe
        last.processingState.startsWith("Leitura parcial") -> cockpitColors.telemetry
        last.processingState.contains("insuficientes") -> cockpitColors.caution
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    SectionCard(title = "B. ÚLTIMO EVENTO REAL") {
        KeyValueRow("Horário", last.timestampFormatted)
        KeyValueRow("Pacote de origem", last.sourcePackage)
        KeyValueRow("Evento", last.eventTypeName)
        KeyValueRow("Estratégia de raiz", "${last.rootStrategy} (${last.rootsFound} raiz/es)")
        KeyValueRow("Nós / Textos / Desc.", "${last.nodesRead} nós • ${last.textCount} textos • ${last.descriptionCount} desc.")
        KeyValueRow("Processamento", last.processingState, valueColor = statusColor)
        if (telemetry.windowMetadata.isEmpty()) {
            KeyValueRow("Janelas do motorista", "Nenhuma identificada neste evento")
        } else {
            telemetry.windowMetadata.forEachIndexed { index, window ->
                KeyValueRow(
                    "Janela ${index + 1}",
                    "${window.type} • layer=${window.layer} • packageName=${window.packageName} • " +
                        "childCount=${window.childCount} • accessibilityDataSensitive=${window.accessibilityDataSensitive?.toString() ?: "indisponível"}"
                )
            }
        }
    }
}

@Composable
private fun SectionDParsedOfferCard(
    telemetry: TelemetryState,
    cockpitColorsSafe: Color
) {
    val offer = telemetry.activeOffer
    SectionCard(
        title = if (telemetry.isPreservedOffer) {
            "D. INTERPRETAÇÃO DOS DADOS (ÚLTIMA OFERTA VÁLIDA)"
        } else {
            "D. INTERPRETAÇÃO DOS DADOS (PARSERS)"
        }
    ) {
        if (telemetry.isPreservedOffer && telemetry.lastValidOfferTimestamp != null) {
            Text(
                text = "Preservada de ${telemetry.lastValidOfferTimestamp} durante transição vazia",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "VALOR DA OFERTA",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = offer.offerValue ?: "NÃO DISPONÍVEL",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (offer.offerValue != null) cockpitColorsSafe else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                offer.ratePerKm?.let { rate ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = rate,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        KeyValueRow("Fonte", offer.source.displayName)
        KeyValueRow("Categoria", offer.serviceCategory ?: "NÃO DISPONÍVEL")
        KeyValueRow("Valor adicional/dinâmico", offer.additionalValue ?: "NÃO DISPONÍVEL")
        KeyValueRow("Distância até embarque", offer.pickupDistance ?: "NÃO DISPONÍVEL")
        KeyValueRow("Distância da viagem", offer.tripDistance ?: "NÃO DISPONÍVEL")
        KeyValueRow("Tempo até embarque", offer.pickupTime ?: "NÃO DISPONÍVEL")
        KeyValueRow("Tempo da viagem", offer.tripTime ?: "NÃO DISPONÍVEL")
        KeyValueRow("Origem", offer.origin ?: "NÃO DISPONÍVEL")
        KeyValueRow("Destino", offer.destination ?: "NÃO DISPONÍVEL")
    }
}

@Composable
private fun SectionEMissingFieldsCard(telemetry: TelemetryState) {
    val missing = telemetry.activeOffer.missingFieldReasons
    val cockpitColors = LocalCockpitColors.current
    SectionCard(title = "E. CAMPOS NÃO IDENTIFICADOS / MOTIVOS") {
        if (missing.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = cockpitColors.safe,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Todos os 7 campos principais identificados com sucesso.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cockpitColors.safe
                )
            }
        } else {
            missing.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = cockpitColors.caution,
                        modifier = Modifier.size(16.dp).padding(top = 2.dp)
                    )
                    Text(
                        text = "${item.fieldName} – ${item.reason}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionFDiagnosticsCard(telemetry: TelemetryState) {
    val diag = telemetry.diagnostics
    val cockpitColors = LocalCockpitColors.current
    val locale = remember { Locale.forLanguageTag("pt-BR") }

    SectionCard(title = "F. DIAGNÓSTICO E LATÊNCIA INTERNA") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatBadge("Eventos", "${diag.totalEvents}")
            StatBadge("Raízes", "${diag.rootsIdentified}")
            StatBadge("Árvores", "${diag.treesTraversed}")
            StatBadge("Erros", "${diag.errors}", if (diag.errors > 0) cockpitColors.danger else MaterialTheme.colorScheme.onSurface)
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        KeyValueRow("Nós / Textos / Desc.", "${diag.totalNodesFound} nós • ${diag.totalTextsCaptured} textos • ${diag.totalDescriptionsCaptured} desc.")
        KeyValueRow("Descartados", "${diag.discarded}")
        KeyValueRow("Pacote recente", diag.lastSourcePackage)
        KeyValueRow("Resultado recente", diag.lastCaptureResult)
        KeyValueRow("Último erro", diag.lastReadError)
        KeyValueRow(
            "Latência",
            String.format(
                locale,
                "leitura=%.2fms | parser=%.2fms | UI=%.2fms",
                diag.readLatencyMs,
                diag.parserLatencyMs,
                diag.uiLatencyMs
            )
        )
        KeyValueRow(
            "Contadores",
            "CONTENT=${diag.windowContentChangedCount} • STATE=${diag.windowStateChangedCount} • SCROLLED=${diag.viewScrolledCount}"
        )

        if (diag.alerts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Alertas recentes (com carimbo de horário):",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            diag.alerts.forEach { alert ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = cockpitColors.caution,
                        modifier = Modifier.size(15.dp).padding(top = 2.dp)
                    )
                    Text(
                        text = alert,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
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
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.44f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            modifier = Modifier.weight(0.56f)
        )
    }
}

@Composable
private fun StatBadge(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = color
        )
    }
}
