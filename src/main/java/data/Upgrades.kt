package app.dnsnobeti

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
