package com.datapulse.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import java.util.Locale

private val SNR_NUM_REGEX = Regex("""\d+(\.\d+)?""")

fun parseSnrDb(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val num = SNR_NUM_REGEX.find(raw)?.value?.toDoubleOrNull() ?: return null
    return if (num > 50.0) num / 10.0 else num
}

fun formatUptime(sec: Long): String {
    val d = sec / 86400
    val h = (sec % 86400) / 3600
    val m = (sec % 3600) / 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.2f GB".format(Locale.US, bytes / 1e9)
    bytes >= 1_000_000L -> "%.1f MB".format(Locale.US, bytes / 1e6)
    bytes >= 1_000L -> "%.0f KB".format(Locale.US, bytes / 1e3)
    else -> "$bytes B"
}

fun copyText(ctx: Context, label: String, value: String, toastText: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(ctx, toastText, Toast.LENGTH_SHORT).show()
}
