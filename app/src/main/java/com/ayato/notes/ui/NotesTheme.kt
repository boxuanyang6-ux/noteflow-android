package com.ayato.notes.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat

enum class NoteThemeMode(val preferenceValue: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    fun resolvesDarkTheme(systemIsDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemIsDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromPreferenceValue(value: String?): NoteThemeMode =
            entries.firstOrNull { it.preferenceValue == value } ?: SYSTEM
    }
}

private const val THEME_PREFERENCES = "noteflow_settings"
private const val THEME_MODE_KEY = "theme_mode"

fun loadNoteThemeMode(context: Context): NoteThemeMode =
    context.getSharedPreferences(THEME_PREFERENCES, Context.MODE_PRIVATE)
        .getString(THEME_MODE_KEY, null)
        .let(NoteThemeMode::fromPreferenceValue)

fun saveNoteThemeMode(context: Context, mode: NoteThemeMode) {
    context.getSharedPreferences(THEME_PREFERENCES, Context.MODE_PRIVATE)
        .edit()
        .putString(THEME_MODE_KEY, mode.preferenceValue)
        .apply()
}

private val PaperLight = lightColorScheme(
    primary = Color(0xFF65558F),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF59645A),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF805343),
    background = Color(0xFFF8F6F0),
    surface = Color(0xFFFFFCF7),
    surfaceVariant = Color(0xFFEAE6DF),
    onSurface = Color(0xFF1D1B20),
    onSurfaceVariant = Color(0xFF49454F),
    outline = Color(0xFF79747E)
)

private val PaperDark = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    secondary = Color(0xFFBECABF),
    tertiary = Color(0xFFF2BFA9),
    background = Color(0xFF141318),
    surface = Color(0xFF1C1B20),
    surfaceVariant = Color(0xFF48454E),
    onSurface = Color(0xFFE6E1E9),
    onSurfaceVariant = Color(0xFFCAC4D0)
)

@Composable
fun NoteFlowTheme(themeMode: NoteThemeMode = NoteThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val darkTheme = themeMode.resolvesDarkTheme(isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        darkTheme -> PaperDark
        else -> PaperLight
    }
    val view = LocalView.current
    val activity = view.context.findActivity()
    if (!view.isInEditMode && activity != null) {
        SideEffect {
            val window = activity.window
            window.statusBarColor = AndroidColor.TRANSPARENT
            window.navigationBarColor = AndroidColor.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.navigationBarDividerColor = AndroidColor.TRANSPARENT
            }
            val lightSystemBarIcons = colors.background.luminance() > 0.5f
            WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = lightSystemBarIcons
                isAppearanceLightNavigationBars = lightSystemBarIcons
            }
        }
    }
    MaterialTheme(colorScheme = colors, content = content)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
