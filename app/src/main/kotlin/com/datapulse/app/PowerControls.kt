package com.datapulse.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.datapulse.app.router.ConfigDriftStore
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.NeighborAp
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue

/**
 * Compact power-control strip rendered on the Home dashboard:
 * - Config Drift alert (detects external router modifications vs saved baseline)
 * - Security Shield Bar (1-tap Firewall High, Disable DMZ, Port Forwarding status)
 * - Quick Wi-Fi Lockdown (1-tap cap MaxClients to current online count or restore 32)
 */
@Composable
internal fun PowerControlStrip(
    d: Dashboard,
    onlineCount: Int,
    onApplyWifi: (WifiSettings, String) -> Unit,
    onSetFirewallHigh: () -> Unit,
    onDisableDmz: () -> Unit,
) {
    val ctx = LocalContext.current
    val driftStore = remember(ctx) { ConfigDriftStore(ctx) }
    var acceptedTick by remember { mutableStateOf(0) }
    val diffs = remember(d.wifi, d.security, acceptedTick) {
        driftStore.detect(d.wifi, d.security)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Config Drift Alert Banner
        if (diffs.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WarningAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.power_drift_title, diffs.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = WarningAmber,
                        fontWeight = FontWeight.Bold,
                    )
                    diffs.take(4).forEach { item ->
                        Text(
                            "${item.field}: ${item.expected} → ${item.actual}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (d.wifi != null && diffs.any { it.field in setOf("SSID", "Channel", "Mode", "Power", "Hidden", "MaxClients") }) {
                            Button(
                                onClick = {
                                    onApplyWifi(driftStore.baselineWifi(d.wifi), "")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                            ) {
                                Text(stringResource(R.string.power_drift_rollback), maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                driftStore.saveBaseline(d.wifi, d.security)
                                acceptedTick++
                            },
                        ) {
                            Text(stringResource(R.string.power_drift_accept), maxLines = 1)
                        }
                    }
                }
            }
        }

        // 2. Security Shield Bar + 1-Tap Wi-Fi Lockdown
        val sec = d.security
        val fwd = d.forwarding
        val wifi = d.wifi
        val fwHigh = sec?.firewallLevel?.equals("High", ignoreCase = true) == true
        val dmzOn = sec?.dmzEnabled == true
        val exposedFwd = fwd?.enabledCount ?: 0
        val isLocked = wifi != null && wifi.maxClients <= onlineCount.coerceAtLeast(1) && wifi.maxClients < 32

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.power_shield_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Firewall pill
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = (if (fwHigh) DataGreen else WarningAmber).copy(alpha = 0.12f),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                stringResource(R.string.power_fw_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                sec?.firewallLevel?.ifBlank { "—" } ?: "—",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (fwHigh) DataGreen else WarningAmber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    // DMZ pill
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = (if (dmzOn) MaterialTheme.colorScheme.error else DataGreen).copy(alpha = 0.12f),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                "DMZ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (dmzOn) "ON" else "OFF",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (dmzOn) MaterialTheme.colorScheme.error else DataGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    // Forwarding pill
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = (if (exposedFwd > 0) WarningAmber else DataGreen).copy(alpha = 0.12f),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                stringResource(R.string.power_fwd_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "$exposedFwd",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (exposedFwd > 0) WarningAmber else DataGreen,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // 1-tap remediation / lockdown actions
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (wifi != null) {
                        if (isLocked) {
                            OutlinedButton(onClick = { onApplyWifi(wifi.copy(maxClients = 32), "") }) {
                                Text(stringResource(R.string.power_wifi_unlock), maxLines = 1)
                            }
                        } else {
                            Button(
                                onClick = {
                                    val cap = onlineCount.coerceIn(1, 31)
                                    onApplyWifi(wifi.copy(maxClients = cap), "")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                            ) {
                                Text(stringResource(R.string.power_wifi_lock, onlineCount.coerceIn(1, 31)), maxLines = 1)
                            }
                        }
                    }
                    if (sec != null && !fwHigh) {
                        Button(
                            onClick = onSetFirewallHigh,
                            colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                        ) {
                            Text(stringResource(R.string.power_set_fw_high), maxLines = 1)
                        }
                    }
                    if (dmzOn) {
                        Button(
                            onClick = onDisableDmz,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(stringResource(R.string.dmz_disable), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2.4 GHz Neighbor Channel Congestion Chart (CH 1–13) with 1-tap switch to best non-overlapping channel (1, 6, or 11).
 */
@Composable
internal fun NeighborChannelChart(
    aps: List<NeighborAp>,
    wifi: WifiSettings?,
    onApplyChannel: (Int) -> Unit,
) {
    if (aps.isEmpty()) return
    val counts = remember(aps) {
        IntArray(14).apply {
            for (ap in aps) {
                if (ap.channel in 1..13) this[ap.channel]++
            }
        }
    }
    val bestChannel = remember(counts) {
        // Pick least congested non-overlapping channel (1, 6, 11) weighted by nearby overlap
        listOf(1, 6, 11).minByOrNull { ch ->
            var load = 0
            for (n in 1..13) {
                val dist = kotlin.math.abs(n - ch)
                if (dist <= 2) load += counts[n] * (3 - dist)
            }
            load
        } ?: 6
    }
    val maxCount = remember(counts) { (1..13).maxOf { counts[it] }.coerceAtLeast(1) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.power_ch_chart_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.channel_advice_body, bestChannel),
                    style = MaterialTheme.typography.labelSmall,
                    color = DataGreen,
                )
            }
            Row(
                Modifier.fillMaxWidth().height(44.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (ch in 1..13) {
                    val c = counts[ch]
                    val frac = (c.toFloat() / maxCount.toFloat()).coerceIn(if (c > 0) 0.18f else 0.08f, 1f)
                    val isBest = ch == bestChannel
                    val isCurrent = wifi?.channel == ch.toString()
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(frac)
                                    .background(
                                        color = when {
                                            isBest -> DataGreen
                                            isCurrent -> WifiBlue
                                            c >= 3 -> WarningAmber
                                            else -> MaterialTheme.colorScheme.outlineVariant
                                        },
                                        shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                    ),
                            )
                        }
                        Text(
                            "$ch",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBest) DataGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (isBest || isCurrent) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            if (wifi != null && wifi.channel != bestChannel.toString()) {
                Button(
                    onClick = { onApplyChannel(bestChannel) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = DataGreen),
                ) {
                    Text(stringResource(R.string.power_ch_apply, bestChannel))
                }
            }
        }
    }
}

/**
 * 1-tap Parental Control preset chips for common distracting domains (uses existing addUrlFilter safely).
 */
@Composable
internal fun ParentalQuickPresets(
    busy: Boolean,
    urlFull: Boolean,
    onBlockDomain: (String) -> Unit,
) {
    if (urlFull) return
    val presets = listOf(
        "TikTok" to "tiktok.com",
        "Facebook" to "facebook.com",
        "Instagram" to "instagram.com",
        "YouTube" to "youtube.com",
        "X / Twitter" to "x.com",
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.power_parental_presets),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { (label, domain) ->
                FilterChip(
                    selected = false,
                    enabled = !busy,
                    onClick = { onBlockDomain(domain) },
                    label = { Text("+ $label") },
                )
            }
        }
    }
}
