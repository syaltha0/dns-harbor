package app.dnsnobeti

import android.content.*
import android.content.pm.PackageManager
import android.os.*
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import rikka.shizuku.Shizuku

/**
 * Instantiated only by Shizuku after the user's explicit request. No arbitrary command interface.
 */
class DnsGrantService : IDnsGrant.Stub() {
    override fun grantDns(): Boolean {
        val user = UserHandle.getUserHandleForUid(Binder.getCallingUid())
        if (user != android.os.Process.myUserHandle()) return false
        return runCatching {
                val process =
                    ProcessBuilder(
                            "/system/bin/pm",
                            "grant",
                            "--user",
                            "0",
                            BuildConfig.APPLICATION_ID,
                            android.Manifest.permission.WRITE_SECURE_SETTINGS,
                        )
                        .redirectErrorStream(true)
                        .start()
                if (!process.waitFor(8, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    false
                } else process.exitValue() == 0
            }
            .getOrDefault(false)
    }

    override fun destroy() = exitProcess(0)
}

/** One user-initiated request at a time. The privileged helper is never kept alive. */
class GrantRequest(private val activity: MainActivity) : ServiceConnection {
    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(activity, DnsGrantService::class.java))
            .daemon(false)
            .version(BuildConfig.VERSION_CODE)
            .tag("dns-grant")
            .processNameSuffix("grant")
    }
    private var pending = false
    private var bound = false
    private val timeout = Runnable { finish(false) }
    private val response =
        Shizuku.OnRequestPermissionResultListener { code, result ->
            if (pending && code == 81) {
                if (result == PackageManager.PERMISSION_GRANTED) bind() else finish(false)
            }
        }

    fun request() {
        if (pending) return
        if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
            activity.alert(activity.getString(R.string.start_shizuku))
            return
        }
        pending = true
        activity.ui.postDelayed(timeout, 45_000)
        runCatching {
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) bind()
                else {
                    Shizuku.addRequestPermissionResultListener(response)
                    Shizuku.requestPermission(81)
                }
            }
            .onFailure { finish(false) }
    }

    private fun bind() {
        runCatching {
                bound = true
                Shizuku.bindUserService(args, this)
            }
            .onFailure { finish(false) }
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        if (!pending || binder == null) return
        Thread {
                val success =
                    runCatching { IDnsGrant.Stub.asInterface(binder).grantDns() }
                        .getOrDefault(false)
                activity.runOnUiThread { finish(success && activity.canWrite()) }
            }
            .start()
    }

    override fun onServiceDisconnected(name: ComponentName?) = finish(false)

    private fun finish(ok: Boolean) {
        if (!pending) return
        close()
        if (activity.isDestroyed || activity.isFinishing) return
        Journal.add(activity, if (ok) Kind.APP else Kind.ERROR, "Shizuku grant: $ok")
        activity.alert(activity.getString(if (ok) R.string.granted else R.string.grant_failed))
        activity.switchPage(activity.page, true)
    }

    fun close() {
        if (!pending) return
        pending = false
        activity.ui.removeCallbacks(timeout)
        Shizuku.removeRequestPermissionResultListener(response)
        if (bound) runCatching { Shizuku.unbindUserService(args, this, true) }
        bound = false
    }
}
