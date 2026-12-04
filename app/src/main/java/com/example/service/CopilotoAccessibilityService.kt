package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.Display
import com.example.data.prefs.UserSettingsRepository
import com.example.data.prefs.WorkbenchSettings
import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.data.telemetry.WindowMetadataSnapshot
import com.example.domain.OfferSource
import com.example.domain.RawNodeInfo
import com.example.domain.UberOfferParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.IdentityHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

internal class ScreenshotDebouncer(private val debounceMs: Long = 1_500L) {
    private var lastAcceptedAt = Long.MIN_VALUE

    @Synchronized
    fun tryAcquire(nowMillis: Long): Boolean {
        if (lastAcceptedAt != Long.MIN_VALUE && nowMillis - lastAcceptedAt < debounceMs) return false
        lastAcceptedAt = nowMillis
        return true
    }
}

class CopilotoAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val screenshotDebouncer = ScreenshotDebouncer()
    private val eventSequence = AtomicLong(AccessibilityTelemetryStore.state.value.activeOfferSequence)
    private val textRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val mainExecutor = Executor { command -> Handler(Looper.getMainLooper()).post(command) }
    private val backgroundExecutor = Executor { command ->
        serviceScope.launch(Dispatchers.Default) { command.run() }
    }

    @Volatile
    private var currentSettings = WorkbenchSettings()

    @Volatile
    private var isServiceBound = false

    override fun onCreate() {
        super.onCreate()
        val settingsRepo = UserSettingsRepository(applicationContext)
        serviceScope.launch {
            settingsRepo.settingsFlow.collect { updated ->
                currentSettings = updated
                if (isServiceBound) applyServiceFlags(updated)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceBound = true
        applyServiceFlags(currentSettings)
        val info = serviceInfo
        val canRetrieveWindowContent = info != null &&
            (info.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT) != 0
        AccessibilityTelemetryStore.recordCaptureDiagnostic(
            "SERVIÇO_CONECTADO — canRetrieveWindowContent=$canRetrieveWindowContent; flags=${info?.flags ?: -1}; capabilities=${info?.capabilities ?: -1}."
        )
        AccessibilityTelemetryStore.setServiceConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val targetPkg = currentSettings.targetPackage
        val selfPkg = applicationContext.packageName
        val isTargetApp = pkg == targetPkg
        val isReferenceCandidate = pkg == selfPkg && AccessibilityTelemetryStore.isReferenceModeActive()
        if (!isTargetApp && !isReferenceCandidate) return

        if (isReferenceCandidate) {
            processReferenceEvent(event, pkg)
            return
        }

        val captureSequence = eventSequence.incrementAndGet()
        val readStartNs = System.nanoTime()
        val eventName = eventName(event)
        val nodesToRecycle = IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        val activeWindows = runCatching { windows }.getOrDefault(emptyList())
        AccessibilityTelemetryStore.recordWindowMetadata(collectWindowMetadata(activeWindows, targetPkg))
        val resolution = try {
            resolveTargetRoots(event, targetPkg, nodesToRecycle, activeWindows)
        } finally {
            safeRecycleWindows(activeWindows)
        }

        if (resolution.roots.isEmpty()) {
            safeRecycleAll(nodesToRecycle)
            val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0
            AccessibilityTelemetryStore.recordAccessibilityEvent(
                packageName = pkg,
                eventTypeName = eventName,
                rootStrategy = "Nenhuma raiz",
                rootsCount = 0,
                rawNodes = emptyList(),
                parsedOffer = UberOfferParser.parseFromNodes(emptyList(), OfferSource.ACCESSIBILITY),
                readLatencyMs = readMs,
                parserLatencyMs = 0.0,
                errorDetail = "Evento sem raiz acessível",
                preserveLastValidOffer = currentSettings.preserveLastValidOffer,
                throttleUiMs = currentSettings.throttleUiMs,
                captureSequence = captureSequence
            )
            return
        }

        val collectedNodes = ArrayList<RawNodeInfo>(64)
        try {
            for (root in resolution.roots) {
                traverseNodeTree(root, depth = 0, out = collectedNodes, toRecycle = nodesToRecycle)
            }
        } finally {
            safeRecycleAll(nodesToRecycle)
        }
        val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0

        val hasOfferContext = UberOfferParser.hasOfferContext(collectedNodes)
        if (hasOfferContext) {
            AccessibilityTelemetryStore.recordCaptureDiagnostic(
                "CONTEXTO_DE_OFERTA_CONFIRMADO — OCR autorizado após validação da árvore."
            )
            maybeCaptureScreenshot(event, captureSequence, hasOfferContext = true)
        } else {
            AccessibilityTelemetryStore.recordCaptureDiagnostic(
                "SEM_OFERTA — OCR bloqueado; contexto de cartão de corrida não confirmado."
            )
        }

        val parseStartNs = System.nanoTime()
        val parsed = if (hasOfferContext) {
            UberOfferParser.parseFromNodes(collectedNodes, OfferSource.ACCESSIBILITY)
        } else {
            com.example.domain.ParsedOfferData(source = OfferSource.ACCESSIBILITY)
        }
        val parseMs = (System.nanoTime() - parseStartNs) / 1_000_000.0
        val errorMsg = when {
            collectedNodes.isEmpty() -> "Árvore vazia retornada (${resolution.strategyLabel})"
            !hasOfferContext -> "SEM_OFERTA: marcadores fortes de cartão de corrida ausentes"
            else -> null
        }

        AccessibilityTelemetryStore.recordAccessibilityEvent(
            packageName = pkg,
            eventTypeName = eventName,
            rootStrategy = resolution.strategyLabel,
            rootsCount = resolution.roots.size,
            rawNodes = collectedNodes,
            parsedOffer = parsed,
            readLatencyMs = readMs,
            parserLatencyMs = parseMs,
            errorDetail = errorMsg,
            preserveLastValidOffer = currentSettings.preserveLastValidOffer,
            throttleUiMs = currentSettings.throttleUiMs,
            captureSequence = captureSequence
        )
    }

    private fun processReferenceEvent(event: AccessibilityEvent, packageName: String) {
        val startNs = System.nanoTime()
        val nodesToRecycle = IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        val roots = resolveTargetRoots(event, packageName, nodesToRecycle, emptyList())
        val collectedNodes = ArrayList<RawNodeInfo>(32)
        try {
            roots.roots.forEach { traverseNodeTree(it, 0, collectedNodes, nodesToRecycle) }
        } finally {
            safeRecycleAll(nodesToRecycle)
        }
        val readMs = (System.nanoTime() - startNs) / 1_000_000.0
        AccessibilityTelemetryStore.recordReferenceEvent(
            packageName = packageName,
            eventTypeName = eventName(event),
            rootStrategy = roots.strategyLabel,
            rootsCount = roots.roots.size,
            rawNodes = collectedNodes,
            processingTimeMs = readMs,
            errorDetail = if (collectedNodes.isEmpty()) "Árvore vazia na referência" else null
        )
    }

    private fun eventName(event: AccessibilityEvent): String = runCatching {
        AccessibilityEvent.eventTypeToString(event.eventType).removePrefix("TYPE_")
    }.getOrDefault("EVENT_${event.eventType}")

    private fun maybeCaptureScreenshot(event: AccessibilityEvent, sequence: Long, hasOfferContext: Boolean) {
        if (!hasOfferContext) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            AccessibilityTelemetryStore.recordCaptureDiagnostic(
                "Captura indisponível: AccessibilityService.takeScreenshot exige Android 11 (API 30) ou superior.",
                true
            )
            return
        }
        val captureEvent = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!captureEvent) return
        if (!screenshotDebouncer.tryAcquire(SystemClock.uptimeMillis())) return

        AccessibilityTelemetryStore.recordCaptureDiagnostic(
            "Etapa 1/6 — solicitação de captura enviada ao Android (sequência=" + sequence + ")."
        )
        runCatching {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    AccessibilityTelemetryStore.recordCaptureDiagnostic(
                        "Etapa 2/6 — screenshot recebido do Android."
                    )
                    val bitmap = runCatching {
                        val hardwareBuffer = screenshot.hardwareBuffer
                        try {
                            Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } finally {
                            hardwareBuffer.close()
                        }
                    }.getOrNull()
                    if (bitmap == null) {
                        AccessibilityTelemetryStore.recordCaptureDiagnostic(
                            "Screenshot recebido, mas não foi possível converter para Bitmap.", true
                        )
                        return
                    }

                    AccessibilityTelemetryStore.recordCaptureDiagnostic(
                        "Etapa 3/6 — bitmap convertido (" + bitmap.width + "x" + bitmap.height + ")."
                    )
                    val image = runCatching { InputImage.fromBitmap(bitmap, 0) }.getOrNull()
                    if (image == null) {
                        bitmap.recycle()
                        AccessibilityTelemetryStore.recordCaptureDiagnostic("Falha ao criar InputImage do screenshot.", true)
                        return
                    }

                    AccessibilityTelemetryStore.recordCaptureDiagnostic(
                        "Etapa 4/6 — imagem preparada; processamento ML Kit iniciado."
                    )
                    runCatching { textRecognizer.process(image) }
                        .onFailure { error ->
                            bitmap.recycle()
                            AccessibilityTelemetryStore.recordCaptureDiagnostic(
                                "Falha ao iniciar OCR local: ${error.message ?: error.javaClass.simpleName}", true
                            )
                        }
                        .onSuccess { task ->
                            task.addOnSuccessListener(backgroundExecutor) { recognizedText ->
                                val lines = recognizedText.textBlocks.flatMap { block ->
                                    block.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
                                }.distinct()
                                AccessibilityTelemetryStore.recordCaptureDiagnostic(
                                    "Etapa 5/6 — OCR concluído: " + lines.size + " linhas reconhecidas."
                                )
                                val parseStartNs = System.nanoTime()
                                val parsed = UberOfferParser.parseFromRawLines(lines, OfferSource.LOCAL_OCR)
                                val parseMs = (System.nanoTime() - parseStartNs) / 1_000_000.0
                                val rawNodes = lines.mapIndexed { index, line ->
                                    RawNodeInfo(
                                        text = line,
                                        contentDescription = null,
                                        viewIdResourceName = "ocr_line_$index",
                                        className = "MLKitTextLine",
                                        depth = 0
                                    )
                                }
                                AccessibilityTelemetryStore.recordAccessibilityEvent(
                                    packageName = currentSettings.targetPackage,
                                    eventTypeName = "OCR_LOCAL_RESULTADO",
                                    rootStrategy = "Screenshot em memória → ML Kit local",
                                    rootsCount = 0,
                                    rawNodes = rawNodes,
                                    parsedOffer = parsed,
                                    readLatencyMs = 0.0,
                                    parserLatencyMs = parseMs,
                                    errorDetail = if (parsed.isValidOffer) null else "OCR local sem valor total de oferta",
                                    preserveLastValidOffer = true,
                                    throttleUiMs = 0,
                                    captureSequence = sequence
                                )
                                AccessibilityTelemetryStore.recordCaptureDiagnostic(
                                    if (parsed.isValidOffer) {
                                        "Etapa 6/6 — parser recebeu o OCR e identificou ${parsed.parsedCount} campos; valor=${parsed.offerValue}; categoria=${parsed.serviceCategory ?: "não identificada"}."
                                    } else {
                                        "Etapa 6/6 — parser recebeu ${lines.size} linhas, mas não identificou uma oferta válida."
                                    },
                                    isError = !parsed.isValidOffer
                                )
                            }
                            task.addOnFailureListener(backgroundExecutor) { error ->
                                AccessibilityTelemetryStore.recordCaptureDiagnostic(
                                    "Falha no OCR local: ${error.message ?: error.javaClass.simpleName}", true
                                )
                            }
                            task.addOnCompleteListener(backgroundExecutor) { bitmap.recycle() }
                        }
                }

                override fun onFailure(errorCode: Int) {
                    AccessibilityTelemetryStore.recordCaptureDiagnostic(
                        "takeScreenshot falhou (código $errorCode).", true
                    )
                }
            })
        }.onFailure { error ->
            AccessibilityTelemetryStore.recordCaptureDiagnostic(
                "Não foi possível solicitar screenshot: ${error.message ?: error.javaClass.simpleName}", true
            )
        }
    }

    override fun onInterrupt() {
        AccessibilityTelemetryStore.setServiceConnected(false)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        isServiceBound = false
        AccessibilityTelemetryStore.setServiceConnected(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isServiceBound = false
        AccessibilityTelemetryStore.setServiceConnected(false)
        serviceScope.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { textRecognizer.close() }
        super.onDestroy()
    }

    private fun applyServiceFlags(settings: WorkbenchSettings) {
        runCatching {
            val info = serviceInfo ?: return
            // Keep window retrieval enabled for mandatory window metadata telemetry;
            // inspectAllWindows still controls whether all roots are traversed.
            var flags = AccessibilityServiceInfo.DEFAULT or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            if (settings.includeNotImportantViews) {
                flags = flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            }
            info.flags = flags
            info.packageNames = arrayOf(settings.targetPackage, applicationContext.packageName)
            serviceInfo = info
        }
    }

    private data class RootResolution(
        val roots: List<AccessibilityNodeInfo>,
        val strategyLabel: String
    )

    private fun collectWindowMetadata(
        activeWindows: List<AccessibilityWindowInfo>,
        targetPackage: String
    ): List<WindowMetadataSnapshot> {
        val toRecycle = IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        return try {
            activeWindows.mapNotNull { window ->
                val root = runCatching { window.root }.getOrNull() ?: return@mapNotNull null
                toRecycle[root] = true
                val packageName = runCatching { root.packageName?.toString() }.getOrNull() ?: return@mapNotNull null
                if (packageName != targetPackage) return@mapNotNull null
                val sensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching { root.isAccessibilityDataSensitive }.getOrNull()
                } else null
                WindowMetadataSnapshot(
                    type = windowTypeName(window.type),
                    layer = runCatching { window.layer }.getOrDefault(-1),
                    packageName = packageName,
                    childCount = runCatching { window.childCount }.getOrDefault(0),
                    accessibilityDataSensitive = sensitive
                )
            }
        } finally {
            safeRecycleAll(toRecycle)
        }
    }

    private fun windowTypeName(type: Int): String = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "TYPE_APPLICATION"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "TYPE_INPUT_METHOD"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "TYPE_SYSTEM"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "TYPE_ACCESSIBILITY_OVERLAY"
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "TYPE_SPLIT_SCREEN_DIVIDER"
        else -> "TYPE_UNKNOWN($type)"
    }

    private fun resolveTargetRoots(
        event: AccessibilityEvent,
        targetPkg: String,
        nodesToRecycle: IdentityHashMap<AccessibilityNodeInfo, Boolean>,
        activeWindows: List<AccessibilityWindowInfo>
    ): RootResolution {
        val seenWindowIds = HashSet<Int>()
        val roots = ArrayList<AccessibilityNodeInfo>(3)
        val strategies = ArrayList<String>(3)

        if (currentSettings.inspectAllWindows) {
            var windowRootsCount = 0
            for (window in activeWindows) {
                val winRoot = runCatching { window.root }.getOrNull() ?: continue
                if (winRoot.packageName?.toString() == targetPkg) {
                    val winId = runCatching { winRoot.windowId }.getOrDefault(-1)
                    val isNew = if (winId != -1) seenWindowIds.add(winId) else !nodesToRecycle.containsKey(winRoot)
                    if (isNew) {
                        nodesToRecycle[winRoot] = true
                        roots += winRoot
                        windowRootsCount++
                    } else nodesToRecycle[winRoot] = true
                } else nodesToRecycle[winRoot] = true
            }
            if (windowRootsCount > 0) strategies += "windows($windowRootsCount)"
        }

        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null) {
            if (activeRoot.packageName?.toString() == targetPkg) {
                val winId = runCatching { activeRoot.windowId }.getOrDefault(-1)
                val isNew = if (winId != -1) seenWindowIds.add(winId) else !nodesToRecycle.containsKey(activeRoot)
                if (isNew) {
                    nodesToRecycle[activeRoot] = true
                    roots += activeRoot
                    strategies += "rootInActiveWindow"
                } else nodesToRecycle[activeRoot] = true
            } else nodesToRecycle[activeRoot] = true
        }

        val eventSource = runCatching { event.source }.getOrNull()
        if (eventSource != null) {
            if (eventSource.packageName?.toString() == targetPkg) {
                var top: AccessibilityNodeInfo = eventSource
                nodesToRecycle[top] = true
                var hops = 0
                while (hops < 24) {
                    val parent = runCatching { top.parent }.getOrNull() ?: break
                    nodesToRecycle[parent] = true
                    top = parent
                    hops++
                }
                val winId = runCatching { top.windowId }.getOrDefault(-1)
                val isNew = if (winId != -1) seenWindowIds.add(winId) else !roots.any { it === top }
                if (isNew || roots.isEmpty()) {
                    if (!roots.any { it === top }) {
                        roots += top
                        strategies += "event.source"
                    }
                }
            } else nodesToRecycle[eventSource] = true
        }

        return RootResolution(roots, if (strategies.isEmpty()) "Sem raiz" else strategies.joinToString("+"))
    }

    private fun traverseNodeTree(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<RawNodeInfo>,
        toRecycle: IdentityHashMap<AccessibilityNodeInfo, Boolean>
    ) {
        if (depth > MAX_TREE_DEPTH || out.size >= MAX_NODES_PER_EVENT) return
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { node.hintText?.toString() }.getOrNull() else null
        val paneTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { node.paneTitle?.toString() }.getOrNull() else null
        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { node.stateDescription?.toString() }.getOrNull() else null

        out += RawNodeInfo(
            text = runCatching { node.text?.toString() }.getOrNull(),
            contentDescription = runCatching { node.contentDescription?.toString() }.getOrNull(),
            hintText = hint,
            stateDescription = stateDesc,
            paneTitle = paneTitle,
            viewIdResourceName = runCatching { node.viewIdResourceName }.getOrNull(),
            className = runCatching { node.className?.toString() }.getOrNull(),
            depth = depth,
            isVisibleToUser = runCatching { node.isVisibleToUser }.getOrDefault(true)
        )

        val childCount = runCatching { node.childCount }.getOrDefault(0)
        for (index in 0 until childCount) {
            if (out.size >= MAX_NODES_PER_EVENT) break
            val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
            toRecycle[child] = true
            traverseNodeTree(child, depth + 1, out, toRecycle)
        }
    }

    private fun safeRecycleAll(nodes: IdentityHashMap<AccessibilityNodeInfo, Boolean>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nodes.clear()
            return
        }
        for (node in nodes.keys) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
        nodes.clear()
    }

    private fun safeRecycleWindows(windows: List<AccessibilityWindowInfo>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        windows.forEach { window ->
            @Suppress("DEPRECATION")
            runCatching { window.recycle() }
        }
    }

    companion object {
        private const val MAX_TREE_DEPTH = 64
        private const val MAX_NODES_PER_EVENT = 2500
    }
}
