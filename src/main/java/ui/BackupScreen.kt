package app.dnsnobeti

import android.content.Intent
import android.net.Uri
import android.view.*
import android.widget.*

internal const val BACKUP_SAVE = 53
internal const val BACKUP_OPEN = 54

internal fun MainActivity.backupPanel() {
    val box = panel()
    box.label(getString(R.string.backup_title), 18, ink, 0, true)
    box.label(getString(R.string.backup_help), 14, muted, 6)
    box.label(getString(R.string.backup_private), 14, errorTone, 8)
    box.add(
        button(getString(R.string.backup_save), true) {
            runCatching {
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            type = "application/json"
                            addCategory(Intent.CATEGORY_OPENABLE)
                            putExtra(Intent.EXTRA_TITLE, "dns-harbor-settings.json")
                        },
                        BACKUP_SAVE,
                    )
                }
                .onFailure { alert(getString(R.string.failed_open)) }
        },
        14,
    )
    box.add(button(getString(R.string.backup_restore)) { openBackup() }, 8)
}

internal fun MainActivity.openBackup() {
    runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                },
                BACKUP_OPEN,
            )
        }
        .onFailure { alert(getString(R.string.failed_open)) }
}

internal fun MainActivity.backupFile(code: Int, uri: Uri) {
    val content = if (code == BACKUP_SAVE) encodeBackup(prefs.all) else ""
    Thread {
            val outcome = runCatching {
                if (code == BACKUP_SAVE) {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter()
                        .use { it.write(content) }
                    null
                } else {
                    val bytes =
                        requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                            val buffer = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(8_192)
                            while (buffer.size() <= 65_536) {
                                val n = input.read(chunk)
                                if (n < 0) break
                                buffer.write(chunk, 0, n)
                            }
                            buffer.toByteArray()
                        }
                    require(bytes.size <= 65_536)
                    decodeBackup(bytes.toString(Charsets.UTF_8))
                }
            }
            runOnUiThread {
                if (!isDestroyed)
                    outcome
                        .onSuccess { values ->
                            if (values == null) alert(getString(R.string.backup_saved))
                            else confirmRestore(values)
                        }
                        .onFailure {
                            alert(
                                getString(
                                    if (code == BACKUP_SAVE) R.string.backup_failed
                                    else R.string.backup_invalid
                                )
                            )
                        }
            }
        }
        .start()
}

private fun MainActivity.confirmRestore(values: Map<String, Any>) {
    val apply = {
        val edit = prefs.edit()
        backupProfiles.forEach(edit::remove)
        for ((key, value) in values) when (value) {
            is String -> edit.putString(key, value)
            is Int -> edit.putInt(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        // Switching cannot run without a default profile.
        val stop = enabled() && "host" !in values
        if (stop) edit.putBoolean("enabled", false)
        edit.apply()
        logMode = -1
        Journal.add(this, Kind.APP, "Settings restored")
        if (stop || enabled()) watch(if (stop) "" else "reset")
        redraw()
        alert(getString(R.string.backup_restored))
    }
    if (firstRun()) {
        apply()
        return
    }
    confirmAction(R.string.restore_title, R.string.backup_confirm, R.string.restore_now) { apply() }
}
