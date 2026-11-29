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

class CopilotoAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var currentSettings = WorkbenchSettings()

    override fun onCreate() {
        super.onCreate()
        val settingsRepo = UserSettingsRepository(applicationContext)
        serviceScope.launch {
            settingsRepo.settingsFlow.collect { updated ->
                currentSettings = updated
                applyServiceFlags(updated)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        applyServiceFlags(currentSettings)
        AccessibilityTelemetryStore.setServiceConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val targetPkg = currentSettings.targetPackage
        if (pkg != targetPkg) return

        val readStartNs = System.nanoTime()
        val eventName = AccessibilityEvent.eventTypeToString(event.eventType)
            .removePrefix("TYPE_")

        val (roots, strategy) = resolveTargetRoots(event, targetPkg)

        if (roots.isEmpty()) {
            val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0
            AccessibilityTelemetryStore.recordAccessibilityEvent(
                packageName = pkg,
                eventTypeName = eventName,
                rootStrategy = "Nenhuma raiz",
                rawNodes = emptyList(),
                parsedOffer = UberOfferParser.parseFromNodes(emptyList()),
                readLatencyMs = readMs,
                parserLatencyMs = 0.0,
                errorDetail = "Evento sem raiz acessível",
                preserveLastValidOffer = currentSettings.preserveLastValidOffer,
                throttleUiMs = currentSettings.throttleUiMs
            )
            return
        }

        val collectedNodes = ArrayList<RawNodeInfo>(64)
        for (root in roots) {
            traverseNodeTree(root, depth = 0, out = collectedNodes)
        }
        val readMs = (System.nanoTime() - readStartNs) / 1_000_000.0

        val parseStartNs = System.nanoTime()
        val parsed = UberOfferParser.parseFromNodes(collectedNodes)
        val parseMs = (System.nanoTime() - parseStartNs) / 1_000_000.0

        val errorMsg = if (collectedNodes.isEmpty()) {
            "Árvore vazia retornada ($strategy)"
        } else null

        AccessibilityTelemetryStore.recordAccessibilityEvent(
            packageName = pkg,
            eventTypeName = eventName,
            rootStrategy = strategy,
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

    override fun onDestroy() {
        AccessibilityTelemetryStore.setServiceConnected(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun applyServiceFlags(settings: WorkbenchSettings) {
        val info = serviceInfo ?: return
        var flags = AccessibilityServiceInfo.DEFAULT or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        if (settings.includeNotImportantViews) {
            flags = flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        if (settings.inspectAllWindows) {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        info.flags = flags
        info.packageNames = arrayOf(settings.targetPackage)
        serviceInfo = info
    }

    /**
     * Multi-source root resolution fixes "Evento sem raiz acessível" on overlay/bottom-sheet
     * offer cards in com.ubercab.driver where rootInActiveWindow is null or points to the map.
     */
    private fun resolveTargetRoots(
        event: AccessibilityEvent,
        targetPkg: String
    ): Pair<List<AccessibilityNodeInfo>, String> {
        val seenWindowIds = HashSet<Int>()
        val roots = ArrayList<AccessibilityNodeInfo>(3)
        val strategies = ArrayList<String>(3)

        // 1. Inspect all interactive windows (bottom sheets, overlays, trip radar cards)
        if (currentSettings.inspectAllWindows) {
            val allWindows: List<AccessibilityWindowInfo> = runCatching { windows }.getOrDefault(emptyList())
            for (win in allWindows) {
                val winRoot = runCatching { win.root }.getOrNull() ?: continue
                if (winRoot.packageName?.toString() == targetPkg) {
                    if (seenWindowIds.add(winRoot.windowId)) {
                        roots += winRoot
                    }
                }
            }
            if (roots.isNotEmpty()) {
                strategies += "windows(${roots.size})"
            }
        }

        // 2. Fallback to rootInActiveWindow
        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null && activeRoot.packageName?.toString() == targetPkg) {
            if (seenWindowIds.add(activeRoot.windowId)) {
                roots += activeRoot
                strategies += "rootInActiveWindow"
            }
        }

        // 3. Fallback to event.source & walk up to window root
        val eventSource = runCatching { event.source }.getOrNull()
        if (eventSource != null && eventSource.packageName?.toString() == targetPkg) {
            var top: AccessibilityNodeInfo = eventSource
            var hops = 0
            while (hops < 24) {
                val parent = runCatching { top.parent }.getOrNull() ?: break
                top = parent
                hops++
            }
            if (seenWindowIds.add(top.windowId) || roots.isEmpty()) {
                roots += top
                strategies += "event.source"
            }
        }

        val strategyLabel = if (strategies.isEmpty()) "Sem raiz" else strategies.joinToString("+")
        return roots to strategyLabel
    }

    private fun traverseNodeTree(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<RawNodeInfo>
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
            traverseNodeTree(child, depth + 1, out)
        }
    }

    companion object {
        private const val MAX_TREE_DEPTH = 26
        private const val MAX_NODES_PER_EVENT = 350
    }
}
