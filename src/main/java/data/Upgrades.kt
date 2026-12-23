package app.dnsnobeti

import android.content.Context

internal const val EVENT_SCHEMA = 2
internal const val EVENT_KIND_INDEX =
    "CREATE INDEX IF NOT EXISTS by_kind_time ON events(kind, stamp)"

internal fun eventMigrations(from: Int, to: Int): List<String> {
    require(from in 1..to && to <= EVENT_SCHEMA)
    return (from until to).map { version ->
        when (version) {
            1 -> EVENT_KIND_INDEX
            else -> error("No migration for schema $version")
        }
    }
}

/** Keeps checking the addresses that left the fixed list in 0.9.6, but only on older installs. */
internal fun upgradeSettings(c: Context) {
    val p = c.prefs
    if (p.getBoolean("list096", false)) return
    val edit = p.edit().putBoolean("list096", true)
    if (p.contains("host"))
        edit
            .putStringSet("testHosts", (c.testHosts() + formerHosts).take(MAX_TEST_HOSTS).toSet())
            .remove("guardResult")
            .remove("leakSeen")
    edit.apply()
}
