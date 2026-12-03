package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> mainHandler.post(command) }
    private val backgroundExecutor = Executor { command ->
        serviceScope.launch(Dispatchers.Default) { command.run() }
    }
    private var pendingTargetEvent: AccessibilityEvent? = null
    private var targetReadRetryCount = 0
    private val targetReadRunnable: Runnable = Runnable {
        val pending = pendingTargetEvent
        pendingTargetEvent = null
        if (pending != null) {
            val retryEvent = try {
                if (processTargetAccessibilityEvent(pending)) null else AccessibilityEvent.obtain(pending)
            } finally {
                pending.recycle()
            }
            if (retryEvent != null) {
                if (targetReadRetryCount < MAX_ROOT_RETRIES) {
                    targetReadRetryCount++
                    pendingTargetEvent?.recycle()
                    pendingTargetEvent = retryEvent
                    mainHandler.postDelayed(targetReadRunnable, ROOT_RETRY_DELAY_MS)
                } else {
                    targetReadRetryCount = 0
                    retryEvent.recycle()
                    diagnosticLog("NO_ACCESSIBLE_ROOT persistente após $MAX_ROOT_RETRIES tentativas")
                }
            } else {
                targetReadRetryCount = 0
            }
        }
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
        runCatching {
            val info = serviceInfo
            if (info != null) {
                diagnosticLog("FLAGS = 0x${Integer.toHexString(info.flags)}")
                diagnosticLog("CAN_RETRIEVE = ${info.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0}")
            } else {
                diagnosticLog("SERVICE_INFO = null")
            }
        }.onFailure { error ->
            diagnosticLog("SERVICE_INFO_DIAGNOSTIC_ERROR = ${error.message ?: error.javaClass.simpleName}")
        }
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

        // STATE_CHANGED inicia leitura imediata; CONTENT_CHANGED usa debounce para evitar rajadas.
        val delay = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                targetReadRetryCount = 0
                0L
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> TARGET_READ_DEBOUNCE_MS
            else -> TARGET_READ_DEBOUNCE_MS
        }
        pendingTargetEvent?.recycle()
        pendingTargetEvent = AccessibilityEvent.obtain(event)
        mainHandler.removeCallbacks(targetReadRunnable)
        mainHandler.postDelayed(targetReadRunnable, delay)
    }

    private fun processTargetAccessibilityEvent(event: AccessibilityEvent): Boolean {
        val pkg = event.packageName?.toString() ?: return false
        val targetPkg = currentSettings.targetPackage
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

        maybeCaptureScreenshot(event, captureSequence)

        if (resolution.roots.isEmpty()) {
            safeRecycleAll(nodesToRecycle)
            val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0
            diagnosticLog("NO_ROOT ▸ event=$eventName | pkg=$pkg | retry=$targetReadRetryCount")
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
            return false
        }

        logRootDiagnostics(resolution.roots)
        val collectedNodes = ArrayList<RawNodeInfo>(64)
        try {
            for (root in resolution.roots) {
                traverseNodeTree(root, depth = 0, out = collectedNodes, toRecycle = nodesToRecycle)
            }
        } finally {
            safeRecycleAll(nodesToRecycle)
        }
        val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0

        val parseStartNs = System.nanoTime()
        val parsed = UberOfferParser.parseFromNodes(collectedNodes, OfferSource.ACCESSIBILITY)
        val parseMs = (System.nanoTime() - parseStartNs) / 1_000_000.0
        val errorMsg = if (collectedNodes.isEmpty()) {
            "Árvore vazia retornada (${resolution.strategyLabel})"
        } else null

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
        return true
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

    private fun diagnosticLog(message: String) {
        Log.i(DIAGNOSTIC_TAG, message)
        AccessibilityTelemetryStore.recordCaptureDiagnostic(message, false)
    }

    private fun logRootDiagnostics(roots: List<AccessibilityNodeInfo>) {
        // Diagnóstico limitado para não gerar logs excessivos; inclui raiz e descendentes.
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val visited = IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        roots.forEach { queue.addLast(it to 0) }
        var index = 0
        try {
            while (queue.isNotEmpty() && index < MAX_DIAGNOSTIC_NODES) {
                val (node, depth) = queue.removeFirst()
                if (visited.put(node, true) != null) continue
                val nodeClass = runCatching { node.className?.toString()?.substringAfterLast('.') }.getOrNull()
                val packageName = runCatching { node.packageName?.toString() }.getOrNull()
                val rawId = runCatching { node.viewIdResourceName }.getOrNull() ?: "sem_id"
                val id = rawId.substringAfterLast('/')
                val txt = runCatching { node.text?.toString()?.take(80) }.getOrNull().orEmpty()
                val desc = runCatching { node.contentDescription?.toString()?.take(80) }.getOrNull().orEmpty()
                val important = runCatching { node.isImportantForAccessibility }.getOrDefault(false)
                val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
                val children = runCatching { node.childCount }.getOrDefault(0)
                if (depth == 0) {
                    diagnosticLog("ROOT ▸ pkg=$packageName | cls=$nodeClass | filhos=$children")
                }
                diagnosticLog("NODE[$index] ▸ depth=$depth | cls=$nodeClass | id=$id | txt='$txt' | desc='$desc' | important=$important | visible=$visible | filhos=$children")
                index++
                for (childIndex in 0 until children) {
                    val child = runCatching { node.getChild(childIndex) }.getOrNull() ?: continue
                    queue.addLast(child to depth + 1)
                }
            }
            if (queue.isNotEmpty()) diagnosticLog("NODE_DIAGNOSTICS_TRUNCATED ▸ limite=$MAX_DIAGNOSTIC_NODES")
        } finally {
            // Nós obtidos aqui são cópias independentes e precisam ser reciclados em versões antigas.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                visited.keys.forEach { node ->
                    @Suppress("DEPRECATION")
                    runCatching { node.recycle() }
                }
                queue.forEach { (node, _) ->
                    @Suppress("DEPRECATION")
                    runCatching { node.recycle() }
                }
            }
        }
    }

    private fun eventName(event: AccessibilityEvent): String = runCatching {
        AccessibilityEvent.eventTypeToString(event.eventType).removePrefix("TYPE_")
    }.getOrDefault("EVENT_${event.eventType}")

    private fun maybeCaptureScreenshot(event: AccessibilityEvent, sequence: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val captureEvent = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!captureEvent || !screenshotDebouncer.tryAcquire(SystemClock.uptimeMillis())) return

        runCatching {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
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

                    val image = runCatching { InputImage.fromBitmap(bitmap, 0) }.getOrNull()
                    if (image == null) {
                        bitmap.recycle()
                        AccessibilityTelemetryStore.recordCaptureDiagnostic("Falha ao criar InputImage do screenshot.", true)
                        return
                    }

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
                                        "OCR Local identificou ${parsed.offerValue}; ${parsed.serviceCategory ?: "categoria não identificada"}."
                                    } else {
                                        "OCR Local processou ${lines.size} linhas; nenhuma oferta válida identificada."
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
        mainHandler.removeCallbacks(targetReadRunnable)
        pendingTargetEvent?.recycle()
        pendingTargetEvent = null
        serviceScope.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { textRecognizer.close() }
        super.onDestroy()
    }

    private fun applyServiceFlags(settings: WorkbenchSettings) {
        runCatching {
            val info = serviceInfo ?: return
            info.eventTypes =
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_FOCUSED or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED
            // Keep window retrieval enabled for mandatory window metadata telemetry;
            // inspectAllWindows still controls whether all roots are traversed.
            var flags = AccessibilityServiceInfo.DEFAULT or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REQUEST_ENHANCED_WEB_ACCESSIBILITY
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
        private const val MAX_TREE_DEPTH = 26
        private const val MAX_NODES_PER_EVENT = 350
        private const val MAX_DIAGNOSTIC_NODES = 120
        private const val TARGET_READ_DEBOUNCE_MS = 300L
        private const val ROOT_RETRY_DELAY_MS = 150L
        private const val MAX_ROOT_RETRIES = 3
        private const val DIAGNOSTIC_TAG = "CopilotoDetector"
    }
}
