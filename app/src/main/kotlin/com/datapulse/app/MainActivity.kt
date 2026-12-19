package com.datapulse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.RouterClient
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.SecureStore
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.DataPulseTheme
import com.datapulse.app.ui.theme.WifiBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    fun connect(ip: String, user: String, pass: String, save: Boolean) {
        loading = true; error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { RouterClient(ip).fetch(user, pass) }
            loading = false
            when (result) {
                is RouterResult.Ok -> { dashboard = result.dashboard; if (save) store.save(ip, user, pass) }
                is RouterResult.Fail -> error = result
            }
        }
    }
    LaunchedEffect(Unit) {
        store.password()?.let { connect(store.ip(), store.user(), it, save = false) }
    }

    DataPulseTheme(darkTheme = dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Row {
                        if (dashboard != null) IconButton(onClick = {
                            store.password()?.let { connect(store.ip(), store.user(), it, false) }
                        }) { Icon(Icons.Filled.Refresh, stringResource(R.string.refresh)) }
                        IconButton(onClick = { darkTheme = !dark }) {
                            Icon(if (dark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                stringResource(R.string.dark_mode))
                        }
                    }
                }
                Text(stringResource(R.string.tagline),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f), fontSize = 16.sp)
                Spacer(Modifier.height(24.dp))
                val d = dashboard
                if (d == null) {
                    LoginCard(store, loading, error) { ip, u, p -> connect(ip, u, p, save = true) }
                } else {
                    DashboardView(d) { store.clear(); dashboard = null }
                }
            }
        }
    }
}

@Composable
private fun LoginCard(store: SecureStore, loading: Boolean, error: RouterResult.Fail?,
                      onConnect: (String, String, String) -> Unit) {
    var ip by remember { mutableStateOf(store.ip()) }
    var user by remember { mutableStateOf(store.user()) }
    var pass by remember { mutableStateOf("") }
    Card(shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.router_login), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(ip, { ip = it }, label = { Text(stringResource(R.string.router_ip)) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.username)) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.password)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            if (error != null) {
                Text(
                    stringResource(when (error.kind) {
                        RouterResult.Kind.BAD_CREDENTIALS -> R.string.bad_credentials
                        RouterResult.Kind.UNREACHABLE -> R.string.unreachable
                        RouterResult.Kind.UNKNOWN -> R.string.unknown_error
                    }), color = MaterialTheme.colorScheme.error)
                if (error.detail.isNotBlank()) Text(error.detail,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            Button(onClick = { onConnect(ip.trim(), user.trim(), pass) },
                enabled = !loading && pass.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (loading) R.string.connecting else R.string.connect))
            }
            Text(stringResource(R.string.login_hint),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun DashboardView(d: Dashboard, onLogout: () -> Unit) {
    val online = d.devices.count { it.active }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.dsl_line) + (d.dslStatus?.let { " · $it" } ?: ""),
                        fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.download), d.downMbps, WifiBlue)
                        SpeedBox(Modifier.weight(1f), stringResource(R.string.upload), d.upMbps, DataGreen)
                    }
                    d.downMaxMbps?.let { Text(stringResource(R.string.max_rate, "%.1f".format(it)),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) }
                    d.uptimeSec?.let { Text(stringResource(R.string.uptime, formatUptime(it)),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) }
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Wifi, stringResource(R.string.wifi), tint = WifiBlue)
                        Spacer(Modifier.width(10.dp))
                        Text(d.ssid ?: stringResource(R.string.wifi), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    if (d.ssid == null) Text(stringResource(R.string.wifi_unknown),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    d.channel?.let { Text(stringResource(R.string.channel, it)) }
                    d.wifiMode?.let { Text(stringResource(R.string.mode, it)) }
                }
            }
        }
        item {
            Text("${stringResource(R.string.devices)} · $online/${d.devices.size}",
                fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        if (d.devices.isEmpty()) item { Text(stringResource(R.string.no_devices)) }
        items(d.devices) { dev ->
            Card(shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(dev.name, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(if (dev.active) R.string.online else R.string.offline),
                            color = if (dev.active) DataGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    }
                    Text(listOf(dev.ip, dev.mac, dev.iface).filter { it.isNotBlank() }.joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), fontSize = 13.sp)
                }
            }
        }
        item {
            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.logout))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SpeedBox(modifier: Modifier, label: String, mbps: Double?, accent: Color) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        Text(mbps?.let { "%.1f".format(it) } ?: "—", fontSize = 30.sp,
            fontWeight = FontWeight.Bold, color = accent)
        Text("Mbps", color = accent)
    }
}

private fun formatUptime(sec: Long): String {
    val d = sec / 86400; val h = (sec % 86400) / 3600; val m = (sec % 3600) / 60
    return when { d > 0 -> "${d}d ${h}h"; h > 0 -> "${h}h ${m}m"; else -> "${m}m" }
}
