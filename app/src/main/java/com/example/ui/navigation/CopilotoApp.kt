package com.example.ui.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.BancadaScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.ReferenceScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TreeInspectorScreen
import com.example.ui.theme.CopilotoTheme
import com.example.ui.viewmodel.CopilotoViewModel
import kotlinx.coroutines.launch

const val ROUTE_BANCADA = "bancada"
const val ROUTE_REFERENCIA = "referencia"
const val ROUTE_ARVORE = "arvore"
const val ROUTE_LOGS = "logs"
const val ROUTE_AJUSTES = "ajustes"

private enum class WorkbenchDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    BANCADA(
        route = ROUTE_BANCADA,
        labelRes = R.string.nav_bancada,
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_bancada"
    ),
    ARVORE(
        route = ROUTE_ARVORE,
        labelRes = R.string.nav_arvore,
        selectedIcon = Icons.Filled.AccountTree,
        unselectedIcon = Icons.Outlined.AccountTree,
        testTag = "nav_arvore"
    ),
    LOGS(
        route = ROUTE_LOGS,
        labelRes = R.string.nav_logs,
        selectedIcon = Icons.Filled.Terminal,
        unselectedIcon = Icons.Outlined.Terminal,
        testTag = "nav_logs"
    ),
    AJUSTES(
        route = ROUTE_AJUSTES,
        labelRes = R.string.nav_ajustes,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_ajustes"
    )
}

@Composable
fun CopilotoApp(
    viewModel: CopilotoViewModel = viewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val authStatus by viewModel.systemStatus.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemStatus()
    }

    val openAccessibilitySettings = {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            scope.launch {
                snackbarHostState.showSnackbar("Não foi possível abrir Configurações de Acessibilidade.")
            }
        }
        Unit
    }

    val copyToClipboard = { label: String, text: String ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch {
            snackbarHostState.showSnackbar("$label copiado para a área de transferência.")
        }
        Unit
    }

    CopilotoTheme(themePreference = settings.themePreference) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            WorkbenchDestination.entries.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any {
                                    it.route == dest.route ||
                                        (dest == WorkbenchDestination.BANCADA && it.route == ROUTE_REFERENCIA)
                                } == true
                                val label = stringResource(dest.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail {
                            WorkbenchDestination.entries.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any {
                                    it.route == dest.route ||
                                        (dest == WorkbenchDestination.BANCADA && it.route == ROUTE_REFERENCIA)
                                } == true
                                val label = stringResource(dest.labelRes)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_BANCADA,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(ROUTE_BANCADA) {
                            BancadaScreen(
                                authStatus = authStatus,
                                telemetry = telemetry,
                                settings = settings,
                                onOpenAccessibilitySettings = openAccessibilitySettings,
                                onOpenReferenceScreen = {
                                    navController.navigate(ROUTE_REFERENCIA) {
                                        launchSingleTop = true
                                    }
                                },
                                onCopyFullReport = {
                                    copyToClipboard("Relatório Copiloto", viewModel.buildDiagnosticReport())
                                },
                                onResetDiagnostics = {
                                    viewModel.resetDiagnostics()
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Contadores da bancada reiniciados.")
                                    }
                                }
                            )
                        }

                        composable(ROUTE_REFERENCIA) {
                            ReferenceScreen(
                                authStatus = authStatus,
                                referenceTest = telemetry.referenceTest,
                                onSetReferenceActive = viewModel::setReferenceScreenActive,
                                onResetReferenceTest = viewModel::resetReferenceTest,
                                onOpenAccessibilitySettings = openAccessibilitySettings,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(ROUTE_ARVORE) {
                            TreeInspectorScreen(
                                lastEvent = telemetry.lastEvent,
                                lastOcrCapture = telemetry.lastOcrCapture,
                                onTestOfflineParser = { raw ->
                                    viewModel.testOfflineParser(raw)
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Parser executado na amostra manual.")
                                    }
                                }
                            )
                        }

                        composable(ROUTE_LOGS) {
                            LogsScreen(
                                logs = telemetry.logs,
                                onCopyLogs = {
                                    val text = telemetry.logs.joinToString("\n\n") {
                                        "${it.timeFormatted} [${it.tag}]\n${it.message}"
                                    }
                                    copyToClipboard("Logs Técnicos", text)
                                },
                                onClearLogs = viewModel::clearLogs
                            )
                        }

                        composable(ROUTE_AJUSTES) {
                            SettingsScreen(
                                settings = settings,
                                onSetIncludeNotImportantViews = viewModel::setIncludeNotImportantViews,
                                onSetInspectAllWindows = viewModel::setInspectAllWindows,
                                onSetPreserveLastValidOffer = viewModel::setPreserveLastValidOffer,
                                onSetThrottleUiMs = viewModel::setThrottleUiMs,
                                onSetThemePreference = viewModel::setThemePreference,
                                onOpenAccessibilitySettings = openAccessibilitySettings
                            )
                        }
                    }
                }
            }
        }
    }
}
