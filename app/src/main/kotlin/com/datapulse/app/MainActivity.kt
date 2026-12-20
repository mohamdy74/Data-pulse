package com.datapulse.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.Device
import com.datapulse.app.router.DeviceNames
import com.datapulse.app.router.HomeUsageStore
import com.datapulse.app.router.NewDeviceAlert
import com.datapulse.app.router.PhoneUsage
import com.datapulse.app.router.RouterClient
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.SecureStore
import com.datapulse.app.router.UsagePair
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.DataPulseTheme
import com.datapulse.app.ui.theme.DownloadSky
import com.datapulse.app.ui.theme.MobileTeal
import com.datapulse.app.ui.theme.UploadViolet
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

private data class SpeedSample(val downMbps: Double? = null, val upMbps: Double? = null)

private data class PollOutcome(
    val result: RouterResult,
    val client: RouterClient,
    val clientIp: String,
    val homeUsage: UsagePair?,
    val phoneUsage: Pair<UsagePair, UsagePair>?,
    val phoneUsageAt: Long?,
    val speedSample: SpeedSample?,
    val lastCounter: Triple<Long, Long, Long>?,
    val freshDevices: List<Device>,
)

private val TABULAR_STYLE = TextStyle(fontFeatureSettings = "tnum")

class MainActivity : ComponentActivity() {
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
        enableEdgeToEdge()
        setContent { DataPulseApp() }
    }
}

