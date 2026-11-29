package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.screens.HiddenBackgroundMarketWebView
import com.example.ui.screens.RadarScreen
import com.example.ui.screens.ServerHistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TargetAlertsScreen
import com.example.ui.screens.openExternalUrl
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.GoldScalpTheme

class MainActivity : ComponentActivity() {

    private var requestedTabState = mutableStateOf<AppTab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedTabState.value = parseTabExtra(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val viewModel: MainViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val darkThemeEnabled = settings.darkThemeEnabled

            LaunchedEffect(darkThemeEnabled) {
                val barStyle = if (darkThemeEnabled) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            GoldScalpTheme(darkTheme = darkThemeEnabled) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    val requestedTab by requestedTabState
                    GoldScalpRootApp(
                        viewModel = viewModel,
                        requestedTab = requestedTab,
                        onRequestedTabConsumed = { requestedTabState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTabState.value = parseTabExtra(intent)
    }

    private fun parseTabExtra(intent: Intent?): AppTab? {
        return when (intent?.getStringExtra(EXTRA_OPEN_TAB)) {
            "RADAR" -> AppTab.RADAR
            "SERVER" -> AppTab.SERVER
            "SETTINGS" -> AppTab.SETTINGS
            else -> null
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
    }
}

private data class NavEntry(
    val tab: AppTab,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_ITEMS = listOf(
    NavEntry(AppTab.RADAR, Icons.Filled.Radar, Icons.Outlined.Radar, "nav_radar"),
    NavEntry(AppTab.SERVER, Icons.Filled.Dns, Icons.Outlined.Dns, "nav_server"),
    NavEntry(AppTab.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun GoldScalpRootApp(
    viewModel: MainViewModel = viewModel(),
    requestedTab: AppTab? = null,
    onRequestedTabConsumed: () -> Unit = {}
) {
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            viewModel.selectTab(requestedTab)
            onRequestedTabConsumed()
        }
    }
    val context = LocalContext.current
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val signals by viewModel.signals.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val approvedCount by viewModel.approvedCount.collectAsStateWithLifecycle()
    val vetoCount by viewModel.vetoCount.collectAsStateWithLifecycle()
    val candleCount by viewModel.candleCount.collectAsStateWithLifecycle()
    val flowCount by viewModel.flowCount.collectAsStateWithLifecycle()
    val priceHistory by viewModel.priceHistory.collectAsStateWithLifecycle()
    val telegramFeedback by viewModel.telegramFeedback.collectAsStateWithLifecycle()
    val isSendingVolatilityTelegram by viewModel.isSendingVolatilityTelegram.collectAsStateWithLifecycle()
    val volatilityTelegramFeedback by viewModel.volatilityTelegramFeedback.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val priceAlerts by viewModel.priceAlerts.collectAsStateWithLifecycle()
    val telegramSubscribers by viewModel.telegramSubscribers.collectAsStateWithLifecycle()
    val showTargetAlerts by viewModel.showTargetAlerts.collectAsStateWithLifecycle()
    val multiTimeframe by viewModel.multiTimeframe.collectAsStateWithLifecycle()
    val workManagerFeedback by viewModel.workManagerFeedback.collectAsStateWithLifecycle()
    val activeAlertCount = priceAlerts.count { it.enabled }
    val palette = BullionTheme.colors

    // Request POST_NOTIFICATIONS on Android 13+ so background server & signal alerts appear cleanly
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Back press closes active TargetAlerts sub-screen first, then returns secondary tabs to Radar home tab
    BackHandler(
        enabled = showTargetAlerts || currentTab != AppTab.RADAR
    ) {
        when {
            showTargetAlerts -> viewModel.closeTargetAlerts()
            else -> viewModel.selectTab(AppTab.RADAR)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        // Silent hidden background MEXC WebView while candles continue fetching from the same MEXC source
        HiddenBackgroundMarketWebView(symbol = settings.symbol)

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.bg,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = palette.surface) {
                        NAV_ITEMS.forEach { item ->
                            val selected = currentTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.tab.labelAr
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.tab.labelAr,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.gold,
                                    selectedTextColor = palette.gold,
                                    indicatorColor = palette.goldContainer,
                                    unselectedIconColor = palette.textSecondary,
                                    unselectedTextColor = palette.textSecondary
                                )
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
                    NavigationRail(containerColor = palette.surface) {
                        NAV_ITEMS.forEach { item ->
                            val selected = currentTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.tab.labelAr
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.tab.labelAr,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = palette.gold,
                                    selectedTextColor = palette.gold,
                                    indicatorColor = palette.goldContainer,
                                    unselectedIconColor = palette.textSecondary,
                                    unselectedTextColor = palette.textSecondary
                                )
                            )
                        }
                    }
                }

                if (showTargetAlerts) {
                    TargetAlertsScreen(
                        currentPrice = snapshot.price ?: priceHistory.firstOrNull()?.price,
                        settings = settings,
                        alerts = priceAlerts,
                        onBack = { viewModel.closeTargetAlerts() },
                        onAddAlert = { price, cond, note, oneShot ->
                            viewModel.addPriceAlert(price, cond, note, oneShot)
                        },
                        onToggleAlert = { id, enabled -> viewModel.togglePriceAlert(id, enabled) },
                        onDeleteAlert = { id -> viewModel.deletePriceAlert(id) },
                        onClearAlerts = { viewModel.clearPriceAlerts() },
                        onEnableTelegram = { viewModel.enableTelegramQuick() },
                        onOpenTelegramSettings = {
                            viewModel.closeTargetAlerts()
                            viewModel.selectTab(AppTab.SETTINGS)
                        },
                        onSaveVolatilityThreshold = { enabled, pct ->
                            viewModel.updateVolatilityAlertSettings(enabled, pct)
                        },
                        isSendingVolatilityTelegram = isSendingVolatilityTelegram,
                        volatilityTelegramFeedback = volatilityTelegramFeedback,
                        onSendVolatilityTelegramNow = { viewModel.sendVolatilityTelegramNow() },
                        modifier = Modifier.weight(1f)
                    )
                } else when (currentTab) {
                    AppTab.RADAR -> RadarScreen(
                        snapshot = snapshot,
                        recentSignals = signals,
                        priceHistory = priceHistory,
                        multiTimeframe = multiTimeframe,
                        darkThemeEnabled = settings.darkThemeEnabled,
                        activeAlertCount = activeAlertCount,
                        isScanning = isScanning,
                        onScanNow = { viewModel.scanNow() },
                        onTogglePause = { viewModel.togglePause() },
                        onOpenChart = { url -> openExternalUrl(context, url) },
                        onOpenTargetAlerts = { viewModel.openTargetAlerts() },
                        onToggleTheme = { viewModel.toggleDarkTheme() },
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.SERVER -> ServerHistoryScreen(
                        snapshot = snapshot,
                        settings = settings,
                        signals = signals,
                        logs = logs,
                        approvedCount = approvedCount,
                        vetoCount = vetoCount,
                        candleCount = candleCount,
                        flowCount = flowCount,
                        onStartServer = { viewModel.startServerService() },
                        onStopServer = { viewModel.stopServerService() },
                        onUpdateSettings = { viewModel.saveSettings(it) },
                        onOpenLocalDashboard = { url -> openExternalUrl(context, url) },
                        onRefreshPriceNow = { viewModel.refreshGoldPriceNow() },
                        onClearLogs = { viewModel.clearServerLogs() },
                        workManagerFeedback = workManagerFeedback,
                        onRunWorkManagerCheckNow = { viewModel.runBackgroundAlertCheckNow() },
                        modifier = Modifier.weight(1f)
                    )

                    AppTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        telegramFeedback = telegramFeedback,
                        activeAlertCount = activeAlertCount,
                        subscribers = telegramSubscribers,
                        onSaveSettings = { viewModel.saveSettings(it) },
                        onAutoSyncTelegram = { token -> viewModel.autoSyncTelegram(token) },
                        onTestTelegram = { viewModel.testTelegram() },
                        onOpenTargetAlerts = { viewModel.openTargetAlerts() },
                        onToggleDarkTheme = { enabled -> viewModel.setDarkTheme(enabled) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
