package com.datapulse.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.TrafficStats
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.datapulse.app.router.DailyUsagePoint
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.MacVendorLookup
import com.datapulse.app.router.PingStats
import com.datapulse.app.router.Device
import com.datapulse.app.router.DeviceKind
import com.datapulse.app.router.DisconnectEvent
import com.datapulse.app.router.PeakToday
import com.datapulse.app.router.QuotaStats
import com.datapulse.app.router.RouterProfile
import com.datapulse.app.update.AppUpdater
import com.datapulse.app.update.UpdateInfo
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.UsagePair
import com.datapulse.app.router.ParentalInfo
import com.datapulse.app.router.SecurityInfo
import com.datapulse.app.router.ForwardingInfo
import com.datapulse.app.router.ForwardingRule
import com.datapulse.app.router.RoutingInfo
import com.datapulse.app.router.StaticRoute
import com.datapulse.app.router.ServicesInfo
import com.datapulse.app.router.ShareInfo
import com.datapulse.app.router.UsbShareUser
import com.datapulse.app.router.VpnInfo
import com.datapulse.app.router.SystemInfo
import com.datapulse.app.router.RouterLogsInfo
import com.datapulse.app.router.RouterPingResult
import com.datapulse.app.router.RouterTraceResult
import com.datapulse.app.router.NeighborAp
import com.datapulse.app.router.WanDslInfo
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.router.classifyDevice
import com.datapulse.app.ui.copyText
import com.datapulse.app.ui.formatBytes
import com.datapulse.app.ui.parseSnrDb
import com.datapulse.app.ui.theme.DangerRed
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.DataPulseTheme
import com.datapulse.app.ui.theme.DownloadSky
import com.datapulse.app.ui.theme.MobileTeal
import com.datapulse.app.ui.theme.UploadViolet
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue
import com.datapulse.app.ui.theme.ltrNum
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : FragmentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val lang = newBase.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getString("app_lang", "system") ?: "system"
        if (lang == "ar" || lang == "en") {
            val locale = Locale(lang)
            Locale.setDefault(locale)
            val cfg = Configuration(newBase.resources.configuration)
            cfg.setLocale(locale)
            cfg.setLayoutDirection(locale)
            super.attachBaseContext(newBase.createConfigurationContext(cfg))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prefer highest refresh rate matching the current physical resolution.
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val current = display?.mode
            val best = display?.supportedModes
                ?.filter {
                    current == null || (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight)
                }
                ?.maxByOrNull { it.refreshRate }
            if (best != null) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = best.modeId
                    preferredRefreshRate = best.refreshRate
                }
            }
        }
        val vm = ViewModelProvider(this)[MainViewModel::class.java]
        enableEdgeToEdge()
        setContent {
            DataPulseApp(
                vm = vm,
                onThemeChanged = { dark ->
                    val style = if (dark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                },
                onRecreateForLanguage = { recreate() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataPulseApp(
    vm: MainViewModel,
    onThemeChanged: (Boolean) -> Unit,
    onRecreateForLanguage: () -> Unit,
) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val systemDark = isSystemInDarkTheme()
    val dark = when (state.themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    DisposableEffect(dark) {
        onThemeChanged(dark)
        onDispose { }
    }

    var tab by remember { mutableStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showQuotaDialog by remember { mutableStateOf(false) }
    var showHomeRebootConfirm by remember { mutableStateOf(false) }

    val homeListState = rememberLazyListState()
    val devicesListState = rememberLazyListState()
    val usageListState = rememberLazyListState()

    val notifPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    var unlocked by remember { mutableStateOf(false) }
    val lockTitle = stringResource(R.string.app_lock_label)
    LaunchedEffect(state.initialized, state.appLockEnabled) {
        if (state.initialized && state.appLockEnabled && !unlocked) {
            val activity = context as? FragmentActivity
            val bm = BiometricManager.from(context)
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            if (activity != null && bm.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(context),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            unlocked = true
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(lockTitle)
                    .setAllowedAuthenticators(authenticators)
                    .build()
                runCatching { prompt.authenticate(info) }.onFailure { unlocked = true }
            } else {
                unlocked = true
            }
        }
    }

    val currentAppVer = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.4.0" }.getOrDefault("0.4.0")
    }
    LaunchedEffect(Unit) { vm.checkForUpdates(currentAppVer) }
    LaunchedEffect(tab) { vm.setActiveTab(tab) }
    val anyScrolling = homeListState.isScrollInProgress ||
        devicesListState.isScrollInProgress ||
        usageListState.isScrollInProgress
    LaunchedEffect(anyScrolling) { vm.setScrolling(anyScrolling) }

    val dnsOkMsg = stringResource(R.string.dns_ok)
    LaunchedEffect(state.dnsMsg) {
        val msg = state.dnsMsg ?: return@LaunchedEffect
        val text = if (msg == "OK") dnsOkMsg else context.getString(R.string.dns_failed, msg)
        snackbarHostState.showSnackbar(text, duration = SnackbarDuration.Short)
        vm.clearDnsMsg()
    }
    val blockOkMsg = stringResource(R.string.block_ok)
    LaunchedEffect(state.blockMsg) {
        val msg = state.blockMsg ?: return@LaunchedEffect
        val text = if (msg == "OK") blockOkMsg else context.getString(R.string.block_failed, msg)
        snackbarHostState.showSnackbar(text, duration = SnackbarDuration.Short)
        vm.clearBlockMsg()
    }

    val undoLabel = stringResource(R.string.undo)
    val nameClearedMsg = stringResource(R.string.name_cleared)
    val bannerDismissedMsg = stringResource(R.string.banner_dismissed)

    // Lifecycle-aware adaptive polling with exponential backoff.
    val hasDashboard = state.dashboard != null
    LaunchedEffect(hasDashboard, tab, lifecycleOwner) {
        if (!hasDashboard) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(vm.nextPollDelayMs(tab))
                vm.connectSaved(userInitiated = false)
            }
        }
    }

    // Lifecycle-aware 1s TrafficStats fallback: active ONLY on Home (0) and Usage (3).
    val liveTabVisible = hasDashboard && (tab == 0 || tab == 3)
    LaunchedEffect(liveTabVisible, lifecycleOwner) {
        if (!liveTabVisible) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var prx = TrafficStats.getTotalRxBytes()
            var ptx = TrafficStats.getTotalTxBytes()
            var pt = System.currentTimeMillis()
            while (true) {
                delay(1000)
                val next = vm.samplePhoneTrafficTick(prx, ptx, pt)
                prx = next.first
                ptx = next.second
                pt = next.third
            }
        }
    }

    DataPulseTheme(darkTheme = dark, dynamicColor = state.dynamicColor) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            Column(
                Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                // Header with compact status dot & Settings gear
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.dashboard != null && showSettings) {
                            IconButton(
                                onClick = { showSettings = false },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = stringResource(R.string.back),
                                )
                            }
                        }
                        Text(
                            stringResource(
                                when {
                                    state.dashboard == null -> R.string.app_name
                                    showSettings -> R.string.tab_settings
                                    tab == 0 -> R.string.tab_home
                                    tab == 1 -> R.string.tab_devices
                                    tab == 2 -> R.string.tab_network
                                    else -> R.string.tab_usage
                                }
                            ),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        if (state.dashboard != null && !showSettings) {
                            Box(
                                Modifier.size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (state.pollFailed || state.devicesStale) WarningAmber else DataGreen)
                            )
                        }
                    }
                    if (state.dashboard != null && !showSettings) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { vm.connectSaved(userInitiated = true) },
                                enabled = !state.manualRefreshing,
                                modifier = Modifier.size(44.dp)
                            ) {
                                if (state.manualRefreshing) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = WifiBlue)
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_refresh),
                                        contentDescription = stringResource(R.string.refresh)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showSettings = true
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_settings),
                                    contentDescription = stringResource(R.string.tab_settings)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                Spacer(Modifier.height(12.dp))

                // Main Content with smooth 140ms AnimatedContent transitions
                Box(Modifier.weight(1f)) {
                    val d = state.dashboard
                    when {
                        d == null && state.manualRefreshing && state.error == null -> {
                            ConnectingSkeleton()
                        }
                        d == null -> {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                LoginCard(
                                    initialIp = state.savedIp,
                                    initialUser = state.savedUser,
                                    loading = state.manualRefreshing,
                                    error = state.error,
                                    onDetectGateway = { vm.detectGatewayIp() },
                                    onConnect = { ip, u, p ->
                                        vm.connect(ip, u, p, save = true, userInitiated = true)
                                    }
                                )
                            }
                        }
                        else -> {
                            AnimatedContent(
                                targetState = if (showSettings) -1 else tab,
                                transitionSpec = {
                                    fadeIn(tween(140)) togetherWith fadeOut(tween(110))
                                },
                                label = "tab_transition",
                            ) { currentTab ->
                                when {
                                    currentTab == -1 -> {
                                        val appVersion = remember(context) {
                                            runCatching {
                                                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.4"
                                            }.getOrDefault("0.4")
                                        }
                                        val cacheClearedMsg = stringResource(R.string.cache_cleared)
                                        SettingsTab(
                                            themeMode = state.themeMode,
                                            dynamicColor = state.dynamicColor,
                                            language = state.language,
                                            bgMonitorEnabled = state.bgMonitorEnabled,
                                            appLockEnabled = state.appLockEnabled,
                                            profiles = state.profiles,
                                            savedIp = state.savedIp,
                                            rebootBusy = state.rebootBusy,
                                            rebootMsg = state.rebootMsg,
                                            backupBusy = state.backupBusy,
                                            backupMsg = state.backupMsg,
                                            disconnects = state.disconnects,
                                            routerModel = d.model,
                                            appVersion = appVersion,
                                            onCycleTheme = { vm.cycleTheme() },
                                            onToggleDynamic = { vm.setDynamicColor(it) },
                                            onToggleBgMonitor = { vm.setBgMonitor(it) },
                                            onToggleAppLock = { vm.setAppLock(it) },
                                            onSaveProfile = { vm.saveCurrentProfile(it) },
                                            onSwitchProfile = { vm.switchProfile(it); showSettings = false; tab = 0 },
                                            updateInfo = state.updateInfo,
                                            updateProgress = state.updateProgress,
                                            updateFile = state.updateFile,
                                            updateUpToDate = state.updateUpToDate,
                                            onCheckUpdate = { vm.checkForUpdates(appVersion) },
                                            onDownloadUpdate = { vm.downloadAndInstallUpdate(it) },
                                            onInstallUpdate = { AppUpdater.installApk(context, it) },
                                            onDeleteProfile = { vm.deleteProfile(it) },
                                            onClearCache = {
                                                vm.clearRouterCache()
                                                scope.launch { snackbarHostState.showSnackbar(cacheClearedMsg) }
                                            },
                                            wanDsl = d.wanDsl,
                                            dslBusy = state.dslBusy,
                                            dslMsg = state.dslMsg,
                                            onApplyDslProfile = { vm.applyDslProfile(it) },
                                            onApplyDslMode = { vm.applyDslMode(it) },
                                            parental = d.parental,
                                            parentalBusy = state.parentalBusy,
                                            parentalMsg = state.parentalMsg,
                                            onAddUrlFilter = { vm.addUrlFilter(it) },
                                            onEnableAllUrlFilters = { vm.enableAllUrlFilters() },
                                            security = d.security,
                                            securityBusy = state.securityBusy,
                                            securityMsg = state.securityMsg,
                                            onApplyFirewallLevel = { vm.applyFirewallLevel(it) },
                                            onEnableFloodProtection = { vm.enableFloodProtection(it) },
                                            onDisableDmz = { vm.disableDmz() },
                                            forwarding = d.forwarding,
                                            systemInfo = d.systemInfo,
                                            logs = d.logs,
                                            logsExportMsg = state.logsExportMsg,
                                            onExportLogs = { vm.exportRedactedLogs(it) },
                                            forwardingBusy = state.forwardingBusy,
                                            forwardingMsg = state.forwardingMsg,
                                            onDisableForwardingRule = { kind, id -> vm.disableForwardingRule(kind, id) },
                                            onDisableAlg = { vm.disableAlg(it) },
                                            routing = d.routing,
                                            routingBusy = state.routingBusy,
                                            routingMsg = state.routingMsg,
                                            onDeleteStaticRoute = { vm.deleteStaticRoute(it) },
                                            onDisableRip = { vm.disableRip(it) },
                                            services = d.services,
                                            servicesBusy = state.servicesBusy,
                                            servicesMsg = state.servicesMsg,
                                            onDisableDdns = { vm.disableDdns() },
                                            onEnableSntp = { vm.enableSntp() },
                                            onSetSntpCairo = { vm.setSntpCairo() },
                                            onDisableMulticastProxy = { vm.disableMulticastProxy(it) },
                                            share = d.share,
                                            shareBusy = state.shareBusy,
                                            shareMsg = state.shareMsg,
                                            onDisableFtpShare = { vm.disableFtpShare() },
                                            onDisableUsbAccount = { vm.disableUsbAccount(it) },
                                            onDisableDlna = { vm.disableDlna() },
                                            vpn = d.vpn,
                                            vpnBusy = state.vpnBusy,
                                            vpnMsg = state.vpnMsg,
                                            onDisableIpTunnel = { vm.disableIpTunnel() },
                                            onDisableL2tp = { vm.disableL2tp() },
                                            onDisconnectL2tp = { vm.disconnectL2tp() },
                                            diagBusy = state.diagBusy,
                                            diagPing = state.diagPing,
                                            diagTrace = state.diagTrace,
                                            neighborAps = state.neighborAps,
                                            diagMsg = state.diagMsg,
                                            onRouterPing = { vm.runRouterPing(it) },
                                            onRouterTraceroute = { vm.runRouterTraceroute(it) },
                                            onLoadNeighborAps = { vm.loadNeighborAps() },
                                            currentWifi = state.dashboard?.wifi,
                                            onApplyWifiChannel = { ch ->
                                                state.dashboard?.wifi?.let { w -> vm.applyWifi(w.copy(channel = ch.toString()), "") }
                                            },
                                            onReboot = { vm.rebootRouter() },
                                            onBackup = { vm.downloadConfigBackup(it) },
                                            adminPwdBusy = state.adminPwdBusy,
                                            adminPwdMsg = state.adminPwdMsg,
                                            onChangeAdminPassword = { cur, new, conf ->
                                                vm.changeAdminPassword(cur, new, conf)
                                            },
                                            onCycleLanguage = {
                                                vm.cycleLanguage()
                                                onRecreateForLanguage()
                                            },
                                            onAbout = { showAbout = true },
                                            onLogout = { vm.logout(); showSettings = false; tab = 0 }
                                        )
                                    }
                                    currentTab == 2 && d.wifi != null -> {
                                        WifiSettingsScreen(
                                            initial = d.wifi,
                                            busy = state.wifiBusy,
                                            message = state.wifiMsg,
                                            channelAdvice = state.channelAdvice,
                                            onBack = { tab = 0; vm.clearWifiMessage() },
                                            onApply = { want, newPass -> vm.applyWifi(want, newPass) },
                                            topContent = {
                                                PingCard(state.pingStats, state.pingBusy) { vm.runPingTest() }
                                                GuestReminderCard(
                                                    endMs = state.guestTimerEndMs,
                                                    onSetHours = { vm.setGuestReminder(it) },
                                                    onCancel = { vm.cancelGuestReminder() },
                                                )
                                                SpeedTestCard(
                                                    mbps = state.speedTestMbps,
                                                    busy = state.speedTestBusy,
                                                    failed = state.speedTestError,
                                                    onRun = { vm.runSpeedTest() },
                                                )
                                                QuickDnsCard(onPick = { p, s -> vm.applyDns(p, s) })
                                            }
                                        )
                                    }
                                    currentTab == 2 -> {
                                        Column(
                                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                            verticalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            PingCard(state.pingStats, state.pingBusy) { vm.runPingTest() }
                                            Text(
                                                stringResource(R.string.wifi_unknown),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                    else -> {
                                        val activeListState = when (currentTab) {
                                            1 -> devicesListState
                                            3 -> usageListState
                                            else -> homeListState
                                        }
                                        PullToRefreshBox(
                                            isRefreshing = state.manualRefreshing,
                                            onRefresh = { vm.connectSaved(userInitiated = true) },
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            DashboardView(
                                                d = d,
                                                vm = vm,
                                                listState = activeListState,
                                                customNames = state.customNames,
                                                lastSeen = state.lastSeen,
                                                homeUsage = state.homeUsage,
                                                phoneUsage = state.phoneUsage,
                                                quotaStats = state.quotaStats,
                                                dailyUsage = state.dailyUsage,
                                                peakToday = state.peakToday,
                                                onRebootRequest = { showHomeRebootConfirm = true },
                                                deviceTags = state.deviceTags,
                                                onSetTag = { mac, tag -> vm.setDeviceTag(mac, tag) },
                                                updateInfo = state.updateInfo,
                                                updateProgress = state.updateProgress,
                                                updateFile = state.updateFile,
                                                onDownloadUpdate = { vm.downloadAndInstallUpdate(it) },
                                                onInstallUpdate = { AppUpdater.installApk(context, it) },
                                                onBlockDevice = { mac, block -> vm.setDeviceBlocked(mac, block) },
                                                pingStats = state.pingStats,
                                                pingBusy = state.pingBusy,
                                                onRunPing = { vm.runPingTest() },
                                                speedFlow = vm.speedFlow,
                                                newDevices = state.newDevices,
                                                tab = currentTab,
                                                onNavigateTab = { target ->
                                                    if (tab != target) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        tab = target
                                                    }
                                                },
                                                onDismissNew = {
                                                    vm.dismissNewDevices()
                                                    scope.launch {
                                                        val res = snackbarHostState.showSnackbar(
                                                            message = bannerDismissedMsg,
                                                            actionLabel = undoLabel,
                                                            duration = SnackbarDuration.Short,
                                                        )
                                                        if (res == SnackbarResult.ActionPerformed) vm.restoreNewDevices()
                                                    }
                                                },
                                                onGrantUsage = {
                                                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                                },
                                                onEditQuota = { showQuotaDialog = true },
                                                onRename = { mac, name ->
                                                    val prev = vm.renameDevice(mac, name)
                                                    if (name.isBlank() && !prev.isNullOrBlank()) {
                                                        scope.launch {
                                                            val res = snackbarHostState.showSnackbar(
                                                                message = nameClearedMsg,
                                                                actionLabel = undoLabel,
                                                                duration = SnackbarDuration.Short,
                                                            )
                                                            if (res == SnackbarResult.ActionPerformed) {
                                                                vm.renameDevice(mac, prev)
                                                            }
                                                        }
                                                    }
                                                },
                                                onEnableAlerts = {
                                                    if (Build.VERSION.SDK_INT >= 33) {
                                                        notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                    }
                                                },
                                                onRefresh = { vm.connectSaved(userInitiated = true) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.dashboard != null && !showSettings) {
                    BottomBar(tab) { next ->
                        if (tab != next) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            tab = next
                        }
                    }
                }
            }
        }
        if (showHomeRebootConfirm) {
            AlertDialog(
                onDismissRequest = { showHomeRebootConfirm = false },
                title = { Text(stringResource(R.string.reboot_router)) },
                text = { Text(stringResource(R.string.reboot_confirm)) },
                confirmButton = {
                    TextButton(onClick = { showHomeRebootConfirm = false; vm.rebootRouter() }) {
                        Text(stringResource(R.string.reboot_router), color = WarningAmber)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showHomeRebootConfirm = false }) { Text(stringResource(R.string.cancel)) }
                }
            )
        }
        if (showAbout) AboutDialog { showAbout = false }
        if (showQuotaDialog) {
            QuotaDialog(
                currentQuotaGb = state.quotaGb,
                currentResetDay = state.quotaResetDay,
                currentOffsetGb = state.quotaOffsetGb,
                onDismiss = { showQuotaDialog = false },
                onSave = { qGb, rDay, offGb ->
                    vm.saveQuota(qGb, rDay, offGb)
                    showQuotaDialog = false
                }
            )
        }
    }
}

@Composable
private fun ConnectingSkeleton() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeleton_alpha",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            stringResource(R.string.loading_router),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(22.dp)).background(base))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(16.dp)).background(base))
            Box(Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(16.dp)).background(base))
        }
        Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(22.dp)).background(base))
    }
}

