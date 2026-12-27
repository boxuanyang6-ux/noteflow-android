package com.ayato.notes.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.ayato.notes.data.NotesApplication
import com.ayato.notes.widgets.NoteWidgetIntent
import com.ayato.notes.widgets.NoteWidgets
import com.ayato.notes.widgets.WidgetNavigationRequest

class NotesActivity : ComponentActivity() {
    private var widgetRequest by mutableStateOf<WidgetNavigationRequest?>(null)
    private var themeMode by mutableStateOf(NoteThemeMode.SYSTEM)
    private var nextWidgetRequestId = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateWidgetRequest(intent)
        themeMode = loadNoteThemeMode(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val repository = (application as NotesApplication).repository
        setContent {
            NoteFlowTheme(themeMode) {
                NotesRoot(
                    repository = repository,
                    widgetRequest = widgetRequest,
                    themeMode = themeMode,
                    onThemeModeChange = { selectedMode ->
                        saveNoteThemeMode(this, selectedMode)
                        themeMode = selectedMode
                    },
                    onWidgetRequestConsumed = { requestId ->
                        if (widgetRequest?.requestId == requestId) widgetRequest = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateWidgetRequest(intent)
    }

    override fun onStop() {
        super.onStop()
        NoteWidgets.scheduleForegroundSync(applicationContext)
    }

    private fun updateWidgetRequest(intent: Intent?) {
        val action = intent?.getStringExtra(NoteWidgetIntent.EXTRA_ACTION)
        val noteId = if (intent?.hasExtra(NoteWidgetIntent.EXTRA_NOTE_ID) == true) {
            intent.getLongExtra(NoteWidgetIntent.EXTRA_NOTE_ID, 0L).takeIf { it > 0L }
        } else {
            null
        }
        widgetRequest = when (action) {
            NoteWidgetIntent.ACTION_CREATE_NOTE -> WidgetNavigationRequest(action, requestId = ++nextWidgetRequestId)
            NoteWidgetIntent.ACTION_OPEN_NOTE -> noteId?.let {
                WidgetNavigationRequest(action, noteId = it, requestId = ++nextWidgetRequestId)
            }
            else -> null
        }
    }
}
