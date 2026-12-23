package app.dnsnobeti

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout

private const val PROJECT = "https://github.com/syaltha0/dns-harbor"

private fun MainActivity.browse(address: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) }
        .onFailure { alert(getString(R.string.failed_open)) }
}

internal fun MainActivity.about() {
    val box = panel()
    box.gravity = Gravity.CENTER_HORIZONTAL
    val logo =
        ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    box.addView(logo, LinearLayout.LayoutParams(dp(84), dp(84)).apply { topMargin = dp(6) })
    val name = box.label(getString(R.string.app_name), 23, ink, 14, true)
    name.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
    name.gravity = Gravity.CENTER
    box.label(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), 14, muted, 2)
        .gravity = Gravity.CENTER
    box.label(getString(R.string.about_text), 14, muted, 12).gravity = Gravity.CENTER

    val links = panel()
    sheetRow(links, "code", R.string.about_source) { browse(PROJECT) }
    sheetRow(links, "log", R.string.about_issue) { browse("$PROJECT/issues") }

    val legal = panel()
    legal.label(getString(R.string.license_title), 18, ink, 0, true)
    legal.label(getString(R.string.license_text), 14, muted, 6)
    legal.line()
    sheetRow(legal, "log", R.string.license_open) { browse("$PROJECT/blob/main/LICENSE") }
    sheetRow(legal, "log", R.string.notices_title) {
        sheet(R.string.notices_title) { content, _ ->
            val text =
                resources.openRawResource(R.raw.notices).bufferedReader().use { it.readText() }
            content.label(text, 13, muted, 14).setTextIsSelectable(true)
        }
    }
    screen.label(getString(R.string.about_independent), 13, muted, 16).gravity = Gravity.CENTER
}
