package app.dnsnobeti

import org.json.JSONArray
import org.json.JSONObject

private const val BACKUP_FORMAT = "dns-harbor-settings"

private val backupInts =
    mapOf(
        "minutes" to (1..120).toList(),
        "visitMinutes" to (1..120).toList(),
        "theme" to (0..2).toList(),
        "color" to (0..9).toList(),
        "days" to listOf(1, 7, 30),
        "preset" to (0..2).toList(),
        "startPage" to listOf(0, 1, 3, 4),
        "window" to listOf(15, 30, 60, 120),
        "speedUnit" to listOf(0, 1),
    )

private val backupFlags =
    listOf(
        "auto",
        "autoBreak",
        "leakAlert",
        "logging",
        "motion",
        "haptics",
        "compact",
        "landscape",
        "hints",
        "homeTraffic",
        "chart",
        "expandNet",
        "shortcuts",
        "fullEvents",
        "logSeconds",
        "ascending",
        "wifiRules",
        "wifiOn",
        "updateCheck",
    )

/** Profiles are optional. A restore removes the ones missing from the file. */
val backupProfiles = listOf("host", "wifiHost", "spareHost", "home")

private val packageRule = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

/**
 * Only user choices are saved. Timers, routes, permissions and the event log stay on the device.
 */
fun encodeBackup(values: Map<String, *>): String {
    val settings = JSONObject()
    for (key in backupProfiles) {
        val host = values[key] as? String
        if (!host.isNullOrBlank()) settings.put(key, host)
    }
    for (key in backupInts.keys) (values[key] as? Int)?.let { settings.put(key, it) }
    for (key in backupFlags) (values[key] as? Boolean)?.let { settings.put(key, it) }
    (values["wifiOff"] as? Set<*>)?.let { names ->
        settings.put("wifiOff", JSONArray(names.filterIsInstance<String>().sorted()))
    }
    (values["testHosts"] as? Set<*>)?.let { hosts ->
        settings.put("testHosts", JSONArray(hosts.filterIsInstance<String>().sorted()))
    }
    (values["breakApps"] as? Set<*>)?.let { apps ->
        settings.put("breakApps", JSONArray(apps.filterIsInstance<String>().sorted()))
    }
    return JSONObject()
        .put("format", BACKUP_FORMAT)
        .put("version", 1)
        .put("settings", settings)
        .toString(2)
}

/** Rejects the whole file when any known value is invalid. Unknown keys are ignored. */
fun decodeBackup(text: String): Map<String, Any> {
    val root = JSONObject(text)
    require(root.optString("format") == BACKUP_FORMAT && root.optInt("version") == 1)
    val settings = root.getJSONObject("settings")
    val out = mutableMapOf<String, Any>()
    for (key in backupProfiles.filter(settings::has)) {
        val raw = settings.get(key) as? String
        val valid = if (key == "home") raw?.takeIf(::trustedDns) else raw?.let(::normalizeHost)
        out[key] = requireNotNull(valid)
    }
    for ((key, allowed) in backupInts.filterKeys(settings::has)) out[key] =
        requireNotNull((settings.get(key) as? Int)?.takeIf { it in allowed })
    for (key in backupFlags.filter(settings::has)) out[key] =
        requireNotNull(settings.get(key) as? Boolean)
    if (settings.has("wifiOff")) {
        val list = settings.getJSONArray("wifiOff")
        require(list.length() <= 100)
        out["wifiOff"] =
            (0 until list.length())
                .map { i -> requireNotNull(wifiName(list.get(i) as? String)) }
                .toSet()
    }
    if (settings.has("testHosts")) {
        val list = settings.getJSONArray("testHosts")
        require(list.length() <= MAX_TEST_HOSTS)
        out["testHosts"] =
            (0 until list.length())
                .map { i -> requireNotNull((list.get(i) as? String)?.let(::normalizeHost)) }
                .toSet()
    }
    if (settings.has("breakApps")) {
        val list = settings.getJSONArray("breakApps")
        require(list.length() <= 500)
        out["breakApps"] =
            (0 until list.length())
                .map { i -> requireNotNull((list.get(i) as? String)?.takeIf(packageRule::matches)) }
                .toSet()
    }
    return out
}
