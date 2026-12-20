package com.datapulse.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.datapulse.app.router.WifiSettings
import com.datapulse.app.ui.theme.DataGreen
import com.datapulse.app.ui.theme.WarningAmber
import com.datapulse.app.ui.theme.WifiBlue
import com.datapulse.app.ui.theme.ltrNum
import kotlinx.coroutines.delay

private val WIFI_CHANNELS = listOf("Auto") + (1..13).map { it.toString() }
private val WIFI_POWERS = listOf("25%", "50%", "75%", "100%")
private val WIFI_MODES = listOf("802.11b/g/n", "802.11b/g", "802.11g", "802.11b")
private val WIFI_RATES = listOf("Auto") + (1..54).map { it.toString() }

@Composable
private fun FieldLabel(label: String, sub: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
        if (sub != null) Text(
            sub,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.5.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
fun PrettyDropdown(
    label: String,
    sub: String,
    hintInside: String,
    value: String,
    options: List<String>,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(label, sub)
        Box {
            Row(
                Modifier.fillMaxWidth().height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { open = true }
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(value, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = WifiBlue,
                    modifier = Modifier.size(22.dp)
                )
            }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(0.86f).heightIn(max = 360.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                options.forEach { opt ->
                    val isSelected = opt == value
                    DropdownMenuItem(
                        text = {
                            Text(
                                opt,
                                fontSize = 16.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) WifiBlue else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = { onPick(opt); open = false },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/** Dots everywhere except the last typed char, shown briefly while typing. */
private class LastCharVisibleTransformation(private val showLast: Boolean) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val len = raw.length
        val sb = StringBuilder(len)
        val last = len - 1
        for (i in 0 until len) {
            sb.append(if (showLast && i == last) raw[i] else '•')
        }
        return TransformedText(AnnotatedString(sb.toString()), OffsetMapping.Identity)
    }
}

@Composable
fun PrettyField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    password: Boolean = false,
    placeholder: String = "",
    trailingLabel: String = "",
    enabled: Boolean = true,
) {
    var show by remember { mutableStateOf(false) }
    var lastVisible by remember { mutableStateOf(false) }
    LaunchedEffect(value) {
        if (password && value.isNotEmpty()) {
            lastVisible = true
            delay(800)
            lastVisible = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(label)
        Row(
            Modifier.fillMaxWidth().height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        placeholder,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                        maxLines = 1
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    enabled = enabled,
                    singleLine = true,
                    visualTransformation = when {
                        !password || show -> VisualTransformation.None
                        else -> LastCharVisibleTransformation(lastVisible)
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (password) KeyboardType.Password else KeyboardType.Text
                    ),
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    cursorBrush = SolidColor(WifiBlue),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (password) {
                Text(
                    stringResource(if (show) R.string.hide_password else R.string.show_password),
                    color = WifiBlue,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier.clickable { show = !show }.padding(start = 12.dp)
                )
            } else if (trailingLabel.isNotEmpty()) {
                Text(
                    trailingLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@Composable
fun WifiSettingsScreen(
    initial: WifiSettings,
    busy: Boolean,
    message: String?,
    channelAdvice: com.datapulse.app.router.ChannelAdvice? = null,
    onBack: () -> Unit,
    onApply: (WifiSettings, String) -> Unit,
    topContent: @Composable ColumnScope.() -> Unit = {},
) {
    var ssid by remember(initial.endpoint, initial.ssid) { mutableStateOf(initial.ssid) }
    var pass by remember { mutableStateOf("") }
    var hide by remember(initial.endpoint, initial.hideSsid) { mutableStateOf(initial.hideSsid) }
    var channel by remember(initial.endpoint, initial.channel) { mutableStateOf(initial.channel) }
    var power by remember(initial.endpoint, initial.power) { mutableStateOf(initial.power) }
    var mode by remember(initial.endpoint, initial.mode) { mutableStateOf(initial.mode) }
    var maxClients by remember(initial.endpoint, initial.maxClients) { mutableStateOf(initial.maxClients) }
    var rate by remember(initial.endpoint, initial.rate) { mutableStateOf(initial.rate) }
    var maxText by remember(initial.endpoint, initial.maxClients) { mutableStateOf(initial.maxClients.toString()) }
    var confirm by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    val want = remember(initial, ssid, channel, mode, power, hide, maxClients, rate) {
        initial.copy(
            ssid = ssid.trim(),
            channel = channel,
            mode = mode,
            power = power,
            hideSsid = hide,
            maxClients = maxClients,
            rate = rate
        )
    }
    val dirty = !want.sameEditableFields(initial) || pass.isNotEmpty()
    val ssidErr = ssid.isBlank()
    val passErr = pass.isNotEmpty() && pass.length < 8

    fun resetForm() {
        ssid = initial.ssid
        pass = ""
        hide = initial.hideSsid
        channel = initial.channel
        power = initial.power
        mode = initial.mode
        maxClients = initial.maxClients
        maxText = initial.maxClients.toString()
        rate = initial.rate
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        item(key = "wifi_body") {
            Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        topContent()
        Text(
            stringResource(R.string.wifi_subtitle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.5.sp
        )
        Text(stringResource(R.string.section_network), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        SectionCard {
            PrettyField(stringResource(R.string.ssid_label), ssid, { ssid = it })
            PrettyField(
                stringResource(R.string.wifi_password),
                pass,
                { pass = it },
                password = true,
                placeholder = "••••••••••"
            )
            if (ssidErr) Text(stringResource(R.string.ssid_error), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            if (passErr) Text(stringResource(R.string.pass_error), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }

        Text(stringResource(R.string.section_visibility), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        SectionCard {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.hide_ssid), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        stringResource(R.string.hide_ssid_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp
                    )
                }
                Switch(
                    checked = hide,
                    onCheckedChange = { hide = it },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = WifiBlue,
                        checkedThumbColor = Color.White,
                        uncheckedThumbColor = Color(0xFF94A3B8),
                        uncheckedTrackColor = Color(0xFF2A2A36),
                        uncheckedBorderColor = Color(0xFF475569)
                    )
                )
            }
        }

        Text(stringResource(R.string.section_radio), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (channelAdvice != null) {
            Surface(shape = RoundedCornerShape(16.dp), color = WifiBlue.copy(alpha = 0.12f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.channel_advice_title), color = WifiBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(stringResource(R.string.channel_advice_body, channelAdvice.recommended),
                        color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                    if (!channelAdvice.crowdedNote.isNullOrBlank()) {
                        Text(channelAdvice.crowdedNote, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
        }
        SectionCard {
            PrettyDropdown(
                stringResource(R.string.channel_label),
                stringResource(R.string.channel_hint, initial.channel),
                stringResource(R.string.channel_inside),
                channel,
                WIFI_CHANNELS
            ) { channel = it }
        }
        val chevronRot by animateFloatAsState(
            targetValue = if (showAdvanced) 180f else 0f,
            animationSpec = tween(180),
            label = "adv_chevron",
        )
        Card(
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(0.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { showAdvanced = !showAdvanced }
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.advanced_radio), fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                    Text(
                        stringResource(if (showAdvanced) R.string.collapse else R.string.expand),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.5.sp,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = WifiBlue,
                    modifier = Modifier.size(20.dp).rotate(chevronRot),
                )
            }
        }
        AnimatedVisibility(visible = showAdvanced) {
            Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        SectionCard {
            PrettyDropdown(
                stringResource(R.string.power_label),
                stringResource(R.string.power_hint),
                stringResource(R.string.power_inside),
                power,
                WIFI_POWERS
            ) { power = it }
            PrettyDropdown(
                stringResource(R.string.mode_label),
                stringResource(R.string.mode_hint, initial.mode),
                stringResource(R.string.mode_inside),
                mode,
                WIFI_MODES
            ) { mode = it }
            if (mode == "802.11g" || mode == "802.11b") {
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
            PrettyDropdown(
                stringResource(R.string.rate_label),
                stringResource(R.string.rate_hint, initial.rate),
                "",
                rate,
                WIFI_RATES
            ) { rate = it }
        }
        SectionCard {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.max_clients), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        stringResource(R.string.max_range),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.width(128.dp).height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable {
                            if (maxClients > 1) { maxClients--; maxText = maxClients.toString() }
                        }
                    ) {
                        Text("−", fontSize = 22.sp, color = WifiBlue, fontWeight = FontWeight.Bold)
                    }
                    BasicTextField(
                        value = maxText,
                        onValueChange = { v ->
                            val digits = v.filter { it.isDigit() }.take(2)
                            maxText = digits
                            digits.toIntOrNull()?.let { maxClients = it.coerceIn(1, 32) }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center
                        ).ltrNum(),
                        cursorBrush = SolidColor(WifiBlue),
                        modifier = Modifier.width(36.dp)
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable {
                            if (maxClients < 32) { maxClients++; maxText = maxClients.toString() }
                        }
                    ) {
                        Text("+", fontSize = 22.sp, color = WifiBlue, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
            }
        }

        if (message != null) {
            Text(
                if (message == "OK") stringResource(R.string.applied_ok)
                else stringResource(R.string.apply_failed, message),
                color = if (message == "OK") DataGreen else MaterialTheme.colorScheme.error,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (dirty && !busy) {
                OutlinedButton(
                    onClick = { resetForm() },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(stringResource(R.string.reset_changes), fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = { confirm = true },
                enabled = !busy && dirty && !ssidErr && !passErr,
                shape = RoundedCornerShape(50),
                elevation = ButtonDefaults.buttonElevation(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WifiBlue),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    stringResource(if (busy) R.string.applying else if (!dirty) R.string.no_changes else R.string.apply_changes),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_wifi),
                    contentDescription = null,
                    tint = WifiBlue
                )
            },
            title = { Text(stringResource(R.string.confirm_title)) },
            text = {
                Text(
                    stringResource(R.string.confirm_body, want.ssid, want.channel, want.mode, want.power),
                    lineHeight = 22.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; onApply(want, pass) }) {
                    Text(stringResource(R.string.apply_changes), color = WifiBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
