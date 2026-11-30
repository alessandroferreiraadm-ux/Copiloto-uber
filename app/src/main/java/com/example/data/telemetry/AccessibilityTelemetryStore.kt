package com.example.data.telemetry

import com.example.domain.ParsedOfferData
import com.example.domain.RawNodeInfo
import com.example.domain.UberOfferParser
import com.example.domain.OfferSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class RealEventSnapshot(
    val eventId: Long = 0L,
    val timestampFormatted: String = "--/-- --:--:--",
    val sourcePackage: String = "com.ubercab.driver",
    val eventTypeName: String = "AGUARDANDO",
    val processingState: String = "Aguardando eventos reais",
    val rootStrategy: String = "—",
    val rootsFound: Int = 0,
    val nodesRead: Int = 0,
    val textCount: Int = 0,
    val descriptionCount: Int = 0,
    val extractedTexts: List<String> = emptyList(),
    val extractedDescriptions: List<String> = emptyList(),
    val nodeIdentifiers: List<String> = emptyList()
)

data class OcrCaptureSnapshot(
    val timestampFormatted: String = "—",
    val lines: List<String> = emptyList(),
    val lineCount: Int = 0,
    val source: String = "OCR Local / ML Kit"
)

data class WindowMetadataSnapshot(
    val type: String,
    val layer: Int,
    val packageName: String,
    val childCount: Int,
    val accessibilityDataSensitive: Boolean?
)

data class ReferenceTestSnapshot(
    val isReferenceScreenActive: Boolean = false,
    val eventsReceived: Long = 0L,
    val lastEventType: String = "—",
    val sourcePackage: String = "—",
    val rootAvailable: Boolean = false,
    val rootStrategy: String = "—",
    val treeAvailable: Boolean = false,
    val nodesCount: Int = 0,
    val textsFound: List<String> = emptyList(),
    val descriptionsFound: List<String> = emptyList(),
    val identifiersFound: List<String> = emptyList(),
    val readErrorsCount: Long = 0L,
    val lastReadError: String = "Nenhum",
    val processingTimeMs: Double = 0.0,
    val timestampFormatted: String = "--/-- --:--:--",
    val captureResult: String = "Aguardando disparo na Tela Controlada"
) {
    val isApproved: Boolean
        get() = eventsReceived > 0 &&
            rootAvailable &&
            treeAvailable &&
            nodesCount > 0 &&
            textsFound.isNotEmpty() &&
            descriptionsFound.isNotEmpty() &&
            identifiersFound.any { it.contains("ref_") }
}

data class TechnicalLogEntry(
    val id: Long,
    val timeFormatted: String,
    val tag: String,
    val message: String,
    val isError: Boolean,
    val isSuccess: Boolean
)

data class DiagnosticsSnapshot(
    val totalEvents: Long = 0L,
    val rootsIdentified: Long = 0L,
    val treesTraversed: Long = 0L,
    val totalNodesFound: Long = 0L,
    val totalTextsCaptured: Long = 0L,
    val totalDescriptionsCaptured: Long = 0L,
    val errors: Long = 0L,
    val discarded: Long = 0L,
    val lastReadError: String = "Nenhum",
    val lastSourcePackage: String = "—",
    val lastCaptureResult: String = "Aguardando",
    val windowContentChangedCount: Long = 0L,
    val windowStateChangedCount: Long = 0L,
    val viewScrolledCount: Long = 0L,
    val alerts: List<String> = emptyList(),
    val readLatencyMs: Double = 0.0,
    val parserLatencyMs: Double = 0.0,
    val uiLatencyMs: Double = 0.0
)

