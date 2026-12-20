package com.datapulse.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.border
import android.net.TrafficStats
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.Device
import com.datapulse.app.router.DeviceNames
import com.datapulse.app.router.HomeUsageStore
import com.datapulse.app.router.NewDeviceAlert
import com.datapulse.app.router.PhoneUsage
import com.datapulse.app.router.UsagePair
import com.datapulse.app.router.RouterClient
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.SecureStore
import com.datapulse.app.router.WifiSettings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.text.input.VisualTransformation
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.DataPulseTheme
import com.datapulse.app.ui.theme.WifiBlue
import com.datapulse.app.ui.theme.DownloadSky
import com.datapulse.app.ui.theme.UploadViolet
import com.datapulse.app.ui.theme.MobileTeal
import com.datapulse.app.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 120Hz: prefer the fastest display mode the panel offers.
        if (android.os.Build.VERSION.SDK_INT >= 30) runCatching {
            val mode = display?.supportedModes?.maxByOrNull { it.refreshRate }
            window.attributes = window.attributes.apply {
                preferredRefreshRate = 120f
                if (mode != null) preferredDisplayModeId = mode.modeId
            }
        }
        enableEdgeToEdge()
        setContent { DataPulseApp() }
    }
}

@Composable
fun DataPulseApp() {
    var darkTheme by remember { mutableStateOf<Boolean?>(null) }
    val dark = darkTheme ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val store = remember { SecureStore(context) }
    var dashboard by remember { mutableStateOf<Dashboard?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<RouterResult.Fail?>(null) }
    val scope = rememberCoroutineScope()

    val deviceNames = remember { DeviceNames(context) }
    val homeUsageStore = remember { HomeUsageStore(context) }
    var homeUsage by remember { mutableStateOf<UsagePair?>(null) }
    var phoneUsage by remember { mutableStateOf<Pair<UsagePair, UsagePair>?>(null) }
    var phoneUsageAt by remember { mutableStateOf(0L) }
    var client by remember { mutableStateOf<RouterClient?>(null) }
    var clientIp by remember { mutableStateOf("") }
    var liveDown by remember { mutableStateOf<Double?>(null) }
    var liveUp by remember { mutableStateOf<Double?>(null) }
    var lastCounter by remember { mutableStateOf<Triple<Long, Long, Long>?>(null) }
    val newDeviceAlert = remember { NewDeviceAlert(context) }
    var newDevices by remember { mutableStateOf<List<Device>>(emptyList()) }
    var showAbout by remember { mutableStateOf(false) }
    var showWifi by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var wifiMsg by remember { mutableStateOf<String?>(null) }
    var wifiBusy by remember { mutableStateOf(false) }
    val notifPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }
    var customNames by remember { mutableStateOf(deviceNames.all()) }
    fun connect(ip: String, user: String, pass: String, save: Boolean) {
        if (loading) return
        loading = true; error = null
        scope.launch {
            // Network + Keystore encryption off the main thread: no hang on tap.
            val result = withContext(Dispatchers.IO) {
                if (client == null || clientIp != ip) { client = RouterClient(ip, store.endpoint()) { store.saveEndpoint(it) }; clientIp = ip }
                val r = client!!.fetch(user, pass)
                if (r is RouterResult.Ok) {
                    if (save) store.save(ip, user, pass)
                    homeUsage = homeUsageStore.record(r.dashboard.wanCounterBytes)
                    // NetworkStats query is costly: refresh at most once a minute.
                    if (System.currentTimeMillis() - phoneUsageAt > 60_000) {
                        phoneUsage = PhoneUsage.read(context)
                        phoneUsageAt = System.currentTimeMillis()
                    }
                    val rx = r.dashboard.wanRxBytes; val tx = r.dashboard.wanTxBytes
                    if (rx != null && tx != null) {
                        val now = System.currentTimeMillis()
                        lastCounter?.let { (prx, ptx, pt) ->
                            val sec = (now - pt) / 1000.0
                            if (sec > 0.5) {
                                liveDown = ((rx - prx).coerceAtLeast(0) * 8.0 / sec) / 1e6
                                liveUp = ((tx - ptx).coerceAtLeast(0) * 8.0 / sec) / 1e6
                            }
                        }
                        lastCounter = Triple(rx, tx, now)
                    }
                    val fresh = newDeviceAlert.check(r.dashboard.devices)
                    if (fresh.isNotEmpty()) newDevices = fresh
                }
                r
            }
            loading = false
            when (result) {
                is RouterResult.Ok -> if (dashboard != result.dashboard) dashboard = result.dashboard
                is RouterResult.Fail -> if (dashboard == null) error = result
            }
        }
    }
    fun connectSaved() {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.password()?.let { Triple(store.ip(), store.user(), it) }
            }
            saved?.let { connect(it.first, it.second, it.third, save = false) }
        }
    }
    LaunchedEffect(Unit) { connectSaved() }
    LaunchedEffect(dashboard != null) {
        if (dashboard != null) while (true) { delay(3000); connectSaved() }
    }
    // Live speed fallback: phone TrafficStats every 1s (cheap, local) when
    // router counter is not reported — live speed always works.
    LaunchedEffect(dashboard != null) {
        if (dashboard == null) return@LaunchedEffect
        var prx = TrafficStats.getTotalRxBytes(); var ptx = TrafficStats.getTotalTxBytes()
        var pt = System.currentTimeMillis()
        while (true) { delay(1000)
            val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
            val now = System.currentTimeMillis(); val sec = (now - pt) / 1000.0
            if (sec > 0.5 && rx >= prx && tx >= ptx) {
                val d = ((rx - prx) * 8.0 / sec) / 1e6; val u = ((tx - ptx) * 8.0 / sec) / 1e6
                if (liveDown == null || kotlin.math.abs((liveDown ?: 0.0) - d) > 0.05) liveDown = d
                if (liveUp == null || kotlin.math.abs((liveUp ?: 0.0) - u) > 0.05) liveUp = u
            }
            prx = rx; ptx = tx; pt = now
        }
    }

    DataPulseTheme(darkTheme = dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(20.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column {
                        Text(stringResource(when { dashboard==null -> R.string.app_name; tab==0 -> R.string.tab_home; tab==1 -> R.string.tab_devices; tab==2 -> R.string.wifi; tab==3 -> R.string.tab_usage; else -> R.string.tab_settings }),
                            fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        if (dashboard != null && tab != 4) Text(stringResource(R.string.updated_now),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    if (dashboard != null && tab != 4) IconButton(onClick = { connectSaved() }, enabled = !loading,
                        modifier = Modifier.size(48.dp)) {
                        if (loading) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = WifiBlue) }
                        else Icon(Icons.Filled.Refresh, stringResource(R.string.refresh))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha=0.6f))
                Spacer(Modifier.height(16.dp))
                val d = dashboard
                if (d == null) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { LoginCard(store, loading, error) { ip, u, p -> connect(ip, u, p, save = true) } }
                } else if (tab == 2 && d.wifi != null) {
                    Box(Modifier.weight(1f)) {
                        WifiSettingsScreen(initial = d.wifi, busy = wifiBusy, message = wifiMsg,
                            onBack = { tab = 0; wifiMsg = null },
                            onApply = { want, newPass ->
                                wifiBusy = true; wifiMsg = null
                                scope.launch {
                                    val err = withContext(Dispatchers.IO) {
                                        val saved = store.password()
                                        if (saved == null || client == null) "login required"
                                        else client!!.applyWifi(store.user(), saved, want, newPass)
                                    }
                                    wifiBusy = false; wifiMsg = err ?: "OK"
                                    if (err == null) connectSaved()
                                }
                            })
                    }
                } else if (tab == 4) {
                    var forgetConfirm by remember { mutableStateOf(false) }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.preferences), fontWeight=FontWeight.Bold, fontSize=18.sp)
                        Card(shape=RoundedCornerShape(16.dp), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(8.dp)) {
                                ListItem(headlineContent={Text(stringResource(R.string.theme_label))},
                                    trailingContent={Row(verticalAlignment=Alignment.CenterVertically){Text(if(dark) "Dark" else "Light", color=MaterialTheme.colorScheme.onSurfaceVariant); Text("  ›", color=MaterialTheme.colorScheme.onSurfaceVariant)}},
                                    modifier=Modifier.clickable{darkTheme=!dark})
                                ListItem(headlineContent={Text(stringResource(R.string.about))},
                                    trailingContent={Text("›", color=MaterialTheme.colorScheme.onSurfaceVariant)},
                                    modifier=Modifier.clickable{showAbout=true})
                            }
                        }
                        Text(stringResource(R.string.danger_zone), fontWeight=FontWeight.Bold, fontSize=18.sp, color=MaterialTheme.colorScheme.error)
                        Card(shape=RoundedCornerShape(16.dp), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                            ListItem(headlineContent={Text(stringResource(R.string.logout), color=MaterialTheme.colorScheme.error)},
                                modifier=Modifier.clickable{forgetConfirm=true})
                        }
                        Spacer(Modifier.height(96.dp))
                    }
                    if (forgetConfirm) AlertDialog(onDismissRequest={forgetConfirm=false},
                        title={Text(stringResource(R.string.logout))},
                        text={Text(stringResource(R.string.forget_confirm))},
                        confirmButton={TextButton(onClick={forgetConfirm=false; scope.launch(Dispatchers.IO){store.clear()}; dashboard=null; tab=0}){Text(stringResource(R.string.logout), color=MaterialTheme.colorScheme.error)}},
                        dismissButton={TextButton(onClick={forgetConfirm=false}){Text(stringResource(R.string.cancel))}})
                } else {
                    Box(Modifier.weight(1f)) {
                    DashboardView(d, customNames, homeUsage, phoneUsage, liveDown, liveUp, newDevices, tab,
                        onDismissNew = { newDevices = emptyList() },
                        onGrantUsage = {
                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                        },
                        onRename = { mac, name ->
                            deviceNames.set(mac, name); customNames = deviceNames.all()
                        },
                        onWifiSettings = { tab = 2 },
                        onEnableAlerts = {
                            if (android.os.Build.VERSION.SDK_INT >= 33)
                                notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onLogout = { scope.launch(Dispatchers.IO) { store.clear() }; dashboard = null }, onRefresh = { connectSaved() })
                    }
                }
                if (dashboard != null) BottomBar(tab) { tab = it }
            }
        }
        if (showWifi && dashboard?.wifi != null) {
            WifiSettingsScreen(initial = dashboard!!.wifi!!, busy = wifiBusy, message = wifiMsg,
                onBack = { showWifi = false; wifiMsg = null },
                onApply = { want, newPass ->
                    wifiBusy = true; wifiMsg = null
                    scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            val saved = store.password()
                            if (saved == null || client == null) "login required"
                            else client!!.applyWifi(store.user(), saved, want, newPass)
                        }
                        wifiBusy = false
                        wifiMsg = err ?: "OK"
                        if (err == null) connectSaved()
                    }
                })
        }
        if (showAbout) AboutDialog { showAbout = false }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf(R.string.guide_usage, R.string.guide_devices,
                    R.string.guide_live, R.string.guide_wifi, R.string.guide_notif, R.string.guide_privacy).forEach { id ->
                    Text(stringResource(id), lineHeight = 22.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        })
}

