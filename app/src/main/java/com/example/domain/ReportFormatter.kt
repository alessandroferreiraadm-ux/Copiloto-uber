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
    fun buildFullReport(
        auth: SystemAuthStatus,
        telemetry: TelemetryState
    ): String = buildString {
        val last = telemetry.lastEvent
        val offer = telemetry.activeOffer
        val diag = telemetry.diagnostics

        appendLine("COPILOTO DETECTOR")
        appendLine("Bancada Experimental • Somente Leitura")
        appendLine("A. ESTADO DO SERVIÇO")
        appendLine(" * Autorização no Android: ${auth.authLabel}")
        appendLine(" * Alvo (${auth.targetApp.packageName}): ${auth.targetLabel}")

        appendLine("B. ÚLTIMO EVENTO REAL")
        appendLine(" * Horário: ${last.timestampFormatted}")
        appendLine(" * Pacote de origem: ${last.sourcePackage}")
        appendLine(" * Evento: ${last.eventTypeName}")
        appendLine(" * Estratégia de raiz: ${last.rootStrategy}")
        appendLine(" * Estado de processamento: ${last.processingState}")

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
        appendLine(" * Eventos: ${diag.totalEvents}")
        appendLine(" * Erros: ${diag.errors}")
        appendLine(" * Descartados: ${diag.discarded}")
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

        appendLine("LOGS TÉCNICOS (${telemetry.logs.size})")
        telemetry.logs.forEach { log ->
            appendLine("${log.timeFormatted} [${log.tag}]")
            appendLine(log.message)
            appendLine()
        }
    }

    private fun fmtMs(ms: Double): String = String.format(Locale("pt", "BR"), "%.2fms", ms)
}
