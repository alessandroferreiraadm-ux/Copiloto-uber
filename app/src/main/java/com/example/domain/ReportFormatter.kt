package com.example.domain

import com.example.data.telemetry.TelemetryState
import java.util.Locale

data class TargetAppInfo(
    val packageName: String = "com.ubercab.driver",
    val isInstalled: Boolean = false,
    val versionName: String? = null
)

data class SystemAuthStatus(
    val isEnabledInSystemSettings: Boolean = false,
    val isServiceConnected: Boolean = false,
    val targetApp: TargetAppInfo = TargetAppInfo()
) {
    val authLabel: String
        get() = when {
            isEnabledInSystemSettings && isServiceConnected -> "Ativa no sistema (Conectado)"
            isEnabledInSystemSettings -> "Autorizada no sistema (Aguardando vínculo)"
            else -> "Inativa nas configurações do Android"
        }

    val targetLabel: String
        get() = if (targetApp.isInstalled) {
            "Instalado v${targetApp.versionName ?: "?"}"
        } else {
            "Não instalado neste dispositivo"
        }
}

object ReportFormatter {
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun buildFullReport(
        auth: SystemAuthStatus,
        telemetry: TelemetryState
    ): String = buildString {
        val last = telemetry.lastEvent
        val offer = telemetry.activeOffer
        val diag = telemetry.diagnostics
        val ref = telemetry.referenceTest

        appendLine("COPILOTO DETECTOR")
        appendLine("Bancada Experimental • Somente Leitura")
        appendLine("A. ESTADO DO SERVIÇO")
        appendLine(" * Autorização no Android: ${auth.authLabel}")
        appendLine(" * Alvo (${auth.targetApp.packageName}): ${auth.targetLabel}")

        appendLine("B. ÚLTIMO EVENTO REAL")
        appendLine(" * Horário: ${last.timestampFormatted}")
        appendLine(" * Pacote de origem: ${last.sourcePackage}")
        appendLine(" * Evento: ${last.eventTypeName}")
        appendLine(" * Estratégia de raiz: ${last.rootStrategy} (${last.rootsFound} raiz/es)")
        appendLine(" * Estado de processamento: ${last.processingState}")

        appendLine("B2. METADADOS DAS JANELAS DO MOTORISTA")
        if (telemetry.windowMetadata.isEmpty()) {
            appendLine(" * Nenhuma janela identificável de com.ubercab.driver no evento mais recente.")
        } else {
            telemetry.windowMetadata.forEachIndexed { index, window ->
                appendLine(" * Janela ${index + 1}: window.type=${window.type} | layer=${window.layer} | " +
                    "packageName=${window.packageName} | childCount=${window.childCount} | " +
                    "accessibilityDataSensitive=${window.accessibilityDataSensitive?.toString() ?: "indisponível (Android < 14)"}")
            }
        }

        appendLine("C. LEITURA DA ÁRVORE (DADOS BRUTOS)")
        appendLine(" * Nós lidos: ${last.nodesRead}")
        appendLine(" * Textos: ${last.textCount}")
        appendLine(" * Descrições: ${last.descriptionCount}")
        appendLine(" * Textos extraídos (node.text) (${last.extractedTexts.size}): " +
            if (last.extractedTexts.isEmpty()) "Nenhum text bruto extraído neste evento."
            else last.extractedTexts.joinToString(" | "))
        appendLine(" * Descrições extraídas (contentDescription) (${last.extractedDescriptions.size}): " +
            if (last.extractedDescriptions.isEmpty()) "Nenhuma contentDescription extraída neste evento."
            else last.extractedDescriptions.joinToString(" | "))
        appendLine(" * Identificadores disponíveis (viewId / classe / prof. / vis.) (${last.nodeIdentifiers.size}): " +
            if (last.nodeIdentifiers.isEmpty()) "Nenhum viewIdResourceName exposto neste evento."
            else last.nodeIdentifiers.take(15).joinToString(" ; "))

        appendLine("D. INTERPRETAÇÃO DOS DADOS (PARSERS)")
        appendLine(" * Valor da oferta: ${offer.offerValue ?: "NÃO DISPONÍVEL"}")
        offer.ratePerKm?.let { appendLine(" * Ganho estimado/km: $it") }
        appendLine(" * Valor adicional/dinâmico: ${offer.additionalValue ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Categoria: ${offer.serviceCategory ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Fonte da oferta: ${offer.source.displayName}")
        appendLine(" * Distância até embarque: ${offer.pickupDistance ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Distância da viagem: ${offer.tripDistance ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Tempo até embarque: ${offer.pickupTime ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Tempo da viagem: ${offer.tripTime ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Origem: ${offer.origin ?: "NÃO DISPONÍVEL"}")
        appendLine(" * Destino: ${offer.destination ?: "NÃO DISPONÍVEL"}")

        appendLine("E. CAMPOS NÃO IDENTIFICADOS / MOTIVOS")
        if (offer.missingFieldReasons.isEmpty()) {
            appendLine(" * Todos os 7 campos principais foram identificados.")
        } else {
            offer.missingFieldReasons.forEach { item ->
                appendLine(" * ${item.fieldName} – Não disponível: ${item.reason}")
            }
        }

        appendLine("F. DIAGNÓSTICO E LATÊNCIA INTERNA")
        appendLine(" * Eventos recebidos: ${diag.totalEvents}")
        appendLine(" * Raízes identificadas: ${diag.rootsIdentified}")
        appendLine(" * Árvores percorridas: ${diag.treesTraversed}")
        appendLine(" * Nós encontrados (acumulado): ${diag.totalNodesFound}")
        appendLine(" * Textos capturados (acumulado): ${diag.totalTextsCaptured}")
        appendLine(" * Descrições capturadas (acumulado): ${diag.totalDescriptionsCaptured}")
        appendLine(" * Erros: ${diag.errors}")
        appendLine(" * Descartados: ${diag.discarded}")
        appendLine(" * Pacote de origem mais recente: ${diag.lastSourcePackage}")
        appendLine(" * Resultado mais recente: ${diag.lastCaptureResult}")
        appendLine(" * Último erro de leitura: ${diag.lastReadError}")
        appendLine(" * Latência atual: leitura=${fmtMs(diag.readLatencyMs)}, parser=${fmtMs(diag.parserLatencyMs)}, UI=${fmtMs(diag.uiLatencyMs)}")
        appendLine(" * Contadores de eventos:")
        appendLine("   * WINDOW_CONTENT_CHANGED: ${diag.windowContentChangedCount}")
        appendLine("   * WINDOW_STATE_CHANGED: ${diag.windowStateChangedCount}")
        appendLine("   * VIEW_SCROLLED: ${diag.viewScrolledCount}")
        appendLine(" * Alertas:")
        if (diag.alerts.isEmpty()) {
            appendLine("   * Nenhum alerta ativo.")
        } else {
            diag.alerts.forEach { appendLine("   * $it") }
        }

        appendLine("G. TESTE DE REFERÊNCIA DA ACESSIBILIDADE (ETAPA 2)")
        appendLine(" * Eventos recebidos: ${ref.eventsReceived} (${ref.lastEventType})")
        appendLine(" * Raiz disponível: ${if (ref.rootAvailable) "SIM (${ref.rootStrategy})" else "NÃO"}")
        appendLine(" * Árvore disponível: ${if (ref.treeAvailable) "SIM" else "NÃO"}")
        appendLine(" * Quantidade de nós: ${ref.nodesCount}")
        appendLine(" * Textos encontrados: ${ref.textsFound.size}")
        appendLine(" * Descrições encontradas: ${ref.descriptionsFound.size}")
        appendLine(" * Erros de leitura: ${ref.readErrorsCount} (${ref.lastReadError})")
        appendLine(" * Tempo de processamento: ${fmtMs(ref.processingTimeMs)}")
        appendLine(" * Resultado: ${ref.captureResult}")

        appendLine("LOGS TÉCNICOS (${telemetry.logs.size})")
        telemetry.logs.forEach { log ->
            appendLine("${log.timeFormatted} [${log.tag}]")
            appendLine(log.message)
            appendLine()
        }
    }

    private fun fmtMs(ms: Double): String = String.format(ptBrLocale, "%.2fms", ms)
}
