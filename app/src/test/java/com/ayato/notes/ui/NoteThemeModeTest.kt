package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteThemeModeTest {
    @Test
    fun preference_values_round_trip_and_unknown_values_fall_back_to_system() {
        NoteThemeMode.entries.forEach { mode ->
            assertEquals(mode, NoteThemeMode.fromPreferenceValue(mode.preferenceValue))
        }
        assertEquals(NoteThemeMode.SYSTEM, NoteThemeMode.fromPreferenceValue(null))
        assertEquals(NoteThemeMode.SYSTEM, NoteThemeMode.fromPreferenceValue("invalid"))
    }

    @Test
    fun system_light_and_dark_modes_resolve_as_expected() {
        assertTrue(NoteThemeMode.SYSTEM.resolvesDarkTheme(systemIsDark = true))
        assertFalse(NoteThemeMode.SYSTEM.resolvesDarkTheme(systemIsDark = false))
        assertFalse(NoteThemeMode.LIGHT.resolvesDarkTheme(systemIsDark = true))
        assertFalse(NoteThemeMode.LIGHT.resolvesDarkTheme(systemIsDark = false))
        assertTrue(NoteThemeMode.DARK.resolvesDarkTheme(systemIsDark = true))
        assertTrue(NoteThemeMode.DARK.resolvesDarkTheme(systemIsDark = false))
    }

    @Test
    fun bottom_navigation_is_limited_to_the_four_real_top_level_destinations() {
        assertTrue(shouldShowBottomNavigation(AppScreen.NOTES))
        assertTrue(shouldShowBottomNavigation(AppScreen.TIMELINE))
        assertTrue(shouldShowBottomNavigation(AppScreen.GRAPH))
        assertTrue(shouldShowBottomNavigation(AppScreen.SETTINGS))
        assertFalse(shouldShowBottomNavigation(AppScreen.SEARCH))
        assertFalse(shouldShowBottomNavigation(AppScreen.RECYCLE_BIN))
        assertFalse(shouldShowBottomNavigation(AppScreen.TAG_MANAGER))
        assertFalse(shouldShowBottomNavigation(AppScreen.EDITOR))
    }
}