@Composable
fun DataPulseApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val store = remember { SecureStore(context) }
    val deviceNames = remember { DeviceNames(context) }
    val homeUsageStore = remember { HomeUsageStore(context) }
    val newDeviceAlert = remember { NewDeviceAlert(context) }

    var themeMode by remember { mutableStateOf("system") }
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    var savedIp by remember { mutableStateOf("192.168.1.1") }
    var savedUser by remember { mutableStateOf("admin") }
    var dashboard by remember { mutableStateOf<Dashboard?>(null) }
    var manualRefreshing by remember { mutableStateOf(false) }
    var polling by remember { mutableStateOf(false) }
    var pollFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<RouterResult.Fail?>(null) }

    var homeUsage by remember { mutableStateOf<UsagePair?>(null) }
    var phoneUsage by remember { mutableStateOf<Pair<UsagePair, UsagePair>?>(null) }
    var phoneUsageAt by remember { mutableStateOf(0L) }
    var client by remember { mutableStateOf<RouterClient?>(null) }
    var clientIp by remember { mutableStateOf("") }
    var lastCounter by remember { mutableStateOf<Triple<Long, Long, Long>?>(null) }
    var newDevices by remember { mutableStateOf<List<Device>>(emptyList()) }
    var customNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // Isolated flow: 1s TrafficStats ticks recompose ONLY LiveThroughputCard, never the whole tree.
    val speedFlow = remember { MutableStateFlow(SpeedSample()) }

    var showAbout by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var wifiMsg by remember { mutableStateOf<String?>(null) }
    var wifiBusy by remember { mutableStateOf(false) }

    val homeListState = rememberLazyListState()
    val devicesListState = rememberLazyListState()
    val usageListState = rememberLazyListState()

    val notifPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun applyOutcome(outcome: PollOutcome) {
        client = outcome.client
        clientIp = outcome.clientIp
        when (val r = outcome.result) {
            is RouterResult.Ok -> {
                pollFailed = false
                error = null
                if (dashboard == null || !r.dashboard.sameDisplayData(dashboard)) {
                    dashboard = r.dashboard
                }
                if (outcome.homeUsage != null && outcome.homeUsage != homeUsage) {
                    homeUsage = outcome.homeUsage
                }
                if (outcome.phoneUsageAt != null) {
                    phoneUsageAt = outcome.phoneUsageAt
                    if (outcome.phoneUsage != phoneUsage) phoneUsage = outcome.phoneUsage
                }
                if (outcome.lastCounter != null) lastCounter = outcome.lastCounter
                if (outcome.speedSample != null) speedFlow.value = outcome.speedSample
                if (outcome.freshDevices.isNotEmpty()) newDevices = outcome.freshDevices
            }
            is RouterResult.Fail -> {
                if (dashboard == null) error = r
                else pollFailed = true
            }
        }
    }

    fun connect(ip: String, user: String, pass: String, save: Boolean, userInitiated: Boolean) {
        if (polling || manualRefreshing) return
        if (userInitiated) {
            manualRefreshing = true
            error = null
        } else {
            polling = true
        }
        val prevClient = client
        val prevClientIp = clientIp
        val prevPhoneAt = phoneUsageAt
        val prevCounter = lastCounter

        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val activeClient = if (prevClient == null || prevClientIp != ip) {
                    RouterClient(ip, store.endpoint()) { store.saveEndpoint(it) }
                } else prevClient
                val r = activeClient.fetch(user, pass)
                var nextHome: UsagePair? = null
                var nextPhone: Pair<UsagePair, UsagePair>? = null
                var nextPhoneAt: Long? = null
                var nextSpeed: SpeedSample? = null
                var nextCounter: Triple<Long, Long, Long>? = null
                var fresh = emptyList<Device>()

                if (r is RouterResult.Ok) {
                    if (save) store.save(ip, user, pass)
                    nextHome = homeUsageStore.record(r.dashboard.wanCounterBytes)
                    val now = System.currentTimeMillis()
                    if (now - prevPhoneAt > 60_000L) {
                        nextPhone = PhoneUsage.read(context)
                        nextPhoneAt = now
                    }
                    val rx = r.dashboard.wanRxBytes
                    val tx = r.dashboard.wanTxBytes
                    if (rx != null && tx != null) {
                        prevCounter?.let { (prx, ptx, pt) ->
                            val sec = (now - pt) / 1000.0
                            if (sec > 0.5) {
                                nextSpeed = SpeedSample(
                                    downMbps = ((rx - prx).coerceAtLeast(0L) * 8.0 / sec) / 1e6,
                                    upMbps = ((tx - ptx).coerceAtLeast(0L) * 8.0 / sec) / 1e6,
                                )
                            }
                        }
                        nextCounter = Triple(rx, tx, now)
                    }
                    fresh = newDeviceAlert.check(r.dashboard.devices)
                }
                PollOutcome(
                    result = r,
                    client = activeClient,
                    clientIp = ip,
                    homeUsage = nextHome,
                    phoneUsage = nextPhone,
                    phoneUsageAt = nextPhoneAt,
                    speedSample = nextSpeed,
                    lastCounter = nextCounter,
                    freshDevices = fresh,
                )
            }
            manualRefreshing = false
            polling = false
            applyOutcome(outcome)
        }
    }

    fun connectSaved(userInitiated: Boolean) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.password()?.let { Triple(store.ip(), store.user(), it) }
            }
            saved?.let { connect(it.first, it.second, it.third, save = false, userInitiated = userInitiated) }
        }
    }

    // Load all initial SharedPreferences off the main thread on cold start.
    LaunchedEffect(Unit) {
        val init = withContext(Dispatchers.IO) {
            val mode = store.themeMode()
            val ip = store.ip()
            val user = store.user()
            val names = deviceNames.all()
            val pass = store.password()
            Triple(Triple(mode, ip, user), names, pass)
        }
        themeMode = init.first.first
        savedIp = init.first.second
        savedUser = init.first.third
        customNames = init.second
        init.third?.let { connect(savedIp, savedUser, it, save = false, userInitiated = true) }
    }

    // Lifecycle-aware 3s router poll: stops completely when app is backgrounded.
    val hasDashboard = dashboard != null
    LaunchedEffect(hasDashboard, lifecycleOwner) {
        if (!hasDashboard) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(3000)
                connectSaved(userInitiated = false)
            }
        }
    }

    // Lifecycle-aware 1s TrafficStats fallback: active ONLY on Home (0) and Usage (3) tabs.
    val liveTabVisible = hasDashboard && (tab == 0 || tab == 3)
    LaunchedEffect(liveTabVisible, lifecycleOwner) {
        if (!liveTabVisible) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var prx = TrafficStats.getTotalRxBytes()
            var ptx = TrafficStats.getTotalTxBytes()
            var pt = System.currentTimeMillis()
            while (true) {
                delay(1000)
                val rx = TrafficStats.getTotalRxBytes()
                val tx = TrafficStats.getTotalTxBytes()
                val now = System.currentTimeMillis()
                val sec = (now - pt) / 1000.0
                if (sec > 0.5 && rx >= prx && tx >= ptx) {
                    val d = ((rx - prx) * 8.0 / sec) / 1e6
                    val u = ((tx - ptx) * 8.0 / sec) / 1e6
                    val cur = speedFlow.value
                    if (cur.downMbps == null || cur.upMbps == null ||
                        abs(cur.downMbps - d) > 0.05 || abs(cur.upMbps - u) > 0.05
                    ) {
                        speedFlow.value = SpeedSample(d, u)
                    }
                }
                prx = rx; ptx = tx; pt = now
            }
        }
    }

    DataPulseTheme(darkTheme = dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column {
                        Text(
                            stringResource(
                                when {
                                    dashboard == null -> R.string.app_name
                                    tab == 0 -> R.string.tab_home
                                    tab == 1 -> R.string.tab_devices
                                    tab == 2 -> R.string.wifi
                                    tab == 3 -> R.string.tab_usage
                                    else -> R.string.tab_settings
                                }
                            ),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (dashboard != null && tab != 4) {
                            Text(
                                stringResource(if (pollFailed) R.string.retrying else R.string.updated_now),
                                color = if (pollFailed) WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        }
                    }
                    if (dashboard != null && tab != 4) {
                        IconButton(
                            onClick = { connectSaved(userInitiated = true) },
                            enabled = !manualRefreshing,
                            modifier = Modifier.size(48.dp)
                        ) {
                            if (manualRefreshing) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = WifiBlue)
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_refresh),
                                    contentDescription = stringResource(R.string.refresh)
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Spacer(Modifier.height(14.dp))

                val d = dashboard
                when {
                    d == null -> {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            LoginCard(
                                initialIp = savedIp,
                                initialUser = savedUser,
                                loading = manualRefreshing,
                                error = error,
                                onConnect = { ip, u, p ->
                                    savedIp = ip
                                    savedUser = u
                                    connect(ip, u, p, save = true, userInitiated = true)
                                }
                            )
                        }
                    }
                    tab == 2 && d.wifi != null -> {
                        Box(Modifier.weight(1f)) {
                            WifiSettingsScreen(
                                initial = d.wifi,
                                busy = wifiBusy,
                                message = wifiMsg,
                                onBack = { tab = 0; wifiMsg = null },
                                onApply = { want, newPass ->
                                    wifiBusy = true
                                    wifiMsg = null
                                    scope.launch {
                                        val err = withContext(Dispatchers.IO) {
                                            val saved = store.password()
                                            val activeClient = client
                                            if (saved == null || activeClient == null) "login required"
                                            else activeClient.applyWifi(store.user(), saved, want, newPass)
                                        }
                                        wifiBusy = false
                                        wifiMsg = err ?: "OK"
                                        if (err == null) connectSaved(userInitiated = true)
                                    }
                                }
                            )
                        }
                    }
                    tab == 4 -> {
                        SettingsTab(
                            modifier = Modifier.weight(1f),
                            themeMode = themeMode,
                            onCycleTheme = {
                                val next = when (themeMode) {
                                    "system" -> "dark"
                                    "dark" -> "light"
                                    else -> "system"
                                }
                                themeMode = next
                                scope.launch(Dispatchers.IO) { store.saveThemeMode(next) }
                            },
                            onAbout = { showAbout = true },
                            onLogout = {
                                scope.launch(Dispatchers.IO) { store.clear() }
                                dashboard = null
                                pollFailed = false
                                tab = 0
                            }
                        )
                    }
                    else -> {
                        val activeListState = when (tab) {
                            1 -> devicesListState
                            3 -> usageListState
                            else -> homeListState
                        }
                        Box(Modifier.weight(1f)) {
                            DashboardView(
                                d = d,
                                listState = activeListState,
                                customNames = customNames,
                                homeUsage = homeUsage,
                                phoneUsage = phoneUsage,
                                speedFlow = speedFlow,
                                newDevices = newDevices,
                                tab = tab,
                                onNavigateTab = { target ->
                                    if (tab != target) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        tab = target
                                    }
                                },
                                onDismissNew = { newDevices = emptyList() },
                                onGrantUsage = {
                                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                },
                                onRename = { mac, name ->
                                    deviceNames.set(mac, name)
                                    customNames = deviceNames.all()
                                },
                                onEnableAlerts = {
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onRefresh = { connectSaved(userInitiated = true) }
                            )
                        }
                    }
                }

                if (dashboard != null) {
                    BottomBar(tab) { next ->
                        if (tab != next) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            tab = next
                        }
                    }
                }
            }
        }
        if (showAbout) AboutDialog { showAbout = false }
    }
}

