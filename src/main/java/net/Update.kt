package app.dnsnobeti

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import org.json.JSONObject

const val PROJECT = "https://github.com/syaltha0/dns-harbor"
private const val LATEST = "https://api.github.com/repos/syaltha0/dns-harbor/releases/latest"
private const val DOWNLOADS = "$PROJECT/releases/download/"
private const val APK_LIMIT = 60L * 1024 * 1024
private const val DAY = 86_400_000L

/** [apk] and [sha256] are null when the release cannot be installed from inside the app. */
data class Release(
    val version: String,
    val notes: String,
    val page: String,
    val apk: String?,
    val sha256: String?,
)

private fun numbers(version: String): List<Int>? =
    version
        .removePrefix("v")
        .split('.')
        .map { it.toIntOrNull() ?: return null }
        .takeIf { it.size in 1..4 && it.all { n -> n >= 0 } }

fun isNewer(candidate: String, current: String): Boolean {
    val a = numbers(candidate) ?: return false
    val b = numbers(current) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
        if (difference != 0) return difference > 0
    }
    return false
}

/** Turns release notes into plain text. Links keep their label. */
fun plainNotes(markdown: String): String =
    markdown
        .replace("\r", "")
        .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
        .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^#{1,6} +"), "")
        .replace(Regex("(?m)^[*-] +"), "• ")
        .replace(Regex("\\*\\*|`"), "")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
        .take(4_000)

