package app.dnsnobeti

import android.app.*
import android.content.*
import android.database.sqlite.*
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.time.Instant
import java.util.concurrent.Executors

enum class Kind(val title: Int) {
    NETWORK(R.string.network),
    DNS(R.string.dns),
    VPN(R.string.vpn),
    TIMER(R.string.label_timer),
    APP(R.string.label_app),
    ERROR(R.string.label_error);

    fun display(c: Context) = c.getString(title)
}

data class Entry(val time: Long, val kind: Kind, val detail: String)

/** Only constants, enum values and numbers from the app may be sent here. */
object Journal {
    private class Store(c: Context) : SQLiteOpenHelper(c, "events.db", null, EVENT_SCHEMA) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE events(id INTEGER PRIMARY KEY, stamp INTEGER, kind TEXT, detail TEXT)"
            )
            db.execSQL("CREATE INDEX by_time ON events(stamp)")
            db.execSQL(EVENT_KIND_INDEX)
        }

        // SQLiteOpenHelper wraps upgrades in one transaction. Never drop the previous log.
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            eventMigrations(old, new).forEach { db.execSQL(it) }
        }
    }

    private val io = Executors.newSingleThreadExecutor()
    private var store: Store? = null

    private fun submit(c: Context, task: (SQLiteDatabase) -> Unit) {
        val app = c.applicationContext
        io.execute {
            try {
                val db = (store ?: Store(app).also { store = it }).writableDatabase
                task(db)
            } catch (_: Exception) {
                Log.w("Nobet", "Event storage failed")
            }
        }
    }

    private fun trim(db: SQLiteDatabase, days: Int) {
        db.execSQL(
            "DELETE FROM events WHERE stamp < ? OR id <= (SELECT max(id)-3000 FROM events)",
            arrayOf(System.currentTimeMillis() - days.coerceIn(1, 30) * 86_400_000L),
        )
    }

    fun add(c: Context, kind: Kind, detail: String) {
        if (!c.prefs.getBoolean("logging", true)) return
        val time = System.currentTimeMillis()
        val days = c.prefs.getInt("days", 7)
        submit(c) { db ->
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO events(stamp,kind,detail) VALUES(?,?,?)",
                    arrayOf<Any>(time, kind.name, detail.take(600)),
                )
                trim(db, days)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun clear(c: Context) {
        c.prefs.edit().remove("events").remove("history").apply()
        submit(c) { it.delete("events", null, null) }
    }

    fun read(c: Context, done: (List<Entry>) -> Unit) {
        val days = c.prefs.getInt("days", 7)
        submit(c) { db ->
            trim(db, days)
            val rows = mutableListOf<Entry>()
            db.rawQuery("SELECT stamp,kind,detail FROM events ORDER BY id DESC LIMIT 3000", null)
                .use {
                    while (it.moveToNext()) rows.add(
                        Entry(
                            it.getLong(0),
                            Kind.entries.firstOrNull { kind -> kind.name == it.getString(1) }
                                ?: Kind.APP,
                            it.getString(2),
                        )
                    )
                }
            c.mainExecutor.execute { done(rows) }
        }
    }

    fun report(c: Context, rows: List<Entry>): String = buildString {
        appendLine(
            "DNS Harbor · ${c.packageManager.getPackageInfo(c.packageName,0).versionName} · API ${Build.VERSION.SDK_INT} · ${Build.MANUFACTURER}"
        )
        val check = decodeResult(c.prefs.getString("guardResult", "").orEmpty()).values
        appendLine(
            "Last check blocked=${check.count { it == Verdict.BLOCKED }}/${check.size} on ${c.prefs.getString("guardPath", "")} cause=${c.prefs.getString("guardCause", null)} startsAlone=${Keeper.startsAlone(c)}"
        )
        appendLine(
            "DNS permission=${canChangeDns(c)} exactAlarm=${c.getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms()} notifications=${c.getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()}"
        )
        appendLine(
            "Switching=${c.prefs.getBoolean("enabled",false)} reconnect=${c.prefs.getBoolean("auto",true)} delay=${c.prefs.getInt("minutes",5)}min"
        )
        appendLine(
            "Wi-Fi override=${c.prefs.contains("wifiHost")} local exception=${c.prefs.contains("home")} remaining=${remainingSeconds(c.prefs.getLong("due",0),SystemClock.elapsedRealtime())}s"
        )
        appendLine("UTC · oldest first")
        for (row in rows.asReversed()) appendLine(
            "${Instant.ofEpochMilli(row.time)} [${row.kind.name}] ${row.detail}"
        )
    }

    @android.annotation.SuppressLint(
        "ApplySharedPref"
    ) // The crash handler cannot outlive the process.
    fun install(app: Application) {
        val old = Thread.getDefaultUncaughtExceptionHandler() ?: return
        // Android may kill the process before a queued SQLite write. Persist a short, message-free
        // trace.
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (app.prefs.getBoolean("logging", true)) {
                    val frames =
                        error.stackTrace
                            .filter { it.className.startsWith("app.dnsnobeti.") }
                            .take(6)
                            .joinToString(" ← ") {
                                "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
                            }
                    app.prefs
                        .edit()
                        .putString(
                            "crash",
                            "${Instant.now()} ${error.javaClass.simpleName} $frames",
                        )
                        .commit()
                }
            } finally {
                old.uncaughtException(thread, error)
            }
        }
        app.prefs.getString("crash", null)?.let {
            add(app, Kind.ERROR, "Previous crash · $it")
            app.prefs.edit().remove("crash").apply()
        }
    }
}

class NobetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Journal.install(this)
        if (prefs.contains("history")) {
            if (!prefs.getBoolean("history", false)) prefs.edit().remove("events").apply()
            prefs.edit().remove("history").apply()
        }
        Journal.add(this, Kind.APP, "Process start · API ${Build.VERSION.SDK_INT}")
    }
}