@Composable
private fun SettingsTab(
    modifier: Modifier,
    themeMode: String,
    onCycleTheme: () -> Unit,
    onAbout: () -> Unit,
    onLogout: () -> Unit,
) {
    var forgetConfirm by remember { mutableStateOf(false) }
    val themeLabel = when (themeMode) {
        "dark" -> stringResource(R.string.theme_dark)
        "light" -> stringResource(R.string.theme_light)
        else -> stringResource(R.string.theme_system)
    }
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.preferences), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.padding(8.dp)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.theme_label)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(themeLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("  ›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    modifier = Modifier.clickable { onCycleTheme() }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about)) },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.clickable { onAbout() }
                )
            }
        }
        Text(
            stringResource(R.string.danger_zone),
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = MaterialTheme.colorScheme.error
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.logout), color = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable { forgetConfirm = true }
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
                    Text(stringResource(id), lineHeight = 22.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
    )
}

@Composable
private fun LoginCard(
    initialIp: String,
    initialUser: String,
    loading: Boolean,
    error: RouterResult.Fail?,
    onConnect: (String, String, String) -> Unit,
) {
    var ip by remember(initialIp) { mutableStateOf(initialIp) }
    var user by remember(initialUser) { mutableStateOf(initialUser) }
    var pass by remember { mutableStateOf("") }
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                Text(stringResource(R.string.router_login), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.login_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
            PrettyField(stringResource(R.string.router_ip), ip, { ip = it })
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
                            lineHeight = 20.sp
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
private fun LiveThroughputCard(speedFlow: StateFlow<SpeedSample>) {
    val sample by speedFlow.collectAsState()
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.live_throughput), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(
                stringResource(R.string.live_throughput_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                SpeedBox(Modifier.weight(1f), stringResource(R.string.download), sample.downMbps, DownloadSky)
                SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), sample.upMbps, UploadViolet)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardView(
    d: Dashboard,
    listState: LazyListState,
    customNames: Map<String, String>,
    homeUsage: UsagePair?,
    phoneUsage: Pair<UsagePair, UsagePair>?,
    speedFlow: StateFlow<SpeedSample>,
    newDevices: List<Device>,
    tab: Int,
    onNavigateTab: (Int) -> Unit,
    onDismissNew: () -> Unit,
    onGrantUsage: () -> Unit,
    onRename: (String, String) -> Unit,
    onEnableAlerts: () -> Unit,
    onRefresh: () -> Unit,
) {
    var renaming by remember { mutableStateOf<Device?>(null) }
    var detail by remember { mutableStateOf<Device?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }

    val onlineCount = remember(d.devices) { d.devices.count { it.active } }
    val previewDevices = remember(d.devices) { d.devices.filter { it.active }.take(3) }
    val filteredPair = remember(d.devices, customNames, query, filter) {
        val q = query.trim()
        val on = ArrayList<Device>()
        val off = ArrayList<Device>()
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
            if (dev.active) on.add(dev) else off.add(dev)
        }
        on to off
    }
    val onlineDevices = filteredPair.first
    val offlineDevices = filteredPair.second

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        if (newDevices.isNotEmpty()) {
            item(key = "newdev", contentType = "banner") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DataGreen.copy(alpha = 0.15f))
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

        if (tab == 0) {
            item(key = "dsl", contentType = "dsl") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.dsl_line) + (d.dslStatus?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            SpeedBox(Modifier.weight(1f), stringResource(R.string.download), d.downMbps, DownloadSky)
                            SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), d.upMbps, UploadViolet)
                        }
                        d.downMaxMbps?.let {
                            Text(
                                stringResource(R.string.max_rate, "%.1f".format(Locale.US, it)),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                fontSize = 14.sp
                            )
                        }
                        if (!d.snrDown.isNullOrBlank() || !d.snrUp.isNullOrBlank()) {
                            Text(
                                stringResource(
                                    R.string.snr_margin,
                                    d.snrDown?.ifBlank { "—" } ?: "—",
                                    d.snrUp?.ifBlank { "—" } ?: "—"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.5.sp
                            )
                        }
                        d.uptimeSec?.let {
                            Text(
                                stringResource(R.string.uptime, formatUptime(it)),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
            item(key = "wifi_summary", contentType = "wifi_summary") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(50), color = DataGreen.copy(alpha = 0.15f)) {
                            Text(
                                stringResource(R.string.connected),
                                color = DataGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_wifi),
                                contentDescription = stringResource(R.string.wifi),
                                tint = WifiBlue,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                d.ssid ?: stringResource(R.string.wifi),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                        if (d.ssid == null) {
                            Text(
                                stringResource(R.string.wifi_unknown),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                            )
                        }
                        d.channel?.let { Text(stringResource(R.string.channel, it)) }
                        d.wifiMode?.let { Text(stringResource(R.string.mode, it)) }
                        if (d.wifiMode?.contains("802.11g") == true || d.wifiMode == "802.11b") {
                            Surface(shape = RoundedCornerShape(50), color = WarningAmber.copy(alpha = 0.15f)) {
                                Text(
                                    stringResource(R.string.legacy_mode_warn),
                                    color = WarningAmber,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
            item(key = "kpi", contentType = "kpi") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).clickable { onNavigateTab(1) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.devices_kpi), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            Text(
                                "$onlineCount/${d.wifi?.maxClients ?: 32}",
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = DataGreen,
                                style = TABULAR_STYLE
                            )
                        }
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).clickable { onNavigateTab(3) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.usage_today), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            Text(
                                phoneUsage?.let { formatBytes(it.first.todayBytes) } ?: "—",
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = WifiBlue,
                                maxLines = 1,
                                softWrap = false,
                                style = TABULAR_STYLE
                            )
                        }
                    }
                }
            }
            if (previewDevices.isNotEmpty()) {
                item(key = "preview", contentType = "preview") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.online_preview), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        previewDevices.forEach { dev ->
                            DeviceCard(
                                dev = dev,
                                customName = customNames[dev.upperMac],
                                onClick = { detail = dev },
                                onRename = { renaming = dev }
                            )
                        }
                    }
                }
            }
            item(key = "live", contentType = "live") {
                LiveThroughputCard(speedFlow)
            }
        }

        if (tab == 3) {
            item(key = "live", contentType = "live") {
                LiveThroughputCard(speedFlow)
            }
            item(key = "usage", contentType = "usage") {
                UsageCard(homeUsage, phoneUsage, onGrantUsage, onRefresh)
            }
        }

        if (tab == 1) {
            item(key = "search", contentType = "search") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.search_devices)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.clear_search),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else null,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(stringResource(R.string.online), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = DataGreen)
                }
                items(onlineDevices, key = { it.stableKey }, contentType = { "device" }) { dev ->
                    DeviceCard(
                        dev = dev,
                        customName = customNames[dev.upperMac],
                        onClick = { detail = dev },
                        onRename = { renaming = dev }
                    )
                }
            }
            if (offlineDevices.isNotEmpty()) {
                item(key = "hdr_offline", contentType = "header") {
                    Text(
                        stringResource(R.string.offline),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(offlineDevices, key = { it.stableKey }, contentType = { "device" }) { dev ->
                    DeviceCard(
                        dev = dev,
                        customName = customNames[dev.upperMac],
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
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val accent = if (dev.active) DataGreen else MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    customNames[dev.upperMac] ?: dev.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = accent
                )
                Text(stringResource(if (dev.active) R.string.online else R.string.offline), color = accent)
                Text(dev.name)
                if (dev.ip.isNotBlank()) Text(dev.ip)
                if (dev.mac.isNotBlank()) Text(dev.mac)
                if (dev.iface.isNotBlank()) Text(dev.iface)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (dev.mac.isNotBlank()) {
                        OutlinedButton(onClick = {
                            copyText(ctx, "mac", dev.mac, copiedMsg)
                        }) { Text(stringResource(R.string.copy_mac)) }
                    }
                    if (dev.ip.isNotBlank()) {
                        OutlinedButton(onClick = {
                            copyText(ctx, "ip", dev.ip, copiedMsg)
                        }) { Text(stringResource(R.string.copy_ip)) }
                    }
                    Button(
                        onClick = { renaming = dev; detail = null },
                        colors = ButtonDefaults.buttonColors(containerColor = WifiBlue)
                    ) { Text(stringResource(R.string.rename_device)) }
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

private fun copyText(ctx: Context, label: String, value: String, toastText: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(ctx, toastText, Toast.LENGTH_SHORT).show()
}

@Composable
private fun SpeedBox(modifier: Modifier, label: String, mbps: Double?, accent: Color) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        Text(
            mbps?.let { "%.1f".format(Locale.US, it) } ?: "—",
            fontSize = 30.sp,
            style = TABULAR_STYLE,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        Text("Mbps", color = accent)
    }
}

private fun formatUptime(sec: Long): String {
    val d = sec / 86400
    val h = (sec % 86400) / 3600
    val m = (sec % 3600) / 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

@Composable
private fun DeviceCard(
    dev: Device,
    customName: String?,
    onClick: () -> Unit,
    onRename: () -> Unit,
) {
    val accent = if (dev.active) DataGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val subtitle = remember(dev.name, dev.ip, dev.mac, dev.iface, customName) { dev.subtitle(customName) }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(11.dp).clip(CircleShape).background(accent))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    customName ?: dev.name,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = 0.15f)) {
                Text(
                    stringResource(if (dev.active) R.string.online else R.string.offline),
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = stringResource(R.string.rename_device),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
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
                Text(
                    dev.name,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.home_usage), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (home == null) {
                Text(
                    stringResource(R.string.usage_empty_hint),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    lineHeight = 20.sp
                )
                OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.check_again)) }
            } else {
                UsageRows(home, WifiBlue)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            Text(stringResource(R.string.phone_usage), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (phone == null) {
                Text(
                    stringResource(R.string.grant_usage_hint),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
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
            Text(stringResource(R.string.today), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(
                formatBytes(u.todayBytes),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                softWrap = false,
                style = TABULAR_STYLE
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.this_month), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(
                formatBytes(u.monthBytes),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                softWrap = false,
                style = TABULAR_STYLE
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.2f GB".format(Locale.US, bytes / 1e9)
    bytes >= 1_000_000L -> "%.1f MB".format(Locale.US, bytes / 1e6)
    bytes >= 1_000L -> "%.0f KB".format(Locale.US, bytes / 1e3)
    else -> "$bytes B"
}

private val NAV_ITEMS = listOf(
    R.drawable.ic_home to R.string.tab_home,
    R.drawable.ic_devices to R.string.tab_devices,
    R.drawable.ic_wifi to R.string.wifi,
    R.drawable.ic_bar_chart to R.string.tab_usage,
    R.drawable.ic_settings to R.string.tab_settings,
)

@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    Spacer(Modifier.height(10.dp))
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically
        ) {
            NAV_ITEMS.forEachIndexed { i, (iconRes, label) ->
                val sel = tab == i
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .clickableNoRipple { onTab(i) }.padding(vertical = 4.dp)
                ) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape)
                            .background(if (sel) WifiBlue else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = stringResource(label),
                            modifier = Modifier.size(20.dp),
                            tint = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        stringResource(label),
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        color = if (sel) WifiBlue else MaterialTheme.colorScheme.onSurfaceVariant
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