data class TelemetryState(
    val serviceConnected: Boolean = false,
    val lastEvent: RealEventSnapshot = RealEventSnapshot(),
    val lastOcrCapture: OcrCaptureSnapshot = OcrCaptureSnapshot(),
    val activeOffer: ParsedOfferData = ParsedOfferData(),
    val activeOfferSequence: Long = 0L,
    val isPreservedOffer: Boolean = false,
    val lastValidOfferTimestamp: String? = null,
    val windowMetadata: List<WindowMetadataSnapshot> = emptyList(),
    val diagnostics: DiagnosticsSnapshot = DiagnosticsSnapshot(),
    val referenceTest: ReferenceTestSnapshot = ReferenceTestSnapshot(),
    val logs: List<TechnicalLogEntry> = emptyList()
)

object AccessibilityTelemetryStore {
    private const val MAX_LOGS = 150
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")
    private val idGenerator = AtomicLong(1L)
    private val dateTimeFmt = SimpleDateFormat("dd/MM HH:mm:ss", ptBrLocale)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", ptBrLocale)

    private val _state = MutableStateFlow(TelemetryState())
    val state: StateFlow<TelemetryState> = _state.asStateFlow()

    @Volatile
    private var lastUiCommitMillis = 0L

    @Volatile
    private var referenceModeActive = false

    fun isReferenceModeActive(): Boolean = referenceModeActive

    fun setReferenceModeActive(active: Boolean) {
        referenceModeActive = active
        _state.update { prev ->
            prev.copy(
                referenceTest = prev.referenceTest.copy(isReferenceScreenActive = active)
            )
        }
    }

    fun setServiceConnected(connected: Boolean) {
        val now = System.currentTimeMillis()
        val timeStr = synchronized(timeFmt) { timeFmt.format(Date(now)) }
        _state.update { prev ->
            val updatedLogs = prependLog(
                prev.logs,
                TechnicalLogEntry(
                    id = idGenerator.getAndIncrement(),
                    timeFormatted = timeStr,
                    tag = "Serviço",
                    message = if (connected) {
                        "Serviço de acessibilidade conectado (multi-janela + nós não-importantes + reciclagem segura ativos)."
                    } else {
                        "Serviço de acessibilidade desconectado."
                    },
                    isError = !connected,
                    isSuccess = connected
                )
            )
            prev.copy(serviceConnected = connected, logs = updatedLogs)
        }
    }

