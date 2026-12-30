package com.datapulse.app.router

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.datapulse.app.widget.DataPulseWidget
import java.util.concurrent.TimeUnit

/** Optional 15-minute background monitor for new devices, quota alerts, and home-screen widget refresh. */
class BackgroundMonitorWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val store = SecureStore(ctx)
        val pass = store.password() ?: return Result.success()
        val ip = store.ip()
        val user = store.user()
        val client = RouterClient(ip, store.endpoint()) { store.saveEndpoint(it) }
        val res = client.fetch(user, pass)
        if (res is RouterResult.Ok) {
            val d = res.dashboard
            NewDeviceAlert(ctx).check(d.devices)
            val usage = HomeUsageStore(ctx).record(d.wanRxBytes, d.wanTxBytes, d.uptimeSec)
            val quotaStore = QuotaStore(ctx)
            val stats = usage?.monthBytes?.let { quotaStore.compute(it) }
            QuotaAlert(ctx).check(stats, quotaStore.resetDay())
            val logStore = RouterLogStore(ctx)
            val mergedLogs = d.logs?.entries?.let { if (it.isNotEmpty()) logStore.merge(it) else logStore.load() } ?: logStore.load()
            val discs24 = RouterDiagnosticsStore(ctx).recordUptime(d.uptimeSec)
            val logDigest = RouterLogStore.buildDigest(mergedLogs, discs24.map { it.timestampMs })
            LineHealthStore(ctx).record(d.downMbps, d.snrDown, d.crcDown)
            val driftDiffs = ConfigDriftStore(ctx).detect(d.wifi, d.security)
            val secAlerts = SecurityAlerts(ctx)
            secAlerts.checkConfigDrift(driftDiffs)
            secAlerts.checkSecuritySpike(logDigest)
            secAlerts.checkLineDrop(discs24)
            val qPct = stats?.let { (it.fraction * 100f).toInt().coerceIn(0, 100) } ?: -1
            val online = d.devices.count { it.active }
            DataPulseWidget.saveSnapshot(
                context = ctx,
                onlineCount = online,
                maxClients = d.wifi?.maxClients ?: 32,
                todayBytes = usage?.todayBytes ?: 0L,
                status = d.dslStatus ?: "OK",
                downMbps = d.downMbps ?: 0.0,
                upMbps = d.upMbps ?: 0.0,
                snrDown = d.snrDown.orEmpty(),
                snrUp = d.snrUp.orEmpty(),
                attenDown = d.attenDown.orEmpty(),
                attenUp = d.attenUp.orEmpty(),
                crcDown = d.crcDown ?: -1L,
                uptimeSec = d.uptimeSec ?: -1L,
                ssid = d.ssid.orEmpty(),
                channel = d.channel.orEmpty(),
                quotaPct = qPct,
                quotaUsedGb = stats?.usedGb ?: 0.0,
                quotaTotalGb = stats?.quotaGb ?: 0,
                quotaRemainingGb = stats?.remainingGb ?: 0.0,
                quotaDaysLeft = stats?.daysLeft ?: -1,
                quotaCycleLeft = stats?.daysInCycleLeft ?: -1,
                logJoins = logDigest.deviceJoins,
                logDrops = logDigest.deviceDrops,
                logSecurity = logDigest.securityDrops,
                logChanges = logDigest.configChanges,
                logAdmin = logDigest.adminLogins,
                logCwmp = logDigest.cwmpEvents,
                logPeakHour = logDigest.peakHour.orEmpty(),
                logStoredTotal = logDigest.totalStored,
            )
            DataPulseWidget.refreshAll(ctx)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "datapulse_bg_monitor"

        fun setEnabled(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()
            val req = PeriodicWorkRequestBuilder<BackgroundMonitorWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
