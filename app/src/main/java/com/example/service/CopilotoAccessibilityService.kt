package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.data.prefs.UserSettingsRepository
import com.example.data.prefs.WorkbenchSettings
import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.domain.RawNodeInfo
import com.example.domain.UberOfferParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

class CopilotoAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
                if (isServiceBound) {
                    applyServiceFlags(updated)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceBound = true
        applyServiceFlags(currentSettings)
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

        val readStartNs = System.nanoTime()
        val eventName = runCatching {
            AccessibilityEvent.eventTypeToString(event.eventType).removePrefix("TYPE_")
        }.getOrDefault("EVENT_${event.eventType}")

        val nodesToRecycle = IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        val resolution = resolveTargetRoots(event, pkg, nodesToRecycle)

        if (resolution.roots.isEmpty()) {
            safeRecycleAll(nodesToRecycle)
            val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0
            if (isReferenceCandidate) {
                AccessibilityTelemetryStore.recordReferenceEvent(
                    packageName = pkg,
                    eventTypeName = eventName,
                    rootStrategy = "Nenhuma raiz",
                    rootsCount = 0,
                    rawNodes = emptyList(),
                    processingTimeMs = readMs,
                    errorDetail = "Evento sem raiz acessível"
                )
            } else {
                AccessibilityTelemetryStore.recordAccessibilityEvent(
                    packageName = pkg,
                    eventTypeName = eventName,
                    rootStrategy = "Nenhuma raiz",
                    rootsCount = 0,
                    rawNodes = emptyList(),
                    parsedOffer = UberOfferParser.parseFromNodes(emptyList()),
                    readLatencyMs = readMs,
                    parserLatencyMs = 0.0,
                    errorDetail = "Evento sem raiz acessível",
                    preserveLastValidOffer = currentSettings.preserveLastValidOffer,
                    throttleUiMs = currentSettings.throttleUiMs
                )
            }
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

        if (isReferenceCandidate) {
            // Only commit reference captures that come from the controlled reference container or active reference screen
            val hasRefNodes = collectedNodes.any {
                it.viewIdResourceName?.contains("ref_") == true ||
                    it.text?.contains("Oferta Referência Copiloto") == true ||
                    it.contentDescription?.contains("Cartão de teste controlado") == true
            }
            if (hasRefNodes || collectedNodes.isNotEmpty()) {
                AccessibilityTelemetryStore.recordReferenceEvent(
                    packageName = pkg,
                    eventTypeName = eventName,
                    rootStrategy = resolution.strategyLabel,
                    rootsCount = resolution.roots.size,
                    rawNodes = collectedNodes,
                    processingTimeMs = readMs,
                    errorDetail = if (collectedNodes.isEmpty()) "Árvore vazia na referência" else null
                )
            }
            return
        }

        val parseStartNs = System.nanoTime()
        val parsed = UberOfferParser.parseFromNodes(collectedNodes)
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
            throttleUiMs = currentSettings.throttleUiMs
        )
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
        super.onDestroy()
    }

    private fun applyServiceFlags(settings: WorkbenchSettings) {
        runCatching {
            val info = serviceInfo ?: return
            var flags = AccessibilityServiceInfo.DEFAULT or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            if (settings.includeNotImportantViews) {
                flags = flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            }
            if (settings.inspectAllWindows) {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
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

    private fun resolveTargetRoots(
        event: AccessibilityEvent,
        targetPkg: String,
        nodesToRecycle: IdentityHashMap<AccessibilityNodeInfo, Boolean>
    ): RootResolution {
        val seenWindowIds = HashSet<Int>()
        val roots = ArrayList<AccessibilityNodeInfo>(3)
        val strategies = ArrayList<String>(3)

        // 1. Inspect all interactive windows (bottom sheets, overlays, trip radar cards)
        if (currentSettings.inspectAllWindows) {
            val allWindows: List<AccessibilityWindowInfo> = runCatching { windows }.getOrDefault(emptyList())
            var windowRootsCount = 0
            for (win in allWindows) {
                val winRoot = runCatching { win.root }.getOrNull() ?: continue
                if (winRoot.packageName?.toString() == targetPkg) {
                    val winId = runCatching { winRoot.windowId }.getOrDefault(-1)
                    val isNew = if (winId != -1) seenWindowIds.add(winId) else !nodesToRecycle.containsKey(winRoot)
                    if (isNew) {
                        nodesToRecycle[winRoot] = true
                        roots += winRoot
                        windowRootsCount++
                    } else {
                        nodesToRecycle[winRoot] = true
                    }
                } else {
                    nodesToRecycle[winRoot] = true
                }
            }
            if (windowRootsCount > 0) {
                strategies += "windows($windowRootsCount)"
            }
        }

        // 2. Fallback to rootInActiveWindow
        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null) {
            if (activeRoot.packageName?.toString() == targetPkg) {
                val winId = runCatching { activeRoot.windowId }.getOrDefault(-1)
                val isNew = if (winId != -1) seenWindowIds.add(winId) else !nodesToRecycle.containsKey(activeRoot)
                if (isNew) {
                    nodesToRecycle[activeRoot] = true
                    roots += activeRoot
                    strategies += "rootInActiveWindow"
                } else {
                    nodesToRecycle[activeRoot] = true
                }
            } else {
                nodesToRecycle[activeRoot] = true
            }
        }

        // 3. Fallback to event.source & walk up to window root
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
            } else {
                nodesToRecycle[eventSource] = true
            }
        }

        val strategyLabel = if (strategies.isEmpty()) "Sem raiz" else strategies.joinToString("+")
        return RootResolution(roots, strategyLabel)
    }

    private fun traverseNodeTree(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<RawNodeInfo>,
        toRecycle: IdentityHashMap<AccessibilityNodeInfo, Boolean>
    ) {
        if (depth > MAX_TREE_DEPTH || out.size >= MAX_NODES_PER_EVENT) return

        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { node.hintText?.toString() }.getOrNull()
        } else null

        val paneTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { node.paneTitle?.toString() }.getOrNull()
        } else null

        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { node.stateDescription?.toString() }.getOrNull()
        } else null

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
        for (i in 0 until childCount) {
            if (out.size >= MAX_NODES_PER_EVENT) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            toRecycle[child] = true
            traverseNodeTree(child, depth + 1, out, toRecycle)
        }
    }

    private fun safeRecycleAll(nodes: IdentityHashMap<AccessibilityNodeInfo, Boolean>) {
        // From Android 14 (API 34) onward, AccessibilityNodeInfo.recycle() is a no-op / deprecated.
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

    companion object {
        private const val MAX_TREE_DEPTH = 26
        private const val MAX_NODES_PER_EVENT = 350
    }
}