    fun recordReferenceEvent(
        packageName: String,
        eventTypeName: String,
        rootStrategy: String,
        rootsCount: Int,
        rawNodes: List<RawNodeInfo>,
        processingTimeMs: Double,
        errorDetail: String?
    ) {
        val now = System.currentTimeMillis()
        val dateTimeStr = synchronized(dateTimeFmt) { dateTimeFmt.format(Date(now)) }
        val timeStr = synchronized(timeFmt) { timeFmt.format(Date(now)) }

        val extractedTexts = rawNodes.mapNotNull { it.text?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val extractedDescriptions = rawNodes.flatMap { node ->
            listOfNotNull(
                node.contentDescription?.trim()?.takeIf(String::isNotEmpty),
                node.hintText?.trim()?.takeIf(String::isNotEmpty),
                node.stateDescription?.trim()?.takeIf(String::isNotEmpty),
                node.paneTitle?.trim()?.takeIf(String::isNotEmpty)
            )
        }.distinct()
        val identifiers = rawNodes.map { it.formatIdentifierLine() }

        val hasRoot = rootsCount > 0 && errorDetail == null
        val hasTree = rawNodes.isNotEmpty()
        val captureResult = when {
            errorDetail != null -> "Falha: $errorDetail"
            hasTree && extractedTexts.isNotEmpty() && extractedDescriptions.isNotEmpty() ->
                "Captura de referência bem-sucedida (${rawNodes.size} nós)"
            hasTree -> "Árvore parcial (${rawNodes.size} nós, ${extractedTexts.size} textos)"
            else -> "Árvore vazia"
        }

        _state.update { prev ->
            val prevRef = prev.referenceTest
            val logEntry = TechnicalLogEntry(
                id = idGenerator.getAndIncrement(),
                timeFormatted = timeStr,
                tag = "Referência",
                message = "$packageName | $eventTypeName | raiz=$rootStrategy ($rootsCount) | " +
                    "nós=${rawNodes.size}, textos=${extractedTexts.size}, desc=${extractedDescriptions.size} | " +
                    "tempo=${formatMs(processingTimeMs)}" +
                    if (errorDetail != null) " | erro=$errorDetail" else "",
                isError = errorDetail != null,
                isSuccess = errorDetail == null && extractedTexts.isNotEmpty()
            )

            prev.copy(
                referenceTest = prevRef.copy(
                    isReferenceScreenActive = referenceModeActive,
                    eventsReceived = prevRef.eventsReceived + 1,
                    lastEventType = eventTypeName,
                    sourcePackage = packageName,
                    rootAvailable = hasRoot,
                    rootStrategy = rootStrategy,
                    treeAvailable = hasTree,
                    nodesCount = rawNodes.size,
                    textsFound = extractedTexts,
                    descriptionsFound = extractedDescriptions,
                    identifiersFound = identifiers,
                    readErrorsCount = prevRef.readErrorsCount + if (errorDetail != null) 1 else 0,
                    lastReadError = errorDetail ?: prevRef.lastReadError,
                    processingTimeMs = processingTimeMs,
                    timestampFormatted = dateTimeStr,
                    captureResult = captureResult
                ),
                logs = prependLog(prev.logs, logEntry)
            )
        }
    }

    fun recordWindowMetadata(windows: List<WindowMetadataSnapshot>) {
        val targetWindows = windows.filter { it.packageName == "com.ubercab.driver" }
        val timeStr = synchronized(timeFmt) { timeFmt.format(Date()) }
        _state.update { prev ->
            val entries = if (targetWindows.isNotEmpty() && targetWindows != prev.windowMetadata) {
                targetWindows.map { window ->
                    TechnicalLogEntry(
                        id = idGenerator.getAndIncrement(),
                        timeFormatted = timeStr,
                        tag = "Janelas",
                        message = "window.type=${window.type} | layer=${window.layer} | " +
                            "packageName=${window.packageName} | childCount=${window.childCount} | " +
                            "accessibilityDataSensitive=${window.accessibilityDataSensitive?.toString() ?: "indisponível (Android < 14)"}",
                        isError = false,
                        isSuccess = true
                    )
                }
            } else emptyList()
            prev.copy(
                windowMetadata = targetWindows,
                logs = entries.asReversed().fold(prev.logs) { logs, entry -> prependLog(logs, entry) }
            )
        }
    }

    fun recordCaptureDiagnostic(message: String, isError: Boolean = false) {
        val timeStr = synchronized(timeFmt) { timeFmt.format(Date()) }
        _state.update { prev ->
            prev.copy(
                logs = prependLog(
                    prev.logs,
                    TechnicalLogEntry(
                        id = idGenerator.getAndIncrement(),
                        timeFormatted = timeStr,
                        tag = "Captura/OCR",
                        message = message,
                        isError = isError,
                        isSuccess = !isError
                    )
                )
            )
        }
    }

    fun recordAccessibilityEvent(
        packageName: String,
        eventTypeName: String,
        rootStrategy: String,
        rootsCount: Int,
        rawNodes: List<RawNodeInfo>,
        parsedOffer: ParsedOfferData,
        readLatencyMs: Double,
        parserLatencyMs: Double,
        errorDetail: String?,
        preserveLastValidOffer: Boolean,
        throttleUiMs: Int,
        captureSequence: Long = 0L
    ) {
        val now = System.currentTimeMillis()
        val dateTimeStr = synchronized(dateTimeFmt) { dateTimeFmt.format(Date(now)) }
        val timeStr = synchronized(timeFmt) { timeFmt.format(Date(now)) }

        val extractedTexts = rawNodes.mapNotNull { it.text?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val extractedDescriptions = rawNodes.flatMap { node ->
            listOfNotNull(
                node.contentDescription?.trim()?.takeIf(String::isNotEmpty),
                node.hintText?.trim()?.takeIf(String::isNotEmpty),
                node.stateDescription?.trim()?.takeIf(String::isNotEmpty),
                node.paneTitle?.trim()?.takeIf(String::isNotEmpty)
            )
        }.distinct()
        val identifiers = rawNodes.take(60).map { it.formatIdentifierLine() }

        val hasData = extractedTexts.isNotEmpty() || extractedDescriptions.isNotEmpty()
        val isSignificantFrame = parsedOffer.parsedCount > 0 || (hasData && throttleUiMs == 0)

        // Throttle noisy empty WINDOW_CONTENT_CHANGED events to prevent UI lag spikes
        if (!isSignificantFrame && errorDetail == null && now - lastUiCommitMillis < throttleUiMs) {
            _state.update { prev ->
                val diag = prev.diagnostics
                prev.copy(
                    diagnostics = diag.copy(
                        totalEvents = diag.totalEvents + 1,
                        rootsIdentified = diag.rootsIdentified + rootsCount,
                        treesTraversed = diag.treesTraversed + if (rawNodes.isNotEmpty()) 1 else 0,
                        totalNodesFound = diag.totalNodesFound + rawNodes.size,
                        totalTextsCaptured = diag.totalTextsCaptured + extractedTexts.size,
                        totalDescriptionsCaptured = diag.totalDescriptionsCaptured + extractedDescriptions.size,
                        discarded = diag.discarded + 1,
                        lastSourcePackage = packageName,
                        lastCaptureResult = "Descartado por throttle ($eventTypeName)",
                        windowContentChangedCount = diag.windowContentChangedCount + if (eventTypeName == "WINDOW_CONTENT_CHANGED") 1 else 0,
                        windowStateChangedCount = diag.windowStateChangedCount + if (eventTypeName == "WINDOW_STATE_CHANGED") 1 else 0,
                        viewScrolledCount = diag.viewScrolledCount + if (eventTypeName == "VIEW_SCROLLED") 1 else 0
                    )
                )
            }
            return
        }

        val uiStartNs = System.nanoTime()
        lastUiCommitMillis = now
        val eventId = idGenerator.getAndIncrement()

        val processingState = when {
            errorDetail != null -> "Dados insuficientes"
            parsedOffer.parsedCount >= 4 -> "Oferta identificada (${parsedOffer.parsedCount}/7)"
            parsedOffer.parsedCount > 0 -> "Leitura parcial (${parsedOffer.parsedCount}/7)"
            hasData -> "Textos lidos sem oferta (${extractedTexts.size + extractedDescriptions.size})"
            else -> "Dados insuficientes"
        }

        _state.update { prev ->
            val oldDiag = prev.diagnostics
            val isNoRoot = errorDetail != null && rawNodes.isEmpty()
            val isNoText = rawNodes.isNotEmpty() && !hasData

            val stamp = "$timeStr | $packageName | #$eventId"
            val currentEventAlerts = buildList {
                if (isNoRoot) {
                    add("[$stamp] Leitura interrompida: $errorDetail")
                    add("[$stamp] Evento sem raiz acessível: $eventTypeName recebido sem raiz acessível.")
                } else if (isNoText) {
                    add("[$stamp] Texto indisponível na árvore: Nenhum texto acessível encontrado (${rawNodes.size} nós).")
                } else if (parsedOffer.parsedCount > 0) {
                    add("[$stamp] Leitura ativa via $rootStrategy: ${parsedOffer.parsedCount}/7 campos identificados.")
                }
            }

            // Preserve chronological history of up to 4 most recent stamped alerts instead of mixing un-stamped stale alerts
            val mergedAlerts = if (currentEventAlerts.isNotEmpty()) {
                (currentEventAlerts + oldDiag.alerts).take(4)
            } else {
                oldDiag.alerts
            }

            val hasPreviousValidOffer = prev.activeOffer.isValidOffer
            val incomingValid = parsedOffer.isValidOffer && captureSequence >= prev.activeOfferSequence
            val isSameOfferValue = parsedOffer.offerValue == prev.activeOffer.offerValue
            val incomingIsWeaker = incomingValid && hasPreviousValidOffer && isSameOfferValue &&
                parsedOffer.parsedCount < prev.activeOffer.parsedCount
            val shouldKeepPreviousOffer = hasPreviousValidOffer && (!incomingValid || incomingIsWeaker)
            val acceptIncomingOffer = incomingValid && !incomingIsWeaker

            val nextOffer = if (acceptIncomingOffer) parsedOffer else prev.activeOffer
            val nextPreserved = shouldKeepPreviousOffer
            val nextValidTime = if (acceptIncomingOffer) dateTimeStr else prev.lastValidOfferTimestamp
            val nextOfferSequence = if (acceptIncomingOffer) captureSequence else prev.activeOfferSequence

            var updatedLogs = prev.logs
            val offerDetails = listOfNotNull(
                parsedOffer.offerValue?.let { "valor=$it" },
                parsedOffer.ratePerKm?.let { "taxa/km=$it" },
                parsedOffer.additionalValue?.let { "adicional=$it" },
                parsedOffer.serviceCategory?.let { "categoria=$it" },
                parsedOffer.pickupDistance?.let { "até embarque=$it" },
                parsedOffer.tripDistance?.let { "viagem=$it" },
                parsedOffer.pickupTime?.let { "tempo embarque=$it" },
                parsedOffer.tripTime?.let { "tempo viagem=$it" }
            ).joinToString("; ").ifEmpty { "nenhum campo estruturado" }
            val summaryMsg = "$packageName | $eventTypeName | ${parsedOffer.source.displayName} | $processingState | " +
                "nós=${rawNodes.size}, textos=${extractedTexts.size}, desc=${extractedDescriptions.size}, " +
                "parser=${parsedOffer.parsedCount}/7 | $offerDetails | " +
                "leitura=${formatMs(readLatencyMs)}, parser=${formatMs(parserLatencyMs)}, raiz=$rootStrategy"

            updatedLogs = prependLog(
                updatedLogs,
                TechnicalLogEntry(
                    id = eventId,
                    timeFormatted = timeStr,
                    tag = "Leitura",
                    message = summaryMsg,
                    isError = errorDetail != null,
                    isSuccess = parsedOffer.parsedCount > 0
                )
            )
            if (errorDetail != null) {
                updatedLogs = prependLog(
                    updatedLogs,
                    TechnicalLogEntry(
                        id = idGenerator.getAndIncrement(),
                        timeFormatted = timeStr,
                        tag = "Leitura",
                        message = "[$packageName | $eventTypeName] $errorDetail",
                        isError = true,
                        isSuccess = false
                    )
                )
            }

            val uiMs = (System.nanoTime() - uiStartNs) / 1_000_000.0

            prev.copy(
                lastEvent = RealEventSnapshot(
                    eventId = eventId,
                    timestampFormatted = dateTimeStr,
                    sourcePackage = packageName,
                    eventTypeName = eventTypeName,
                    processingState = processingState,
                    rootStrategy = rootStrategy,
                    rootsFound = rootsCount,
                    nodesRead = rawNodes.size,
                    textCount = extractedTexts.size,
                    descriptionCount = extractedDescriptions.size,
                    extractedTexts = extractedTexts,
                    extractedDescriptions = extractedDescriptions,
                    nodeIdentifiers = identifiers
                ),
                lastOcrCapture = if (eventTypeName == "OCR_LOCAL_RESULTADO") {
                    OcrCaptureSnapshot(
                        timestampFormatted = dateTimeStr,
                        lines = extractedTexts,
                        lineCount = extractedTexts.size,
                        source = "OCR Local / ML Kit"
                    )
                } else {
                    prev.lastOcrCapture
                },
                activeOffer = nextOffer,
                activeOfferSequence = nextOfferSequence,
                isPreservedOffer = nextPreserved,
                lastValidOfferTimestamp = nextValidTime,
                diagnostics = oldDiag.copy(
                    totalEvents = oldDiag.totalEvents + 1,
                    rootsIdentified = oldDiag.rootsIdentified + rootsCount,
                    treesTraversed = oldDiag.treesTraversed + if (rawNodes.isNotEmpty()) 1 else 0,
                    totalNodesFound = oldDiag.totalNodesFound + rawNodes.size,
                    totalTextsCaptured = oldDiag.totalTextsCaptured + extractedTexts.size,
                    totalDescriptionsCaptured = oldDiag.totalDescriptionsCaptured + extractedDescriptions.size,
                    errors = oldDiag.errors + if (errorDetail != null || isNoText) 1 else 0,
                    discarded = oldDiag.discarded + if (isNoRoot || isNoText) 1 else 0,
                    lastReadError = errorDetail ?: if (isNoText) "[$timeStr] Nenhum texto acessível (${rawNodes.size} nós)" else oldDiag.lastReadError,
                    lastSourcePackage = packageName,
                    lastCaptureResult = processingState,
                    windowContentChangedCount = oldDiag.windowContentChangedCount + if (eventTypeName == "WINDOW_CONTENT_CHANGED") 1 else 0,
                    windowStateChangedCount = oldDiag.windowStateChangedCount + if (eventTypeName == "WINDOW_STATE_CHANGED") 1 else 0,
                    viewScrolledCount = oldDiag.viewScrolledCount + if (eventTypeName == "VIEW_SCROLLED") 1 else 0,
                    alerts = mergedAlerts,
                    readLatencyMs = readLatencyMs,
                    parserLatencyMs = parserLatencyMs,
                    uiLatencyMs = uiMs
                ),
                logs = updatedLogs
            )
        }
    }

    fun testOfflineParse(rawInput: String) {
        val startNs = System.nanoTime()
        val lines = rawInput.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val nodes = lines.mapIndexed { idx, line ->
            RawNodeInfo(
                text = line,
                contentDescription = null,
                viewIdResourceName = "offline_sample_$idx",
                className = "TextView",
                depth = idx,
                isVisibleToUser = true
            )
        }
        val parsed = UberOfferParser.parseFromNodes(nodes, OfferSource.MANUAL)
        val parserMs = (System.nanoTime() - startNs) / 1_000_000.0
        recordAccessibilityEvent(
            packageName = "com.ubercab.driver (simulação offline)",
            eventTypeName = "TESTE_PARSER",
            rootStrategy = "Entrada manual",
            rootsCount = 1,
            rawNodes = nodes,
            parsedOffer = parsed,
            readLatencyMs = 0.05,
            parserLatencyMs = parserMs,
            errorDetail = null,
            preserveLastValidOffer = false,
            throttleUiMs = 0
        )
    }

    fun resetReferenceTest() {
        _state.update { prev ->
            prev.copy(
                referenceTest = ReferenceTestSnapshot(
                    isReferenceScreenActive = referenceModeActive
                )
            )
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    fun resetDiagnostics() {
        _state.update { prev -> prev.copy(diagnostics = DiagnosticsSnapshot()) }
        lastUiCommitMillis = 0L
    }

    internal fun resetForTests() {
        _state.value = TelemetryState()
        referenceModeActive = false
        lastUiCommitMillis = 0L
    }

    private fun prependLog(list: List<TechnicalLogEntry>, entry: TechnicalLogEntry): List<TechnicalLogEntry> {
        val next = ArrayList<TechnicalLogEntry>(minOf(list.size + 1, MAX_LOGS))
        next.add(entry)
        val limit = MAX_LOGS - 1
        for (i in 0 until minOf(list.size, limit)) {
            next.add(list[i])
        }
        return next
    }

    private fun formatMs(ms: Double): String = String.format(ptBrLocale, "%.2fms", ms)
}
