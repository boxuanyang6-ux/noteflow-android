package com.ayato.notes.widgets

import android.content.Context
import android.content.Intent
import com.ayato.notes.ui.NotesActivity

data class WidgetNavigationRequest(
    val action: String,
    val noteId: Long? = null,
    val requestId: Long
)

object NoteWidgetIntent {
    const val ACTION_CREATE_NOTE = "com.ayato.notes.widget.CREATE_NOTE"
    const val ACTION_OPEN_NOTE = "com.ayato.notes.widget.OPEN_NOTE"
    const val EXTRA_ACTION = "com.ayato.notes.widget.EXTRA_ACTION"
    const val EXTRA_NOTE_ID = "com.ayato.notes.widget.EXTRA_NOTE_ID"

    fun activityIntent(context: Context, action: String, noteId: Long? = null): Intent =
        Intent(context, NotesActivity::class.java).apply {
            putExtra(EXTRA_ACTION, action)
            noteId?.let { putExtra(EXTRA_NOTE_ID, it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
}
