package com.datapulse.app.router

/** Compact offline OUI prefix -> brand lookup tailored to common home-network devices. */
object MacVendorLookup {
    private val OUI_MAP = mapOf(
        // Apple
        "00:03:93" to "Apple", "00:1C:B3" to "Apple", "00:25:00" to "Apple",
        "14:99:E2" to "Apple", "28:CF:E9" to "Apple", "3C:07:54" to "Apple",
        "40:B3:95" to "Apple", "58:55:CA" to "Apple", "60:03:08" to "Apple",
        "70:56:81" to "Apple", "88:66:5A" to "Apple", "A4:83:E7" to "Apple",
        "AC:BC:32" to "Apple", "BC:52:B7" to "Apple", "D0:03:4B" to "Apple",
        "F0:18:98" to "Apple", "F4:5C:89" to "Apple",
        // Samsung
        "00:12:47" to "Samsung", "00:1A:8A" to "Samsung", "00:26:37" to "Samsung",
        "14:49:E0" to "Samsung", "24:4B:81" to "Samsung", "34:23:BA" to "Samsung",
        "40:0E:85" to "Samsung", "50:32:75" to "Samsung", "60:A1:0A" to "Samsung",
        "78:47:1D" to "Samsung", "8C:77:12" to "Samsung", "A0:82:1F" to "Samsung",
        "B4:79:A7" to "Samsung", "CC:07:AB" to "Samsung", "E4:58:E7" to "Samsung",
        "F4:42:8F" to "Samsung",
        // Xiaomi / Redmi / Poco
        "00:9E:C8" to "Xiaomi", "0C:1D:AF" to "Xiaomi", "14:F6:5A" to "Xiaomi",
        "28:6C:07" to "Xiaomi", "34:CE:00" to "Xiaomi", "38:A4:ED" to "Xiaomi",
        "50:64:2B" to "Xiaomi", "64:09:80" to "Xiaomi", "74:23:44" to "Xiaomi",
        "78:11:DC" to "Xiaomi", "8C:BE:BE" to "Xiaomi", "9C:99:A0" to "Xiaomi",
        "AC:F7:F3" to "Xiaomi", "D4:97:0B" to "Xiaomi", "F8:A4:5F" to "Xiaomi",
        // Vivo / Oppo / Realme / OnePlus (BBK)
        "0C:8B:FD" to "Vivo", "20:08:ED" to "Vivo", "3C:FA:43" to "Vivo",
        "68:9E:19" to "Vivo", "98:E7:F5" to "Vivo", "A4:50:46" to "Vivo",
        "D8:68:C3" to "Vivo", "08:7C:39" to "OPPO", "1C:77:F6" to "OPPO",
        "44:04:44" to "OPPO", "70:5E:55" to "OPPO", "94:65:2D" to "OnePlus",
        "C0:EE:FB" to "OnePlus", "2C:41:A1" to "Realme", "84:2E:27" to "Realme",
        // Huawei / Honor
        "00:E0:FC" to "Huawei", "04:02:1F" to "Huawei", "28:31:52" to "Huawei",
        "48:46:FB" to "Huawei", "70:7B:E8" to "Huawei", "88:28:B3" to "Huawei",
        "CC:A2:23" to "Huawei", "00:18:82" to "Huawei", "AC:E2:15" to "Honor",
        // Networking & PC / TV / IoT
        "00:0A:EB" to "TP-Link", "14:CC:20" to "TP-Link", "50:C7:BF" to "TP-Link",
        "60:E3:27" to "TP-Link", "B0:4E:26" to "TP-Link", "C0:25:E9" to "TP-Link",
        "00:1B:21" to "Intel", "3C:97:0E" to "Intel", "80:86:F2" to "Intel",
        "00:1C:62" to "LG", "10:68:3F" to "LG", "38:8C:50" to "LG",
        "00:13:A9" to "Sony", "04:5D:4B" to "Sony", "28:0D:FC" to "Sony",
        "00:50:F2" to "Microsoft", "28:18:78" to "Microsoft",
        "F4:F5:D8" to "Google", "54:60:09" to "Google",
        "24:0A:C4" to "Espressif IoT", "30:AE:A4" to "Espressif IoT", "84:CC:A8" to "Espressif IoT",
    )

    fun lookup(mac: String): String? {
        if (mac.length < 8) return null
        val norm = mac.uppercase().replace('-', ':').take(8)
        OUI_MAP[norm]?.let { return it }
        // Randomized (locally administered) MAC detection: 2nd hex char in {2,6,A,E}
        val second = norm.getOrNull(1)
        return if (second == '2' || second == '6' || second == 'A' || second == 'E') {
            "Private MAC"
        } else null
    }
}
