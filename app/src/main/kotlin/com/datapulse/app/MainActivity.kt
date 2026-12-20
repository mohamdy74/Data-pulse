package com.datapulse.app

import android.content.ClipData
import android.content.ClipboardManager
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
import com.datapulse.app.router.classifyDevice
import com.datapulse.app.ui.copyText
import com.datapulse.app.ui.formatBytes
import com.datapulse.app.ui.formatUptime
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
import com.datapulse.app.ui.theme.tabular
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
                                            onReboot = { vm.rebootRouter() },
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
                onDismiss = { showQuotaDialog = false },
                onSave = { qGb, rDay ->
                    vm.saveQuota(qGb, rDay)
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
    onReboot: () -> Unit,
    onCycleLanguage: () -> Unit,
    onAbout: () -> Unit,
    onLogout: () -> Unit,
) {
    var forgetConfirm by remember { mutableStateOf(false) }
    var rebootConfirm by remember { mutableStateOf(false) }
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
        Text(stringResource(R.string.preferences), style = MaterialTheme.typography.titleMedium)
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
        Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleMedium)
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
                Text(stringResource(R.string.disconnect_log), style = MaterialTheme.typography.titleMedium)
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
        Text(stringResource(R.string.router_info), style = MaterialTheme.typography.titleMedium)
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
            }
        }
        Text(
            stringResource(R.string.danger_zone),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error
        )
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
                if (rebootMsg == "OK") stringResource(R.string.reboot_sent)
                else stringResource(R.string.reboot_failed, rebootMsg),
                color = if (rebootMsg == "OK") DataGreen else MaterialTheme.colorScheme.error,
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
    onDismiss: () -> Unit,
    onSave: (Int, Int) -> Unit,
) {
    var quotaText by remember { mutableStateOf(currentQuotaGb.toString()) }
    var resetText by remember { mutableStateOf(currentResetDay.toString()) }
    val presets = listOf(140, 200, 250, 400, 600)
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
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = quotaText.toIntOrNull()?.coerceIn(10, 5000) ?: currentQuotaGb
                val r = resetText.toIntOrNull()?.coerceIn(1, 28) ?: currentResetDay
                onSave(q, r)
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
                    val frac = (pt.bytes.toFloat() / maxBytes.toFloat()).coerceIn(0f, 1f)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(0.7f).height(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(trackColor),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(barColor)
                            )
                        }
                        Text(
                            pt.dayLabel,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val presets = listOf(
        Triple(stringResource(R.string.dns_auto), "", ""),
        Triple("1.1.1.1", "1.1.1.1", "1.0.0.1"),
        Triple("8.8.8.8", "8.8.8.8", "8.8.4.4"),
        Triple("AdGuard", "94.140.14.14", "94.140.15.15"),
    )
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.dns_title), style = MaterialTheme.typography.titleMedium)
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
