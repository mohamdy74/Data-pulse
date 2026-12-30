package com.datapulse.app

import android.app.Application
import android.net.TrafficStats
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.datapulse.app.router.BackgroundMonitorWorker
import com.datapulse.app.router.ChannelAdvice
import com.datapulse.app.router.CounterDelta
import com.datapulse.app.router.ChannelAdvisor
import com.datapulse.app.router.DailyUsagePoint
import com.datapulse.app.router.Dashboard
import com.datapulse.app.router.Device
import com.datapulse.app.router.DeviceHistoryStore
import com.datapulse.app.router.DeviceNames
import com.datapulse.app.router.DeviceTagsStore
import com.datapulse.app.router.SpeedTester
import com.datapulse.app.update.AppUpdater
import com.datapulse.app.update.UpdateInfo
import java.io.File
import com.datapulse.app.router.DisconnectEvent
import com.datapulse.app.router.PeakToday
import com.datapulse.app.router.FetchMode
import com.datapulse.app.router.GuestReminderStore
import com.datapulse.app.router.GuestReminderWorker
import com.datapulse.app.router.RouterDiagnosticsStore
import com.datapulse.app.router.RouterProfile
import com.datapulse.app.router.RouterProfilesStore
import com.datapulse.app.router.GatewayDetector
import com.datapulse.app.router.HomeUsageStore
import com.datapulse.app.router.NewDeviceAlert
import com.datapulse.app.router.PhoneUsage
import com.datapulse.app.router.PingChecker
import com.datapulse.app.router.PingStats
import com.datapulse.app.router.QuotaAlert
import com.datapulse.app.router.QuotaStats
import com.datapulse.app.widget.DataPulseWidget
import com.datapulse.app.router.QuotaStore
import com.datapulse.app.router.RouterClient
import com.datapulse.app.router.RouterParsers
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.RouterPingResult
import com.datapulse.app.router.RouterTraceResult
import com.datapulse.app.router.NeighborAp
import com.datapulse.app.router.SecureStore
import com.datapulse.app.router.UsagePair
import com.datapulse.app.router.WifiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Immutable
data class SpeedSample(
    val downMbps: Double? = null,
    val upMbps: Double? = null,
    val version: Long = 0L,
)

data class MainUiState(
    val themeMode: String = "system",
    val dynamicColor: Boolean = false,
    val language: String = "system",
    val savedIp: String = "192.168.1.1",
    val savedUser: String = "admin",
    val dashboard: Dashboard? = null,
    val manualRefreshing: Boolean = false,
    val pollFailed: Boolean = false,
    val error: RouterResult.Fail? = null,
    val homeUsage: UsagePair? = null,
    val phoneUsage: Pair<UsagePair, UsagePair>? = null,
    val quotaStats: QuotaStats? = null,
    val quotaGb: Int = 250,
    val quotaResetDay: Int = 17,
    val quotaOffsetGb: Double = 0.0,
    val customNames: Map<String, String> = emptyMap(),
    val lastSeen: Map<String, Long> = emptyMap(),
    val newDevices: List<Device> = emptyList(),
    val wifiBusy: Boolean = false,
    val wifiMsg: String? = null,
    val dailyUsage: List<DailyUsagePoint> = emptyList(),
    val pingStats: PingStats? = null,
    val pingBusy: Boolean = false,
    val channelAdvice: ChannelAdvice? = null,
    val bgMonitorEnabled: Boolean = false,
    val rebootBusy: Boolean = false,
    val rebootMsg: String? = null,
    val backupBusy: Boolean = false,
    val backupMsg: String? = null,
    val logsExportMsg: String? = null,
    val disconnects: List<DisconnectEvent> = emptyList(),
    val peakToday: PeakToday? = null,
    val profiles: List<RouterProfile> = emptyList(),
    val appLockEnabled: Boolean = false,
    val guestTimerEndMs: Long = 0L,
    val blockMsg: String? = null,
    val deviceTags: Map<String, String> = emptyMap(),
    val devicesStale: Boolean = false,
    val speedTestMbps: Double? = null,
    val speedTestBusy: Boolean = false,
    val speedTestError: Boolean = false,
    val dnsMsg: String? = null,
    val dslBusy: Boolean = false,
    val dslMsg: String? = null,
    val parentalBusy: Boolean = false,
    val parentalMsg: String? = null,
    val securityBusy: Boolean = false,
    val securityMsg: String? = null,
    val forwardingBusy: Boolean = false,
    val forwardingMsg: String? = null,
    val routingBusy: Boolean = false,
    val routingMsg: String? = null,
    val servicesBusy: Boolean = false,
    val servicesMsg: String? = null,
    val shareBusy: Boolean = false,
    val shareMsg: String? = null,
    val vpnBusy: Boolean = false,
    val vpnMsg: String? = null,
    val diagBusy: Boolean = false,
    val diagPing: RouterPingResult? = null,
    val diagTrace: RouterTraceResult? = null,
    val neighborAps: List<NeighborAp>? = null,
    val diagMsg: String? = null,
    val adminPwdBusy: Boolean = false,
    val adminPwdMsg: String? = null,
    val updateInfo: UpdateInfo? = null,
    val updateProgress: Int? = null,
    val updateFile: File? = null,
    val updateUpToDate: Boolean = false,
    val initialized: Boolean = false,
)