fun parseRelease(text: String): Release? {
    val o = JSONObject(text)
    if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
    val version = o.optString("tag_name").removePrefix("v")
    if (numbers(version) == null) return null
    val assets = o.optJSONArray("assets")
    val file =
        (0 until (assets?.length() ?: 0))
            .map { assets!!.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") }
    val link = file?.optString("browser_download_url")?.takeIf { it.startsWith(DOWNLOADS) }
    val digest =
        file?.optString("digest")?.removePrefix("sha256:")?.lowercase()?.takeIf {
            Regex("[0-9a-f]{64}").matches(it)
        }
    return Release(
        version,
        plainNotes(o.optString("body")),
        "$PROJECT/releases/tag/${o.optString("tag_name")}",
        link.takeIf { digest != null },
        digest.takeIf { link != null },
    )
}

enum class UpdateProblem {
    NETWORK,
    DAMAGED,
    SIGNATURE,
    REFUSED,
}

class UpdateException(val problem: UpdateProblem) : IOException(problem.name)

/** Asks GitHub for the latest release. Sends no identifiers and never installs on its own. */
object Updates {
    private const val NOTICE = 9
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun current(c: Context) =
        c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty()

    private fun open(address: String) =
        (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 20_000
            useCaches = false
        }

    /** The stored answer, when it is newer than the installed version. */
    fun known(c: Context): Release? =
        c.prefs.getString("updateInfo", null)?.let { text ->
            runCatching { parseRelease(text) }
                .getOrNull()
                ?.takeIf { isNewer(it.version, current(c)) }
        }

    fun due(c: Context) =
        c.prefs.getBoolean("updateCheck", true) &&
            System.currentTimeMillis() - c.prefs.getLong("updateAt", 0) !in 0..DAY

    /** [done] receives true when GitHub answered, also when nothing has been published yet. */
    fun check(context: Context, done: (Boolean) -> Unit = {}) {
        val c = context.applicationContext
        io.execute {
            val ok = runCatching {
                val link = open(LATEST)
                try {
                    link.setRequestProperty("Accept", "application/vnd.github+json")
                    val text =
                        when (link.responseCode) {
                            200 ->
                                link.inputStream.use {
                                    String(it.readBytes().take(400_000).toByteArray())
                                }
                            404 -> null
                            else -> throw UpdateException(UpdateProblem.NETWORK)
                        }
                    val edit = c.prefs.edit().putLong("updateAt", System.currentTimeMillis())
                    if (text != null && parseRelease(text) != null)
                        edit.putString("updateInfo", text)
                    else edit.remove("updateInfo")
                    edit.apply()
                } finally {
                    link.disconnect()
                }
            }
            main.post {
                if (ok.isSuccess) announce(c)
                done(ok.isSuccess)
            }
        }
    }

    /** One notification per version. */
    private fun announce(context: Context) {
        val release = known(context) ?: return
        val p = context.prefs
        if (p.getString("updateTold", "") == release.version) return
        if (p.getString("updateSkip", "") == release.version) return
        p.edit().putString("updateTold", release.version).apply()
        val c = Tongue.wrap(context)
        val manager = c.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(
            NotificationChannel(
                "updates",
                c.getString(R.string.update_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val open =
            PendingIntent.getActivity(
                c,
                9,
                Intent(c, MainActivity::class.java).putExtra("update", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        manager.notify(
            NOTICE,
            Notification.Builder(c, "updates")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(c.getString(R.string.update_ready, release.version))
                .setContentText(c.getString(R.string.update_tap))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    fun clearNotice(c: Context) =
        c.getSystemService(NotificationManager::class.java)!!.cancel(NOTICE)

    private fun signers(info: PackageInfo?): Set<String> =
        info?.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()

    /**
     * Downloads, compares the checksum GitHub published, and checks that the file is a newer build
     * of this app with the same signing key. Android asks the owner before it installs anything.
     */
    fun install(
        context: Context,
        release: Release,
        progress: (Int) -> Unit,
        done: (UpdateProblem?) -> Unit,
    ) {
        val c = context.applicationContext
        io.execute {
            val file = File(c.cacheDir, "update.apk")
            val outcome = runCatching {
                download(release, file) { main.post { progress(it) } }
                verify(c, file)
                commit(c, file)
            }
            file.delete()
            val error = outcome.exceptionOrNull()
            main.post {
                done(
                    if (error == null) null
                    else (error as? UpdateException)?.problem ?: UpdateProblem.NETWORK
                )
            }
        }
    }

    private fun download(release: Release, file: File, progress: (Int) -> Unit) {
        val link = open(requireNotNull(release.apk))
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            if (link.responseCode != 200) throw UpdateException(UpdateProblem.NETWORK)
            val total = link.contentLengthLong
            if (total > APK_LIMIT) throw UpdateException(UpdateProblem.DAMAGED)
            var count = 0L
            var shown = -1
            link.inputStream.use { input ->
                file.outputStream().use { out ->
                    val chunk = ByteArray(32_768)
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        count += n
                        if (count > APK_LIMIT) throw UpdateException(UpdateProblem.DAMAGED)
                        digest.update(chunk, 0, n)
                        out.write(chunk, 0, n)
                        val percent = if (total > 0) (count * 100 / total).toInt() else 0
                        if (percent != shown) progress(percent.also { shown = it })
                    }
                }
            }
        } finally {
            link.disconnect()
        }
        val sum = digest.digest().joinToString("") { "%02x".format(it) }
        if (sum != release.sha256) throw UpdateException(UpdateProblem.DAMAGED)
    }

    private fun verify(c: Context, file: File) {
        val manager = c.packageManager
        val flag = PackageManager.GET_SIGNING_CERTIFICATES
        val mine = manager.getPackageInfo(c.packageName, flag)
        val next = manager.getPackageArchiveInfo(file.path, flag)
        val same = signers(next).isNotEmpty() && signers(next) == signers(mine)
        if (next?.packageName != c.packageName || !same)
            throw UpdateException(UpdateProblem.SIGNATURE)
        if (next.longVersionCode <= mine.longVersionCode)
            throw UpdateException(UpdateProblem.DAMAGED)
    }

    private fun commit(c: Context, file: File) {
        val installer = c.packageManager.packageInstaller
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        params.setSize(file.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // The system fills in the result, so this one intent has to be mutable.
            val answer =
                PendingIntent.getBroadcast(
                    c,
                    10,
                    Intent(c, InstallResult::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            session.commit(answer.intentSender)
        }
    }
}

class InstallResult : BroadcastReceiver() {
    companion object {
        /** Set by the open update sheet. */
        var listener: ((UpdateProblem?) -> Unit)? = null
    }

    override fun onReceive(c: Context, i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            runCatching { c.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { listener?.invoke(UpdateProblem.REFUSED) }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            Journal.add(c, Kind.ERROR, "Update not installed · $status")
            listener?.invoke(UpdateProblem.REFUSED)
        }
    }
}
