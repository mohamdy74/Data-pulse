package com.datapulse.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.ui.theme.WifiBlue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrettyDropdown(label: String, hint: String, value: String, options: List<String>,
                   onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
            OutlinedTextField(
                value = value, onValueChange = {}, readOnly = true, singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedBorderColor = WifiBlue,
                    unfocusedBorderColor = Color.Transparent),
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth())
            ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false },
                containerColor = MaterialTheme.colorScheme.surface) {
                options.forEach { opt ->
                    DropdownMenuItem(
                        text = { Text(opt, fontWeight = if (opt == value)
                            FontWeight.Bold else FontWeight.Normal,
                            color = if (opt == value) WifiBlue
                            else MaterialTheme.colorScheme.onSurface) },
                        onClick = { onPick(opt); open = false })
                }
            }
        }
    }
}

@Composable
fun PrettyField(label: String, value: String, onChange: (String) -> Unit,
                password: Boolean = false, placeholder: String = "") {
    var show by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        OutlinedTextField(value, onChange, singleLine = true,
            placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
            visualTransformation = if (password && !show)
                PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType =
                if (password) KeyboardType.Password else KeyboardType.Text),
            trailingIcon = if (password) ({ IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    stringResource(R.string.show_password), tint = WifiBlue) } }) else null,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedBorderColor = WifiBlue,
                unfocusedBorderColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
fun WifiSettingsScreen(initial: WifiSettings, busy: Boolean, message: String?,
                       onBack: () -> Unit,
                       onApply: (WifiSettings, String) -> Unit) {
    var ssid by remember(initial) { mutableStateOf(initial.ssid) }
    var pass by remember { mutableStateOf("") }
    var hide by remember(initial) { mutableStateOf(initial.hideSsid) }
    var channel by remember(initial) { mutableStateOf(initial.channel) }
    var power by remember(initial) { mutableStateOf(initial.power) }
    var mode by remember(initial) { mutableStateOf(initial.mode) }
    var maxClients by remember(initial) { mutableStateOf(initial.maxClients) }
    var confirm by remember { mutableStateOf(false) }
    val want = initial.copy(ssid = ssid.trim(), channel = channel, mode = mode,
        power = power, hideSsid = hide, maxClients = maxClients)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IconButton(onClick = onBack,
                        modifier = Modifier.clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)) {
                        Icon(Icons.Filled.ArrowBack, stringResource(R.string.back), tint = WifiBlue)
                    }
                    Column {
                        Text(stringResource(R.string.wifi_settings),
                            fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.wifi_subtitle),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { SectionCard {
                PrettyField(stringResource(R.string.ssid), ssid, { ssid = it })
                PrettyField(stringResource(R.string.wifi_password), pass, { pass = it },
                    password = true, placeholder = stringResource(R.string.keep_password))
            } }
            item { SectionCard {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.hide_ssid),
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(stringResource(R.string.hide_ssid_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    Switch(checked = hide, onCheckedChange = { hide = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = WifiBlue))
                }
            } }
            item { SectionCard {
                PrettyDropdown(stringResource(R.string.channel_label),
                    stringResource(R.string.channel_hint, initial.channel), channel,
                    listOf("Auto") + (1..13).map { it.toString() }) { channel = it }
            } }
            item { SectionCard {
                PrettyDropdown(stringResource(R.string.power_label),
                    stringResource(R.string.power_hint), power,
                    listOf("25%", "50%", "75%", "100%")) { power = it }
                PrettyDropdown(stringResource(R.string.mode_label),
                    stringResource(R.string.mode_hint, initial.mode), mode,
                    listOf("802.11b/g/n", "802.11b/g", "802.11g", "802.11b")) { mode = it }
            } }
            item { SectionCard {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.max_clients),
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(stringResource(R.string.max_clients_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 6.dp)) {
                        TextButton(onClick = { if (maxClients > 1) maxClients-- }) {
                            Text("−", fontSize = 20.sp, color = WifiBlue) }
                        Text("$maxClients", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        TextButton(onClick = { if (maxClients < 64) maxClients++ }) {
                            Text("+", fontSize = 20.sp, color = WifiBlue) }
                    }
                }
            } }
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(
                    containerColor = WifiBlue.copy(alpha = 0.14f))) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Info, null, tint = WifiBlue)
                        Text(stringResource(R.string.apply_note), lineHeight = 21.sp)
                    }
                }
            }
            if (message != null) item {
                Text(if (message == "OK") stringResource(R.string.applied_ok)
                     else stringResource(R.string.apply_failed, message),
                    color = if (message == "OK") com.datapulse.app.ui.theme.DataGreen
                            else MaterialTheme.colorScheme.error, lineHeight = 21.sp)
            }
            item {
                Button(onClick = { confirm = true }, enabled = !busy && ssid.isNotBlank(),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                    modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp,
                            color = Color.White)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(stringResource(if (busy) R.string.applying else R.string.apply_changes),
                        fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        icon = { Icon(Icons.Filled.Wifi, null, tint = WifiBlue) },
        title = { Text(stringResource(R.string.confirm_title)) },
        text = { Text(stringResource(R.string.confirm_body, want.ssid, want.channel,
            want.mode, want.power), lineHeight = 22.sp) },
        confirmButton = { TextButton(onClick = { confirm = false; onApply(want, pass) }) {
            Text(stringResource(R.string.apply_changes), color = WifiBlue,
                fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { confirm = false }) {
            Text(stringResource(R.string.cancel)) } })
}