/**
 * Owns router polling, adaptive backoff, speed sparkline ring buffers (zero GC),
 * quota calculations, and preference persistence outside Compose.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val store = SecureStore(app)
    private val deviceNames = DeviceNames(app)
    private val homeUsageStore = HomeUsageStore(app)
    private val newDeviceAlert = NewDeviceAlert(app)
    val quotaStore = QuotaStore(app)
    private val quotaAlert = QuotaAlert(app)
    val historyStore = DeviceHistoryStore(app)
    private val diagnosticsStore = RouterDiagnosticsStore(app)
    private val profilesStore = RouterProfilesStore(app)
    private val tagsStore = DeviceTagsStore(app)
    @Volatile private var lastManualRefreshAt: Long = 0L
    @Volatile private var uiScrolling: Boolean = false
    @Volatile private var activeTab: Int = 0

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _speedFlow = MutableStateFlow(SpeedSample())
    val speedFlow: StateFlow<SpeedSample> = _speedFlow.asStateFlow()

    // Fixed-size ring buffers for 60s sparkline chart (Zero GC allocation per tick).
    val downHistory = FloatArray(60)
    val upHistory = FloatArray(60)
    @Volatile var historyCount: Int = 0
        private set
    @Volatile var historyCursor: Int = 0
        private set

    @Volatile private var client: RouterClient? = null
    @Volatile private var clientIp: String = ""
    @Volatile private var lastCounter: Triple<Long, Long, Long>? = null
    @Volatile private var phoneUsageAt: Long = 0L
    @Volatile private var pollingInFlight: Boolean = false
    @Volatile private var pendingManualRefresh: Boolean = false
    @Volatile private var consecutiveFailures: Int = 0
    @Volatile private var speedVersion: Long = 0L
    @Volatile private var lastWidgetKey: String = ""
    @Volatile private var lastWidgetAt: Long = 0L
    @Volatile private var lastAdviceChannel: String? = null
    @Volatile private var lastAdviceValue: ChannelAdvice? = null

    private var lastDismissedDevices: List<Device> = emptyList()

    init {
        viewModelScope.launch {
            val initData = withContext(Dispatchers.IO) {
                val mode = store.themeMode()
                val dyn = store.dynamicColor()
                val lang = store.appLanguage()
                val storedIp = store.ip()
                val detected = if (storedIp == "192.168.1.1") GatewayDetector.detect(app) else null
                val ip = detected ?: storedIp
                val user = store.user()
                val names = deviceNames.all()
                val seen = historyStore.loadAll()
                val qGb = quotaStore.quotaGb()
                val qDay = quotaStore.resetDay()
                val bgMon = store.bgMonitorEnabled()
                val daily = homeUsageStore.last7Days()
                val discs = diagnosticsStore.disconnects()
                val peak = diagnosticsStore.peakToday()
                val profs = profilesStore.loadAll()
                val lockOn = store.appLockEnabled()
                val guestEnd = GuestReminderStore.deadlineMs(app)
                val tags = tagsStore.all()
                val pass = store.password()
                InitBundle(mode, dyn, lang, ip, user, names, seen, qGb, qDay, bgMon, daily, discs, peak, profs, lockOn, guestEnd, tags, pass)
            }
            _uiState.update {
                it.copy(
                    themeMode = initData.mode,
                    dynamicColor = initData.dyn,
                    language = initData.lang,
                    savedIp = initData.ip,
                    savedUser = initData.user,
                    customNames = initData.names,
                    lastSeen = initData.seen,
                    quotaGb = initData.qGb,
                    quotaResetDay = initData.qDay,
                    bgMonitorEnabled = initData.bgMon,
                    dailyUsage = initData.daily,
                    disconnects = initData.disconnects,
                    peakToday = initData.peakToday,
                    profiles = initData.profiles,
                    appLockEnabled = initData.appLockEnabled,
                    guestTimerEndMs = initData.guestTimerEndMs,
                    deviceTags = initData.tags,
                    initialized = true,
                )
            }
            initData.pass?.let { connect(initData.ip, initData.user, it, save = false, userInitiated = true) }
        }
    }

    private data class InitBundle(
        val mode: String,
        val dyn: Boolean,
        val lang: String,
        val ip: String,
        val user: String,
        val names: Map<String, String>,
        val seen: Map<String, Long>,
        val qGb: Int,
        val qDay: Int,
        val bgMon: Boolean,
        val daily: List<DailyUsagePoint>,
        val disconnects: List<DisconnectEvent>,
        val peakToday: PeakToday?,
        val profiles: List<RouterProfile>,
        val appLockEnabled: Boolean,
        val guestTimerEndMs: Long,
        val tags: Map<String, String>,
        val pass: String?,
    )

    fun setScrolling(scrolling: Boolean) { uiScrolling = scrolling }
    fun setActiveTab(tab: Int) { activeTab = tab }

    private fun pushSpeed(down: Double, up: Double) {
        val idx = historyCursor
        downHistory[idx] = down.toFloat().coerceAtLeast(0f)
        upHistory[idx] = up.toFloat().coerceAtLeast(0f)
        historyCursor = (idx + 1) % downHistory.size
        if (historyCount < downHistory.size) historyCount++
        speedVersion++
        if (!uiScrolling) _speedFlow.value = SpeedSample(down, up, speedVersion)
    }

    fun nextPollDelayMs(tab: Int): Long {
        if (consecutiveFailures > 0) {
            return when (consecutiveFailures) {
                1 -> 3_000L
                2 -> 6_000L
                3 -> 12_000L
                else -> 30_000L
            }
        }
        return when (tab) {
            0, 1 -> 2_500L
            3 -> 5_000L
            else -> 10_000L
        }
    }

    fun connect(ip: String, user: String, pass: String, save: Boolean, userInitiated: Boolean) {
        val nowReq = System.currentTimeMillis()
        // Debounce only when there is nothing to fix; a reload tapped while
        // Wi-Fi details are missing must always go through.
        if (userInitiated && nowReq - lastManualRefreshAt < 1_500L &&
            _uiState.value.dashboard?.wifi != null) return
        if (userInitiated) lastManualRefreshAt = nowReq
        if (pollingInFlight) {
            // Queue instead of dropping: a reload during a slow poll used to
            // vanish, so the button looked dead.
            if (userInitiated) {
                pendingManualRefresh = true
                _uiState.update { it.copy(manualRefreshing = true) }
            }
            return
        }
        pollingInFlight = true
        if (userInitiated) {
            _uiState.update { it.copy(manualRefreshing = true, error = null, savedIp = ip, savedUser = user) }
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val activeClient = if (client == null || clientIp != ip) {
                    RouterClient(ip, store.endpoint()) { store.saveEndpoint(it) }.also {
                        client = it
                        clientIp = ip
                    }
                } else client!!

                val mode = when {
                    userInitiated -> FetchMode.ALL
                    activeTab == 1 -> FetchMode.DEVICES
                    activeTab == 0 -> FetchMode.HOME
                    else -> FetchMode.ALL
                }
                val r = activeClient.fetch(user, pass, mode, forceWifi = userInitiated)
                if (r is RouterResult.Ok) {
                    if (save) store.save(ip, user, pass)
                    val now = System.currentTimeMillis()
                    val home = homeUsageStore.record(r.dashboard.wanRxBytes, r.dashboard.wanTxBytes, r.dashboard.uptimeSec)
                    val phoneUpdated = now - phoneUsageAt > 60_000L
                    val phone = if (phoneUpdated) {
                        PhoneUsage.read(getApplication()).also { phoneUsageAt = now }
                    } else null
                    val rx = r.dashboard.wanRxBytes
                    val tx = r.dashboard.wanTxBytes
                    var routerSpeed: Pair<Double, Double>? = null
                    if (rx != null && tx != null) {
                        lastCounter?.let { (prx, ptx, pt) ->
                            val sec = (now - pt) / 1000.0
                            if (sec > 0.5) {
                                val d = (CounterDelta.delta(prx, rx, rebooted = false) * 8.0 / sec) / 1e6
                                val u = (CounterDelta.delta(ptx, tx, rebooted = false) * 8.0 / sec) / 1e6
                                routerSpeed = d to u
                            }
                        }
                        lastCounter = Triple(rx, tx, now)
                    }
                    val fresh = newDeviceAlert.check(r.dashboard.devices)
                    val seenUpdate = historyStore.recordOnline(r.dashboard.devices, now)
                    val quotaBasis = home?.monthBytes ?: phone?.first?.monthBytes
                        ?: _uiState.value.homeUsage?.monthBytes ?: _uiState.value.phoneUsage?.first?.monthBytes
                    val qStats = quotaBasis?.let { quotaStore.compute(it) }
                    quotaAlert.check(qStats, quotaStore.resetDay())
                    val daily = homeUsageStore.last7Days()
                    val chAdv = if (r.dashboard.channel == lastAdviceChannel && lastAdviceValue != null) lastAdviceValue
                    else ChannelAdvisor.suggest(getApplication(), r.dashboard.channel).also {
                        lastAdviceChannel = r.dashboard.channel; lastAdviceValue = it
                    }
                    val discs = diagnosticsStore.recordUptime(r.dashboard.uptimeSec, now)
                    com.datapulse.app.router.LineHealthStore(getApplication()).record(
                        r.dashboard.downMbps, r.dashboard.snrDown, r.dashboard.crcDown, now
                    )
                    val peak = routerSpeed?.first?.let { diagnosticsStore.recordSpeedSample(it, now) } ?: diagnosticsStore.peakToday()
                    val onlineCount = r.dashboard.devices.count { it.active }
                    val maxClients = r.dashboard.wifi?.maxClients ?: 32
                    val todayBytes = home?.todayBytes ?: 0L
                    val statusStr = r.dashboard.dslStatus ?: "OK"
                    val logStore = com.datapulse.app.router.RouterLogStore(getApplication())
                    val mergedLogs = r.dashboard.logs?.entries?.let { if (it.isNotEmpty()) logStore.merge(it) else logStore.load() } ?: logStore.load()
                    val logDigest = com.datapulse.app.router.RouterLogStore.buildDigest(mergedLogs, discs.map { it.timestampMs })
                    val qPct = qStats?.let { (it.fraction * 100f).toInt().coerceIn(0, 100) } ?: -1
                    val widgetKey = "$onlineCount|$maxClients|$todayBytes|$statusStr|$qPct|${logDigest.totalStored}|${logDigest.configChanges}|${logDigest.securityDrops}"
                    if (widgetKey != lastWidgetKey || now - lastWidgetAt > 30_000L) {
                        lastWidgetKey = widgetKey; lastWidgetAt = now
                        DataPulseWidget.saveSnapshot(
                            context = getApplication(),
                            onlineCount = onlineCount,
                            maxClients = maxClients,
                            todayBytes = todayBytes,
                            status = statusStr,
                            downMbps = r.dashboard.downMbps ?: 0.0,
                            upMbps = r.dashboard.upMbps ?: 0.0,
                            snrDown = r.dashboard.snrDown.orEmpty(),
                            snrUp = r.dashboard.snrUp.orEmpty(),
                            attenDown = r.dashboard.attenDown.orEmpty(),
                            attenUp = r.dashboard.attenUp.orEmpty(),
                            crcDown = r.dashboard.crcDown ?: -1L,
                            uptimeSec = r.dashboard.uptimeSec ?: -1L,
                            ssid = r.dashboard.ssid.orEmpty(),
                            channel = r.dashboard.channel.orEmpty(),
                            quotaPct = qPct,
                            quotaUsedGb = qStats?.usedGb ?: 0.0,
                            quotaTotalGb = qStats?.quotaGb ?: 0,
                            quotaRemainingGb = qStats?.remainingGb ?: 0.0,
                            quotaDaysLeft = qStats?.daysLeft ?: -1,
                            quotaCycleLeft = qStats?.daysInCycleLeft ?: -1,
                            logJoins = logDigest.deviceJoins,
                            logDrops = logDigest.deviceDrops,
                            logSecurity = logDigest.securityDrops,
                            logChanges = logDigest.configChanges,
                            logAdmin = logDigest.adminLogins,
                            logCwmp = logDigest.cwmpEvents,
                            logPeakHour = logDigest.peakHour.orEmpty(),
                            logStoredTotal = logDigest.totalStored,
                        )
                        DataPulseWidget.refreshAll(getApplication())
                    }
                    PollSuccess(r.dashboard, home, phoneUpdated, phone, routerSpeed, fresh, seenUpdate, qStats, daily, chAdv, discs, peak)
                } else {
                    r
                }
            }

            pollingInFlight = false
            when (outcome) {
                is PollSuccess -> {
                    consecutiveFailures = 0
                    outcome.routerSpeed?.let { (d, u) -> pushSpeed(d, u) }
                    _uiState.update { s ->
                        val stale = outcome.dashboard.devices.isEmpty() && !s.dashboard?.devices.isNullOrEmpty()
                        // A transient Wi-Fi read failure must not wipe settings
                        // that were on screen a second ago.
                        val keepWifi = outcome.dashboard.wifi == null && s.dashboard?.wifi != null
                        val mergedDash = outcome.dashboard.copy(
                            devices = if (stale) s.dashboard!!.devices else outcome.dashboard.devices,
                            wifi = if (keepWifi) s.dashboard!!.wifi else outcome.dashboard.wifi,
                            ssid = if (keepWifi) s.dashboard!!.ssid else outcome.dashboard.ssid,
                            channel = if (keepWifi) s.dashboard!!.channel else outcome.dashboard.channel,
                            wifiMode = if (keepWifi) s.dashboard!!.wifiMode else outcome.dashboard.wifiMode,
                        )
                        val nextDash = if (s.dashboard == null || !mergedDash.sameDisplayData(s.dashboard)) {
                            mergedDash
                        } else s.dashboard
                        s.copy(
                            dashboard = nextDash,
                            manualRefreshing = false,
                            pollFailed = false,
                            devicesStale = stale,
                            error = null,
                            homeUsage = outcome.home ?: s.homeUsage,
                            phoneUsage = if (outcome.phoneUpdated) outcome.phone else s.phoneUsage,
                            quotaStats = outcome.quotaStats ?: s.quotaStats,
                            dailyUsage = outcome.daily,
                            channelAdvice = outcome.channelAdvice,
                            disconnects = outcome.disconnects,
                            peakToday = outcome.peakToday,
                            lastSeen = if (outcome.seenUpdate.isNotEmpty()) outcome.seenUpdate else s.lastSeen,
                            newDevices = if (outcome.fresh.isNotEmpty()) outcome.fresh else s.newDevices,
                        )
                    }
                }
                is RouterResult.Fail -> {
                    consecutiveFailures++
                    _uiState.update { s ->
                        s.copy(
                            manualRefreshing = false,
                            pollFailed = s.dashboard != null,
                            error = if (s.dashboard == null) outcome else s.error,
                        )
                    }
                }
            }
            if (pendingManualRefresh) {
                pendingManualRefresh = false
                lastManualRefreshAt = 0L
                connectSaved(userInitiated = true)
            }
        }
    }

    private data class PollSuccess(
        val dashboard: Dashboard,
        val home: UsagePair?,
        val phoneUpdated: Boolean,
        val phone: Pair<UsagePair, UsagePair>?,
        val routerSpeed: Pair<Double, Double>?,
        val fresh: List<Device>,
        val seenUpdate: Map<String, Long>,
        val quotaStats: QuotaStats?,
        val daily: List<DailyUsagePoint>,
        val channelAdvice: ChannelAdvice?,
        val disconnects: List<DisconnectEvent>,
        val peakToday: PeakToday?,
    )

    fun connectSaved(userInitiated: Boolean) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.password()?.let { Triple(store.ip(), store.user(), it) }
            }
            saved?.let { connect(it.first, it.second, it.third, save = false, userInitiated = userInitiated) }
        }
    }

    suspend fun samplePhoneTrafficTick(prx: Long, ptx: Long, pt: Long): Triple<Long, Long, Long> {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val now = System.currentTimeMillis()
        val sec = (now - pt) / 1000.0
        if (sec > 0.5 && rx >= prx && tx >= ptx) {
            val d = ((rx - prx) * 8.0 / sec) / 1e6
            val u = ((tx - ptx) * 8.0 / sec) / 1e6
            val cur = _speedFlow.value
            if (cur.downMbps == null || cur.upMbps == null ||
                abs(cur.downMbps - d) > 0.03 || abs(cur.upMbps - u) > 0.03 || sec >= 1.0
            ) {
                pushSpeed(d, u)
                val peak = diagnosticsStore.recordSpeedSample(d, now)
                if (peak != null && peak != _uiState.value.peakToday) {
                    _uiState.update { it.copy(peakToday = peak) }
                }
            }
        }
        return Triple(rx, tx, now)
    }

    fun applyWifi(want: WifiSettings, newPass: String) {
        _uiState.update { it.copy(wifiBusy = true, wifiMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val saved = store.password()
                val activeClient = client
                if (saved == null || activeClient == null) "login required"
                else activeClient.applyWifi(store.user(), saved, want, newPass)
            }
            _uiState.update { it.copy(wifiBusy = false, wifiMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun clearWifiMessage() { _uiState.update { it.copy(wifiMsg = null) } }

    fun renameDevice(mac: String, name: String): String? {
        val prev = _uiState.value.customNames[mac.uppercase()]
        deviceNames.set(mac, name)
        _uiState.update { it.copy(customNames = deviceNames.all()) }
        return prev
    }

    fun dismissNewDevices() {
        lastDismissedDevices = _uiState.value.newDevices
        _uiState.update { it.copy(newDevices = emptyList()) }
    }

    fun restoreNewDevices() {
        if (lastDismissedDevices.isNotEmpty()) {
            _uiState.update { it.copy(newDevices = lastDismissedDevices) }
        }
    }

    fun saveQuota(quotaGb: Int, resetDay: Int, offsetGb: Double = quotaStore.offsetGb()) {
        viewModelScope.launch(Dispatchers.IO) {
            quotaStore.save(quotaGb, resetDay, offsetGb)
            val s = _uiState.value
            val basis = s.homeUsage?.monthBytes ?: s.phoneUsage?.first?.monthBytes
            val stats = basis?.let { quotaStore.compute(it) }
            _uiState.update {
                it.copy(
                    quotaGb = quotaStore.quotaGb(),
                    quotaResetDay = quotaStore.resetDay(),
                    quotaOffsetGb = quotaStore.offsetGb(),
                    quotaStats = stats,
                )
            }
        }
    }

    fun cycleTheme() {
        val next = when (_uiState.value.themeMode) {
            "system" -> "dark"
            "dark" -> "light"
            else -> "system"
        }
        _uiState.update { it.copy(themeMode = next) }
        viewModelScope.launch(Dispatchers.IO) { store.saveThemeMode(next) }
    }

    fun setDynamicColor(enabled: Boolean) {
        _uiState.update { it.copy(dynamicColor = enabled) }
        viewModelScope.launch(Dispatchers.IO) { store.saveDynamicColor(enabled) }
    }

    fun cycleLanguage(): String {
        val next = when (_uiState.value.language) {
            "system" -> "ar"
            "ar" -> "en"
            else -> "system"
        }
        store.saveAppLanguage(next)
        _uiState.update { it.copy(language = next) }
        return next
    }

    fun detectGatewayIp(): String? = GatewayDetector.detect(getApplication())

    fun logout() {
        val activeClient = client
        client = null
        clientIp = ""
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { activeClient?.logout() }
            store.clear()
        }
        consecutiveFailures = 0
        lastCounter = null
        historyCount = 0
        historyCursor = 0
        _speedFlow.value = SpeedSample()
        _uiState.update {
            it.copy(
                dashboard = null,
                pollFailed = false,
                error = null,
                newDevices = emptyList(),
            )
        }
    }

    fun runPingTest() {
        if (_uiState.value.pingBusy) return
        val ip = _uiState.value.savedIp.ifBlank { store.ip() }
        _uiState.update { it.copy(pingBusy = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { PingChecker.measure(ip) }
            _uiState.update { it.copy(pingBusy = false, pingStats = res) }
        }
    }

    fun runRouterPing(host: String) {
        if (_uiState.value.diagBusy) return
        _uiState.update { it.copy(diagBusy = true, diagMsg = null) }
        viewModelScope.launch {
            val (res, err) = withContext(Dispatchers.IO) {
                val pass = store.password(); val c = client
                if (pass == null || c == null) null to "login required"
                else c.runRouterPing(store.user(), pass, host)
            }
            _uiState.update { it.copy(diagBusy = false, diagPing = res ?: it.diagPing, diagMsg = err) }
        }
    }

    fun runRouterTraceroute(host: String) {
        if (_uiState.value.diagBusy) return
        _uiState.update { it.copy(diagBusy = true, diagMsg = null) }
        viewModelScope.launch {
            val (res, err) = withContext(Dispatchers.IO) {
                val pass = store.password(); val c = client
                if (pass == null || c == null) null to "login required"
                else c.runRouterTraceroute(store.user(), pass, host)
            }
            _uiState.update { it.copy(diagBusy = false, diagTrace = res ?: it.diagTrace, diagMsg = err) }
        }
    }

    fun loadNeighborAps() {
        if (_uiState.value.diagBusy) return
        _uiState.update { it.copy(diagBusy = true, diagMsg = null) }
        viewModelScope.launch {
            val (res, err) = withContext(Dispatchers.IO) {
                val pass = store.password(); val c = client
                if (pass == null || c == null) null to "login required"
                else c.fetchNeighborAps(store.user(), pass)
            }
            _uiState.update { it.copy(diagBusy = false, neighborAps = res ?: it.neighborAps, diagMsg = err) }
        }
    }

    /**
     * Changes the router admin password (HAR 2026-12-21 Account Management).
     * The encrypted saved login (and any matching profile password) is
     * updated ONLY after RouterClient verifies a fresh login with the new
     * password, so a failed/ambiguous change never strands the app with a
     * password the router does not accept. adminPwdMsg = "OK" or an error.
     */
    fun changeAdminPassword(current: String, new: String, confirm: String) {
        if (_uiState.value.adminPwdBusy) return
        _uiState.update { it.copy(adminPwdBusy = true, adminPwdMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val saved = store.password()
                val activeClient = client
                if (saved == null || activeClient == null) "login required"
                else {
                    val result = activeClient.changeAdminPassword(
                        store.user(), saved, current, new, confirm,
                    )
                    if (result == null) {
                        store.save(store.ip(), store.user(), new)
                        profilesStore.loadAll()
                            .filter { it.ip == store.ip() && it.user == store.user() }
                            .forEach { store.saveProfilePassword(it.id, new) }
                    }
                    result
                }
            }
            _uiState.update { it.copy(adminPwdBusy = false, adminPwdMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun setBgMonitor(enabled: Boolean) {
        _uiState.update { it.copy(bgMonitorEnabled = enabled) }
        viewModelScope.launch(Dispatchers.IO) {
            store.saveBgMonitorEnabled(enabled)
            BackgroundMonitorWorker.setEnabled(getApplication(), enabled)
        }
    }

    fun rebootRouter() {
        if (_uiState.value.rebootBusy) return
        _uiState.update { it.copy(rebootBusy = true, rebootMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else activeClient.rebootRouter(store.user(), pass)
            }
            _uiState.update { it.copy(rebootBusy = false, rebootMsg = err ?: "OK") }
        }
    }

    fun clearRebootMsg() { _uiState.update { it.copy(rebootMsg = null) } }

    /**
     * Downloads the router config backup and writes it ONLY to the SAF
     * destination the user just picked. The file holds full router settings
     * incl. secrets: never cached, shared, or logged. backupMsg = "OK:<KB>".
     */
    fun downloadConfigBackup(uri: Uri) {
        if (_uiState.value.backupBusy) return
        _uiState.update { it.copy(backupBusy = true, backupMsg = null) }
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else {
                    val (backup, err) = activeClient.downloadConfigBackup(store.user(), pass)
                    when {
                        backup == null -> err ?: "backup failed"
                        else -> runCatching {
                            val out = getApplication<Application>().contentResolver
                                .openOutputStream(uri, "wt") ?: error("cannot open destination")
                            out.use { it.write(backup.bytes) }
                            "OK:${(backup.bytes.size + 1023) / 1024}"
                        }.getOrElse { "write: " + (it.message ?: it.javaClass.simpleName) }
                    }
                }
            }
            _uiState.update { it.copy(backupBusy = false, backupMsg = msg) }
        }
    }

    /**
     * Writes the already-redacted log entries (MAC/IP/hostnames removed at
     * parse time in RouterClient) to the SAF destination the user picked.
     * The router's raw /api/system/syslog export is deliberately never used.
     */
    fun exportRedactedLogs(uri: Uri) {
        val entries = _uiState.value.dashboard?.logs?.entries.orEmpty()
        if (entries.isEmpty()) {
            _uiState.update { it.copy(logsExportMsg = "no logs loaded") }
            return
        }
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val text = entries.joinToString("\n") {
                        "${it.date} | ${it.type} | ${it.level} | ${it.content}"
                    }
                    val out = getApplication<Application>().contentResolver
                        .openOutputStream(uri, "wt") ?: error("cannot open destination")
                    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    "OK:${entries.size}"
                }.getOrElse { "write: " + (it.message ?: it.javaClass.simpleName) }
            }
            _uiState.update { it.copy(logsExportMsg = msg) }
        }
    }

    fun clearRouterCache() {
        viewModelScope.launch(Dispatchers.IO) {
            store.saveEndpoint("")
            diagnosticsStore.clearAll()
        }
        client = null
        clientIp = ""
        lastCounter = null
        _uiState.update { it.copy(disconnects = emptyList(), peakToday = null) }
        connectSaved(userInitiated = true)
    }

    fun saveCurrentProfile(label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val ip = store.ip()
            val user = store.user()
            val pass = store.password()
            val prof = profilesStore.upsert(label, ip, user)
            if (!pass.isNullOrEmpty()) store.saveProfilePassword(prof.id, pass)
            _uiState.update { it.copy(profiles = profilesStore.loadAll()) }
        }
    }

    fun switchProfile(profile: RouterProfile) {
        viewModelScope.launch {
            val pass = withContext(Dispatchers.IO) { store.profilePassword(profile.id) }
            client = null
            clientIp = ""
            lastCounter = null
            _uiState.update { it.copy(savedIp = profile.ip, savedUser = profile.user, dashboard = null, error = null) }
            if (!pass.isNullOrEmpty()) {
                connect(profile.ip, profile.user, pass, save = true, userInitiated = true)
            }
        }
    }

    fun deleteProfile(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(profiles = profilesStore.remove(id)) }
        }
    }

    fun setAppLock(enabled: Boolean) {
        _uiState.update { it.copy(appLockEnabled = enabled) }
        viewModelScope.launch(Dispatchers.IO) { store.saveAppLockEnabled(enabled) }
    }

    fun setGuestReminder(hours: Int) {
        GuestReminderWorker.schedule(getApplication(), hours)
        _uiState.update { it.copy(guestTimerEndMs = GuestReminderStore.deadlineMs(getApplication())) }
    }

    fun cancelGuestReminder() {
        GuestReminderWorker.cancel(getApplication())
        _uiState.update { it.copy(guestTimerEndMs = 0L) }
    }

    fun setDeviceBlocked(mac: String, block: Boolean) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else activeClient.setDeviceBlocked(store.user(), pass, mac, block)
            }
            _uiState.update { it.copy(blockMsg = err ?: "OK") }
        }
    }

    fun clearBlockMsg() { _uiState.update { it.copy(blockMsg = null) } }

    fun setDeviceTag(mac: String, tag: String) {
        tagsStore.set(mac, tag)
        _uiState.update { it.copy(deviceTags = tagsStore.all()) }
    }

    fun runSpeedTest() {
        if (_uiState.value.speedTestBusy) return
        _uiState.update { it.copy(speedTestBusy = true, speedTestError = false) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { SpeedTester.measureDownloadMbps() }
            _uiState.update { it.copy(speedTestBusy = false, speedTestMbps = res, speedTestError = res == null) }
        }
    }

    fun applyDns(primary: String, secondary: String) {
        if (!RouterParsers.isFamilyDns(primary, secondary)) {
            _uiState.update { it.copy(dnsMsg = "only CleanBrowsing Family DNS is allowed") }
            return
        }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else activeClient.setDns(store.user(), pass, primary, secondary)
            }
            _uiState.update { it.copy(dnsMsg = err ?: "OK") }
        }
    }

    fun clearDnsMsg() { _uiState.update { it.copy(dnsMsg = null) } }

    fun applyDslProfile(profile: String) = applyDsl { c, u, pw -> c.setDslProfile(u, pw, profile) }
    fun applyDslMode(mode: String) = applyDsl { c, u, pw -> c.setDslMode(u, pw, mode) }

    private fun applyDsl(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.dslBusy) return
        _uiState.update { it.copy(dslBusy = true, dslMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(dslBusy = false, dslMsg = err ?: "OK") }
        }
    }

    fun clearDslMsg() { _uiState.update { it.copy(dslMsg = null) } }

    fun addUrlFilter(domain: String) = applyParental { c, u, pw -> c.addUrlFilter(u, pw, domain) }
    fun enableAllUrlFilters() = applyParental { c, u, pw -> c.enableAllUrlFilters(u, pw) }

    private fun applyParental(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.parentalBusy) return
        _uiState.update { it.copy(parentalBusy = true, parentalMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(parentalBusy = false, parentalMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun applyFirewallLevel(level: String) = applySecurity { c, u, pw -> c.setFirewallLevel(u, pw, level) }
    fun enableFloodProtection(key: String) = applySecurity { c, u, pw -> c.enableFloodProtection(u, pw, key) }
    fun disableDmz() = applySecurity { c, u, pw -> c.disableDmz(u, pw) }

    private fun applySecurity(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.securityBusy) return
        _uiState.update { it.copy(securityBusy = true, securityMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(securityBusy = false, securityMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun disableForwardingRule(kind: String, id: String) =
        applyForwarding { c, u, pw -> c.disableForwardingRule(u, pw, kind, id) }
    fun disableAlg(key: String) = applyForwarding { c, u, pw -> c.disableAlg(u, pw, key) }

    fun deleteStaticRoute(id: String) =
        applyRouting { c, u, pw -> c.deleteStaticRoute(u, pw, id) }
    fun disableRip(id: String) = applyRouting { c, u, pw -> c.disableRip(u, pw, id) }

    private fun applyRouting(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.routingBusy) return
        _uiState.update { it.copy(routingBusy = true, routingMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(routingBusy = false, routingMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    private fun applyForwarding(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.forwardingBusy) return
        _uiState.update { it.copy(forwardingBusy = true, forwardingMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(forwardingBusy = false, forwardingMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun disableDdns() = applyServices { c, u, pw -> c.disableDdns(u, pw) }
    fun enableSntp() = applyServices { c, u, pw -> c.enableSntp(u, pw) }
    fun setSntpCairo() = applyServices { c, u, pw -> c.setSntpCairo(u, pw) }
    fun disableMulticastProxy(key: String) =
        applyServices { c, u, pw -> c.disableMulticastProxy(u, pw, key) }

    private fun applyServices(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.servicesBusy) return
        _uiState.update { it.copy(servicesBusy = true, servicesMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(servicesBusy = false, servicesMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun disableFtpShare() = applyShare { c, u, pw -> c.disableFtpShare(u, pw) }
    fun disableUsbAccount(id: String) =
        applyShare { c, u, pw -> c.disableUsbAccount(u, pw, id) }
    fun disableDlna() = applyShare { c, u, pw -> c.disableDlna(u, pw) }

    private fun applyShare(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.shareBusy) return
        _uiState.update { it.copy(shareBusy = true, shareMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(shareBusy = false, shareMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun disableIpTunnel() = applyVpn { c, u, pw -> c.disableIpTunnel(u, pw) }
    fun disableL2tp() = applyVpn { c, u, pw -> c.disableL2tp(u, pw) }
    fun disconnectL2tp() = applyVpn { c, u, pw -> c.disconnectL2tp(u, pw) }

    private fun applyVpn(block: suspend (RouterClient, String, String) -> String?) {
        if (_uiState.value.vpnBusy) return
        _uiState.update { it.copy(vpnBusy = true, vpnMsg = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val pass = store.password()
                val activeClient = client
                if (pass == null || activeClient == null) "login required"
                else block(activeClient, store.user(), pass)
            }
            _uiState.update { it.copy(vpnBusy = false, vpnMsg = err ?: "OK") }
            if (err == null) connectSaved(userInitiated = true)
        }
    }

    fun checkForUpdates(currentVersion: String) {
        _uiState.update { it.copy(updateUpToDate = false) }
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { AppUpdater.checkLatest(currentVersion) }
            _uiState.update { it.copy(updateInfo = info, updateUpToDate = info == null) }
        }
    }

    fun downloadAndInstallUpdate(info: UpdateInfo) {
        if (_uiState.value.updateProgress != null) return
        _uiState.update { it.copy(updateProgress = 0, updateFile = null) }
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                AppUpdater.downloadApk(getApplication(), info) { pct ->
                    _uiState.update { it.copy(updateProgress = pct) }
                }
            }
            _uiState.update { it.copy(updateProgress = null, updateFile = file) }
            if (file != null) {
                AppUpdater.installApk(getApplication(), file)
            }
        }
    }
}