@Composable
private fun LoginCard(store: SecureStore, loading: Boolean, error: RouterResult.Fail?,
                      onConnect: (String, String, String) -> Unit) {
    var ip by remember { mutableStateOf(store.ip()) }
    var user by remember { mutableStateOf(store.user()) }
    var pass by remember { mutableStateOf("") }
    Card(shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape)
                    .background(WifiBlue.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Wifi, null, tint = WifiBlue, modifier = Modifier.size(32.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.router_login), fontSize = 22.sp,
                    fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.login_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp, lineHeight = 20.sp)
            }
            PrettyField(stringResource(R.string.router_ip), ip, { ip = it })
            PrettyField(stringResource(R.string.username), user, { user = it })
            PrettyField(stringResource(R.string.password), pass, { pass = it }, password = true)
            if (error != null) {
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f))) {
                    Column(Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(when (error.kind) {
                            RouterResult.Kind.BAD_CREDENTIALS -> R.string.bad_credentials
                            RouterResult.Kind.UNREACHABLE -> R.string.unreachable
                            RouterResult.Kind.UNKNOWN -> R.string.unknown_error
                        }), color = MaterialTheme.colorScheme.error, lineHeight = 20.sp)
                        if (error.detail.isNotBlank()) Text(error.detail,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
            Button(onClick = { onConnect(ip.trim(), user.trim(), pass) },
                enabled = !loading && pass.isNotEmpty(),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                modifier = Modifier.fillMaxWidth().height(54.dp)) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp,
                        color = Color.White)
                    Spacer(Modifier.width(10.dp))
                }
                Text(stringResource(if (loading) R.string.connecting else R.string.connect),
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardView(d: Dashboard, customNames: Map<String, String>,
                          homeUsage: UsagePair?, phoneUsage: Pair<UsagePair, UsagePair>?,
                          liveDown: Double?, liveUp: Double?, newDevices: List<Device>, tab: Int = 0,
                          onDismissNew: () -> Unit, onGrantUsage: () -> Unit,
                          onRename: (String, String) -> Unit, onWifiSettings: () -> Unit,
                          onEnableAlerts: () -> Unit, onLogout: () -> Unit, onRefresh: () -> Unit = {}) {
    var renaming by remember { mutableStateOf<Device?>(null) }
    var detail by remember { mutableStateOf<Device?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }
    val online = d.devices.count { it.active }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (newDevices.isNotEmpty()) item(key = "newdev", contentType = "banner") {
            Card(shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = DataGreen.copy(alpha = 0.15f))) {
                Row(Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.new_device), fontWeight = FontWeight.Bold,
                            color = DataGreen)
                        Text(newDevices.joinToString(", ") { it.name },
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column {
                        TextButton(onClick = onEnableAlerts) { Text(stringResource(R.string.enable_alerts)) }
                        TextButton(onClick = onDismissNew) { Text(stringResource(R.string.dismiss)) }
                    }
                }
            }
        }
        if (tab == 3) item(key = "live", contentType = "live") {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.live_throughput), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(R.string.live_throughput_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.download), liveDown, DownloadSky)
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), liveUp, UploadViolet)
                    }
                }
            }
        }
        if (tab == 0) item(key = "dsl", contentType = "dsl") {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.dsl_line) + (d.dslStatus?.let { " · $it" } ?: ""),
                        fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.download), d.downMbps, DownloadSky)
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), d.upMbps, UploadViolet)
                    }
                    d.downMaxMbps?.let { Text(stringResource(R.string.max_rate, "%.1f".format(it)),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) }
                    d.uptimeSec?.let { Text(stringResource(R.string.uptime, formatUptime(it)),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) }
                }
            }
        }
        if (tab == 0) item {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape=RoundedCornerShape(50), color=DataGreen.copy(alpha=0.15f)) {
                        Text(stringResource(R.string.connected), color=DataGreen, fontSize=13.sp, fontWeight=FontWeight.SemiBold,
                            modifier=Modifier.padding(horizontal=10.dp, vertical=4.dp)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Wifi, stringResource(R.string.wifi), tint = WifiBlue)
                        Spacer(Modifier.width(10.dp))
                        Text(d.ssid ?: stringResource(R.string.wifi), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    if (d.ssid == null) Text(stringResource(R.string.wifi_unknown),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    d.channel?.let { Text(stringResource(R.string.channel, it)) }
                    d.wifiMode?.let { Text(stringResource(R.string.mode, it)) }
                    if (d.wifiMode?.contains("802.11g") == true || d.wifiMode == "802.11b")
                        Surface(shape=RoundedCornerShape(50), color=com.datapulse.app.ui.theme.WarningAmber.copy(alpha=0.15f)) {
                            Text(stringResource(R.string.legacy_mode_warn), color=com.datapulse.app.ui.theme.WarningAmber,
                                fontSize=13.sp, fontWeight=FontWeight.SemiBold,
                                modifier=Modifier.padding(horizontal=10.dp, vertical=4.dp)) }
                }
            }
        }
        if (tab == 0) item(key="kpi", contentType="kpi") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Card(shape=RoundedCornerShape(16.dp), modifier=Modifier.weight(1f),
                    colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.devices_kpi), color=MaterialTheme.colorScheme.onSurfaceVariant, fontSize=13.sp)
                        Text("$online/${d.wifi?.maxClients ?: 32}", fontSize=26.sp, fontWeight=FontWeight.Bold, color=DataGreen)
                    } }
                Card(shape=RoundedCornerShape(16.dp), modifier=Modifier.weight(1f),
                    colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.usage_today), color=MaterialTheme.colorScheme.onSurfaceVariant, fontSize=13.sp)
                        Text(phoneUsage?.let{formatBytes(it.first.todayBytes)} ?: "—", fontSize=26.sp, fontWeight=FontWeight.Bold, color=WifiBlue, maxLines=1, softWrap=false)
                    } }
            }
        }
        if (tab == 0 && d.devices.any{it.active}) item(key="preview", contentType="preview") {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.online_preview), fontWeight=FontWeight.Bold, fontSize=18.sp)
                d.devices.filter{it.active}.take(3).forEach { dev ->
                    DeviceCard(dev, customNames[dev.mac.uppercase()]) { detail = dev } }
            }
        }
        if (tab == 0) item(key = "live", contentType = "live") {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.live_throughput), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(stringResource(R.string.live_throughput_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.download), liveDown, DownloadSky)
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), liveUp, UploadViolet)
                    }
                }
            }
        }
        if (tab == 3) item(key = "usage", contentType = "usage") {
            UsageCard(homeUsage, phoneUsage, onGrantUsage, onRefresh)
        }
        if (tab == 1) item(key="search", contentType="search") {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(query, {query=it}, singleLine=true, modifier=Modifier.fillMaxWidth(),
                    placeholder={Text(stringResource(R.string.search_devices))},
                    leadingIcon={Icon(Icons.Filled.Search, null)}, shape=RoundedCornerShape(12.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(stringResource(R.string.filter_all_count, d.devices.size),
                        stringResource(R.string.filter_online, online),
                        stringResource(R.string.filter_offline, d.devices.size-online)).forEachIndexed { i,label ->
                        FilterChip(selected=filter==i, onClick={filter=i}, label={Text(label)}, colors=FilterChipDefaults.filterChipColors(selectedContainerColor=WifiBlue.copy(alpha=0.18f), selectedLabelColor=WifiBlue), border=FilterChipDefaults.filterChipBorder(enabled=true, selected=filter==i, selectedBorderColor=WifiBlue, borderColor=MaterialTheme.colorScheme.outlineVariant)) }
                }
            }
        }
        val shown = d.devices.filter { (filter==0 || (filter==1)==it.active) &&
            (query.isBlank() || it.name.contains(query,true) || it.ip.contains(query) || it.mac.contains(query,true) ||
             (customNames[it.mac.uppercase()]?.contains(query,true)==true)) }
        if (tab == 1 && shown.isEmpty()) item { Text(stringResource(R.string.no_devices)) }
        if (tab == 1 && shown.any{it.active}) item { Text(stringResource(R.string.online), fontWeight=FontWeight.Bold, fontSize=18.sp, color=DataGreen) }
        if (tab == 1) items(shown.filter{it.active}, key={it.mac.ifBlank{it.ip+it.name}}, contentType={"device"}) { dev ->
            DeviceCard(dev, customNames[dev.mac.uppercase()]) { detail = dev } }
        if (tab == 1 && shown.any{!it.active}) item { Text(stringResource(R.string.offline), fontWeight=FontWeight.Bold, fontSize=18.sp, color=MaterialTheme.colorScheme.onSurfaceVariant) }
        if (tab == 1) items(shown.filter{!it.active}, key={it.mac.ifBlank{it.ip+it.name}}, contentType={"device"}) { dev ->
            DeviceCard(dev, customNames[dev.mac.uppercase()]) { detail = dev } }
        if (tab == 1) item {
            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.logout))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    detail?.let { dev ->
        val ctx = LocalContext.current
        ModalBottomSheet(onDismissRequest={detail=null},
            containerColor=MaterialTheme.colorScheme.surface.copy(alpha=0.96f)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=24.dp).padding(bottom=32.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(customNames[dev.mac.uppercase()] ?: dev.name, fontWeight=FontWeight.Bold, fontSize=20.sp,
                    color=if(dev.active) DataGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(if(dev.active) R.string.online else R.string.offline),
                    color=if(dev.active) DataGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(dev.name); Text(dev.ip); Text(dev.mac); if(dev.iface.isNotBlank()) Text(dev.iface)
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick={
                        val cm=ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("device", dev.mac)) }){Text(stringResource(R.string.copy))}
                    Button(onClick={renaming=dev; detail=null}, colors=ButtonDefaults.buttonColors(containerColor=WifiBlue)){Text(stringResource(R.string.rename_device))}
                }
            }
        }
    }
    renaming?.let { dev ->
        RenameDialog(dev, customNames[dev.mac.uppercase()] ?: "",
            onDismiss = { renaming = null },
            onSave = { name -> onRename(dev.mac, name); renaming = null })
    }
}

