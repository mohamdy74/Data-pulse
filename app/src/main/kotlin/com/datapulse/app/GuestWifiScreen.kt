package com.datapulse.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.datapulse.app.router.GuestReminderStore
import com.datapulse.app.router.GuestReminderWorker
import com.datapulse.app.router.GuestSsidSettings
import com.datapulse.app.router.GuestWifiProtocol
import com.datapulse.app.router.RouterClient
import com.datapulse.app.router.SecureStore
import com.datapulse.app.router.SsidMacFilter
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Self-contained Guest Network (SSID2) & Per-SSID MAC Filter (SSID1/SSID2) panel.
 * Uses only verified HG630 V2 endpoints (/api/ntwk/wlan_ssids, /api/ntwk/wlaneffect, /api/ntwk/wlanfilterone).
 * NOTE: QoS / bandwidth rate limiting does NOT exist in this firmware — no fake speed controls.
 */
@Composable
internal fun GuestWifiCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(ctx) { SecureStore(ctx) }

    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var guest by remember { mutableStateOf<GuestSsidSettings?>(null) }
    var filters by remember { mutableStateOf<List<SsidMacFilter>>(emptyList()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isErr by remember { mutableStateOf(false) }

    // Editable fields for SSID2
    var editEnable by remember { mutableStateOf(false) }
    var editSsid by remember { mutableStateOf("") }
    var editPass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var editMax by remember { mutableStateOf("8") }
    var editIsolate by remember { mutableStateOf(true) }
    var editHide by remember { mutableStateOf(false) }
    var confirmGuest by remember { mutableStateOf(false) }

    // Per-SSID MAC filter UI state
    var selectedFilterIdx by remember { mutableStateOf(0) }
    var newMacInput by remember { mutableStateOf("") }
    var confirmFilter by remember { mutableStateOf<SsidMacFilter?>(null) }

    // Local reminder timer
    var reminderEndMs by remember { mutableStateOf(GuestReminderStore.deadlineMs(ctx)) }

    fun loadAll() {
        if (loading) return
        loading = true
        statusMsg = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val pass = store.password() ?: return@withContext null
                val client = RouterClient(store.ip(), store.endpoint()) { store.saveEndpoint(it) }
                val g = client.fetchGuestSsid(store.user(), pass)
                val f = client.fetchSsidMacFilters(store.user(), pass)
                g to f
            }
            loading = false
            if (result == null) {
                isErr = true
                statusMsg = ctx.getString(R.string.guest_err_login)
            } else {
                val (g, f) = result
                guest = g
                filters = f
                if (g != null) {
                    editEnable = g.enable
                    editSsid = g.ssid
                    editMax = g.maxClients.toString()
                    editIsolate = g.isolateControl
                    editHide = g.hideBroadcast
                }
            }
        }
    }

    LaunchedEffect(Unit) { loadAll() }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.guest_ssid_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { loadAll() }, enabled = !loading && !busy) {
                    Text(stringResource(R.string.refresh))
                }
            }

            // Honest firmware notice (no fake QoS/rate-limit)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = WifiBlue.copy(alpha = 0.10f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.guest_no_qos_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }

            if (loading || busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            // Guest SSID2 editor
            if (guest != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.guest_enable_label), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = editEnable, onCheckedChange = { editEnable = it }, enabled = !busy)
                }

                OutlinedTextField(
                    value = editSsid,
                    onValueChange = { editSsid = it },
                    label = { Text(stringResource(R.string.ssid_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = editPass,
                    onValueChange = { editPass = it },
                    label = { Text(stringResource(R.string.wifi_password)) },
                    placeholder = { Text(stringResource(R.string.keep_password)) },
                    singleLine = true,
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showPass = !showPass }) {
                            Text(stringResource(if (showPass) R.string.hide_password else R.string.show_password))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = editMax,
                    onValueChange = { v -> editMax = v.filter { it.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.max_clients)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.guest_isolate_label), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = editIsolate, onCheckedChange = { editIsolate = it }, enabled = !busy)
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.hide_ssid), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = editHide, onCheckedChange = { editHide = it }, enabled = !busy)
                }

                Button(
                    onClick = {
                        val trimmedSsid = editSsid.trim()
                        val passOk = editPass.isEmpty() || editPass.length >= 8
                        val maxOk = (editMax.toIntOrNull() ?: 0) in 1..32
                        if (trimmedSsid.isEmpty()) {
                            isErr = true; statusMsg = ctx.getString(R.string.ssid_error)
                        } else if (!passOk) {
                            isErr = true; statusMsg = ctx.getString(R.string.pass_error)
                        } else if (!maxOk) {
                            isErr = true; statusMsg = ctx.getString(R.string.max_range)
                        } else {
                            confirmGuest = true
                        }
                    },
                    enabled = !busy && !loading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                ) {
                    Text(stringResource(R.string.guest_apply_btn))
                }

                // Local auto-disable reminder timer
                if (reminderEndMs > 0L) {
                    val fmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.guest_timer_active, fmt.format(Date(reminderEndMs))),
                            style = MaterialTheme.typography.labelSmall,
                            color = DataGreen,
                        )
                        TextButton(onClick = {
                            GuestReminderWorker.cancel(ctx)
                            reminderEndMs = 0L
                        }) {
                            Text(stringResource(R.string.guest_timer_cancel))
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(1, 2, 4).forEach { hrs ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    GuestReminderWorker.schedule(ctx, hrs)
                                    reminderEndMs = GuestReminderStore.deadlineMs(ctx)
                                },
                                label = { Text(stringResource(R.string.guest_timer_set, hrs)) },
                            )
                        }
                    }
                }
            }

            // Per-SSID MAC filter section (SSID1 & SSID2)
            if (filters.isNotEmpty()) {
                val idx = selectedFilterIdx.coerceIn(0, filters.lastIndex)
                val currentFilter = filters[idx]

                Text(
                    stringResource(R.string.macfilter_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    filters.forEachIndexed { i, f ->
                        FilterChip(
                            selected = i == idx,
                            onClick = { selectedFilterIdx = i },
                            label = { Text(f.ssidLabel) },
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.macfilter_enable), style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = currentFilter.enabled,
                        enabled = !busy,
                        onCheckedChange = { on ->
                            confirmFilter = currentFilter.copy(enabled = on)
                        },
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = currentFilter.policy == 0,
                        enabled = !busy,
                        onClick = { confirmFilter = currentFilter.copy(policy = 0) },
                        label = { Text(stringResource(R.string.macfilter_block)) },
                    )
                    FilterChip(
                        selected = currentFilter.policy == 1,
                        enabled = !busy,
                        onClick = { confirmFilter = currentFilter.copy(policy = 1) },
                        label = { Text(stringResource(R.string.macfilter_allow)) },
                    )
                }

                // Existing MACs list
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (currentFilter.macs.isEmpty()) {
                        Text(
                            stringResource(R.string.macfilter_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        currentFilter.macs.forEach { mac ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(mac, style = MaterialTheme.typography.labelMedium)
                                    TextButton(
                                        onClick = {
                                            confirmFilter = currentFilter.copy(macs = currentFilter.macs - mac)
                                        },
                                        enabled = !busy,
                                    ) {
                                        Text(stringResource(R.string.macfilter_remove), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }

                // Add MAC
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newMacInput,
                        onValueChange = { newMacInput = it.uppercase().take(17) },
                        placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        enabled = !busy && currentFilter.macs.size < GuestWifiProtocol.MAX_MAC_FILTERS,
                        onClick = {
                            val m = newMacInput.trim().uppercase()
                            if (!GuestWifiProtocol.isValidMac(m)) {
                                isErr = true
                                statusMsg = ctx.getString(R.string.macfilter_invalid)
                            } else {
                                confirmFilter = currentFilter.copy(macs = (currentFilter.macs + m).distinct())
                                newMacInput = ""
                            }
                        },
                    ) {
                        Text(stringResource(R.string.macfilter_add))
                    }
                }
            }

            if (statusMsg != null) {
                Text(
                    statusMsg!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isErr) MaterialTheme.colorScheme.error else DataGreen,
                )
            }
        }
    }

    // Confirmation Dialog: Guest SSID2
    if (confirmGuest && guest != null) {
        AlertDialog(
            onDismissRequest = { confirmGuest = false },
            title = { Text(stringResource(R.string.guest_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.guest_confirm_body,
                        editSsid.trim(),
                        if (editEnable) "ON" else "OFF",
                        editMax.toIntOrNull() ?: 8,
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmGuest = false
                    busy = true
                    statusMsg = null
                    val target = guest!!.copy(
                        ssid = editSsid.trim(),
                        enable = editEnable,
                        maxClients = (editMax.toIntOrNull() ?: 8).coerceIn(1, 32),
                        isolateControl = editIsolate,
                        hideBroadcast = editHide,
                    )
                    val psk = editPass
                    editPass = "" // Clear from UI state immediately
                    scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            val pass = store.password() ?: return@withContext "login required"
                            val client = RouterClient(store.ip(), store.endpoint()) { store.saveEndpoint(it) }
                            client.applyGuestSsid(store.user(), pass, target, psk)
                        }
                        busy = false
                        if (err == null) {
                            isErr = false
                            statusMsg = ctx.getString(R.string.guest_applied_ok)
                            guest = target
                        } else {
                            isErr = true
                            statusMsg = ctx.getString(R.string.apply_failed, err)
                        }
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmGuest = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Confirmation Dialog: MAC Filter
    confirmFilter?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmFilter = null },
            title = { Text(stringResource(R.string.macfilter_confirm_title, target.ssidLabel)) },
            text = {
                Text(
                    stringResource(
                        R.string.macfilter_confirm_body,
                        if (target.enabled) "ON" else "OFF",
                        stringResource(if (target.isAllowList) R.string.macfilter_allow else R.string.macfilter_block),
                        target.macs.size,
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmFilter = null
                    busy = true
                    statusMsg = null
                    scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            val pass = store.password() ?: return@withContext "login required"
                            val client = RouterClient(store.ip(), store.endpoint()) { store.saveEndpoint(it) }
                            client.applySsidMacFilter(store.user(), pass, target)
                        }
                        busy = false
                        if (err == null) {
                            isErr = false
                            statusMsg = ctx.getString(R.string.macfilter_ok)
                            filters = filters.map { if (it.id == target.id) target else it }
                        } else {
                            isErr = true
                            statusMsg = ctx.getString(R.string.apply_failed, err)
                        }
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmFilter = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
