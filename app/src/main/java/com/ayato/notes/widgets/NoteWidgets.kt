package com.ayato.notes.widgets

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.appwidget.cornerRadius
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.ayato.notes.data.Note
import com.ayato.notes.data.NotesApplication
import com.ayato.notes.ui.ChecklistText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CompactWidgetSize = DpSize(110.dp, 80.dp)
private val MediumWidgetSize = DpSize(180.dp, 120.dp)
private val ExpandedWidgetSize = DpSize(280.dp, 200.dp)

private fun widgetRepository(context: Context) =
    (context.applicationContext as NotesApplication).repository

private fun itemCountFor(height: androidx.compose.ui.unit.Dp): Int = when {
    height >= ExpandedWidgetSize.height -> 5
    height >= MediumWidgetSize.height -> 2
    else -> 1
}

private fun noteLabel(note: Note): String = note.title.ifBlank {
    note.body.lineSequence().firstOrNull(String::isNotBlank)?.take(48) ?: "未命名笔记"
}

private fun openNoteIntent(context: Context, noteId: Long) =
    NoteWidgetIntent.activityIntent(context, NoteWidgetIntent.ACTION_OPEN_NOTE, noteId)

private object QuickCreateNoteWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(CompactWidgetSize, MediumWidgetSize, ExpandedWidgetSize)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlanceTheme {
                QuickCreateContent(context)
            }
        }
    }
}

private object RecentNotesWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(CompactWidgetSize, MediumWidgetSize, ExpandedWidgetSize)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val notes = withContext(Dispatchers.IO) {
            widgetRepository(context).observeRecentlyUpdated(24).first()
        }
        provideContent {
            GlanceTheme {
                RecentNotesContent(context, NoteWidgetData.recentNotes(notes, 24))
            }
        }
    }
}

private object TodoWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(CompactWidgetSize, MediumWidgetSize, ExpandedWidgetSize)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val notes = withContext(Dispatchers.IO) {
            widgetRepository(context).observeChecklistNotes(80).first()
        }
        val todos = NoteWidgetData.pendingTodos(notes, 80)
        provideContent {
            GlanceTheme {
                TodoContent(context, todos)
            }
        }
    }
}

class QuickCreateNoteWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickCreateNoteWidget
}

class RecentNotesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RecentNotesWidget
}

class TodoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodoWidget
}

internal object NoteWidgets {
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingRefresh: Job? = null

    suspend fun updateAll(context: Context) {
        val appContext = context.applicationContext
        QuickCreateNoteWidget.updateAll(appContext)
        RecentNotesWidget.updateAll(appContext)
        TodoWidget.updateAll(appContext)
    }

    /** Coalesces foreground edits into one refresh after the app is backgrounded. */
    fun scheduleForegroundSync(context: Context) {
        val appContext = context.applicationContext
        synchronized(this) {
            pendingRefresh?.cancel()
            pendingRefresh = updateScope.launch {
                delay(550)
                try {
                    updateAll(appContext)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("NoteFlowWidgets", "Could not refresh widgets", error)
                }
            }
        }
    }
}

private val NoteIdParameter = ActionParameters.Key<Long>("note_id")
private val LineIndexParameter = ActionParameters.Key<Int>("line_index")

class ToggleTodoAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val noteId = parameters[NoteIdParameter] ?: return
        val lineIndex = parameters[LineIndexParameter] ?: return
        try {
            val repository = widgetRepository(context)
            val note = repository.getById(noteId) ?: return
            val body = ChecklistText.toggleLine(note.body, lineIndex) ?: return
            repository.upsert(note.copy(body = body, updatedAt = System.currentTimeMillis()))
            NoteWidgets.updateAll(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("NoteFlowWidgets", "Could not toggle checklist item", error)
        }
    }
}

@Composable
private fun QuickCreateContent(context: Context) {
    val size = LocalSize.current
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.primaryContainer)
            .cornerRadius(20.dp)
            .clickable(actionStartActivity(NoteWidgetIntent.activityIntent(context, NoteWidgetIntent.ACTION_CREATE_NOTE)))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "快速新建",
            style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onPrimaryContainer)
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = if (size.width < MediumWidgetSize.width) "＋ 新建笔记" else "＋ 开始写一条笔记",
            style = TextStyle(
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = GlanceTheme.colors.onPrimaryContainer
            )
        )
    }
}

@Composable
private fun RecentNotesContent(context: Context, notes: List<Note>) {
    val size = LocalSize.current
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(20.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "最近笔记",
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface)
        )
        Spacer(GlanceModifier.height(6.dp))
        val visible = notes.take(itemCountFor(size.height))
        if (visible.isEmpty()) {
            Text(
                text = "暂无笔记，点按新建",
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity(NoteWidgetIntent.activityIntent(context, NoteWidgetIntent.ACTION_CREATE_NOTE)))
                    .padding(vertical = 6.dp),
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant)
            )
        } else {
            visible.forEach { note ->
                val noteId = note.id ?: return@forEach
                Text(
                    text = noteLabel(note),
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity(openNoteIntent(context, noteId)))
                        .padding(vertical = 6.dp),
                    maxLines = 1,
                    style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurface)
                )
            }
        }
    }
}

@Composable
private fun TodoContent(context: Context, todos: List<WidgetTodoItem>) {
    val size = LocalSize.current
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(20.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "待办事项",
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface)
        )
        Spacer(GlanceModifier.height(6.dp))
        val visible = todos.take(itemCountFor(size.height))
        if (visible.isEmpty()) {
            Text(
                text = "暂无待办事项",
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant)
            )
        } else {
            visible.forEach { todo ->
                Row(
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "○",
                        modifier = GlanceModifier.clickable(
                            actionRunCallback<ToggleTodoAction>(
                                actionParametersOf(
                                    NoteIdParameter to todo.noteId,
                                    LineIndexParameter to todo.lineIndex
                                )
                            )
                        ),
                        style = TextStyle(fontSize = 16.sp, color = GlanceTheme.colors.primary)
                    )
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openNoteIntent(context, todo.noteId)))
                    ) {
                        Text(
                            text = todo.text,
                            maxLines = 1,
                            style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurface)
                        )
                        if (size.width >= ExpandedWidgetSize.width) {
                            Text(
                                text = todo.noteTitle,
                                maxLines = 1,
                                style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant)
                            )
                        }
                    }
                }
            }
        }
    }
}
