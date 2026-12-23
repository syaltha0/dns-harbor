package app.dnsnobeti

import android.view.*
import android.widget.*

internal fun MainActivity.querySheet(q: LiveQuery) {
    sheet(q.host) { box, dialog ->
        fun line(name: Int, value: String, tone: Int = ink) {
            if (value.isBlank()) return
            val r = row()
            r.minimumHeight = dp(38)
            r.weight(text(getString(name), 14, muted))
            val v = text(value, 14, tone, true)
            v.gravity = Gravity.END
            v.setTextIsSelectable(true)
            r.addView(v, LinearLayout.LayoutParams(0, -2, 2f))
            box.add(r)
        }
        line(
            R.string.home_result,
            getString(if (q.blocked) R.string.label_blocked else R.string.label_allowed),
            if (q.blocked) errorTone else accent,
        )
        line(R.string.home_time, shortTime(q.at))
        line(R.string.home_client, q.client)
        line(R.string.home_type, q.type)
        line(R.string.home_rule, q.rule)
        box.label(
            getString(
                if (q.server.isEmpty()) R.string.home_rule_help else R.string.cloud_rule_help
            ),
            13,
            muted,
            12,
        )
        lateinit var change: Button
        change =
            button(getString(if (q.blocked) R.string.home_allow else R.string.home_block), true) {
                val login = if (q.server.isEmpty()) HomeStore.load(this) else null
                val source =
                    if (login != null) AdGuardHome(login)
                    else CloudDns(cloudKey.load(this) ?: return@button)
                if (login != null && !HomeStore.reachable(this, login)) {
                    dialog.dismiss()
                    alert(explain(HomeError.ROUTE))
                    return@button
                }
                change.isEnabled = false
                LiveFeed.io.execute {
                    val outcome = runCatching { source.setRule(q, !q.blocked) }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        dialog.dismiss()
                        outcome
                            .onSuccess {
                                alert(
                                    getString(
                                        if (q.blocked) R.string.home_allowed
                                        else R.string.home_blocked,
                                        q.host,
                                    )
                                )
                            }
                            .onFailure {
                                alert(explain((it as? HomeException)?.reason ?: HomeError.NETWORK))
                            }
                    }
                }
            }
        box.add(change, 12, 52)
    }
}