@Composable
private fun SpeedBox(modifier: Modifier, label: String, mbps: Double?, accent: Color) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        Text(mbps?.let { "%.1f".format(it) } ?: "—", fontSize = 30.sp, style=androidx.compose.ui.text.TextStyle(fontFeatureSettings="tnum"),
            fontWeight = FontWeight.Bold, color = accent)
        Text("Mbps", color = accent)
    }
}

private fun formatUptime(sec: Long): String {
    val d = sec / 86400; val h = (sec % 86400) / 3600; val m = (sec % 3600) / 60
    return when { d > 0 -> "${d}d ${h}h"; h > 0 -> "${h}h ${m}m"; else -> "${m}m" }
}


@Composable
private fun DeviceCard(dev: Device, customName: String?, onRename: () -> Unit) {
    val accent = if (dev.active) DataGreen
        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    Card(shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(11.dp).clip(CircleShape).background(accent))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(customName ?: dev.name, fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(customName?.let { dev.name }, dev.ip, dev.mac, dev.iface)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = 0.15f)) {
                Text(stringResource(if (dev.active) R.string.online else R.string.offline),
                    color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
            IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Edit, stringResource(R.string.rename_device),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        }
    }
}

@Composable
private fun RenameDialog(dev: Device, current: String, onDismiss: () -> Unit,
                         onSave: (String) -> Unit) {
    var name by remember(dev.mac) { mutableStateOf(current) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_device)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(dev.name, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(name, { name = it },
                    label = { Text(stringResource(R.string.device_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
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
        })
}


@Composable
private fun UsageCard(home: UsagePair?, phone: Pair<UsagePair, UsagePair>?,
                      onGrantUsage: () -> Unit, onRefresh: () -> Unit = {}) {
    Card(shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.home_usage), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (home == null) { Text(stringResource(R.string.usage_empty_hint),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), lineHeight=20.sp)
                OutlinedButton(onClick=onRefresh){Text(stringResource(R.string.check_again))} }
            else UsageRows(home, WifiBlue)
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            Text(stringResource(R.string.phone_usage), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (phone == null) {
                Text(stringResource(R.string.grant_usage_hint),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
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
            Text(stringResource(R.string.today),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(formatBytes(u.todayBytes), fontSize = 22.sp,
                fontWeight = FontWeight.Bold, color = accent, maxLines = 1, softWrap = false)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.this_month),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(formatBytes(u.monthBytes), fontSize = 22.sp,
                fontWeight = FontWeight.Bold, color = accent, maxLines = 1, softWrap = false)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
    else -> "$bytes B"
}

@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    val items = listOf(
        Icons.Filled.Home to R.string.tab_home,
        Icons.Filled.Devices to R.string.tab_devices,
        Icons.Filled.Wifi to R.string.wifi,
        Icons.Filled.BarChart to R.string.tab_usage,
        Icons.Filled.Settings to R.string.tab_settings)
    Spacer(Modifier.height(12.dp))
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface.copy(alpha=0.88f),
        shadowElevation = 0.dp, border=androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha=0.7f)), modifier = Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically) {
            items.forEachIndexed { i, (icon, label) ->
                val sel = tab == i
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .clickableNoRipple { onTab(i) }.padding(vertical = 4.dp)) {
                    Box(Modifier.size(30.dp).clip(CircleShape)
                            .background(if (sel) WifiBlue else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, stringResource(label), modifier = Modifier.size(20.dp),
                            tint = if (sel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(stringResource(label), fontSize = 12.sp, maxLines = 1, softWrap = false,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        color = if (sel) WifiBlue else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        indication = null, onClick = onClick)
