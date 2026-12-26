package com.ayato.notes.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.ayato.notes.data.NotesApplication

class NotesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val repository = (application as NotesApplication).repository
        setContent {
            NoteFlowTheme {
                NotesRoot(repository = repository)
            }
        }
    }
}
