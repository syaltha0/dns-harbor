package app.dnsnobeti

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import java.util.Locale

/**
 * Android 13 applies the chosen app language everywhere. Older versions need it set on every
 * component that shows text, or a service would keep the system language.
 */
object Tongue {
    private var tag = ""
    private var system: Configuration? = null
    private var cached: Resources? = null

    @Synchronized
    fun resources(base: Context, original: Resources): Resources {
        if (Build.VERSION.SDK_INT >= 33) return original
        val chosen = base.prefs.getString("locale", null) ?: return original
        val now = original.configuration
        cached?.let { if (chosen == tag && now == system) return it }
        val changed = Configuration(now)
        changed.setLocale(Locale.forLanguageTag(chosen))
        tag = chosen
        system = Configuration(now)
        return base.createConfigurationContext(changed).resources.also { cached = it }
    }

    fun wrap(c: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return c
        val chosen = c.prefs.getString("locale", null) ?: return c
        val changed = Configuration(c.resources.configuration)
        changed.setLocale(Locale.forLanguageTag(chosen))
        return c.createConfigurationContext(changed)
    }
}
