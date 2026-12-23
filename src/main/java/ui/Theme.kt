package app.dnsnobeti

import android.animation.ValueAnimator
import android.content.res.Configuration

private val darkAccents =
    longArrayOf(
            0xff8cdabd,
            0xffafc6ff,
            0xfff8a792,
            0xffd8adf9,
            0xff86d3e6,
            0xfff2c26b,
            0xfff5a3bb,
            0xffc6d27f,
            0xffc0b6ff,
            0xffb9c8d4,
        )
        .map(Long::toInt)
        .toIntArray()
private val lightAccents =
    longArrayOf(
            0xff16594a,
            0xff304e91,
            0xffa94329,
            0xff744198,
            0xff0f6175,
            0xff835500,
            0xffa12c52,
            0xff566020,
            0xff5748ad,
            0xff44525c,
        )
        .map(Long::toInt)
        .toIntArray()

/** The colours follow the chosen theme and accent at the moment a page is drawn. */
internal val MainActivity.dark
    get() =
        when (prefs.getInt("theme", 0)) {
            1 -> true
            2 ->
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            else -> false
        }

private fun MainActivity.tone(night: Long, day: Long) = (if (dark) night else day).toInt()

internal val MainActivity.ink
    get() = tone(0xfff4f1e9, 0xff172f2a)

internal val MainActivity.muted
    get() = tone(0xffb2b5b7, 0xff50635d)

internal val MainActivity.bg
    get() = tone(0xff131e1c, 0xfff7f4eb)

internal val MainActivity.card
    get() = tone(0xff1e2e2a, 0xfffffdf7)

internal val MainActivity.edge
    get() = tone(0xff373a3c, 0xffdeddd7)

internal val MainActivity.errorTone
    get() = tone(0xffffb093, 0xff9e3724)

internal val MainActivity.colors
    get() = if (dark) darkAccents else lightAccents

internal val MainActivity.accent
    get() = colors[prefs.getInt("color", 0).coerceIn(0, 9)]

internal val MainActivity.motion
    get() = prefs.getBoolean("motion", true) && ValueAnimator.areAnimatorsEnabled()
