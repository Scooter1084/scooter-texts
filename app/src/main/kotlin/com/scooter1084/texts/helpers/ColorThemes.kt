package com.scooter1084.texts.helpers

import android.content.Context
import androidx.annotation.StringRes
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config

/**
 * Ready-made looks for the whole app. Each one sets the background, the text and the main
 * (button) colour together, so they always go well with each other. "Scooter" is the default.
 */
data class ColorTheme(
    @StringRes val name: Int,
    val background: Int,
    val text: Int,
    val main: Int,
)

object ColorThemes {
    val ALL = listOf(
        ColorTheme(R.string.app_theme_scooter, 0xFFFFF6EC.toInt(), 0xFF14213D.toInt(), 0xFFFF7A1A.toInt()),
        ColorTheme(R.string.app_theme_blueberry, 0xFFEEF4FF.toInt(), 0xFF10224A.toInt(), 0xFF2F7BFF.toInt()),
        ColorTheme(R.string.app_theme_grape, 0xFFF6F0FF.toInt(), 0xFF2A1748.toInt(), 0xFF8B5CF6.toInt()),
        ColorTheme(R.string.app_theme_bubblegum, 0xFFFFF0F6.toInt(), 0xFF3D1230.toInt(), 0xFFFF4F9A.toInt()),
        ColorTheme(R.string.app_theme_lime, 0xFFF5FFE6.toInt(), 0xFF1E2B10.toInt(), 0xFF5DB816.toInt()),
        ColorTheme(R.string.app_theme_night, 0xFF17171F.toInt(), 0xFFF2F2F7.toInt(), 0xFFFF7A1A.toInt()),
    )

    /** The look that matches the app's colours right now, or null if colours were picked one by one. */
    fun current(context: Context): ColorTheme? {
        val config = context.config
        return ALL.firstOrNull {
            it.background == config.backgroundColor && it.text == config.textColor && it.main == config.primaryColor
        }
    }

    fun apply(context: Context, theme: ColorTheme) {
        val config = context.config
        config.isSystemThemeEnabled = false
        config.backgroundColor = theme.background
        config.textColor = theme.text
        config.primaryColor = theme.main
        config.accentColor = theme.main
    }

    /** Version of the starting look; when it goes up, every phone gets the new default once. */
    private const val DEFAULT_LOOK_VERSION = 2

    /** Puts the fun Scooter look on once (on a new install, or once after this update). */
    fun applyDefaultOnce(context: Context) {
        val config = context.config
        if (config.colorLookVersion >= DEFAULT_LOOK_VERSION) return
        apply(context, ALL.first())
        config.colorLookVersion = DEFAULT_LOOK_VERSION
    }
}