@Composable
private fun HelpTipButton(titleRes: Int, bodyRes: Int) {
    var open by remember { mutableStateOf(false) }
    IconButton(
        onClick = { open = true },
        modifier = Modifier.size(28.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .border(1.2.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "?",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(titleRes)) },
            text = { Text(stringResource(bodyRes)) },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(R.string.help_close)) }
            },
        )
    }
}

@Composable
private fun SettingsTitleWithHelp(
    titleRes: Int,
    helpBodyRes: Int,
    isMedium: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(titleRes),
            style = if (isMedium) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            color = tint,
            modifier = Modifier.weight(1f),
        )
        HelpTipButton(titleRes, helpBodyRes)
    }
}

@Composable
private fun SettingsGroupHeader(titleRes: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(titleRes).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = WifiBlue,
            fontWeight = FontWeight.SemiBold,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTab(
    themeMode: String,
    dynamicColor: Boolean,
    language: String,
    bgMonitorEnabled: Boolean,
    appLockEnabled: Boolean,
    profiles: List<RouterProfile>,
    savedIp: String,
    rebootBusy: Boolean,
    rebootMsg: String?,
    backupBusy: Boolean,
    backupMsg: String?,
    disconnects: List<DisconnectEvent>,
    routerModel: String?,
    appVersion: String,
    onCycleTheme: () -> Unit,
    onToggleDynamic: (Boolean) -> Unit,
    onToggleBgMonitor: (Boolean) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onSaveProfile: (String) -> Unit,
    onSwitchProfile: (RouterProfile) -> Unit,
    updateInfo: UpdateInfo?,
    updateProgress: Int?,
    updateFile: java.io.File?,
    updateUpToDate: Boolean,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (UpdateInfo) -> Unit,
    onInstallUpdate: (java.io.File) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onClearCache: () -> Unit,
    wanDsl: WanDslInfo?,
    dslBusy: Boolean,
    dslMsg: String?,
    onApplyDslProfile: (String) -> Unit,
    onApplyDslMode: (String) -> Unit,
    parental: ParentalInfo?,
    parentalBusy: Boolean,
    parentalMsg: String?,
    onAddUrlFilter: (String) -> Unit,
    onEnableAllUrlFilters: () -> Unit,
    security: SecurityInfo?,
    securityBusy: Boolean,
    securityMsg: String?,
    onApplyFirewallLevel: (String) -> Unit,
    onEnableFloodProtection: (String) -> Unit,
    onDisableDmz: () -> Unit,
    forwarding: ForwardingInfo?,
    systemInfo: SystemInfo?,
    logs: RouterLogsInfo?,
    logsExportMsg: String?,
    onExportLogs: (android.net.Uri) -> Unit,
    forwardingBusy: Boolean,
    forwardingMsg: String?,
    onDisableForwardingRule: (String, String) -> Unit,
    onDisableAlg: (String) -> Unit,
    routing: RoutingInfo?,
    routingBusy: Boolean,
    routingMsg: String?,
    onDeleteStaticRoute: (String) -> Unit,
    onDisableRip: (String) -> Unit,
    services: ServicesInfo?,
    servicesBusy: Boolean,
    servicesMsg: String?,
    onDisableDdns: () -> Unit,
    onEnableSntp: () -> Unit,
    onSetSntpCairo: () -> Unit,
    onDisableMulticastProxy: (String) -> Unit,
    share: ShareInfo?,
    shareBusy: Boolean,
    shareMsg: String?,
    onDisableFtpShare: () -> Unit,
    onDisableUsbAccount: (String) -> Unit,
    onDisableDlna: () -> Unit,
    vpn: VpnInfo?,
    vpnBusy: Boolean,
    vpnMsg: String?,
    onDisableIpTunnel: () -> Unit,
    onDisableL2tp: () -> Unit,
    onDisconnectL2tp: () -> Unit,
    diagBusy: Boolean,
    diagPing: RouterPingResult?,
    diagTrace: RouterTraceResult?,
    neighborAps: List<NeighborAp>?,
    diagMsg: String?,
    onRouterPing: (String) -> Unit,
    onRouterTraceroute: (String) -> Unit,
    onLoadNeighborAps: () -> Unit,
    currentWifi: WifiSettings? = null,
    onApplyWifiChannel: (Int) -> Unit = {},
    onReboot: () -> Unit,
    onBackup: (android.net.Uri) -> Unit,
    adminPwdBusy: Boolean,
    adminPwdMsg: String?,
    onChangeAdminPassword: (String, String, String) -> Unit,
    onCycleLanguage: () -> Unit,
    onAbout: () -> Unit,
    onLogout: () -> Unit,
) {
    var forgetConfirm by remember { mutableStateOf(false) }
    var rebootConfirm by remember { mutableStateOf(false) }
    var backupConfirm by remember { mutableStateOf(false) }
    var adminPwdConfirm by remember { mutableStateOf(false) }
    var adminCurPwd by remember { mutableStateOf("") }
    var adminNewPwd by remember { mutableStateOf("") }
    var adminConfPwd by remember { mutableStateOf("") }
    LaunchedEffect(adminPwdMsg) {
        if (adminPwdMsg == "OK") {
            adminCurPwd = ""
            adminNewPwd = ""
            adminConfPwd = ""
        }
    }
    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) onBackup(uri) }
    val logsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) onExportLogs(uri) }
    val themeLabel = when (themeMode) {
        "dark" -> stringResource(R.string.theme_dark)
        "light" -> stringResource(R.string.theme_light)
        else -> stringResource(R.string.theme_system)
    }
    val langLabel = when (language) {
        "ar" -> stringResource(R.string.lang_ar)
        "en" -> stringResource(R.string.lang_en)
        else -> stringResource(R.string.lang_system)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SettingsTitleWithHelp(R.string.preferences, R.string.help_prefs, isMedium = true)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(6.dp)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.theme_label)) },
                    trailingContent = { Text("$themeLabel  ›", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.clickable { onCycleTheme() }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.dynamic_color)) },
                        trailingContent = {
                            Switch(checked = dynamicColor, onCheckedChange = onToggleDynamic)
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.language_label)) },
                    trailingContent = { Text("$langLabel  ›", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.clickable { onCycleLanguage() }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.bg_monitor_label)) },
                    supportingContent = { Text(stringResource(R.string.bg_monitor_hint)) },
                    trailingContent = {
                        Switch(checked = bgMonitorEnabled, onCheckedChange = onToggleBgMonitor)
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.app_lock_label)) },
                    supportingContent = { Text(stringResource(R.string.app_lock_hint)) },
                    trailingContent = {
                        Switch(checked = appLockEnabled, onCheckedChange = onToggleAppLock)
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about)) },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.clickable { onAbout() }
                )
            }
        }
        if (systemInfo != null && systemInfo.model.isNotBlank()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsTitleWithHelp(R.string.system_info_title, R.string.help_sysinfo)
                    Text(
                        stringResource(
                            R.string.system_info_summary,
                            systemInfo.model, systemInfo.hardwareVersion,
                            systemInfo.softwareVersion,
                            if (systemInfo.uptimeSec >= 0) systemInfo.uptimeSec / 86400 else 0,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (systemInfo.wlanBand.isNotBlank()) {
                        Text(
                            stringResource(
                                R.string.system_info_wlan,
                                systemInfo.wlanBand, systemInfo.wlanStandard,
                                systemInfo.wlanChannel, systemInfo.wlanPower,
                                systemInfo.wlanBeaconType, systemInfo.wlanEncryption,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (systemInfo.dslModulation.isNotBlank()) {
                        Text(
                            stringResource(
                                R.string.system_info_dsl,
                                systemInfo.dslModulation, systemInfo.dslDataPath,
                                systemInfo.dslDownPower, systemInfo.dslUpPower,
                                systemInfo.dslInpDown, systemInfo.dslInpUp,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (systemInfo.umtsHasDatacard)
                            stringResource(R.string.system_info_umts_on, systemInfo.umtsSystemMode, systemInfo.umtsSignalQuality)
                        else stringResource(R.string.system_info_umts_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            var diagHost by remember { mutableStateOf("1.1.1.1") }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsTitleWithHelp(R.string.diag_title, R.string.help_diag)
                Text(
                    stringResource(R.string.diag_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = diagHost,
                    onValueChange = { diagHost = it.trim() },
                    label = { Text(stringResource(R.string.diag_host)) },
                    singleLine = true,
                    enabled = !diagBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onRouterPing(diagHost) },
                            enabled = !diagBusy && diagHost.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.diag_ping), maxLines = 1)
                        }
                        Button(
                            onClick = { onRouterTraceroute(diagHost) },
                            enabled = !diagBusy && diagHost.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.diag_trace), maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = onLoadNeighborAps,
                        enabled = !diagBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.diag_neighbors), maxLines = 1)
                    }
                }
                if (diagBusy) Text(
                    stringResource(R.string.diag_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                diagPing?.let { r ->
                    Text(
                        stringResource(
                            R.string.diag_ping_result, r.host, r.state,
                            r.success, r.failure, r.minMs, r.avgMs, r.maxMs,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                diagTrace?.let { r ->
                    Text(
                        stringResource(R.string.diag_trace_result, r.host, r.state, r.responseMs, r.hops.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    r.hops.forEach { h ->
                        Text(
                            "${h.id} · ${h.address.ifBlank { h.host }} · ${h.rtTimes}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                neighborAps?.let { aps ->
                    Text(
                        if (aps.isEmpty()) stringResource(R.string.diag_neighbors_empty)
                        else stringResource(R.string.diag_neighbors_count, aps.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    NeighborChannelChart(
                        aps = aps,
                        wifi = currentWifi,
                        onApplyChannel = onApplyWifiChannel,
                    )
                    aps.take(20).forEach { ap ->
                        Text(
                            stringResource(R.string.diag_neighbor_row, ap.ssid.ifBlank { "—" }, ap.channel, ap.rssi),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                diagMsg?.let { msg ->
                    Text(
                        stringResource(R.string.diag_failed, msg),
                        style = MaterialTheme.typography.bodySmall,
                        color = WarningAmber,
                    )
                }
            }
        }
        if (logs != null && logs.entries.isNotEmpty()) {
            val logEntries = logs.entries
            val logContext = LocalContext.current
            val logStore = remember(logContext) { com.datapulse.app.router.RouterLogStore(logContext) }
            val diagStore = remember(logContext) { com.datapulse.app.router.RouterDiagnosticsStore(logContext) }
            var mergedLogs by remember(logEntries) { mutableStateOf(logEntries) }
            LaunchedEffect(logEntries) {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    logStore.merge(logEntries)
                }
                mergedLogs = res
            }
            val discTimes = remember(logEntries) { diagStore.disconnects().map { it.timestampMs } }
            val digest = remember(mergedLogs, discTimes) {
                com.datapulse.app.router.RouterLogStore.buildDigest(mergedLogs, discTimes)
            }
            var logCat by remember { mutableStateOf("INSIGHTS") }
            var logQuery by remember { mutableStateOf("") }
            var logsExpanded by remember { mutableStateOf(false) }
            val shownLogs = remember(mergedLogs, logCat, logQuery) {
                val byCat = if (logCat == "ALL" || logCat == "INSIGHTS") mergedLogs
                else mergedLogs.filter { com.datapulse.app.router.RouterLogStore.classify(it).name == logCat }
                val q = logQuery.trim()
                if (q.isEmpty()) byCat
                else byCat.filter {
                    it.content.contains(q, ignoreCase = true) ||
                        it.type.contains(q, ignoreCase = true) ||
                        it.date.contains(q, ignoreCase = true)
                }
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsTitleWithHelp(R.string.logs_title, R.string.help_logs)
                        Text(
                            "${digest.totalStored}/2000 · ${stringResource(R.string.logs_days_covered, digest.daysCovered)}",
                            style = MaterialTheme.typography.labelSmall.ltrNum(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Clean 2x3 KPI metric tiles
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = DataGreen.copy(alpha = 0.12f),
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(stringResource(R.string.logs_cat_devices), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("+${digest.deviceJoins} / -${digest.deviceDrops}", style = MaterialTheme.typography.titleSmall.ltrNum(), color = DataGreen, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = (if (digest.security.isSpike) MaterialTheme.colorScheme.error else WarningAmber).copy(alpha = 0.12f),
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(stringResource(R.string.logs_cat_security), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${digest.securityDrops}", style = MaterialTheme.typography.titleSmall.ltrNum(), color = if (digest.security.isSpike) MaterialTheme.colorScheme.error else WarningAmber, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = (if (digest.configChanges > 0) MaterialTheme.colorScheme.error else WifiBlue).copy(alpha = 0.12f),
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(stringResource(R.string.logs_cat_changes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${digest.configChanges}", style = MaterialTheme.typography.titleSmall.ltrNum(), color = if (digest.configChanges > 0) MaterialTheme.colorScheme.error else WifiBlue, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // View / category switcher
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            "INSIGHTS" to R.string.logs_tab_insights,
                            "ALL" to R.string.logs_cat_all,
                            "DEVICES" to R.string.logs_cat_devices,
                            "SECURITY" to R.string.logs_cat_security,
                            "CHANGES" to R.string.logs_cat_changes,
                            "ADMIN" to R.string.logs_cat_admin,
                            "CWMP" to R.string.logs_cat_cwmp,
                        ).forEach { (key, resId) ->
                            FilterChip(
                                selected = logCat == key,
                                onClick = { logCat = key },
                                label = { Text(stringResource(resId)) },
                            )
                        }
                    }

                    if (logCat == "INSIGHTS") {
                        // 24-hour Wi-Fi activity mini bar chart
                        val maxHr = (digest.hourlyActivity.maxOrNull() ?: 1).coerceAtLeast(1)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(stringResource(R.string.logs_activity_24h), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    digest.peakHour?.let {
                                        Text(stringResource(R.string.logs_peak_hour, it), style = MaterialTheme.typography.labelSmall.ltrNum(), color = WifiBlue)
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().height(34.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    digest.hourlyActivity.forEachIndexed { hr, count ->
                                        val frac = (count.toFloat() / maxHr.toFloat()).coerceIn(if (count > 0) 0.15f else 0.06f, 1f)
                                        val isPeak = digest.peakHour == String.format("%02d:00", hr)
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight(frac)
                                                .background(
                                                    color = when {
                                                        isPeak -> WifiBlue
                                                        count > 0 -> DataGreen.copy(alpha = 0.65f)
                                                        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                                    },
                                                    shape = RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp),
                                                ),
                                        )
                                    }
                                }
                                if (digest.flappingBursts > 0) {
                                    Text(
                                        stringResource(R.string.logs_flapping_badge, digest.flappingBursts),
                                        style = MaterialTheme.typography.labelSmall.ltrNum(),
                                        color = WarningAmber,
                                    )
                                }
                            }
                        }

                        // Security Breakdown Card
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = (if (digest.security.isSpike) MaterialTheme.colorScheme.error else WarningAmber).copy(alpha = 0.10f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.logs_sec_title), style = MaterialTheme.typography.labelMedium, color = if (digest.security.isSpike) MaterialTheme.colorScheme.error else WarningAmber, fontWeight = FontWeight.SemiBold)
                                    if (digest.security.isSpike) {
                                        Text(stringResource(R.string.logs_sec_spike), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    stringResource(
                                        R.string.logs_sec_row,
                                        digest.security.synFlood, digest.security.icmpFlood,
                                        digest.security.arpAttack, digest.security.intrusionDrop,
                                        digest.security.other,
                                    ),
                                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                                )
                                digest.security.peakHour?.let {
                                    Text(stringResource(R.string.logs_sec_peak, it), style = MaterialTheme.typography.labelSmall.ltrNum(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        // Admin Login Audit Card
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stringResource(R.string.logs_admin_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(
                                        R.string.logs_admin_row,
                                        digest.adminAudit.todayLogins,
                                        digest.adminAudit.failedLogins,
                                        digest.adminAudit.duplicateLogins,
                                        digest.adminAudit.unusualHourLogins,
                                    ),
                                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                                )
                            }
                        }

                        // ISP / CWMP Audit Card
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = WifiBlue.copy(alpha = 0.10f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stringResource(R.string.logs_cwmp_title), style = MaterialTheme.typography.labelMedium, color = WifiBlue, fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(
                                        R.string.logs_cwmp_row,
                                        digest.cwmpAudit.todayEvents,
                                        digest.cwmpAudit.totalEvents,
                                        digest.cwmpAudit.sntpSyncs,
                                    ),
                                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                                )
                                digest.cwmpAudit.lastSeenAt?.let {
                                    Text(stringResource(R.string.logs_cwmp_last, it), style = MaterialTheme.typography.labelSmall.ltrNum(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (digest.cwmpAudit.changesAfterCwmp > 0) {
                                    Text(stringResource(R.string.logs_cwmp_changes, digest.cwmpAudit.changesAfterCwmp), style = MaterialTheme.typography.labelSmall.ltrNum(), color = WarningAmber)
                                }
                            }
                        }

                        // Stability & Gap Report Card
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stringResource(R.string.logs_stability_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (digest.stability.longestGapMinutes >= 15 && digest.stability.longestGapWindow != null) {
                                        stringResource(R.string.logs_stability_gap, digest.stability.longestGapMinutes, digest.stability.longestGapWindow!!)
                                    } else {
                                        stringResource(R.string.logs_stability_none)
                                    },
                                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                                )
                                Text(
                                    stringResource(
                                        R.string.logs_stability_disc,
                                        digest.stability.disconnectsLast24h,
                                        digest.stability.systemEventsToday,
                                    ),
                                    style = MaterialTheme.typography.labelSmall.ltrNum(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Config Change Alert Card
                        if (digest.latestChanges.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = WarningAmber.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        stringResource(R.string.logs_alert_changes, digest.latestChanges.size),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = WarningAmber,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    digest.latestChanges.forEach { line ->
                                        Text(line, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    } else {
                        // Search bar for log entries
                        OutlinedTextField(
                            value = logQuery,
                            onValueChange = { logQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.logs_search_hint)) },
                            shape = RoundedCornerShape(12.dp),
                        )
                        val visibleLogs = if (logsExpanded) shownLogs else shownLogs.take(20)
                        if (visibleLogs.isEmpty()) {
                            Text(
                                stringResource(R.string.logs_empty_filter),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            visibleLogs.forEach { e ->
                                val cat = com.datapulse.app.router.RouterLogStore.classify(e)
                                val pillColor = when (cat) {
                                    com.datapulse.app.router.LogCategory.DEVICES -> DataGreen
                                    com.datapulse.app.router.LogCategory.SECURITY -> WarningAmber
                                    com.datapulse.app.router.LogCategory.CHANGES -> MaterialTheme.colorScheme.error
                                    com.datapulse.app.router.LogCategory.ADMIN -> WifiBlue
                                    com.datapulse.app.router.LogCategory.CWMP -> WifiBlue
                                    com.datapulse.app.router.LogCategory.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                cat.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pillColor,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                e.date.take(19),
                                                style = MaterialTheme.typography.labelSmall.ltrNum(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(e.content, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        if (shownLogs.size > 20) {
                            TextButton(onClick = { logsExpanded = !logsExpanded }) {
                                Text(
                                    if (logsExpanded) stringResource(R.string.logs_show_less)
                                    else stringResource(R.string.logs_show_all, shownLogs.size)
                                )
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.logs_redacted_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { logsLauncher.launch("router-logs-redacted.txt") }) {
                        Text(stringResource(R.string.logs_export))
                    }
                    if (logsExportMsg != null) {
                        Text(
                            if (logsExportMsg.startsWith("OK:"))
                                stringResource(R.string.logs_export_ok, logsExportMsg.removePrefix("OK:"))
                            else stringResource(R.string.logs_export_failed, logsExportMsg),
                            color = if (logsExportMsg.startsWith("OK:")) DataGreen
                                else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        GuestWifiCard()
        if (wanDsl != null && (wanDsl.profile.isNotBlank() || wanDsl.dslMode.isNotBlank())) {
            var pendingDsl by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (wanDsl.profile.isNotBlank()) {
                        PrettyDropdown(
                            label = stringResource(R.string.dsl_profile),
                            sub = stringResource(R.string.dsl_profile_hint),
                            hintInside = "",
                            value = wanDsl.profile,
                            options = listOf("8a", "8b", "8c", "8d", "12a", "12b", "17a", "30a", "ALL"),
                            onPick = { if (it != wanDsl.profile && !dslBusy) pendingDsl = true to it },
                        )
                    }
                    if (wanDsl.dslMode.isNotBlank()) {
                        PrettyDropdown(
                            label = stringResource(R.string.dsl_mode),
                            sub = stringResource(R.string.dsl_profile_hint),
                            hintInside = "",
                            value = wanDsl.dslMode,
                            options = listOf("G.DMT", "T1.413", "G.lite", "ADSL2", "ADSL2+", "ALL"),
                            onPick = { if (it != wanDsl.dslMode && !dslBusy) pendingDsl = false to it },
                        )
                    }
                    if (dslBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (dslMsg != null) {
                        Text(
                            if (dslMsg == "OK") stringResource(R.string.dsl_ok)
                            else stringResource(R.string.dsl_failed, dslMsg),
                            color = if (dslMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            pendingDsl?.let { (isProfile, value) ->
                AlertDialog(
                    onDismissRequest = { pendingDsl = null },
                    title = { Text(stringResource(if (isProfile) R.string.dsl_profile else R.string.dsl_mode)) },
                    text = { Text(stringResource(R.string.dsl_apply_confirm, value)) },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingDsl = null
                            if (isProfile) onApplyDslProfile(value) else onApplyDslMode(value)
                        }) { Text(value, color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDsl = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }

        SettingsGroupHeader(R.string.grp_line_security)
        if (parental != null) {
            var newDomain by remember { mutableStateOf("") }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.parental_title, R.string.help_parental)
                    Text(
                        stringResource(
                            R.string.parental_summary,
                            parental.urlEnabledCount, parental.urlFilterCount,
                            parental.timeRuleCount, parental.ipFilterCount,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    if (parental.urlFull) {
                        Text(
                            stringResource(R.string.parental_full),
                            color = WarningAmber,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newDomain,
                                onValueChange = { newDomain = it },
                                singleLine = true,
                                enabled = !parentalBusy,
                                placeholder = { Text(stringResource(R.string.parental_add_hint)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            Button(
                                onClick = { onAddUrlFilter(newDomain); newDomain = "" },
                                enabled = !parentalBusy && newDomain.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text(stringResource(R.string.parental_add)) }
                        }
                    }
                    ParentalQuickPresets(
                        busy = parentalBusy,
                        urlFull = parental.urlFull,
                        onBlockDomain = onAddUrlFilter,
                    )
                    if (parental.urlEnabledCount < parental.urlFilterCount) {
                        Button(
                            onClick = onEnableAllUrlFilters,
                            enabled = !parentalBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.parental_enable_all)) }
                    }
                    if (parentalBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (parentalMsg != null) {
                        Text(
                            if (parentalMsg == "OK") stringResource(R.string.parental_ok)
                            else stringResource(R.string.parental_failed, parentalMsg),
                            color = if (parentalMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        if (security != null && security.firewallLevel.isNotBlank()) {
            var pendingLevel by remember { mutableStateOf<String?>(null) }
            var dmzConfirm by remember { mutableStateOf(false) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.security_title, R.string.help_security)
                    PrettyDropdown(
                        label = stringResource(R.string.firewall_level),
                        sub = stringResource(R.string.firewall_level_hint),
                        hintInside = "",
                        value = security.setLevel.ifBlank { security.firewallLevel },
                        options = listOf("Low", "High"),
                        onPick = { if (it != security.setLevel && !securityBusy) pendingLevel = it },
                    )
                    listOf(
                        Triple("IcmpFlooding", R.string.flood_icmp, security.icmpFlood),
                        Triple("SynFlooding", R.string.flood_syn, security.synFlood),
                        Triple("ArpAttack", R.string.flood_arp, security.arpAttack),
                    ).forEach { (key, labelRes, on) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = on,
                                // Safe direction only: protections can be turned
                                // on from the app, never off. Show DataGreen when active!
                                enabled = !on && !securityBusy,
                                colors = SwitchDefaults.colors(
                                    disabledCheckedTrackColor = DataGreen.copy(alpha = 0.8f),
                                    disabledCheckedThumbColor = Color.White,
                                    disabledCheckedBorderColor = DataGreen.copy(alpha = 0.8f),
                                ),
                                onCheckedChange = { if (it) onEnableFloodProtection(key) },
                            )
                        }
                    }
                    Text(
                        stringResource(
                            R.string.security_summary,
                            security.aclCount, security.aclSummary.ifBlank { "-" },
                            security.appFilterCount,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    if (security.dmzEnabled) {
                        Text(
                            stringResource(R.string.dmz_on_warning, security.dmzHost),
                            color = WarningAmber,
                            style = MaterialTheme.typography.bodySmall.ltrNum(),
                        )
                        Button(
                            onClick = { dmzConfirm = true },
                            enabled = !securityBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.dmz_disable)) }
                    } else {
                        Text(
                            stringResource(R.string.dmz_off),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (securityBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (securityMsg != null) {
                        Text(
                            if (securityMsg == "OK") stringResource(R.string.security_ok)
                            else stringResource(R.string.security_failed, securityMsg),
                            color = if (securityMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            pendingLevel?.let { level ->
                AlertDialog(
                    onDismissRequest = { pendingLevel = null },
                    title = { Text(stringResource(R.string.firewall_level)) },
                    text = { Text(stringResource(R.string.firewall_apply_confirm, level)) },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingLevel = null
                            onApplyFirewallLevel(level)
                        }) { Text(level, color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingLevel = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
            if (dmzConfirm) {
                AlertDialog(
                    onDismissRequest = { dmzConfirm = false },
                    title = { Text(stringResource(R.string.dmz_disable)) },
                    text = { Text(stringResource(R.string.dmz_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            dmzConfirm = false
                            onDisableDmz()
                        }) { Text(stringResource(R.string.dmz_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { dmzConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        if (forwarding != null) {
            var pendingRule by remember { mutableStateOf<ForwardingRule?>(null) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.forwarding_title, R.string.help_forwarding)
                    Text(
                        stringResource(
                            R.string.forwarding_summary,
                            forwarding.portMappingCount, forwarding.portTriggerCount,
                            forwarding.multiNatCount, forwarding.enabledCount,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    if (forwarding.cgnat) {
                        Text(
                            stringResource(R.string.forwarding_cgnat),
                            color = WarningAmber,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (forwarding.rules.isEmpty()) {
                        Text(
                            stringResource(R.string.forwarding_none),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    forwarding.rules.forEach { rule ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                rule.name + " · " + rule.kind,
                                style = MaterialTheme.typography.bodyMedium.ltrNum(),
                                color = if (rule.enabled) WarningAmber
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (rule.enabled) {
                                Button(
                                    onClick = { pendingRule = rule },
                                    enabled = !forwardingBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text(stringResource(R.string.forwarding_disable)) }
                            }
                        }
                    }
                    Text(stringResource(R.string.alg_title), style = MaterialTheme.typography.titleSmall)
                    listOf(
                        Triple("PPTPEnable", R.string.alg_pptp, forwarding.pptpAlg),
                        Triple("H323Enable", R.string.alg_h323, forwarding.h323Alg),
                        Triple("RTSPEnable", R.string.alg_rtsp, forwarding.rtspAlg),
                        Triple("SIPEnable", R.string.alg_sip, forwarding.sipAlg),
                    ).forEach { (key, labelRes, on) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = on,
                                // Safe direction only: ALG can be turned
                                // off from the app, never on.
                                enabled = on && !forwardingBusy,
                                onCheckedChange = { if (!it) onDisableAlg(key) },
                            )
                        }
                    }
                    if (forwardingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (forwardingMsg != null) {
                        Text(
                            if (forwardingMsg == "OK") stringResource(R.string.forwarding_ok)
                            else stringResource(R.string.forwarding_failed, forwardingMsg),
                            color = if (forwardingMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            pendingRule?.let { rule ->
                AlertDialog(
                    onDismissRequest = { pendingRule = null },
                    title = { Text(stringResource(R.string.forwarding_disable)) },
                    text = { Text(stringResource(R.string.forwarding_disable_confirm, rule.name)) },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingRule = null
                            onDisableForwardingRule(rule.kind, rule.id)
                        }) { Text(stringResource(R.string.forwarding_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingRule = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        if (services != null) {
            var ddnsConfirm by remember { mutableStateOf(false) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.services_title, R.string.help_services)
                    Text(
                        if (services.ddnsEnabled) stringResource(
                            R.string.ddns_on, services.ddnsProvider.ifBlank { "-" },
                        ) else stringResource(R.string.ddns_off),
                        color = if (services.ddnsEnabled) WarningAmber
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.ltrNum(),
                    )
                    Text(
                        stringResource(R.string.ddns_note),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (services.ddnsEnabled) {
                        Button(
                            onClick = { ddnsConfirm = true },
                            enabled = !servicesBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.ddns_disable)) }
                    }
                    Text(
                        stringResource(
                            R.string.sntp_summary,
                            services.currentLocalTime.replace('T', ' ').ifBlank { "-" },
                            services.sntpStatus.ifBlank { "-" },
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    Text(
                        stringResource(
                            R.string.sntp_servers,
                            services.ntpServer1.ifBlank { "-" },
                            services.ntpServer2.ifBlank { "-" },
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    if (!services.sntpEnabled) {
                        Button(
                            onClick = onEnableSntp,
                            enabled = !servicesBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.sntp_enable)) }
                    }
                    if (services.timeZoneIdx != 34) {
                        Button(
                            onClick = onSetSntpCairo,
                            enabled = !servicesBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.sntp_cairo)) }
                    }
                    Text(
                        stringResource(
                            R.string.mcast_summary,
                            stringResource(
                                if (services.igmpSnooping) R.string.services_on else R.string.services_off,
                            ),
                            stringResource(
                                if (services.mldSnooping) R.string.services_on else R.string.services_off,
                            ),
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    listOf(
                        Triple("IGMPProxyEnable", R.string.mcast_igmp_proxy, services.igmpProxy),
                        Triple("MLDProxyEnable", R.string.mcast_mld_proxy, services.mldProxy),
                    ).forEach { (key, labelRes, on) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = on,
                                // Safe direction only: multicast proxy can be
                                // turned off from the app, never on (needs WAN).
                                enabled = on && !servicesBusy,
                                onCheckedChange = { if (!it) onDisableMulticastProxy(key) },
                            )
                        }
                    }
                    if (servicesBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (servicesMsg != null) {
                        Text(
                            if (servicesMsg == "OK") stringResource(R.string.services_ok)
                            else stringResource(R.string.services_failed, servicesMsg),
                            color = if (servicesMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (ddnsConfirm) {
                AlertDialog(
                    onDismissRequest = { ddnsConfirm = false },
                    title = { Text(stringResource(R.string.ddns_disable)) },
                    text = { Text(stringResource(R.string.ddns_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ddnsConfirm = false
                            onDisableDdns()
                        }) { Text(stringResource(R.string.ddns_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { ddnsConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        SettingsGroupHeader(R.string.grp_sharing_advanced)
        if (share != null) {
            var ftpConfirm by remember { mutableStateOf(false) }
            var dlnaConfirm by remember { mutableStateOf(false) }
            var pendingUsbUser by remember { mutableStateOf<UsbShareUser?>(null) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.share_title, R.string.help_share)
                    Text(
                        stringResource(
                            if (share.ftpEnabled) R.string.share_ftp_on else R.string.share_ftp_off,
                        ),
                        color = if (share.ftpEnabled) WarningAmber
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.share_note),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (share.ftpEnabled) {
                        Button(
                            onClick = { ftpConfirm = true },
                            enabled = !shareBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.share_ftp_disable)) }
                    }
                    if (share.dmsReported) {
                        Text(
                            when {
                                !share.dmsEnabled -> stringResource(R.string.share_dlna_off)
                                share.dmsShareAll -> stringResource(R.string.share_dlna_on_all)
                                else -> stringResource(
                                    R.string.share_dlna_on_custom, share.dmsActiveDirCount,
                                )
                            },
                            color = if (share.dmsEnabled) WarningAmber
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium.ltrNum(),
                        )
                        if (share.dmsEnabled) {
                            Button(
                                onClick = { dlnaConfirm = true },
                                enabled = !shareBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text(stringResource(R.string.share_dlna_disable)) }
                        }
                    }
                    Text(
                        if (share.users.isEmpty()) stringResource(R.string.share_users_empty)
                        else stringResource(
                            R.string.share_users_summary, share.users.size, share.enabledUsers,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    share.users.forEach { usbUser ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(
                                    R.string.share_user_row,
                                    usbUser.username.ifBlank { "-" },
                                    stringResource(
                                        if (usbUser.allPath) R.string.share_user_all
                                        else R.string.share_user_custom,
                                    ),
                                    stringResource(
                                        if (usbUser.readWrite) R.string.share_user_readwrite
                                        else R.string.share_user_readonly,
                                    ),
                                ),
                                color = if (usbUser.enabled) WarningAmber
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium.ltrNum(),
                            )
                            if (usbUser.enabled) {
                                TextButton(
                                    onClick = { pendingUsbUser = usbUser },
                                    enabled = !shareBusy,
                                ) { Text(stringResource(R.string.share_user_disable)) }
                            }
                        }
                    }
                    if (shareBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (shareMsg != null) {
                        Text(
                            if (shareMsg == "OK") stringResource(R.string.share_ok)
                            else stringResource(R.string.share_failed, shareMsg),
                            color = if (shareMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (ftpConfirm) {
                AlertDialog(
                    onDismissRequest = { ftpConfirm = false },
                    title = { Text(stringResource(R.string.share_ftp_disable)) },
                    text = { Text(stringResource(R.string.share_ftp_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            ftpConfirm = false
                            onDisableFtpShare()
                        }) { Text(stringResource(R.string.share_ftp_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { ftpConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
            if (dlnaConfirm) {
                AlertDialog(
                    onDismissRequest = { dlnaConfirm = false },
                    title = { Text(stringResource(R.string.share_dlna_disable)) },
                    text = { Text(stringResource(R.string.share_dlna_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            dlnaConfirm = false
                            onDisableDlna()
                        }) { Text(stringResource(R.string.share_dlna_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { dlnaConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
            pendingUsbUser?.let { usbUser ->
                AlertDialog(
                    onDismissRequest = { pendingUsbUser = null },
                    title = { Text(stringResource(R.string.share_user_disable)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.share_user_disable_confirm,
                                usbUser.username.ifBlank { "-" },
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingUsbUser = null
                            onDisableUsbAccount(usbUser.id)
                        }) { Text(stringResource(R.string.share_user_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingUsbUser = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        if (vpn != null) {
            var tunnelConfirm by remember { mutableStateOf(false) }
            var l2tpConfirm by remember { mutableStateOf(false) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.vpn_title, R.string.help_vpn)
                    Text(
                        stringResource(
                            if (vpn.tunnelEnabled) R.string.vpn_tunnel_on else R.string.vpn_tunnel_off,
                            vpn.tunnelType.ifBlank { "-" },
                            vpn.tunnelStatus.ifBlank { "-" },
                        ),
                        color = if (vpn.tunnelEnabled) WarningAmber
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.ltrNum(),
                    )
                    if (vpn.tunnelEnabled) {
                        Button(
                            onClick = { tunnelConfirm = true },
                            enabled = !vpnBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.vpn_tunnel_disable)) }
                    }
                    Text(
                        stringResource(
                            if (vpn.l2tpEnabled) R.string.vpn_l2tp_on else R.string.vpn_l2tp_off,
                            vpn.l2tpStatus.ifBlank { "-" },
                            vpn.l2tpMode.ifBlank { "-" },
                        ),
                        color = if (vpn.l2tpEnabled) WarningAmber
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.ltrNum(),
                    )
                    Text(
                        stringResource(R.string.vpn_note),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (vpn.l2tpConnected) {
                        Button(
                            onClick = onDisconnectL2tp,
                            enabled = !vpnBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.vpn_l2tp_disconnect)) }
                    }
                    if (vpn.l2tpEnabled) {
                        Button(
                            onClick = { l2tpConfirm = true },
                            enabled = !vpnBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text(stringResource(R.string.vpn_l2tp_disable)) }
                    }
                    if (vpnBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (vpnMsg != null) {
                        Text(
                            if (vpnMsg == "OK") stringResource(R.string.vpn_ok)
                            else stringResource(R.string.vpn_failed, vpnMsg),
                            color = if (vpnMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (tunnelConfirm) {
                AlertDialog(
                    onDismissRequest = { tunnelConfirm = false },
                    title = { Text(stringResource(R.string.vpn_tunnel_disable)) },
                    text = { Text(stringResource(R.string.vpn_tunnel_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            tunnelConfirm = false
                            onDisableIpTunnel()
                        }) { Text(stringResource(R.string.vpn_tunnel_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { tunnelConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
            if (l2tpConfirm) {
                AlertDialog(
                    onDismissRequest = { l2tpConfirm = false },
                    title = { Text(stringResource(R.string.vpn_l2tp_disable)) },
                    text = { Text(stringResource(R.string.vpn_l2tp_disable_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            l2tpConfirm = false
                            onDisableL2tp()
                        }) { Text(stringResource(R.string.vpn_l2tp_disable), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { l2tpConfirm = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        if (routing != null) {
            var pendingRoute by remember { mutableStateOf<StaticRoute?>(null) }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTitleWithHelp(R.string.routing_title, R.string.help_routing)
                    Text(
                        stringResource(
                            R.string.routing_summary,
                            routing.staticRoutes.size, routing.rip.size, routing.ripEnabledCount,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall.ltrNum(),
                    )
                    if (routing.staticRoutes.isEmpty()) {
                        Text(
                            stringResource(R.string.routing_none),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    routing.staticRoutes.forEach { route ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(
                                    R.string.routing_route_line,
                                    route.destIp.ifBlank { "—" },
                                    route.gatewayIp.ifBlank { route.interfaceName },
                                    route.status.ifBlank { route.interfaceName },
                                ),
                                style = MaterialTheme.typography.bodyMedium.ltrNum(),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { pendingRoute = route },
                                enabled = !routingBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text(stringResource(R.string.routing_delete)) }
                        }
                    }
                    Text(stringResource(R.string.rip_title), style = MaterialTheme.typography.titleSmall)
                    routing.rip.forEach { rip ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                rip.ifName + " · " + rip.protocol + " · " + rip.operation,
                                style = MaterialTheme.typography.bodyMedium.ltrNum(),
                                color = if (rip.enabled) WarningAmber
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Switch(
                                checked = rip.enabled,
                                // Safe direction only: RIP can be turned
                                // off from the app, never on.
                                enabled = rip.enabled && !routingBusy,
                                onCheckedChange = { if (!it) onDisableRip(rip.id) },
                            )
                        }
                    }
                    if (routingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (routingMsg != null) {
                        Text(
                            if (routingMsg == "OK") stringResource(R.string.routing_ok)
                            else stringResource(R.string.routing_failed, routingMsg),
                            color = if (routingMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            pendingRoute?.let { route ->
                AlertDialog(
                    onDismissRequest = { pendingRoute = null },
                    title = { Text(stringResource(R.string.routing_delete)) },
                    text = { Text(stringResource(R.string.routing_delete_confirm, route.destIp)) },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingRoute = null
                            onDeleteStaticRoute(route.id)
                        }) { Text(stringResource(R.string.routing_delete), color = WarningAmber) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingRoute = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        SettingsGroupHeader(R.string.grp_account_router)
        SettingsTitleWithHelp(R.string.profiles_title, R.string.help_profiles, isMedium = true)
        var profileLabel by remember { mutableStateOf("") }
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                profiles.forEach { prof ->
                    val isCurrent = prof.ip == savedIp
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isCurrent) WifiBlue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { if (!isCurrent) onSwitchProfile(prof) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(prof.label, fontWeight = FontWeight.SemiBold, color = if (isCurrent) WifiBlue else MaterialTheme.colorScheme.onSurface)
                            Text(prof.ip, style = MaterialTheme.typography.bodySmall.ltrNum(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDeleteProfile(prof.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(painterResource(R.drawable.ic_close), null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = profileLabel,
                        onValueChange = { profileLabel = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profile_label_hint)) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Button(
                        onClick = { onSaveProfile(profileLabel); profileLabel = "" },
                        colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
                SettingsTitleWithHelp(R.string.disconnect_log, R.string.help_disconnects, isMedium = true)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (disconnects.isEmpty()) {
                    Text(
                        stringResource(R.string.no_disconnects),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        disconnects.take(10).forEach { ev ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = WarningAmber.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    ev.formatted,
                                    color = WarningAmber,
                                    style = MaterialTheme.typography.labelMedium.ltrNum(),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        SettingsTitleWithHelp(R.string.router_info, R.string.help_router_info, isMedium = true)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(6.dp)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.router_model)) },
                    trailingContent = {
                        Text(
                            routerModel?.ifBlank { "—" } ?: "—",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall.ltrNum(),
                        )
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.app_version)) },
                    trailingContent = {
                        Text(
                            appVersion,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall.ltrNum(),
                        )
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.update_check), color = WifiBlue) },
                    trailingContent = {
                        when {
                            updateProgress != null -> Text("${updateProgress}%", color = WifiBlue, style = MaterialTheme.typography.bodySmall.ltrNum())
                            updateInfo != null -> Text("v${updateInfo.versionName}", color = DataGreen, style = MaterialTheme.typography.bodySmall.ltrNum())
                            updateUpToDate -> Text("✓", color = DataGreen)
                        }
                    },
                    modifier = Modifier.clickable {
                        when {
                            updateFile != null -> onInstallUpdate(updateFile)
                            updateInfo != null -> onDownloadUpdate(updateInfo)
                            else -> onCheckUpdate()
                        }
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.clear_cache), color = WifiBlue) },
                    modifier = Modifier.clickable { onClearCache() }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_config), color = WifiBlue) },
                    supportingContent = { Text(stringResource(R.string.backup_config_hint)) },
                    trailingContent = if (backupBusy) {
                        { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = WifiBlue) }
                    } else null,
                    modifier = Modifier.clickable(enabled = !backupBusy) { backupConfirm = true }
                )
            }
        }
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsTitleWithHelp(R.string.admin_pwd_title, R.string.help_admin_pwd)
                Text(
                    stringResource(R.string.admin_pwd_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrettyField(
                    stringResource(R.string.admin_pwd_current), adminCurPwd,
                    { adminCurPwd = it }, password = true, enabled = !adminPwdBusy,
                )
                PrettyField(
                    stringResource(R.string.admin_pwd_new), adminNewPwd,
                    { adminNewPwd = it }, password = true, enabled = !adminPwdBusy,
                )
                PrettyField(
                    stringResource(R.string.admin_pwd_confirm_field), adminConfPwd,
                    { adminConfPwd = it }, password = true, enabled = !adminPwdBusy,
                )
                Button(
                    onClick = { adminPwdConfirm = true },
                    enabled = !adminPwdBusy && adminCurPwd.isNotEmpty() &&
                        adminNewPwd.length in 8..32 && adminNewPwd != adminCurPwd &&
                        adminNewPwd == adminConfPwd,
                ) {
                    Text(stringResource(R.string.admin_pwd_change))
                }
                if (adminPwdBusy) Text(
                    stringResource(R.string.admin_pwd_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                adminPwdMsg?.let { msg ->
                    Text(
                        if (msg == "OK") stringResource(R.string.admin_pwd_ok)
                        else stringResource(R.string.admin_pwd_failed, msg),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (msg == "OK") DataGreen else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        SettingsTitleWithHelp(R.string.danger_zone, R.string.help_danger, isMedium = true, tint = MaterialTheme.colorScheme.error)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(6.dp)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.reboot_router), color = WarningAmber) },
                    trailingContent = if (rebootBusy) {
                        { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = WarningAmber) }
                    } else null,
                    modifier = Modifier.clickable(enabled = !rebootBusy) { rebootConfirm = true }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.logout), color = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.clickable { forgetConfirm = true }
                )
            }
        }
        if (rebootMsg != null) {
            Text(
                when (rebootMsg) {
                    "OK" -> stringResource(R.string.reboot_sent)
                    "SENT_NO_REPLY" -> stringResource(R.string.reboot_sent_no_reply)
                    else -> stringResource(R.string.reboot_failed, rebootMsg)
                },
                color = if (rebootMsg == "OK" || rebootMsg == "SENT_NO_REPLY") DataGreen
                    else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (backupMsg != null) {
            Text(
                if (backupMsg.startsWith("OK:"))
                    stringResource(R.string.backup_saved, backupMsg.removePrefix("OK:"))
                else stringResource(R.string.backup_failed, backupMsg),
                color = if (backupMsg.startsWith("OK:")) DataGreen else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
    if (forgetConfirm) {
        AlertDialog(
            onDismissRequest = { forgetConfirm = false },
            title = { Text(stringResource(R.string.logout)) },
            text = { Text(stringResource(R.string.forget_confirm)) },
            confirmButton = {
                TextButton(onClick = { forgetConfirm = false; onLogout() }) {
                    Text(stringResource(R.string.logout), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { forgetConfirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    if (backupConfirm) {
        AlertDialog(
            onDismissRequest = { backupConfirm = false },
            title = { Text(stringResource(R.string.backup_config)) },
            text = { Text(stringResource(R.string.backup_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    backupConfirm = false
                    backupLauncher.launch("router-config-backup.cfg")
                }) { Text(stringResource(R.string.backup_config), color = WifiBlue) }
            },
            dismissButton = {
                TextButton(onClick = { backupConfirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    if (rebootConfirm) {
        AlertDialog(
            onDismissRequest = { rebootConfirm = false },
            title = { Text(stringResource(R.string.reboot_router)) },
            text = { Text(stringResource(R.string.reboot_confirm)) },
            confirmButton = {
                TextButton(onClick = { rebootConfirm = false; onReboot() }) {
                    Text(stringResource(R.string.reboot_router), color = WarningAmber)
                }
            },
            dismissButton = {
                TextButton(onClick = { rebootConfirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    if (adminPwdConfirm) {
        AlertDialog(
            onDismissRequest = { adminPwdConfirm = false },
            title = { Text(stringResource(R.string.admin_pwd_confirm_title)) },
            text = { Text(stringResource(R.string.admin_pwd_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    adminPwdConfirm = false
                    onChangeAdminPassword(adminCurPwd, adminNewPwd, adminConfPwd)
                }) {
                    Text(stringResource(R.string.admin_pwd_change), color = WarningAmber)
                }
            },
            dismissButton = {
                TextButton(onClick = { adminPwdConfirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                listOf(
                    R.string.guide_usage, R.string.guide_devices,
                    R.string.guide_live, R.string.guide_wifi,
                    R.string.guide_notif, R.string.guide_privacy
                ).forEach { id ->
                    Text(stringResource(id), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
    )
}

@Composable
private fun QuotaDialog(
    currentQuotaGb: Int,
    currentResetDay: Int,
    currentOffsetGb: Double,
    onDismiss: () -> Unit,
    onSave: (Int, Int, Double) -> Unit,
) {
    var quotaText by remember { mutableStateOf(currentQuotaGb.toString()) }
    var resetText by remember { mutableStateOf(currentResetDay.toString()) }
    var offsetText by remember {
        mutableStateOf(if (currentOffsetGb > 0.0) String.format(java.util.Locale.US, "%.1f", currentOffsetGb) else "")
    }
    val presets = listOf(140, 150, 200, 250, 400, 600)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.monthly_quota)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { gb ->
                        FilterChip(
                            selected = quotaText == gb.toString(),
                            onClick = { quotaText = gb.toString() },
                            label = { Text("$gb GB") }
                        )
                    }
                }
                OutlinedTextField(
                    value = quotaText,
                    onValueChange = { quotaText = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text(stringResource(R.string.quota_gb_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = resetText,
                    onValueChange = { resetText = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.quota_reset_day)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = offsetText,
                    onValueChange = { v -> offsetText = v.filter { it.isDigit() || it == '.' }.take(6) },
                    label = { Text(stringResource(R.string.quota_offset_label)) },
                    supportingText = { Text(stringResource(R.string.quota_offset_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = quotaText.toIntOrNull()?.coerceIn(10, 5000) ?: currentQuotaGb
                val r = resetText.toIntOrNull()?.coerceIn(1, 28) ?: currentResetDay
                val off = offsetText.toDoubleOrNull()?.coerceIn(0.0, q.toDouble()) ?: 0.0
                onSave(q, r, off)
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun LoginCard(
    initialIp: String,
    initialUser: String,
    loading: Boolean,
    error: RouterResult.Fail?,
    onDetectGateway: () -> String?,
    onConnect: (String, String, String) -> Unit,
) {
    val ctx = LocalContext.current
    var ip by remember(initialIp) { mutableStateOf(initialIp) }
    var user by remember(initialUser) { mutableStateOf(initialUser) }
    var pass by remember { mutableStateOf("") }
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(WifiBlue.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_wifi),
                    contentDescription = null,
                    tint = WifiBlue,
                    modifier = Modifier.size(32.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.router_login), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.login_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            PrettyField(stringResource(R.string.router_ip), ip, { ip = it })
            TextButton(
                onClick = {
                    val gw = onDetectGateway()
                    if (gw != null) {
                        ip = gw
                        Toast.makeText(ctx, ctx.getString(R.string.gateway_detected, gw), Toast.LENGTH_SHORT).show()
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(stringResource(R.string.detect_gateway), color = WifiBlue, fontWeight = FontWeight.SemiBold)
            }
            PrettyField(stringResource(R.string.username), user, { user = it })
            PrettyField(stringResource(R.string.password), pass, { pass = it }, password = true)
            if (error != null) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(
                                when (error.kind) {
                                    RouterResult.Kind.BAD_CREDENTIALS -> R.string.bad_credentials
                                    RouterResult.Kind.DUPLICATE_LOGIN -> R.string.duplicate_login
                                    RouterResult.Kind.UNREACHABLE -> R.string.unreachable
                                    RouterResult.Kind.UNKNOWN -> R.string.unknown_error
                                }
                            ),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (error.detail.isNotBlank()) {
                            Text(error.detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                    }
                }
            }
            Button(
                onClick = { onConnect(ip.trim(), user.trim(), pass) },
                enabled = !loading && pass.isNotEmpty(),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    stringResource(if (loading) R.string.connecting else R.string.connect),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun LiveSparkline(
    downHistory: FloatArray,
    upHistory: FloatArray,
    count: Int,
    cursor: Int,
    modifier: Modifier = Modifier,
) {
    val downPath = remember { Path() }
    val upPath = remember { Path() }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, h * 0.5f), androidx.compose.ui.geometry.Offset(w, h * 0.5f), 1f)
        drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, h), androidx.compose.ui.geometry.Offset(w, h), 1f)
        if (count < 2) return@Canvas
        val cap = downHistory.size
        val start = if (count < cap) 0 else cursor
        var maxVal = 1f
        for (i in 0 until count) {
            val idx = (start + i) % cap
            if (downHistory[idx] > maxVal) maxVal = downHistory[idx]
            if (upHistory[idx] > maxVal) maxVal = upHistory[idx]
        }
        val stepX = w / (cap - 1).coerceAtLeast(1)
        val xOffset = w - (count - 1) * stepX
        downPath.reset()
        upPath.reset()
        for (i in 0 until count) {
            val idx = (start + i) % cap
            val x = xOffset + i * stepX
            val dy = h - (downHistory[idx] / maxVal) * (h * 0.9f)
            val uy = h - (upHistory[idx] / maxVal) * (h * 0.9f)
            if (i == 0) {
                downPath.moveTo(x, dy)
                upPath.moveTo(x, uy)
            } else {
                downPath.lineTo(x, dy)
                upPath.lineTo(x, uy)
            }
        }
        drawPath(
            path = upPath,
            color = UploadViolet.copy(alpha = 0.85f),
            style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = downPath,
            color = DownloadSky,
            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun LiveThroughputCard(
    speedFlow: StateFlow<SpeedSample>,
    vm: MainViewModel,
) {
    val sample by speedFlow.collectAsState()
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.live_throughput), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.live_throughput_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                SpeedBox(Modifier.weight(1f), stringResource(R.string.download), sample.downMbps, DownloadSky)
                SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), sample.upMbps, UploadViolet)
            }
            LiveSparkline(
                downHistory = vm.downHistory,
                upHistory = vm.upHistory,
                count = vm.historyCount,
                cursor = vm.historyCursor,
                modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun QuotaCard(stats: QuotaStats?, onEdit: () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.monthly_quota), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(stringResource(R.string.quota_edit), color = WifiBlue)
                }
            }
            if (stats != null) {
                val barColor = when {
                    stats.fraction >= 0.9f -> DangerRed
                    stats.fraction >= 0.75f -> WarningAmber
                    else -> WifiBlue
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Text(
                        stringResource(R.string.quota_remaining, "%.1f".format(Locale.US, stats.remainingGb)),
                        fontWeight = FontWeight.Bold,
                        color = barColor,
                        style = MaterialTheme.typography.displaySmall.ltrNum(),
                    )
                    Text(
                        stringResource(R.string.quota_cycle_left, stats.daysInCycleLeft),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                LinearProgressIndicator(
                    progress = { stats.fraction },
                    color = barColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                )
                Text(
                    stringResource(R.string.quota_used, "%.1f".format(Locale.US, stats.usedGb), stats.quotaGb),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(
                        stringResource(R.string.quota_burn, "%.1f".format(Locale.US, stats.dailyAvgGb)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    stats.daysLeft?.let {
                        Text(
                            stringResource(R.string.quota_days_left, it),
                            color = if (it < stats.daysInCycleLeft) WarningAmber else DataGreen,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardView(
    d: Dashboard,
    vm: MainViewModel,
    listState: LazyListState,
    customNames: Map<String, String>,
    lastSeen: Map<String, Long>,
    homeUsage: UsagePair?,
    phoneUsage: Pair<UsagePair, UsagePair>?,
    quotaStats: QuotaStats?,
    dailyUsage: List<DailyUsagePoint>,
    peakToday: PeakToday?,
    onRebootRequest: () -> Unit,
    deviceTags: Map<String, String>,
    onSetTag: (String, String) -> Unit,
    updateInfo: UpdateInfo?,
    updateProgress: Int?,
    updateFile: java.io.File?,
    onDownloadUpdate: (UpdateInfo) -> Unit,
    onInstallUpdate: (java.io.File) -> Unit,
    onBlockDevice: (String, Boolean) -> Unit,
    pingStats: PingStats?,
    pingBusy: Boolean,
    onRunPing: () -> Unit,
    speedFlow: StateFlow<SpeedSample>,
    newDevices: List<Device>,
    tab: Int,
    onNavigateTab: (Int) -> Unit,
    onDismissNew: () -> Unit,
    onGrantUsage: () -> Unit,
    onEditQuota: () -> Unit,
    onRename: (String, String) -> Unit,
    onEnableAlerts: () -> Unit,
    onRefresh: () -> Unit,
) {
    var renaming by remember { mutableStateOf<Device?>(null) }
    var detail by remember { mutableStateOf<Device?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }
    var sortMode by remember { mutableStateOf(0) } // 0=status, 1=name, 2=ip

    val onlineCount = remember(d.devices) { d.devices.count { it.active } }
    val previewDevices = remember(d.devices) { d.devices.filter { it.active }.take(3) }
    val filteredPair = remember(d.devices, customNames, query, filter, sortMode) {
        val q = query.trim()
        val matching = ArrayList<Device>()
        for (dev in d.devices) {
            if (filter == 1 && !dev.active) continue
            if (filter == 2 && dev.active) continue
            if (q.isNotEmpty()) {
                val cName = customNames[dev.upperMac]
                val hit = dev.name.contains(q, true) ||
                    dev.ip.contains(q) ||
                    dev.mac.contains(q, true) ||
                    (cName != null && cName.contains(q, true))
                if (!hit) continue
            }
            matching.add(dev)
        }
        when (sortMode) {
            1 -> matching.sortBy { (customNames[it.upperMac] ?: it.name).lowercase() }
            2 -> matching.sortBy { vm.historyStore.ipSortKey(it.ip) }
        }
        val on = ArrayList<Device>()
        val off = ArrayList<Device>()
        for (dev in matching) if (dev.active) on.add(dev) else off.add(dev)
        on to off
    }
    val onlineDevices = filteredPair.first
    val offlineDevices = filteredPair.second

    val snrDownVal = remember(d.snrDown) { parseSnrDb(d.snrDown) }
    val syncPct = remember(d.downMbps, d.downMaxMbps) {
        val cur = d.downMbps
        val max = d.downMaxMbps
        if (cur != null && max != null && max > 0.0) ((cur / max) * 100.0).toInt().coerceIn(0, 100) else null
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        if (newDevices.isNotEmpty()) {
            item(key = "newdev", contentType = "banner") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DataGreen.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, DataGreen.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.new_device), fontWeight = FontWeight.Bold, color = DataGreen)
                            Text(
                                remember(newDevices) { newDevices.joinToString(", ") { it.name } },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column {
                            TextButton(onClick = onEnableAlerts) { Text(stringResource(R.string.enable_alerts)) }
                            TextButton(onClick = onDismissNew) { Text(stringResource(R.string.dismiss)) }
                        }
                    }
                }
            }
        }

        if (tab == 0 && updateInfo != null) {
            item(key = "update_banner", contentType = "banner") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = WifiBlue.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, WifiBlue.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.update_available, updateInfo.versionName),
                                color = WifiBlue,
                                fontWeight = FontWeight.Bold,
                            )
                            if (updateProgress != null) {
                                Text(
                                    stringResource(R.string.update_downloading, updateProgress),
                                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (updateFile != null) {
                                Text(
                                    stringResource(R.string.update_install_ready),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DataGreen,
                                )
                            }
                        }
                        Button(
                            onClick = {
                                if (updateFile != null) onInstallUpdate(updateFile)
                                else onDownloadUpdate(updateInfo)
                            },
                            enabled = updateProgress == null,
                            colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                if (updateProgress != null) "${updateProgress}%"
                                else stringResource(R.string.update_download),
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
            }
        }

        if (tab == 0) {
            // Focal Hero Card: DSL Line + Health Verdict + Sync Ratio
            item(key = "dsl_hero", contentType = "dsl") {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.dsl_line) + (d.lineType?.let { " · $it" } ?: d.dslStatus?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (snrDownVal != null) {
                                val (badgeText, badgeColor) = when {
                                    snrDownVal >= 10.0 -> R.string.dsl_excellent to DataGreen
                                    snrDownVal >= 6.0 -> R.string.dsl_fair to WarningAmber
                                    else -> R.string.dsl_unstable to DangerRed
                                }
                                Surface(shape = RoundedCornerShape(50), color = badgeColor.copy(alpha = 0.15f)) {
                                    Text(
                                        stringResource(badgeText),
                                        color = badgeColor,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            SpeedBox(Modifier.weight(1f), stringResource(R.string.download), d.downMbps, DownloadSky)
                            SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), d.upMbps, UploadViolet)
                        }
                        if (syncPct != null) {
                            LinearProgressIndicator(
                                progress = { syncPct / 100f },
                                color = DownloadSky,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                            )
                            Text(
                                stringResource(R.string.sync_ratio, syncPct) +
                                    (d.downMaxMbps?.let { " · " + stringResource(R.string.max_rate, "%.1f".format(Locale.US, it)) } ?: ""),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            d.downMaxMbps?.let {
                                Text(
                                    stringResource(R.string.max_rate, "%.1f".format(Locale.US, it)),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (!d.snrDown.isNullOrBlank() || !d.snrUp.isNullOrBlank()) {
                            Text(
                                stringResource(
                                    R.string.snr_margin,
                                    d.snrDown?.ifBlank { "—" } ?: "—",
                                    d.snrUp?.ifBlank { "—" } ?: "—"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (!d.attenDown.isNullOrBlank() || !d.attenUp.isNullOrBlank()) {
                            Text(
                                stringResource(
                                    R.string.dsl_atten,
                                    d.attenDown?.ifBlank { "—" } ?: "—",
                                    d.attenUp?.ifBlank { "—" } ?: "—"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall.ltrNum(),
                            )
                        }
                        d.wanDsl?.takeIf { it.alias.isNotBlank() }?.let { w ->
                            Text(
                                stringResource(
                                    R.string.wan_info, w.alias, w.status,
                                    if (w.vlanId >= 0) w.vlanId.toString() else "—",
                                    if (w.mtu > 0) w.mtu.toString() else "—",
                                ) + (w.profile.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall.ltrNum(),
                            )
                        }
                        if (d.crcDown != null || d.fecDown != null) {
                            Text(
                                stringResource(
                                    R.string.dsl_errors,
                                    (d.crcDown ?: 0L).toString(),
                                    (d.fecDown ?: 0L).toString(),
                                ),
                                color = if ((d.crcDown ?: 0L) > 0L) WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall.ltrNum(),
                            )
                        }
                    }
                }
            }

            // Quick Actions row
            item(key = "quick_actions", contentType = "actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionChip(
                        modifier = Modifier.weight(1f),
                        label = stringResource(if (pingBusy) R.string.ping_checking else R.string.ping_run),
                        accent = WifiBlue,
                        enabled = !pingBusy,
                        onClick = onRunPing,
                    )
                    QuickActionChip(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.tab_network),
                        accent = MaterialTheme.colorScheme.onSurface,
                        onClick = { onNavigateTab(2) },
                    )
                    QuickActionChip(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.reboot_router),
                        accent = WarningAmber,
                        onClick = onRebootRequest,
                    )
                }
            }

            // Compact 3-tile KPI row: Online | Today | Remaining GB
            item(key = "kpi_grid", contentType = "kpi") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiTile(
                        modifier = Modifier.weight(1f).clickable { onNavigateTab(1) },
                        label = stringResource(R.string.devices_kpi),
                        value = "$onlineCount/${d.wifi?.maxClients ?: 32}",
                        accent = DataGreen,
                    )
                    KpiTile(
                        modifier = Modifier.weight(1f).clickable { onNavigateTab(3) },
                        label = stringResource(R.string.today),
                        value = phoneUsage?.let { formatBytes(it.first.todayBytes) } ?: "—",
                        accent = WifiBlue,
                    )
                    KpiTile(
                        modifier = Modifier.weight(1f).clickable { onNavigateTab(3) },
                        label = stringResource(R.string.monthly_quota),
                        value = quotaStats?.let { "%.0f GB".format(Locale.US, it.remainingGb) } ?: "—",
                        accent = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (d.wifiMode?.contains("802.11g") == true || d.wifiMode == "802.11b") {
                item(key = "legacy_warn", contentType = "warn") {
                    Surface(shape = RoundedCornerShape(14.dp), color = WarningAmber.copy(alpha = 0.14f)) {
                        Text(
                            stringResource(R.string.legacy_mode_warn),
                            color = WarningAmber,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            item(key = "power_strip", contentType = "power_strip") {
                PowerControlStrip(
                    d = d,
                    onlineCount = onlineCount,
                    onApplyWifi = { w, pw -> vm.applyWifi(w, pw) },
                    onSetFirewallHigh = { vm.applyFirewallLevel("High") },
                    onDisableDmz = { vm.disableDmz() },
                )
            }

            item(key = "wifi_profiles", contentType = "wifi_profiles") {
                WifiProfilesCard(
                    currentWifi = d.wifi,
                    onApplyWifi = { w, pw -> vm.applyWifi(w, pw) },
                )
            }

            item(key = "live", contentType = "live") {
                LiveThroughputCard(speedFlow, vm)
            }

            if (previewDevices.isNotEmpty()) {
                item(key = "preview", contentType = "preview") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.online_preview), style = MaterialTheme.typography.titleMedium)
                        previewDevices.forEach { dev ->
                            DeviceCard(
                                dev = dev,
                                customName = customNames[dev.upperMac],
                                lastSeenMs = lastSeen[dev.upperMac],
                                onClick = { detail = dev },
                                onRename = { renaming = dev }
                            )
                        }
                    }
                }
            }
        }

        if (tab == 3) {
            item(key = "quota", contentType = "quota") {
                QuotaCard(quotaStats, onEditQuota)
            }
            if (peakToday != null) {
                item(key = "peak_today", contentType = "peak") {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.peak_today), style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "%.1f Mbps".format(Locale.US, peakToday.peakDownMbps),
                                    color = WifiBlue,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium.ltrNum(),
                                )
                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Text(
                                        peakToday.peakHourLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelMedium.ltrNum(),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (dailyUsage.any { it.bytes > 0L }) {
                item(key = "usage_7d", contentType = "usage_7d") {
                    Usage7DayChartCard(dailyUsage)
                }
            }
            item(key = "live", contentType = "live") {
                LiveThroughputCard(speedFlow, vm)
            }
            item(key = "usage", contentType = "usage") {
                UsageCard(homeUsage, phoneUsage, onGrantUsage, onRefresh)
            }
        }

        if (tab == 1) {
            item(key = "search", contentType = "search") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.search_devices)) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_search), null, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search), modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        shape = RoundedCornerShape(14.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val labels = listOf(
                            stringResource(R.string.filter_all_count, d.devices.size),
                            stringResource(R.string.filter_online, onlineCount),
                            stringResource(R.string.filter_offline, d.devices.size - onlineCount)
                        )
                        labels.forEachIndexed { i, label ->
                            FilterChip(
                                selected = filter == i,
                                onClick = { filter = i },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = WifiBlue.copy(alpha = 0.18f),
                                    selectedLabelColor = WifiBlue
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = filter == i,
                                    selectedBorderColor = WifiBlue,
                                    borderColor = MaterialTheme.colorScheme.outlineVariant
                                )
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        val sorts = listOf(
                            stringResource(R.string.sort_status),
                            stringResource(R.string.sort_name),
                            stringResource(R.string.sort_ip)
                        )
                        sorts.forEachIndexed { i, sLabel ->
                            FilterChip(
                                selected = sortMode == i,
                                onClick = { sortMode = i },
                                label = { Text(sLabel) }
                            )
                        }
                    }
                }
            }
            if (onlineDevices.isEmpty() && offlineDevices.isEmpty()) {
                item(key = "empty_devices", contentType = "empty") {
                    Text(
                        stringResource(if (d.devices.isEmpty()) R.string.no_devices else R.string.no_search_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }
            if (onlineDevices.isNotEmpty()) {
                item(key = "hdr_online", contentType = "header") {
                    Text(stringResource(R.string.online), style = MaterialTheme.typography.titleMedium, color = DataGreen)
                }
                items(onlineDevices, key = { it.stableKey }, contentType = { "device" }) { dev ->
                    DeviceCard(
                        dev = dev,
                        customName = customNames[dev.upperMac],
                        lastSeenMs = lastSeen[dev.upperMac],
                        onClick = { detail = dev },
                        onRename = { renaming = dev }
                    )
                }
            }
            if (offlineDevices.isNotEmpty()) {
                item(key = "hdr_offline", contentType = "header") {
                    Text(
                        stringResource(R.string.offline),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(offlineDevices, key = { it.stableKey }, contentType = { "device" }) { dev ->
                    DeviceCard(
                        dev = dev,
                        customName = customNames[dev.upperMac],
                        lastSeenMs = lastSeen[dev.upperMac],
                        onClick = { detail = dev },
                        onRename = { renaming = dev }
                    )
                }
            }
        }
    }

    detail?.let { dev ->
        val ctx = LocalContext.current
        val copiedMsg = stringResource(R.string.copied)
        ModalBottomSheet(
            onDismissRequest = { detail = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val accent = if (dev.active) DataGreen else MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    customNames[dev.upperMac] ?: dev.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = accent
                )
                Text(stringResource(if (dev.active) R.string.online else R.string.offline), color = accent)
                Text(dev.name, style = MaterialTheme.typography.bodyMedium)
                if (dev.ip.isNotBlank()) Text(dev.ip, style = MaterialTheme.typography.bodyMedium.ltrNum())
                if (dev.mac.isNotBlank()) {
                    val vendor = remember(dev.mac) { MacVendorLookup.lookup(dev.mac) }
                    Text(
                        if (vendor != null) "${dev.mac} · $vendor" else dev.mac,
                        style = MaterialTheme.typography.bodyMedium.ltrNum()
                    )
                }
                if (dev.iface.isNotBlank()) Text(dev.iface, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (dev.mac.isNotBlank()) {
                        OutlinedButton(onClick = { copyText(ctx, "mac", dev.mac, copiedMsg) }) {
                            Text(stringResource(R.string.copy_mac))
                        }
                    }
                    if (dev.ip.isNotBlank()) {
                        OutlinedButton(onClick = { copyText(ctx, "ip", dev.ip, copiedMsg) }) {
                            Text(stringResource(R.string.copy_ip))
                        }
                    }
                    Button(
                        onClick = { renaming = dev; detail = null },
                        colors = ButtonDefaults.buttonColors(containerColor = WifiBlue)
                    ) { Text(stringResource(R.string.rename_device)) }
                }
                if (dev.mac.isNotBlank()) {
                    val currentTag = deviceTags[dev.upperMac].orEmpty()
                    val tagOptions = listOf(
                        "family" to R.string.tag_family,
                        "work" to R.string.tag_work,
                        "guest" to R.string.tag_guest,
                        "iot" to R.string.tag_iot,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.device_group), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tagOptions.forEach { (key, resId) ->
                                FilterChip(
                                    selected = currentTag == key,
                                    onClick = { onSetTag(dev.mac, if (currentTag == key) "" else key) },
                                    label = { Text(stringResource(resId)) },
                                )
                            }
                        }
                    }
                }
                if (dev.mac.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onBlockDevice(dev.mac, true); detail = null },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
                    ) {
                        Text(stringResource(R.string.block_device))
                    }
                    OutlinedButton(
                        onClick = { onBlockDevice(dev.mac, false); detail = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.unblock_device))
                    }
                }
            }
        }
    }

    renaming?.let { dev ->
        RenameDialog(
            dev = dev,
            current = customNames[dev.upperMac] ?: "",
            onDismiss = { renaming = null },
            onSave = { name -> onRename(dev.mac, name); renaming = null }
        )
    }
}

@Composable
private fun KpiTile(modifier: Modifier, label: String, value: String, accent: Color) {
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.ltrNum(),
                color = accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SpeedBox(modifier: Modifier, label: String, mbps: Double?, accent: Color) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(
            mbps?.let { "%.1f".format(Locale.US, it) } ?: "—",
            style = MaterialTheme.typography.displaySmall,
            color = accent,
        )
        Text("Mbps", color = accent, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun formatLastSeen(lastSeenMs: Long?): String? {
    if (lastSeenMs == null) return null
    val mins = ((System.currentTimeMillis() - lastSeenMs) / 60_000L).coerceAtLeast(0L)
    return when {
        mins < 1 -> stringResource(R.string.last_seen_just_now)
        mins < 60 -> stringResource(R.string.last_seen_min, mins)
        mins < 1440 -> stringResource(R.string.last_seen_hr, mins / 60)
        else -> stringResource(R.string.last_seen_day, mins / 1440)
    }
}

@Composable
private fun DeviceCard(
    dev: Device,
    customName: String?,
    lastSeenMs: Long?,
    onClick: () -> Unit,
    onRename: () -> Unit,
) {
    val accent = if (dev.active) DataGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val nameColor = accent // user choice: device name green online / grey offline
    val seenText = if (!dev.active) formatLastSeen(lastSeenMs) else null
    val subtitle = remember(dev.ip, dev.active, seenText) {
        if (dev.active) dev.ip.ifBlank { "—" } else (seenText ?: dev.ip.ifBlank { "—" })
    }
    val kindIcon = remember(dev.name, customName) {
        when (classifyDevice(dev.name, customName)) {
            DeviceKind.PHONE -> R.drawable.ic_phone
            DeviceKind.LAPTOP -> R.drawable.ic_laptop
            DeviceKind.TV -> R.drawable.ic_tv
            DeviceKind.OTHER -> R.drawable.ic_devices
        }
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(kindIcon), null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    customName ?: dev.name,
                    fontWeight = FontWeight.SemiBold,
                    color = nameColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall.ltrNum(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(40.dp)) {
                Icon(
                    painterResource(R.drawable.ic_edit),
                    stringResource(R.string.rename_device),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RenameDialog(
    dev: Device,
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember(dev.upperMac) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_device)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(dev.name, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.device_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave("") }) { Text(stringResource(R.string.clear_name)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

@Composable
private fun UsageCard(
    home: UsagePair?,
    phone: Pair<UsagePair, UsagePair>?,
    onGrantUsage: () -> Unit,
    onRefresh: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.home_usage), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.usage_router_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (home == null) {
                Text(
                    stringResource(R.string.usage_empty_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.check_again)) }
            } else {
                UsageRows(home, WifiBlue)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.phone_usage), style = MaterialTheme.typography.titleMedium)
            if (phone == null) {
                Text(stringResource(R.string.grant_usage_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onGrantUsage) { Text(stringResource(R.string.grant_usage)) }
            } else {
                Text(stringResource(R.string.wifi), color = WifiBlue, fontWeight = FontWeight.SemiBold)
                UsageRows(phone.first, WifiBlue)
                Text(stringResource(R.string.mobile_data), color = MobileTeal, fontWeight = FontWeight.SemiBold)
                UsageRows(phone.second, MobileTeal)
            }
        }
    }
}

@Composable
private fun UsageRows(u: UsagePair, accent: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.today), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(
                formatBytes(u.todayBytes),
                style = MaterialTheme.typography.titleLarge.ltrNum(),
                color = accent,
                maxLines = 1,
                softWrap = false,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.this_month), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(
                formatBytes(u.monthBytes),
                style = MaterialTheme.typography.titleLarge.ltrNum(),
                color = accent,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private val NAV_ITEMS = listOf(
    R.drawable.ic_home to R.string.tab_home,
    R.drawable.ic_devices to R.string.tab_devices,
    R.drawable.ic_wifi to R.string.tab_network,
    R.drawable.ic_bar_chart to R.string.tab_usage,
)

@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    Spacer(Modifier.height(10.dp))
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically
        ) {
            NAV_ITEMS.forEachIndexed { i, (iconRes, label) ->
                val sel = tab == i
                val pillColor by animateColorAsState(
                    targetValue = if (sel) WifiBlue else Color.Transparent,
                    animationSpec = tween(160),
                    label = "nav_pill",
                )
                val contentTint by animateColorAsState(
                    targetValue = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "nav_tint",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .clickableNoRipple { onTab(i) }.padding(vertical = 4.dp)
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(pillColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = stringResource(label),
                            modifier = Modifier.size(19.dp),
                            tint = contentTint,
                        )
                    }
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        color = if (sel) WifiBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )

@Composable
private fun PingCard(stats: PingStats?, busy: Boolean, onRun: () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.ping_title), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onRun, enabled = !busy) {
                    Text(
                        stringResource(if (busy) R.string.ping_checking else R.string.ping_run),
                        color = WifiBlue,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PingMetric(Modifier.weight(1f), stringResource(R.string.ping_router), stats?.routerMs, DataGreen)
                PingMetric(Modifier.weight(1f), stringResource(R.string.ping_internet), stats?.internetMs, DownloadSky)
                PingMetric(Modifier.weight(1f), stringResource(R.string.ping_jitter), stats?.jitterMs, UploadViolet)
            }
        }
    }
}

@Composable
private fun PingMetric(modifier: Modifier, label: String, ms: Long?, accent: Color) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(
            if (ms != null) "${ms}ms" else "—",
            style = MaterialTheme.typography.titleMedium.ltrNum(),
            color = accent,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun Usage7DayChartCard(points: List<DailyUsagePoint>) {
    val maxBytes = remember(points) { (points.maxOfOrNull { it.bytes } ?: 0L).coerceAtLeast(1L) }
    val barColor = WifiBlue
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.usage_7days), style = MaterialTheme.typography.titleMedium)
            Row(
                Modifier.fillMaxWidth().height(92.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                points.forEach { pt ->
                    val hasData = pt.bytes > 0L
                    val frac = if (hasData) (pt.bytes.toFloat() / maxBytes.toFloat()).coerceIn(0.12f, 1f) else 0f
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(0.72f).height(68.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            if (hasData) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().fillMaxHeight(frac)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(barColor)
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(trackColor.copy(alpha = 0.55f))
                                )
                            }
                        }
                        Text(
                            pt.dayLabel,
                            fontSize = 10.sp,
                            color = if (hasData) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    modifier: Modifier,
    label: String,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                label,
                color = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GuestReminderCard(
    endMs: Long,
    onSetHours: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    val active = endMs > System.currentTimeMillis()
    val timeLabel = remember(endMs) {
        if (endMs <= 0L) "" else java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(endMs))
    }
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.guest_timer_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (active) stringResource(R.string.guest_timer_active, timeLabel)
                        else stringResource(R.string.guest_timer_hint),
                        color = if (active) WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (active) {
                    TextButton(onClick = onCancel) {
                        Text(stringResource(R.string.guest_timer_cancel), color = DangerRed)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4).forEach { hrs ->
                    FilterChip(
                        selected = false,
                        onClick = { onSetHours(hrs) },
                        label = { Text(stringResource(R.string.guest_timer_set, hrs)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedTestCard(
    mbps: Double?,
    busy: Boolean,
    failed: Boolean,
    onRun: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.speed_test_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        busy -> stringResource(R.string.speed_test_running)
                        failed -> stringResource(R.string.speed_test_failed)
                        mbps != null -> "%.1f Mbps".format(Locale.US, mbps)
                        else -> "—"
                    },
                    color = when {
                        failed -> DangerRed
                        mbps != null -> WifiBlue
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (mbps != null) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.titleMedium.ltrNum(),
                )
            }
            Button(
                onClick = onRun,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                shape = RoundedCornerShape(50),
            ) {
                Text(stringResource(if (busy) R.string.speed_test_running else R.string.speed_test_run))
            }
        }
    }
}

@Composable
private fun QuickDnsCard(onPick: (String, String) -> Unit) {
    // Family-safe only: never offer unfiltered DNS (would strip CleanBrowsing).
    val presets = listOf(
        Triple("CleanBrowsing Family", "185.228.168.168", "185.228.169.168"),
    )
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.dns_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.dns_family_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (label, p1, p2) ->
                    FilterChip(
                        selected = false,
                        onClick = { onPick(p1, p2) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}
