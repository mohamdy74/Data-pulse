package com.datapulse.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.datapulse.app.router.WifiProfile
import com.datapulse.app.router.WifiProfileStore
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue
import java.util.UUID

/**
 * 1-tap customizable Wi-Fi Radio Profiles (Normal, Guest Mode 802.11b, Night, + custom).
 * Uses the existing POST /api/ntwk/WlanBasic write path via [onApplyWifi].
 */
@Composable
internal fun WifiProfilesCard(
    currentWifi: WifiSettings?,
    onApplyWifi: (WifiSettings, String) -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember(ctx) { WifiProfileStore(ctx) }
    var profiles by remember { mutableStateOf(store.loadAll()) }
    var activeId by remember { mutableStateOf(store.activeId()) }
    var pendingApply by remember { mutableStateOf<WifiProfile?>(null) }
    var editing by remember { mutableStateOf<WifiProfile?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.wprofile_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = {
                    isCreating = true
                    editing = WifiProfile(
                        id = "custom_${UUID.randomUUID().toString().take(8)}",
                        name = "",
                        mode = "802.11b",
                        power = "50%",
                        rate = "Auto",
                        maxClients = 8,
                        hideSsid = false,
                        isBuiltIn = false,
                    )
                }) {
                    Text(stringResource(R.string.wprofile_add))
                }
            }

            Text(
                stringResource(R.string.wprofile_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                profiles.forEach { p ->
                    val isActive = p.id == activeId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = (if (isActive) WifiBlue else MaterialTheme.colorScheme.surfaceVariant).copy(
                            alpha = if (isActive) 0.16f else 0.55f
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isActive) WifiBlue else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                p.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isActive) WifiBlue else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                p.shortSummary(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { pendingApply = p },
                                    enabled = currentWifi != null,
                                ) {
                                    Text(
                                        stringResource(if (isActive) R.string.wprofile_reapply else R.string.wprofile_apply),
                                        maxLines = 1,
                                    )
                                }
                                TextButton(onClick = {
                                    isCreating = false
                                    editing = p
                                }) {
                                    Text(stringResource(R.string.wprofile_edit), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Confirm apply dialog (warns about 5–10s reconnect + affects all devices on main SSID1)
    pendingApply?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingApply = null },
            title = { Text(stringResource(R.string.wprofile_confirm_title, target.name)) },
            text = {
                Text(
                    stringResource(
                        R.string.wprofile_confirm_body,
                        target.mode,
                        target.power,
                        target.rate,
                        target.maxClients,
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingApply = null
                        currentWifi?.let { w ->
                            store.setActiveId(target.id)
                            activeId = target.id
                            onApplyWifi(target.applyTo(w), "")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (target.mode == "802.11b") WarningAmber else DataGreen
                    ),
                ) { Text(stringResource(R.string.wprofile_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingApply = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Edit / Create custom profile dialog
    editing?.let { initial ->
        var name by remember(initial.id) { mutableStateOf(initial.name) }
        var mode by remember(initial.id) { mutableStateOf(initial.mode) }
        var power by remember(initial.id) { mutableStateOf(initial.power) }
        var rate by remember(initial.id) { mutableStateOf(initial.rate) }
        var maxStr by remember(initial.id) { mutableStateOf(initial.maxClients.toString()) }
        var hide by remember(initial.id) { mutableStateOf(initial.hideSsid) }

        AlertDialog(
            onDismissRequest = { editing = null },
            title = {
                Text(stringResource(if (isCreating) R.string.wprofile_add else R.string.wprofile_edit_title))
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(24) },
                        label = { Text(stringResource(R.string.wprofile_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(R.string.mode_label), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WifiProfile.AVAILABLE_MODES.forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                        }
                    }
                    Text(stringResource(R.string.power_label), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WifiProfile.AVAILABLE_POWERS.forEach { pw ->
                            FilterChip(selected = power == pw, onClick = { power = pw }, label = { Text(pw) })
                        }
                    }
                    Text(stringResource(R.string.rate_label), style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WifiProfile.AVAILABLE_RATES.forEach { r ->
                            FilterChip(selected = rate == r, onClick = { rate = r }, label = { Text(r) })
                        }
                    }
                    OutlinedTextField(
                        value = maxStr,
                        onValueChange = { v -> maxStr = v.filter { it.isDigit() }.take(2) },
                        label = { Text(stringResource(R.string.max_clients)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.hide_ssid), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = hide, onCheckedChange = { hide = it })
                    }
                    if (!isCreating && !initial.isBuiltIn) {
                        TextButton(onClick = {
                            profiles = store.delete(initial.id)
                            activeId = store.activeId()
                            editing = null
                        }) {
                            Text(stringResource(R.string.wprofile_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.trim().isNotEmpty() && (maxStr.toIntOrNull() ?: 0) in 1..32,
                    onClick = {
                        val saved = initial.copy(
                            name = name.trim(),
                            mode = mode,
                            power = power,
                            rate = rate,
                            maxClients = (maxStr.toIntOrNull() ?: 8).coerceIn(1, 32),
                            hideSsid = hide,
                        )
                        profiles = store.save(saved)
                        editing = null
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
