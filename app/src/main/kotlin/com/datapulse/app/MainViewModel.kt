package com.datapulse.app

import android.app.Application
import android.net.TrafficStats
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.datapulse.app.router.BackgroundMonitorWorker
import com.datapulse.app.router.ChannelAdvice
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
import com.datapulse.app.router.RouterResult
import com.datapulse.app.router.SecureStore
import com.datapulse.app.router.UsagePair
import com.datapulse.app.router.WifiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val quotaResetDay: Int = 1,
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
    @Volatile private var consecutiveFailures: Int = 0
    @Volatile private var speedVersion: Long = 0L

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
        if (userInitiated && nowReq - lastManualRefreshAt < 1_500L && _uiState.value.dashboard != null) return
        if (userInitiated) lastManualRefreshAt = nowReq
        if (pollingInFlight) return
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
                val r = activeClient.fetch(user, pass, mode)
                if (r is RouterResult.Ok) {
                    if (save) store.save(ip, user, pass)
                    val now = System.currentTimeMillis()
                    val home = homeUsageStore.record(r.dashboard.wanCounterBytes)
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
                                val d = ((rx - prx).coerceAtLeast(0L) * 8.0 / sec) / 1e6
                                val u = ((tx - ptx).coerceAtLeast(0L) * 8.0 / sec) / 1e6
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
                    val chAdv = ChannelAdvisor.suggest(getApplication(), r.dashboard.channel)
                    val discs = diagnosticsStore.recordUptime(r.dashboard.uptimeSec, now)
                    val peak = routerSpeed?.first?.let { diagnosticsStore.recordSpeedSample(it, now) } ?: diagnosticsStore.peakToday()
                    DataPulseWidget.saveSnapshot(
                        context = getApplication(),
                        onlineCount = r.dashboard.devices.count { it.active },
                        maxClients = r.dashboard.wifi?.maxClients ?: 32,
                        todayBytes = home?.todayBytes ?: 0L,
                        status = r.dashboard.dslStatus ?: "OK",
                    )
                    DataPulseWidget.refreshAll(getApplication())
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
                        val mergedDash = if (stale) outcome.dashboard.copy(devices = s.dashboard!!.devices) else outcome.dashboard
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

    fun saveQuota(quotaGb: Int, resetDay: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            quotaStore.save(quotaGb, resetDay)
            val s = _uiState.value
            val basis = s.homeUsage?.monthBytes ?: s.phoneUsage?.first?.monthBytes
            val stats = basis?.let { quotaStore.compute(it) }
            _uiState.update {
                it.copy(
                    quotaGb = quotaStore.quotaGb(),
                    quotaResetDay = quotaStore.resetDay(),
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
        viewModelScope.launch(Dispatchers.IO) { store.clear() }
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
