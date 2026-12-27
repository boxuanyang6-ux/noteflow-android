package com.ayato.notes.ui

import android.Manifest
import com.ayato.notes.widgets.NoteWidgetIntent
import com.ayato.notes.widgets.WidgetNavigationRequest
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ayato.notes.ai.AndroidAiSettingsStore
import com.ayato.notes.data.Note
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NoteLinkSyntax
import com.ayato.notes.data.PinChange
import com.ayato.notes.data.PinChangeResult
import com.ayato.notes.data.Tag
import com.ayato.notes.data.NotesRepository
import com.ayato.notes.transfer.NoteFileFormat
import com.ayato.notes.transfer.NoteFileTransfer
import com.ayato.notes.transfer.NoteImportResult
import com.ayato.notes.transfer.NoteTransferDocument
import com.ayato.notes.transfer.NoteTransferException
import com.ayato.notes.transfer.NoteBackupTransfer
import com.ayato.notes.transfer.NoteBackupTransferException
import com.ayato.notes.transfer.backupRestoreMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale

internal enum class AppScreen { NOTES, TIMELINE, GRAPH, SETTINGS, SEARCH, RECYCLE_BIN, TAG_MANAGER, EDITOR }

internal fun shouldShowBottomNavigation(screen: AppScreen): Boolean =
    screen == AppScreen.NOTES || screen == AppScreen.TIMELINE ||
        screen == AppScreen.GRAPH || screen == AppScreen.SETTINGS

internal data class NoteSection(val label: String, val notes: List<Note>)

internal fun noteSections(notes: List<Note>): List<NoteSection> = buildList {
    val pinned = notes.filter(Note::isPinned)
    val others = notes.filterNot(Note::isPinned)
    if (pinned.isNotEmpty()) add(NoteSection("已置顶", pinned))
    if (others.isNotEmpty()) add(NoteSection("其他笔记", others))
}

internal fun searchMatchRanges(text: String, query: String): List<IntRange> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()

    val matches = mutableListOf<IntRange>()
    var searchFrom = 0
    while (searchFrom <= text.length - term.length) {
        val start = text.indexOf(term, startIndex = searchFrom, ignoreCase = true)
        if (start < 0) break
        matches += start until start + term.length
        searchFrom = start + term.length
    }
    return matches
}

@Composable
private fun highlightedSearchText(text: String, query: String): AnnotatedString {
    val ranges = searchMatchRanges(text, query)
    val highlightStyle = SpanStyle(
        background = MaterialTheme.colorScheme.secondaryContainer,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        fontWeight = FontWeight.SemiBold
    )
    return buildAnnotatedString {
        append(text)
        ranges.forEach { range -> addStyle(highlightStyle, range.first, range.last + 1) }
    }
}

internal fun filterNotesByColor(
    notes: List<Note>,
    colorKey: Int?,
    customColorArgb: Long? = null
): List<Note> = when {
    customColorArgb != null -> notes.filter { it.customColorArgb == customColorArgb }
    colorKey == null -> notes
    else -> notes.filter { it.customColorArgb == null && it.colorKey == colorKey }
}

internal fun filterNotesByTag(notes: List<Note>, tagId: Long?): List<Note> =
    if (tagId == null) notes else notes.filter { note -> note.tags.any { it.id == tagId } }

internal fun toggleSelectedNoteId(selected: Set<Long>, noteId: Long): Set<Long> =
    if (noteId in selected) selected - noteId else selected + noteId

internal fun retainVisibleNoteIds(selected: Set<Long>, notes: List<Note>): Set<Long> =
    selected intersect notes.mapNotNull(Note::id).toSet()

internal fun parseTagColorHex(value: String): Long? {
    return parseOpaqueColorHex(value)
}

internal fun parseOpaqueColorHex(value: String): Long? {
    val hex = value.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { it.digitToIntOrNull(16) == null }) return null
    return 0xFF000000L or (hex.toLongOrNull(16) ?: return null)
}

internal fun formatTagColorHex(colorArgb: Long): String =
    formatOpaqueColorHex(colorArgb)

internal fun formatOpaqueColorHex(colorArgb: Long): String =
    String.format(Locale.ROOT, "#%06X", colorArgb and 0xFFFFFFL)

private fun formatVoiceDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1_000L).toInt()
    return "%02d:%02d".format(Locale.ROOT, totalSeconds / 60, totalSeconds % 60)
}

private fun tagColor(colorArgb: Long): Color = Color(colorArgb.toInt())

private fun tagColorContainer(colorArgb: Long): Color = tagColor(colorArgb).copy(alpha = 0.2f)

private fun tagColorForeground(colorArgb: Long): Color {
    val color = tagColor(colorArgb)
    val brightness = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
    return if (brightness > 0.58f) Color(0xFF202124) else color
}

internal fun editorBackTarget(origin: AppScreen): AppScreen = when (origin) {
    AppScreen.SEARCH -> AppScreen.SEARCH
    AppScreen.TIMELINE -> AppScreen.TIMELINE
    AppScreen.GRAPH -> AppScreen.GRAPH
    else -> AppScreen.NOTES
}

internal fun editorBackLabel(origin: AppScreen): String = when (origin) {
    AppScreen.SEARCH -> "返回搜索结果"
    AppScreen.TIMELINE -> "返回时间轴"
    AppScreen.GRAPH -> "返回关系图"
    else -> "返回笔记列表"
}

internal fun noteOverflowLabel(title: String): String =
    "${title.ifBlank { "无标题笔记" }} 的笔记操作"

internal fun readAnimatorMotionEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

internal fun usesAnimatorDurationScaleChangeListener(apiLevel: Int): Boolean = apiLevel >= 33

internal fun animatorMotionEnabledForScale(scale: Float): Boolean = scale > 0f

internal class AnimatorDurationScaleObserver(
    private val readMotionEnabled: () -> Boolean,
    private val onMotionEnabledChanged: (Boolean) -> Unit
) : LifecycleEventObserver {
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_RESUME) {
            onMotionEnabledChanged(readMotionEnabled())
        }
    }
}

private data class AnimatorDurationScaleSubscription(
    val registered: Boolean,
    val unregister: () -> Unit
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun registerAnimatorDurationScaleChangeListener(
    onScaleChanged: (Float) -> Unit
): AnimatorDurationScaleSubscription {
    val listener = ValueAnimator.DurationScaleChangeListener(onScaleChanged)
    val registered = ValueAnimator.registerDurationScaleChangeListener(listener)
    return AnimatorDurationScaleSubscription(registered) {
        if (registered) ValueAnimator.unregisterDurationScaleChangeListener(listener)
    }
}

internal class PinSnackbarController(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val snackbarHostState: SnackbarHostState
) {
    private var latestOperationId = 0L
    private var snackbarJob: Job? = null
    private val operationBarrier = Mutex()

    suspend fun beginOperation(): Long = operationBarrier.withLock {
        val operationId = ++latestOperationId
        val previousJob = snackbarJob
        previousJob?.cancelAndJoin()
        if (snackbarJob === previousJob) snackbarJob = null
        operationId
    }

    fun isLatest(operationId: Long): Boolean = operationId == latestOperationId

    fun completeOperation(
        operationId: Long,
        result: PinChangeResult,
        undo: suspend (PinChange) -> Boolean
    ) {
        if (!isLatest(operationId)) return
        when (result) {
            is PinChangeResult.Changed -> showSnackbar(
                operationId = operationId,
                message = if (result.change.isPinned) "笔记已置顶" else "已取消置顶",
                change = result.change,
                undo = undo
            )
            is PinChangeResult.AlreadyInRequestedState -> showSnackbar(
                operationId = operationId,
                message = if (result.isPinned) "笔记已置顶" else "已取消置顶"
            )
            PinChangeResult.Failed -> failOperation(operationId)
        }
    }

    fun failOperation(operationId: Long) {
        showSnackbar(operationId, "置顶操作失败，请重试")
    }

    private fun showSnackbar(
        operationId: Long,
        message: String,
        change: PinChange? = null,
        undo: (suspend (PinChange) -> Boolean)? = null
    ) {
        if (!isLatest(operationId)) return
        val previousJob = snackbarJob
        val nextJob = scope.launch(start = CoroutineStart.LAZY) {
            previousJob?.cancelAndJoin()
            if (!isLatest(operationId)) return@launch

            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (change != null) "撤销" else null,
                withDismissAction = true
            )
            if (change != null && result == androidx.compose.material3.SnackbarResult.ActionPerformed && isLatest(operationId)) {
                val restored = try {
                    checkNotNull(undo)(change)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (!restored && isLatest(operationId)) {
                    snackbarHostState.showSnackbar(
                        message = "置顶状态已变化，未撤销",
                        withDismissAction = true
                    )
                }
            }
        }
        snackbarJob = nextJob
        nextJob.start()
    }
}

internal fun pinActionLabel(isPinned: Boolean): String =
    if (isPinned) "取消置顶" else "置顶"

internal fun fabExpandedForScroll(
    previousIndex: Int,
    previousOffset: Int,
    currentIndex: Int,
    currentOffset: Int,
    currentlyExpanded: Boolean
): Boolean = when {
    currentIndex > previousIndex -> false
    currentIndex < previousIndex -> true
    currentOffset > previousOffset -> false
    currentOffset < previousOffset -> true
    else -> currentlyExpanded
}

@Composable
fun NotesRoot(
    repository: NotesRepository,
    widgetRequest: WidgetNavigationRequest? = null,
    onWidgetRequestConsumed: (Long) -> Unit = {},
    themeMode: NoteThemeMode = NoteThemeMode.SYSTEM,
    onThemeModeChange: (NoteThemeMode) -> Unit = {}
) {
    val context = LocalContext.current
    val searchHistoryStore = remember(context) { SharedPreferencesSearchHistoryStore(context) }
    val aiSettingsStore = remember(context) { AndroidAiSettingsStore(context) }
    val notesViewModel: NotesViewModel = viewModel(
        factory = NotesViewModelFactory(repository, searchHistoryStore)
    )
    val activeNotes by notesViewModel.notes.collectAsStateWithLifecycle()
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.NOTES) }
    var selectedNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editorOrigin by rememberSaveable { mutableStateOf(AppScreen.NOTES) }
    var editorSession by rememberSaveable { mutableIntStateOf(0) }
    var editorBackStack by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val searchListState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<NoteTransferDocument?>(null) }

    fun completeExport(uri: Uri?, format: NoteFileFormat) {
        val document = pendingExport
        pendingExport = null
        if (uri == null) return
        if (document == null) {
            scope.launch { snackbarHostState.showSnackbar("导出信息已失效，请重新选择格式。") }
            return
        }
        scope.launch {
            try {
                NoteFileTransfer.exportDocument(context, uri, format, document)
                snackbarHostState.showSnackbar("已导出为 ${format.label} 文件。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                snackbarHostState.showSnackbar(
                    (error as? NoteTransferException)?.userMessage ?: "导出失败，请检查所选位置后重试。"
                )
            }
        }
    }

    val markdownExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(NoteFileFormat.MARKDOWN.mimeType)
    ) { uri -> completeExport(uri, NoteFileFormat.MARKDOWN) }
    val textExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(NoteFileFormat.TEXT.mimeType)
    ) { uri -> completeExport(uri, NoteFileFormat.TEXT) }
    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(NoteFileFormat.JSON.mimeType)
    ) { uri -> completeExport(uri, NoteFileFormat.JSON) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    when (val result = NoteFileTransfer.importDocument(context, uri, repository)) {
                        is NoteImportResult.Imported -> snackbarHostState.showSnackbar("笔记已导入。")
                        is NoteImportResult.DuplicateSkipped -> snackbarHostState.showSnackbar(
                            "检测到相同内容，已跳过导入；本地笔记“${result.existingTitle.take(32)}”已保留。"
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    snackbarHostState.showSnackbar(
                        (error as? NoteTransferException)?.userMessage ?: "导入失败，请检查所选文件后重试。"
                    )
                }
            }
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(NoteBackupTransfer.MIME_TYPE)
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    NoteBackupTransfer.exportBackup(context, uri, repository)
                    snackbarHostState.showSnackbar("ZIP 备份已保存，包含笔记与支持的附件。")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    snackbarHostState.showSnackbar(
                        (error as? NoteBackupTransferException)?.userMessage ?: "ZIP 备份失败，请检查保存位置后重试。"
                    )
                }
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val result = NoteBackupTransfer.importBackup(context, uri, repository)
                    snackbarHostState.showSnackbar(backupRestoreMessage(result))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    snackbarHostState.showSnackbar(
                        (error as? NoteBackupTransferException)?.userMessage ?: "ZIP 恢复失败，请检查所选文件后重试。"
                    )
                }
            }
        }
    }

    fun launchExport(format: NoteFileFormat, document: NoteTransferDocument) {
        pendingExport = document
        val fileName = NoteFileTransfer.suggestedFileName(document.title, format)
        try {
            when (format) {
                NoteFileFormat.MARKDOWN -> markdownExportLauncher.launch(fileName)
                NoteFileFormat.TEXT -> textExportLauncher.launch(fileName)
                NoteFileFormat.JSON -> jsonExportLauncher.launch(fileName)
            }
        } catch (error: Exception) {
            pendingExport = null
            scope.launch {
                snackbarHostState.showSnackbar(
                    "无法打开系统保存窗口：${error.message?.takeIf(String::isNotBlank) ?: "请重试。"}"
                )
            }
        }
    }

    val pinSnackbarController = remember(scope, snackbarHostState) {
        PinSnackbarController(scope, snackbarHostState)
    }
    LaunchedEffect(widgetRequest) {
        val request = widgetRequest ?: return@LaunchedEffect
        when (request.action) {
            NoteWidgetIntent.ACTION_CREATE_NOTE -> {
                editorOrigin = AppScreen.NOTES
                selectedNoteId = null
                editorSession += 1
                currentScreen = AppScreen.EDITOR
            }
            NoteWidgetIntent.ACTION_OPEN_NOTE -> request.noteId?.let { noteId ->
                editorOrigin = AppScreen.NOTES
                selectedNoteId = noteId
                editorSession += 1
                currentScreen = AppScreen.EDITOR
            }
        }
        onWidgetRequestConsumed(request.requestId)
    }
    var motionEnabled by remember(context) { mutableStateOf(readAnimatorMotionEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = AnimatorDurationScaleObserver(
            readMotionEnabled = { readAnimatorMotionEnabled(context) },
            onMotionEnabledChanged = { motionEnabled = it }
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val subscription = registerAnimatorDurationScaleChangeListener { scale ->
                motionEnabled = animatorMotionEnabledForScale(scale)
            }
            motionEnabled = readAnimatorMotionEnabled(context)
            if (!subscription.registered) lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                subscription.unregister()
                if (!subscription.registered) lifecycleOwner.lifecycle.removeObserver(observer)
            }
        } else {
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    suspend fun showDeleteUndoSnackbar(deleted: Note) {
        val result = snackbarHostState.showSnackbar(
            message = "笔记已删除",
            actionLabel = "撤销",
            withDismissAction = true
        )
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            notesViewModel.undoDelete(deleted) {
                scope.launch {
                    val retry = snackbarHostState.showSnackbar("撤销失败", actionLabel = "重试")
                    if (retry == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                        notesViewModel.undoDelete(deleted) {}
                    }
                }
            }
        }
    }

    val onDeleteFromList: (Note) -> Unit = { note ->
        scope.launch {
            try {
                showDeleteUndoSnackbar(notesViewModel.delete(note))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("删除失败，请重试")
            }
        }
    }

    suspend fun performPinOperation(
        operation: suspend () -> PinChangeResult,
        undo: suspend (PinChange) -> Boolean
    ) {
        val operationId = pinSnackbarController.beginOperation()
        if (!pinSnackbarController.isLatest(operationId)) return
        try {
            pinSnackbarController.completeOperation(operationId, operation(), undo)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            pinSnackbarController.failOperation(operationId)
        }
    }

    val onSetPinnedFromList: (Note, Boolean) -> Unit = { note, isPinned ->
        scope.launch {
            performPinOperation(
                operation = { notesViewModel.changePinned(note, isPinned) },
                undo = notesViewModel::undoPinned
            )
        }
    }

    val onBulkSetPinned: (Set<Long>, Boolean) -> Unit = { noteIds, isPinned ->
        scope.launch {
            try {
                val changed = notesViewModel.setPinnedNotes(noteIds, isPinned)
                snackbarHostState.showSnackbar("已更新 $changed 条笔记的置顶状态")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("批量置顶失败，请重试")
            }
        }
    }

    val onBulkDelete: (Set<Long>) -> Unit = { noteIds ->
        scope.launch {
            try {
                val deleted = notesViewModel.softDeleteNotes(noteIds)
                snackbarHostState.showSnackbar("已将 $deleted 条笔记移入回收站")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("批量删除失败，请重试")
            }
        }
    }

    val onRestoreFromTrash: (Note) -> Unit = { note ->
        scope.launch {
            try {
                val restored = notesViewModel.restoreDeleted(note)
                snackbarHostState.showSnackbar(if (restored) "笔记已恢复" else "恢复失败，请重试")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("恢复失败，请重试")
            }
        }
    }

    val onPermanentlyDeleteFromTrash: (Note) -> Unit = { note ->
        scope.launch {
            try {
                val deleted = notesViewModel.permanentlyDelete(note)
                snackbarHostState.showSnackbar(if (deleted) "笔记已永久删除" else "删除失败，请重试")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("删除失败，请重试")
            }
        }
    }

    val onEmptyRecycleBin: () -> Unit = {
        scope.launch {
            try {
                val deletedCount = notesViewModel.emptyRecycleBin()
                snackbarHostState.showSnackbar(if (deletedCount > 0) "回收站已清空" else "回收站已经是空的")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("清空失败，请重试")
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Crossfade(
                    targetState = currentScreen,
                    modifier = Modifier.fillMaxSize(),
                    animationSpec = tween(durationMillis = if (motionEnabled) 160 else 0),
                    label = "NoteFlow page transition"
                ) { screen ->
            when (screen) {
                AppScreen.NOTES -> NotesListScreen(
                    viewModel = notesViewModel,
                    motionEnabled = motionEnabled,
                    onImportSingle = { importLauncher.launch(NoteFileFormat.supportedMimeTypes) },
                    onExportBackup = { backupExportLauncher.launch("noteflow-backup.zip") },
                    onRestoreBackup = {
                        backupImportLauncher.launch(
                            arrayOf(NoteBackupTransfer.MIME_TYPE, "application/x-zip-compressed", "application/octet-stream")
                        )
                    },
                    onSearch = { currentScreen = AppScreen.SEARCH },
                    onOpenTimeline = { currentScreen = AppScreen.TIMELINE },
                    onOpenGraph = { currentScreen = AppScreen.GRAPH },
                    onOpenTrash = { currentScreen = AppScreen.RECYCLE_BIN },
                    onManageTags = { currentScreen = AppScreen.TAG_MANAGER },
                    onCreate = {
                        editorOrigin = AppScreen.NOTES
                        selectedNoteId = null
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    },
                    onOpenNote = { id ->
                        editorOrigin = AppScreen.NOTES
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    },
                    onDeleteNote = onDeleteFromList,
                    onSetPinned = onSetPinnedFromList,
                    onBulkSetPinned = onBulkSetPinned,
                    onBulkDelete = onBulkDelete
                )

                AppScreen.GRAPH -> NoteGraphScreen(
                    graphFlow = notesViewModel.noteGraph,
                    onBack = { currentScreen = AppScreen.NOTES },
                    onOpenNote = { id ->
                        editorOrigin = AppScreen.GRAPH
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    }
                )

                AppScreen.TIMELINE -> TimelineScreen(
                    viewModel = notesViewModel,
                    onBack = { currentScreen = AppScreen.NOTES },
                    onOpenNote = { id ->
                        editorOrigin = AppScreen.TIMELINE
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    }
                )

                AppScreen.SEARCH -> SearchScreen(
                    viewModel = notesViewModel,
                    listState = searchListState,
                    motionEnabled = motionEnabled,
                    onDeleteNote = onDeleteFromList,
                    onSetPinned = onSetPinnedFromList,
                    onBack = { currentScreen = AppScreen.NOTES },
                    onOpenNote = { id ->
                        notesViewModel.recordSearch(notesViewModel.searchQuery.value)
                        editorOrigin = AppScreen.SEARCH
                        selectedNoteId = id
                        editorSession += 1
                        currentScreen = AppScreen.EDITOR
                    }
                )

                AppScreen.RECYCLE_BIN -> RecycleBinScreen(
                    viewModel = notesViewModel,
                    onBack = { currentScreen = AppScreen.NOTES },
                    onRestore = onRestoreFromTrash,
                    onPermanentlyDelete = onPermanentlyDeleteFromTrash,
                    onEmptyRecycleBin = onEmptyRecycleBin
                )

                AppScreen.TAG_MANAGER -> TagManagementScreen(
                    viewModel = notesViewModel,
                    onBack = { currentScreen = AppScreen.NOTES }
                )

                AppScreen.SETTINGS -> SettingsScreen(
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange
                )

                AppScreen.EDITOR -> {
                    val editorKey = "editor-$editorSession"
                    val editorViewModel: EditorViewModel = viewModel(
                        key = editorKey,
                        factory = EditorViewModelFactory(repository, selectedNoteId, aiSettingsStore)
                    )
                    EditorScreen(
                        viewModel = editorViewModel,
                        backLabel = editorBackLabel(editorOrigin),
                        activeNotes = activeNotes,
                        onNoteIdAvailable = { id -> selectedNoteId = id },
                        onOpenLinkedNote = { targetId, sourceId ->
                            if (targetId != selectedNoteId) {
                                val fromId = sourceId ?: selectedNoteId
                                if (fromId != null && fromId != targetId) editorBackStack = editorBackStack + fromId
                                selectedNoteId = targetId
                                editorSession += 1
                            }
                        },
                        onLinkedNoteError = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
                        onBack = {
                            scope.launch {
                                if (editorViewModel.flush()) {
                                    if (editorBackStack.isNotEmpty()) {
                                        selectedNoteId = editorBackStack.last()
                                        editorBackStack = editorBackStack.dropLast(1)
                                        editorSession += 1
                                    } else {
                                        currentScreen = editorBackTarget(editorOrigin)
                                    }
                                }
                            }
                        },
                        onDeleted = { deleted ->
                            editorBackStack = emptyList()
                            currentScreen = AppScreen.NOTES
                            scope.launch { showDeleteUndoSnackbar(deleted) }
                        },
                        onPinRequested = { isPinned ->
                            scope.launch {
                                performPinOperation(
                                    operation = { editorViewModel.changePinned(isPinned) },
                                    undo = editorViewModel::undoPinned
                                )
                            }
                        },
                        onDeleteFailed = {
                            scope.launch { snackbarHostState.showSnackbar("删除失败，请重试") }
                        },
                        onExportRequested = { format, document -> launchExport(format, document) }
                    )
                }
            }
                }
            }

            if (shouldShowBottomNavigation(currentScreen)) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentScreen == AppScreen.NOTES,
                        onClick = { currentScreen = AppScreen.NOTES },
                        icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        label = { Text("笔记") }
                    )
                    NavigationBarItem(
                        selected = currentScreen == AppScreen.TIMELINE,
                        onClick = { currentScreen = AppScreen.TIMELINE },
                        icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                        label = { Text("时间轴") }
                    )
                    NavigationBarItem(
                        selected = currentScreen == AppScreen.GRAPH,
                        onClick = { currentScreen = AppScreen.GRAPH },
                        icon = { Icon(Icons.Default.AccountTree, contentDescription = null) },
                        label = { Text("知识图谱") }
                    )
                    NavigationBarItem(
                        selected = currentScreen == AppScreen.SETTINGS,
                        onClick = { currentScreen = AppScreen.SETTINGS },
                        icon = { Icon(Icons.Filled.SettingsIcon, contentDescription = null) },
                        label = { Text("设置") }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (shouldShowBottomNavigation(currentScreen)) 80.dp else 0.dp)
        )
    }

}

@Composable
private fun SettingsScreen(
    themeMode: NoteThemeMode,
    onThemeModeChange: (NoteThemeMode) -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(title = { Text("设置") })
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("外观", style = MaterialTheme.typography.titleLarge)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("主题模式", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "更改后会立即应用并自动保存。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    NoteThemeMode.entries.forEach { mode ->
                        val isSelected = themeMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { selected = isSelected }
                                .clickable(role = Role.RadioButton) { onThemeModeChange(mode) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesListScreen(
    viewModel: NotesViewModel,
    motionEnabled: Boolean,
    onImportSingle: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onSearch: () -> Unit,
    onOpenTimeline: () -> Unit,
    onOpenGraph: () -> Unit,
    onOpenTrash: () -> Unit,
    onManageTags: () -> Unit,
    onCreate: () -> Unit,
    onOpenNote: (Long) -> Unit,
    onDeleteNote: (Note) -> Unit,
    onSetPinned: (Note, Boolean) -> Unit,
    onBulkSetPinned: (Set<Long>, Boolean) -> Unit,
    onBulkDelete: (Set<Long>) -> Unit
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    var dataMenuExpanded by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedNoteIds by remember { mutableStateOf(emptySet<Long>()) }
    var selectedColorKey by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedCustomColorArgb by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedTagId by rememberSaveable { mutableStateOf<Long?>(null) }
    val customColors = remember(notes) { notes.mapNotNull(Note::customColorArgb).distinct().sorted() }
    val visibleNotes = remember(notes, selectedColorKey, selectedCustomColorArgb, selectedTagId) {
        filterNotesByTag(filterNotesByColor(notes, selectedColorKey, selectedCustomColorArgb), selectedTagId)
    }
    val visibleNoteIds = remember(visibleNotes) { visibleNotes.mapNotNull(Note::id).toSet() }
    val allVisibleNotesSelected = visibleNoteIds.isNotEmpty() && selectedNoteIds.containsAll(visibleNoteIds)
    LaunchedEffect(visibleNotes) {
        selectedNoteIds = retainVisibleNoteIds(selectedNoteIds, visibleNotes)
    }
    LaunchedEffect(tags, selectedTagId) {
        if (selectedTagId != null && tags.none { it.id == selectedTagId }) selectedTagId = null
    }
    LaunchedEffect(notes, selectedCustomColorArgb) {
        if (selectedCustomColorArgb != null && notes.none { it.customColorArgb == selectedCustomColorArgb }) {
            selectedCustomColorArgb = null
        }
    }
    val listState = rememberLazyListState()
    var fabExpanded by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                fabExpanded = fabExpandedForScroll(
                    previousIndex = previousIndex,
                    previousOffset = previousOffset,
                    currentIndex = index,
                    currentOffset = offset,
                    currentlyExpanded = fabExpanded
                )
                previousIndex = index
                previousOffset = offset
            }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            if (selectionMode) "已选 ${selectedNoteIds.size} 项" else "笔记",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        if (selectionMode) TextButton(
                            onClick = {
                                selectionMode = false
                                selectedNoteIds = emptySet()
                            },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        ) { Text("取消") }
                        Box {
                            TextButton(
                                onClick = { dataMenuExpanded = true },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { contentDescription = "导入与 ZIP 备份" }
                            ) { Text("数据") }
                            DropdownMenu(
                                expanded = dataMenuExpanded,
                                onDismissRequest = { dataMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("导入单篇笔记") },
                                    onClick = { dataMenuExpanded = false; onImportSingle() }
                                )
                                DropdownMenuItem(
                                    text = { Text("恢复 ZIP 备份") },
                                    onClick = { dataMenuExpanded = false; onRestoreBackup() }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("导出 ZIP 备份") },
                                    onClick = { dataMenuExpanded = false; onExportBackup() }
                                )
                                DropdownMenuItem(
                                    text = { Text("笔记关系图") },
                                    onClick = { dataMenuExpanded = false; onOpenGraph() }
                                )
                                DropdownMenuItem(
                                    text = { Text("批量选择笔记") },
                                    onClick = { dataMenuExpanded = false; selectionMode = true }
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenTrash,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "打开回收站" }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                        }
                        IconButton(
                            onClick = onManageTags,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "管理标签" }
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                        }
                        IconButton(
                            onClick = onOpenTimeline,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "打开时间轴" }
                        ) {
                            Icon(Icons.Default.DateRange, contentDescription = null)
                        }
                        IconButton(
                            onClick = onSearch,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = "搜索笔记" }
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                        }
                        Spacer(Modifier.width(8.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "all-note-colors") {
                        FilterChip(
                            selected = selectedColorKey == null && selectedCustomColorArgb == null,
                            onClick = { selectedColorKey = null; selectedCustomColorArgb = null },
                            label = { Text("全部") }
                        )
                    }
                    items(NoteColor.entries, key = NoteColor::key) { color ->
                        FilterChip(
                            selected = selectedCustomColorArgb == null && selectedColorKey == color.key,
                            onClick = { selectedColorKey = color.key; selectedCustomColorArgb = null },
                            label = { Text(color.label) },
                            modifier = Modifier.semantics {
                                contentDescription = "按${color.label}筛选笔记"
                            }
                        )
                    }
                    items(customColors, key = { it }) { colorArgb ->
                        FilterChip(
                            selected = selectedCustomColorArgb == colorArgb,
                            onClick = { selectedColorKey = null; selectedCustomColorArgb = colorArgb },
                            label = { Text(formatOpaqueColorHex(colorArgb)) },
                            leadingIcon = {
                                Box(
                                    Modifier.size(12.dp)
                                        .background(Color(colorArgb.toInt()), CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            },
                            modifier = Modifier.semantics {
                                contentDescription = "按颜色 ${formatOpaqueColorHex(colorArgb)} 筛选笔记"
                                selected = selectedCustomColorArgb == colorArgb
                            }
                        )
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "all-note-tags") {
                        FilterChip(
                            selected = selectedTagId == null,
                            onClick = { selectedTagId = null },
                            label = { Text("全部标签") },
                            modifier = Modifier.semantics { contentDescription = "清除标签筛选" }
                        )
                    }
                    items(tags, key = { it.id ?: it.name }) { tag ->
                        FilterChip(
                            selected = selectedTagId == tag.id,
                            onClick = { selectedTagId = tag.id },
                            label = { Text(tag.name) },
                            leadingIcon = {
                                Box(
                                    Modifier.size(10.dp)
                                        .background(tagColor(tag.colorArgb), CircleShape)
                                        .border(1.dp, tagColorForeground(tag.colorArgb), CircleShape)
                                )
                            },
                            modifier = Modifier.semantics {
                                contentDescription = "按标签${tag.name}筛选笔记"
                                selected = selectedTagId == tag.id
                            }
                        )
                    }
                }
                if (selectionMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            selectedNoteIds = if (allVisibleNotesSelected) emptySet() else visibleNoteIds
                        }) { Text(if (allVisibleNotesSelected) "取消全选" else "全选") }
                        TextButton(
                            enabled = selectedNoteIds.isNotEmpty(),
                            onClick = { onBulkSetPinned(selectedNoteIds, true) }
                        ) { Text("批量置顶") }
                        TextButton(
                            enabled = selectedNoteIds.isNotEmpty(),
                            onClick = { onBulkSetPinned(selectedNoteIds, false) }
                        ) { Text("取消置顶") }
                        TextButton(
                            enabled = selectedNoteIds.isNotEmpty(),
                            onClick = {
                                onBulkDelete(selectedNoteIds)
                                selectedNoteIds = emptySet()
                                selectionMode = false
                            }
                        ) { Text("移入回收站") }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!selectionMode) ExtendedFloatingActionButton(
                expanded = true,
                onClick = onCreate,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = {
                    AnimatedVisibility(
                        visible = fabExpanded,
                        enter = if (motionEnabled) {
                            expandHorizontally(animationSpec = tween(180)) + fadeIn(animationSpec = tween(120))
                        } else EnterTransition.None,
                        exit = if (motionEnabled) {
                            shrinkHorizontally(animationSpec = tween(180)) + fadeOut(animationSpec = tween(90))
                        } else ExitTransition.None
                    ) { Text("新建笔记") }
                },
                modifier = Modifier
                    .animateContentSize(animationSpec = if (motionEnabled) tween(180) else androidx.compose.animation.core.snap())
                    .padding(end = 4.dp, bottom = 6.dp)
                    .semantics { contentDescription = "新建笔记" }
            )
        }
    ) { innerPadding ->
        if (visibleNotes.isEmpty() && selectedColorKey == null && selectedCustomColorArgb == null && selectedTagId == null) {
            EmptyNotesState(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                onCreate = onCreate
            )
        } else if (visibleNotes.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    if (selectedTagId != null) "这个标签下还没有笔记" else "这个颜色下还没有笔记",
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    selectedColorKey = null
                    selectedCustomColorArgb = null
                    selectedTagId = null
                }) { Text("清除筛选") }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                noteSectionItems(
                    sections = noteSections(visibleNotes),
                    motionEnabled = motionEnabled,
                    onOpenNote = onOpenNote,
                    onDeleteNote = onDeleteNote,
                    onSetPinned = onSetPinned,
                    selectionMode = selectionMode,
                    selectedNoteIds = selectedNoteIds,
                    onToggleSelection = { id -> selectedNoteIds = toggleSelectedNoteId(selectedNoteIds, id) }
                )
            }
        }
    }
}

@Composable
private fun RecycleBinScreen(
    viewModel: NotesViewModel,
    onBack: () -> Unit,
    onRestore: (Note) -> Unit,
    onPermanentlyDelete: (Note) -> Unit,
    onEmptyRecycleBin: () -> Unit
) {
    val deletedNotes by viewModel.deletedNotes.collectAsStateWithLifecycle()
    var pendingPermanentDelete by remember { mutableStateOf<Note?>(null) }
    var showEmptyRecycleBinConfirmation by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "返回笔记列表" }
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
                title = { Text("回收站", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (deletedNotes.isNotEmpty()) {
                        TextButton(
                            onClick = { showEmptyRecycleBinConfirmation = true },
                            modifier = Modifier.semantics { contentDescription = "清空回收站" }
                        ) { Text("清空") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        if (deletedNotes.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("回收站是空的", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "移至回收站的笔记会显示在这里。",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(deletedNotes, key = { it.id ?: 0L }) { note ->
                    DeletedNoteCard(
                        note = note,
                        onRestore = { onRestore(note) },
                        onRequestPermanentDelete = { pendingPermanentDelete = note }
                    )
                }
            }
        }
    }

    pendingPermanentDelete?.let { note ->
        val title = note.title.ifBlank { "无标题笔记" }
        AlertDialog(
            onDismissRequest = { pendingPermanentDelete = null },
            title = { Text("确认永久删除？") },
            text = { Text("“$title”及其内容将被永久删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPermanentDelete = null
                        onPermanentlyDelete(note)
                    },
                    modifier = Modifier.semantics { contentDescription = "确认永久删除 $title" }
                ) { Text("永久删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermanentDelete = null }) { Text("取消") }
            }
        )
    }

    if (showEmptyRecycleBinConfirmation) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleBinConfirmation = false },
            title = { Text("清空回收站？") },
            text = {
                Text("将永久删除回收站中的 ${deletedNotes.size} 条笔记，主列表中的笔记不会受影响。此操作无法撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleBinConfirmation = false
                        onEmptyRecycleBin()
                    },
                    modifier = Modifier.semantics { contentDescription = "确认清空回收站" }
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyRecycleBinConfirmation = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun TagManagementScreen(viewModel: NotesViewModel, onBack: () -> Unit) {
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showTagEditor by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf<Tag?>(null) }
    var tagName by rememberSaveable { mutableStateOf("") }
    var colorHex by rememberSaveable { mutableStateOf("#607D8B") }
    var editorError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteTag by remember { mutableStateOf<Tag?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)

    fun openEditor(tag: Tag? = null) {
        editingTag = tag
        tagName = tag?.name.orEmpty()
        colorHex = tag?.colorArgb?.let(::formatTagColorHex) ?: "#607D8B"
        editorError = null
        showTagEditor = true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "返回笔记列表" }
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
                title = { Text("标签管理", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { openEditor() },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("新建标签") },
                modifier = Modifier.semantics { contentDescription = "新建标签" }
            )
        }
    ) { innerPadding ->
        if (tags.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("还没有标签", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("创建标签后，可在编辑器中为笔记添加多个标签。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { openEditor() }) { Text("创建第一个标签") }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tags, key = { it.id ?: it.name }) { tag ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(14.dp)
                                    .background(tagColor(tag.colorArgb), CircleShape)
                                    .border(1.dp, tagColorForeground(tag.colorArgb), CircleShape)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(tag.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton(
                                onClick = { openEditor(tag) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { contentDescription = "编辑标签 ${tag.name}" }
                            ) { Icon(Icons.Default.Edit, contentDescription = null) }
                            IconButton(
                                onClick = { pendingDeleteTag = tag; deleteError = null },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { contentDescription = "删除标签 ${tag.name}" }
                            ) { Icon(Icons.Default.Delete, contentDescription = null) }
                        }
                    }
                }
            }
        }
    }

    if (showTagEditor) {
        AlertDialog(
            onDismissRequest = { showTagEditor = false },
            title = { Text(if (editingTag == null) "新建标签" else "编辑标签") },
            text = {
                Column {
                    OutlinedTextField(
                        value = tagName,
                        onValueChange = { if (it.length <= 40) tagName = it },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "标签名称" },
                        label = { Text("名称") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(12.dp))
                    val previewColor = parseTagColorHex(colorHex) ?: 0xFF607D8BL
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("HEX 颜色", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier.size(24.dp)
                                .background(tagColor(previewColor), CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        )
                    }
                    OutlinedTextField(
                        value = colorHex,
                        onValueChange = { value ->
                            colorHex = value.filter {
                                it == '#' || it.isDigit() || it.lowercaseChar() in 'a'..'f'
                            }.uppercase(Locale.ROOT).take(7)
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "标签 HEX 颜色" },
                        label = { Text("例如 #607D8B") },
                        singleLine = true
                    )
                    editorError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = tagName.trim()
                        val colorArgb = parseTagColorHex(colorHex)
                        if (name.isBlank()) {
                            editorError = "请输入标签名称"
                        } else if (colorArgb == null) {
                            editorError = "请输入有效的 6 位 HEX 颜色，例如 #607D8B"
                        } else {
                            scope.launch {
                                try {
                                    val oldTag = editingTag
                                    if (oldTag == null) viewModel.createTag(name, colorArgb)
                                    else viewModel.updateTag(oldTag.copy(name = name, colorArgb = colorArgb))
                                    showTagEditor = false
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    editorError = error.message ?: "保存标签失败，请重试"
                                }
                            }
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = "保存标签" }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showTagEditor = false }) { Text("取消") }
            }
        )
    }

    pendingDeleteTag?.let { tag ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTag = null },
            title = { Text("删除标签？") },
            text = {
                Column {
                    Text("将删除“${tag.name}”及其笔记关联；相关笔记和内容会保留。")
                    deleteError?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                if (viewModel.deleteTag(tag)) pendingDeleteTag = null
                                else deleteError = "标签已不存在"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                deleteError = "删除失败，请重试"
                            }
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = "确认删除标签 ${tag.name}" }
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteTag = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun DeletedNoteCard(
    note: Note,
    onRestore: () -> Unit,
    onRequestPermanentDelete: () -> Unit
) {
    val title = note.title.ifBlank { "无标题笔记" }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = noteColorContainer(note.colorKey, note.customColorArgb),
            contentColor = noteColorForeground(note.colorKey, note.customColorArgb)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                if (note.isPinned) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "已置顶",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            val preview = note.body.replace('\n', ' ').trim()
            if (preview.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyLarge,
                    color = noteColorSecondaryForeground(note.colorKey, note.customColorArgb),
                    maxLines = 2
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onRestore,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "恢复 $title" }
                ) { Text("恢复") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = onRequestPermanentDelete,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "$title 的永久删除" }
                ) { Text("永久删除") }
            }
        }
    }
}

@Composable
private fun EmptyNotesState(modifier: Modifier = Modifier, onCreate: () -> Unit) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(92.dp).background(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.extraLarge
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Edit,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Spacer(Modifier.height(24.dp))
        Text("从一条想法开始", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "把灵感、清单或随手记留在这里。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        FilledTonalButton(
            onClick = onCreate,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("写一条笔记")
        }
    }
}

private fun LazyListScope.noteSectionItems(
    sections: List<NoteSection>,
    motionEnabled: Boolean,
    onOpenNote: (Long) -> Unit,
    onDeleteNote: (Note) -> Unit,
    onSetPinned: (Note, Boolean) -> Unit,
    searchQuery: String? = null,
    selectionMode: Boolean = false,
    selectedNoteIds: Set<Long> = emptySet(),
    onToggleSelection: (Long) -> Unit = {}
) {
    sections.forEach { section ->
        item(key = "section-${section.label}") {
            Text(
                text = section.label,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(section.notes, key = { it.id ?: 0L }) { note ->
            NoteCard(
                note = note,
                onClick = {
                    note.id?.let { id -> if (selectionMode) onToggleSelection(id) else onOpenNote(id) }
                },
                onDelete = { onDeleteNote(note) },
                onSetPinned = { isPinned -> onSetPinned(note, isPinned) },
                motionEnabled = motionEnabled,
                selectionMode = selectionMode,
                isSelected = note.id?.let(selectedNoteIds::contains) == true,
                onSelectionToggle = { note.id?.let(onToggleSelection) },
                searchQuery = searchQuery,
                modifier = Modifier.animateItem(
                    placementSpec = if (motionEnabled) spring(stiffness = Spring.StiffnessMediumLow) else null
                )
            )
        }
    }
}

@Composable
private fun NoteCard(
    note: Note,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onSetPinned: (Boolean) -> Unit,
    motionEnabled: Boolean,
    modifier: Modifier = Modifier,
    searchQuery: String? = null,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectionToggle: () -> Unit = onClick
) {
    var menuExpanded by remember(note.id) { mutableStateOf(false) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = noteColorContainer(note.colorKey, note.customColorArgb),
            contentColor = noteColorForeground(note.colorKey, note.customColorArgb)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .semantics { selected = isSelected }
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onSelectionToggle() },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = highlightedSearchText(note.title.ifBlank { "无标题笔记" }, searchQuery.orEmpty()),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    AnimatedVisibility(
                        visible = note.isPinned,
                        enter = if (motionEnabled) {
                            fadeIn(tween(140)) + scaleIn(initialScale = 0.85f, animationSpec = tween(140))
                        } else EnterTransition.None,
                        exit = if (motionEnabled) {
                            fadeOut(tween(100)) + scaleOut(targetScale = 0.85f, animationSpec = tween(100))
                        } else ExitTransition.None
                    ) {
                        Row(
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = "已置顶"
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "已置顶",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                val preview = note.body.replace('\n', ' ').trim()
                if (preview.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = highlightedSearchText(preview, searchQuery.orEmpty()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = noteColorSecondaryForeground(note.colorKey, note.customColorArgb),
                        maxLines = 2
                    )
                }
                if (note.tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "关联标签：${note.tags.joinToString("、") { it.name }}"
                        },
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(note.tags, key = { it.id ?: it.name }) { tag -> TagPill(tag, searchQuery) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = DateUtils.getRelativeTimeSpanString(
                        note.updatedAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                    ).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = noteColorSecondaryForeground(note.colorKey, note.customColorArgb),
                )
            }
            if (!selectionMode) Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = noteOverflowLabel(note.title) }
                ) { Icon(Icons.Default.MoreVert, contentDescription = null) }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(pinActionLabel(note.isPinned)) },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onSetPinned(!note.isPinned)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("删除") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TagPill(tag: Tag, searchQuery: String? = null) {
    Text(
        text = highlightedSearchText(tag.name, searchQuery.orEmpty()),
        modifier = Modifier.background(tagColorContainer(tag.colorArgb), MaterialTheme.shapes.small)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .semantics { contentDescription = "标签：${tag.name}" },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SearchScreen(
    viewModel: NotesViewModel,
    listState: LazyListState,
    motionEnabled: Boolean,
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit,
    onDeleteNote: (Note) -> Unit,
    onSetPinned: (Note, Boolean) -> Unit
) {
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("搜索笔记", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 22.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onSearchQueryChanged,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    .semantics { contentDescription = "搜索标题、正文或标签" },
                placeholder = { Text("搜索标题、正文或标签") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { viewModel.clearSearch(); focusManager.clearFocus() },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "清除搜索" }
                        ) { Icon(Icons.Default.Close, contentDescription = null) }
                    }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    viewModel.recordSearch(query)
                    focusManager.clearFocus()
                })
            )

            when {
                query.isBlank() -> {
                    if (searchHistory.isEmpty()) {
                        SearchHint(
                            title = "搜索你的笔记",
                            subtitle = "输入关键词，按标题、正文或标签查找。",
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "最近搜索",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                TextButton(onClick = viewModel::clearSearchHistory) { Text("清除") }
                            }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(searchHistory, key = { it }) { recentQuery ->
                                    RecentSearchRow(
                                        query = recentQuery,
                                        onSelect = {
                                            viewModel.useRecentSearch(recentQuery)
                                            focusManager.clearFocus()
                                        },
                                        onRemove = { viewModel.removeRecentSearch(recentQuery) }
                                    )
                                }
                            }
                        }
                    }
                }
                results.isEmpty() -> Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("没有找到相关笔记", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text("试试其他关键词，或清除搜索。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = viewModel::clearSearch) { Text("清除搜索") }
                }
                else -> Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    Text(
                        "${results.size} 条结果 · 置顶优先，最近更新在前",
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        noteSectionItems(
                            sections = noteSections(results),
                            motionEnabled = motionEnabled,
                            onOpenNote = onOpenNote,
                            onDeleteNote = onDeleteNote,
                            onSetPinned = onSetPinned,
                            searchQuery = query
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentSearchRow(query: String, onSelect: () -> Unit, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onSelect)
            .padding(start = 4.dp, end = 0.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(query, modifier = Modifier.weight(1f), maxLines = 1)
        IconButton(
            onClick = onRemove,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = "删除最近搜索 $query" }
        ) { Icon(Icons.Default.Close, contentDescription = null) }
    }
}

@Composable
private fun SearchHint(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EditorScreen(
    viewModel: EditorViewModel,
    backLabel: String,
    activeNotes: List<Note>,
    onNoteIdAvailable: (Long) -> Unit,
    onOpenLinkedNote: (Long, Long?) -> Unit,
    onLinkedNoteError: (String) -> Unit,
    onBack: () -> Unit,
    onDeleted: (Note) -> Unit,
    onDeleteFailed: () -> Unit,
    onPinRequested: (Boolean) -> Unit,
    onExportRequested: (NoteFileFormat, NoteTransferDocument) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var imageCaptureError by rememberSaveable { mutableStateOf<String?>(null) }
    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) scope.launch { viewModel.addImageFromUri(context, uri) }
    }
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val path = pendingCameraPath
        pendingCameraPath = null
        val capturedFile = path?.let(::File)
        if (success && capturedFile != null) {
            scope.launch {
                try {
                    viewModel.addImageFromUri(context, Uri.fromFile(capturedFile), "image/jpeg")
                } finally {
                    capturedFile.delete()
                }
            }
        } else {
            capturedFile?.delete()
            if (!success) imageCaptureError = "拍摄未完成，请重试。"
        }
    }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scope.launch { viewModel.startVoiceRecording(context) }
        else viewModel.onMicrophonePermissionDenied()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                scope.launch {
                    flushEditorOnStop(viewModel)
                    if (viewModel.uiState.value.isRecording) viewModel.stopVoiceRecording()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var exportDialogVisible by rememberSaveable(state.noteId) { mutableStateOf(false) }
    var showNoteLinkPicker by rememberSaveable(state.noteId) { mutableStateOf(false) }
    var noteLinkSearch by rememberSaveable(state.noteId) { mutableStateOf("") }
    var showCreateLinkedNoteDialog by rememberSaveable(state.noteId) { mutableStateOf(false) }
    var newLinkedNoteTitle by rememberSaveable(state.noteId) { mutableStateOf("") }
    var noteLinkCreationError by rememberSaveable(state.noteId) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.noteId) {
        state.noteId?.let(onNoteIdAvailable)
    }
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = noteColorContainer(state.colorKey, state.customColorArgb),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = backLabel }
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
                title = { Text("笔记", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    AiAssistantEntryButton(state = state, viewModel = viewModel)
                    SaveStatusLabel(status = state.saveStatus, isLoading = state.isLoading, onRetry = viewModel::retrySave)
                    if (state.noteId != null) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "更多选项" }
                            ) { Icon(Icons.Default.MoreVert, contentDescription = null) }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(pinActionLabel(state.isPinned)) },
                                    leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        val isPinned = !state.isPinned
                                        onPinRequested(isPinned)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("删除笔记") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        scope.launch {
                                            try {
                                                viewModel.deleteCurrent()?.let(onDeleted)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                onDeleteFailed()
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = noteColorContainer(state.colorKey, state.customColorArgb),
                    titleContentColor = noteColorForeground(state.colorKey, state.customColorArgb),
                    navigationIconContentColor = noteColorForeground(state.colorKey, state.customColorArgb),
                    actionIconContentColor = noteColorForeground(state.colorKey, state.customColorArgb)
                )
            )
        }
    ) { innerPadding ->
        if (state.loadFailed) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("无法打开这条笔记", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onBack) { Text("返回") }
            }
        } else {
            val focusManager = LocalFocusManager.current
            var previewMode by rememberSaveable(state.noteId) { mutableStateOf(false) }
            var showChecklist by rememberSaveable(state.noteId) { mutableStateOf(false) }
            var bodyFieldValue by remember(state.noteId) { mutableStateOf(TextFieldValue(state.body)) }
            LaunchedEffect(state.body) {
                if (bodyFieldValue.text != state.body) {
                    val selection = bodyFieldValue.selection
                    bodyFieldValue = TextFieldValue(
                        text = state.body,
                        selection = TextRange(
                            selection.start.coerceIn(0, state.body.length),
                            selection.end.coerceIn(0, state.body.length)
                        )
                    )
                }
            }
            val checklistEntries = if (showChecklist && !previewMode) {
                remember(state.body) { ChecklistText.entries(state.body) }
            } else emptyList()
            val previewBlocks = if (previewMode) {
                remember(state.body) { MarkdownDocumentParser.parse(state.body) }
            } else emptyList()

            fun applyEdit(edit: MarkdownEditResult) {
                bodyFieldValue = TextFieldValue(
                    edit.text,
                    selection = TextRange(edit.selectionStart, edit.selectionEnd)
                )
                viewModel.applyBodyEdit(edit)
            }

            fun format(action: (String, Int, Int) -> MarkdownEditResult) {
                val selection = bodyFieldValue.selection
                applyEdit(action(bodyFieldValue.text, selection.start, selection.end))
            }

            fun insertNoteLink(targetId: Long, title: String) {
                val value = bodyFieldValue
                val start = minOf(value.selection.start, value.selection.end).coerceIn(0, value.text.length)
                val end = maxOf(value.selection.start, value.selection.end).coerceIn(0, value.text.length)
                val link = NoteLinkSyntax.format(targetId, title)
                val updated = value.text.replaceRange(start, end, link)
                val caret = start + link.length
                applyEdit(MarkdownEditResult(updated, caret, caret))
            }

            fun openLinkedNote(targetId: Long) {
                scope.launch {
                    if (viewModel.flush()) onOpenLinkedNote(targetId, viewModel.uiState.value.noteId)
                    else onLinkedNoteError("当前笔记尚未保存，请稍后重试")
                }
            }

            fun insertChecklistItem() {
                val current = bodyFieldValue.text
                val updated = ChecklistText.appendItem(current)
                applyEdit(MarkdownEditResult(updated, updated.length, updated.length))
            }

            fun requestExport(format: NoteFileFormat) {
                val document = NoteTransferDocument(state.title, bodyFieldValue.text)
                exportDialogVisible = false
                scope.launch {
                    viewModel.flush()
                    onExportRequested(format, document)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    TextField(
                        value = state.title,
                        onValueChange = viewModel::onTitleChanged,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 58.dp)
                            .semantics { contentDescription = "笔记标题" },
                        enabled = !state.isLoading,
                        placeholder = { Text("标题", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp)) },
                        textStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 28.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = noteColorForeground(state.colorKey, state.customColorArgb)
                        ),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                        colors = editorTextFieldColors(state.colorKey, state.customColorArgb)
                    )
                }
                item {
                    NoteColorPalette(
                        selectedColorKey = state.colorKey,
                        selectedCustomColorArgb = state.customColorArgb,
                        enabled = !state.isLoading,
                        onColorSelected = viewModel::onColorChanged,
                        onCustomColorSelected = viewModel::onCustomColorChanged
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "标签",
                            modifier = Modifier.width(44.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = noteColorSecondaryForeground(state.colorKey, state.customColorArgb)
                        )
                        if (state.availableTags.isEmpty()) {
                            Text(
                                "请先在首页创建标签",
                                modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 14.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = noteColorSecondaryForeground(state.colorKey, state.customColorArgb)
                            )
                        } else {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                items(state.availableTags, key = { it.id ?: it.name }) { tag ->
                                    val tagId = tag.id
                                    val isSelected = tagId != null && tagId in state.selectedTagIds
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { tagId?.let(viewModel::onTagToggled) },
                                        enabled = !state.isLoading,
                                        label = { Text(tag.name) },
                                        leadingIcon = {
                                            Box(
                                                Modifier.size(10.dp)
                                                    .background(tagColor(tag.colorArgb), CircleShape)
                                                    .border(1.dp, tagColorForeground(tag.colorArgb), CircleShape)
                                            )
                                        },
                                        modifier = Modifier.semantics {
                                            contentDescription = "${if (isSelected) "移除" else "添加"}标签${tag.name}"
                                            selected = isSelected
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    HorizontalDivider(color = noteColorSecondaryForeground(state.colorKey, state.customColorArgb).copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (previewMode) "Markdown 预览" else "Markdown 正文",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = noteColorForeground(state.colorKey, state.customColorArgb)
                        )
                        TextButton(onClick = { previewMode = !previewMode }) {
                            Text(if (previewMode) "继续编辑" else "预览")
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        @Composable
                        fun Tool(label: String, enabled: Boolean = true, onClick: () -> Unit) {
                            TextButton(onClick = onClick, enabled = enabled && !state.isLoading) { Text(label) }
                        }
                        Tool("H1") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 1) } }
                        Tool("H2") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 2) } }
                        Tool("H3") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 3) } }
                        Tool("H4") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 4) } }
                        Tool("H5") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 5) } }
                        Tool("H6") { format { text, start, end -> MarkdownEditorActions.heading(text, start, end, 6) } }
                        Tool("粗体") { format(MarkdownEditorActions::bold) }
                        Tool("斜体") { format(MarkdownEditorActions::italic) }
                        Tool("删除线") { format(MarkdownEditorActions::strikethrough) }
                        Tool("引用") { format(MarkdownEditorActions::quote) }
                        Tool("无序列表") { format(MarkdownEditorActions::unorderedList) }
                        Tool("有序列表") { format(MarkdownEditorActions::orderedList) }
                        Tool("代码块") { format(MarkdownEditorActions::codeBlock) }
                        Tool("链接") { format(MarkdownEditorActions::link) }
                        Tool("笔记链接") { showNoteLinkPicker = true }
                        Tool("任务") { insertChecklistItem() }
                        Tool("撤销", state.canUndoBody) { if (viewModel.undoBody()) Unit }
                        Tool("恢复", state.canRedoBody) { if (viewModel.redoBody()) Unit }
                        Tool("复制") {
                            val copied = noteShareText(state.title, bodyFieldValue.text)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("NoteFlow 笔记", copied))
                        }
                        Tool("分享") {
                            val shared = noteShareText(state.title, bodyFieldValue.text)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shared)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "分享笔记"))
                        }
                        Tool("导出") { exportDialogVisible = true }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("语音附件", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            if (!state.isRecording) {
                                FilledTonalButton(
                                    enabled = !state.isLoading,
                                    onClick = {
                                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            scope.launch { viewModel.startVoiceRecording(context) }
                                        } else {
                                            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                ) { Text("开始录音") }
                            } else {
                                Text("录制 ${formatVoiceDuration(state.recordingDurationMs)}", style = MaterialTheme.typography.labelLarge)
                                TextButton(onClick = {
                                    if (state.isRecordingPaused) viewModel.resumeVoiceRecording() else viewModel.pauseVoiceRecording()
                                }) { Text(if (state.isRecordingPaused) "继续" else "暂停") }
                                TextButton(onClick = { scope.launch { viewModel.stopVoiceRecording() } }) { Text("停止并保存") }
                            }
                        }
                        state.voiceErrorMessage?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.audioAttachments.isEmpty()) {
                            Text("录音仅保存在此设备的应用内部存储。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        } else {
                            state.audioAttachments.forEach { attachment ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${attachment.fileName} · ${formatVoiceDuration(attachment.durationMs)}",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2
                                    )
                                    TextButton(onClick = { scope.launch { viewModel.playAudioAttachment(attachment.id) } }) {
                                        Text(if (state.playingAttachmentId == attachment.id) "停止" else "播放")
                                    }
                                    TextButton(onClick = { scope.launch { viewModel.deleteAudioAttachment(attachment.id) } }) {
                                        Text("删除")
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("图片与文字识别", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                enabled = !state.isLoading,
                                onClick = {
                                    imagePickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            ) { Text("从相册选图") }
                            FilledTonalButton(
                                enabled = !state.isLoading,
                                onClick = {
                                    val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                                    if (cameraIntent.resolveActivity(context.packageManager) == null) {
                                        imageCaptureError = "此设备没有可用的相机应用。"
                                    } else {
                                        var outputFile: File? = null
                                        try {
                                            val directory = File(context.cacheDir, "noteflow-camera")
                                            if (!directory.exists() && !directory.mkdirs()) error("无法创建相机临时目录")
                                            outputFile = File.createTempFile("capture_", ".jpg", directory)
                                            val outputUri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                outputFile
                                            )
                                            pendingCameraPath = outputFile.absolutePath
                                            imageCaptureError = null
                                            cameraCaptureLauncher.launch(outputUri)
                                        } catch (error: Exception) {
                                            outputFile?.delete()
                                            pendingCameraPath = null
                                            imageCaptureError = error.message?.takeIf(String::isNotBlank) ?: "无法启动系统相机，请重试。"
                                        }
                                    }
                                }
                            ) { Text("拍照") }
                        }
                        imageCaptureError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        Text(
                            "图片与识别文本不会上传；中文 OCR 在设备上处理。ML Kit SDK 可能联系 Google 获取更新/兼容信息，并发送性能/使用统计。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (state.imageAttachments.isEmpty()) {
                            Text("图片原件会保存在此设备的应用内部存储。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        } else {
                            state.imageAttachments.forEach { attachment ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${attachment.fileName} · ${attachment.byteCount / 1024} KB",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2
                                    )
                                    TextButton(onClick = { scope.launch { viewModel.deleteImageAttachment(attachment.id) } }) {
                                        Text("删除")
                                    }
                                }
                            }
                        }
                        when (state.imageOcrStatus) {
                            ImageOcrStatus.IDLE -> Unit
                            ImageOcrStatus.PROCESSING -> {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("正在识别中文文字…", style = MaterialTheme.typography.bodySmall)
                            }
                            ImageOcrStatus.READY -> {
                                Text("识别结果（确认后才会插入正文）", style = MaterialTheme.typography.labelLarge)
                                Text(state.recognizedImageText, style = MaterialTheme.typography.bodyMedium)
                                TextButton(
                                    enabled = !state.isLoading,
                                    onClick = {
                                        val insertion = viewModel.confirmRecognizedText(
                                            bodyFieldValue.selection.start,
                                            bodyFieldValue.selection.end
                                        )
                                        if (insertion != null) {
                                            bodyFieldValue = TextFieldValue(
                                                insertion.text,
                                                selection = TextRange(insertion.selectionStart, insertion.selectionEnd)
                                            )
                                        }
                                    }
                                ) { Text("确认插入到正文") }
                            }
                            ImageOcrStatus.NO_TEXT -> Text("没有识别到文字；原图仍作为附件保留。", style = MaterialTheme.typography.bodySmall)
                            ImageOcrStatus.FAILED -> {
                                Text(
                                    state.imageErrorMessage ?: "识别失败，请重试。",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (state.ocrAttachmentId != null) {
                                    TextButton(onClick = { viewModel.retryImageOcr(context) }) { Text("重试识别") }
                                }
                            }
                        }
                        state.imageErrorMessage
                            ?.takeIf { state.imageOcrStatus != ImageOcrStatus.FAILED }
                            ?.let { message ->
                                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                    }
                }
                if (state.outgoingNoteLinks.isNotEmpty() || state.noteBacklinks.isNotEmpty()) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (state.outgoingNoteLinks.isNotEmpty()) {
                                Text("链接到", style = MaterialTheme.typography.titleSmall)
                                state.outgoingNoteLinks.forEach { link ->
                                    val label = link.resolvedTargetTitle?.ifBlank { "无标题笔记" } ?: link.targetTitleAtLink
                                    val status = when {
                                        link.resolvedTargetTitle == null -> "目标已永久删除"
                                        link.targetIsDeleted == true -> "在回收站"
                                        else -> "打开"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                                            .clickable {
                                                when {
                                                    link.resolvedTargetTitle == null -> onLinkedNoteError("“$label”已被永久删除")
                                                    link.targetIsDeleted == true -> onLinkedNoteError("“$label”在回收站中，恢复后即可打开")
                                                    else -> openLinkedNote(link.targetNoteId)
                                                }
                                            }.padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (state.noteBacklinks.isNotEmpty()) {
                                Text("反向链接", style = MaterialTheme.typography.titleSmall)
                                state.noteBacklinks.forEach { link ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                                            .clickable { openLinkedNote(link.sourceNoteId) }
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            link.sourceTitle?.ifBlank { "无标题笔记" } ?: "无标题笔记",
                                            modifier = Modifier.weight(1f),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1
                                        )
                                        Text("打开", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!previewMode) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "任务清单",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                color = noteColorForeground(state.colorKey, state.customColorArgb)
                            )
                            TextButton(onClick = { showChecklist = !showChecklist }) {
                                Text(if (showChecklist) "收起" else "查看任务")
                            }
                            FilledTonalButton(
                                onClick = { insertChecklistItem(); showChecklist = true },
                                enabled = !state.isLoading
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("添加")
                            }
                        }
                    }
                    if (showChecklist) {
                        items(checklistEntries, key = { "task-${it.lineIndex}" }) { entry ->
                            val label = entry.text.ifBlank { "新任务" }
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = entry.checked,
                                    onCheckedChange = { viewModel.onChecklistItemToggled(entry.lineIndex) },
                                    enabled = !state.isLoading,
                                    modifier = Modifier.semantics {
                                        contentDescription = "${if (entry.checked) "取消完成" else "完成"}任务：$label"
                                    }
                                )
                                Text(
                                    label,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = noteColorForeground(state.colorKey, state.customColorArgb)
                                )
                            }
                        }
                    }
                    item {
                        TextField(
                            value = bodyFieldValue,
                            onValueChange = { updated ->
                                bodyFieldValue = updated
                                viewModel.onBodyChanged(updated.text)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp)
                                .semantics { contentDescription = "笔记正文" },
                            enabled = !state.isLoading,
                            placeholder = { Text("写下你的想法…", color = noteColorSecondaryForeground(state.colorKey, state.customColorArgb)) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                                color = noteColorForeground(state.colorKey, state.customColorArgb)
                            ),
                            maxLines = 20,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                            colors = editorTextFieldColors(state.colorKey, state.customColorArgb)
                        )
                    }
                } else {
                    items(previewBlocks, key = { "preview-${it.lineIndex}" }) { block ->
                        MarkdownPreviewBlock(
                            block = block,
                            foreground = noteColorForeground(state.colorKey, state.customColorArgb),
                            onTaskToggled = viewModel::onChecklistItemToggled,
                            onNoteLinkClicked = { targetId ->
                                scope.launch {
                                    val target = viewModel.resolveNoteLinkTarget(targetId)
                                    when {
                                        target == null -> onLinkedNoteError("此笔记链接的目标已永久删除")
                                        target.isDeleted -> onLinkedNoteError("“${target.title.ifBlank { "无标题笔记" }}”在回收站中，恢复后即可打开")
                                        !viewModel.flush() -> onLinkedNoteError("当前笔记尚未保存，请稍后重试")
                                        else -> onOpenLinkedNote(targetId, viewModel.uiState.value.noteId)
                                    }
                                }
                            }
                        )
                    }
                }
            }
            if (showNoteLinkPicker) {
                val candidates = activeNotes.filter { note ->
                    note.id != state.noteId && note.title.contains(noteLinkSearch.trim(), ignoreCase = true)
                }
                AlertDialog(
                    onDismissRequest = { showNoteLinkPicker = false },
                    title = { Text("插入笔记链接") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = noteLinkSearch,
                                onValueChange = { noteLinkSearch = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("查找笔记") },
                                singleLine = true
                            )
                            Spacer(Modifier.height(8.dp))
                            if (candidates.isEmpty()) {
                                Text("没有匹配的笔记；可以新建并插入链接。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                                    items(candidates, key = { it.id ?: it.title.hashCode().toLong() }) { note ->
                                        TextButton(
                                            onClick = {
                                                val targetId = note.id
                                                if (targetId != null) {
                                                    insertNoteLink(targetId, note.title.ifBlank { "无标题笔记" })
                                                    showNoteLinkPicker = false
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(note.title.ifBlank { "无标题笔记" }, modifier = Modifier.fillMaxWidth(), maxLines = 1)
                                        }
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    showNoteLinkPicker = false
                                    showCreateLinkedNoteDialog = true
                                }
                            ) { Text("新建笔记并插入链接") }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showNoteLinkPicker = false }) { Text("完成") } }
                )
            }
            if (showCreateLinkedNoteDialog) {
                AlertDialog(
                    onDismissRequest = { showCreateLinkedNoteDialog = false },
                    title = { Text("新建链接目标") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = newLinkedNoteTitle,
                                onValueChange = { newLinkedNoteTitle = it; noteLinkCreationError = null },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("新笔记标题") },
                                singleLine = true
                            )
                            noteLinkCreationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    val target = viewModel.createNoteLinkTarget(newLinkedNoteTitle)
                                    val targetId = checkNotNull(target.id)
                                    insertNoteLink(targetId, target.title.ifBlank { "无标题笔记" })
                                    newLinkedNoteTitle = ""
                                    showCreateLinkedNoteDialog = false
                                    noteLinkCreationError = null
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    noteLinkCreationError = error.message ?: "无法创建链接笔记，请重试。"
                                }
                            }
                        }) { Text("创建并插入") }
                    },
                    dismissButton = { TextButton(onClick = { showCreateLinkedNoteDialog = false }) { Text("取消") } }
                )
            }
            if (exportDialogVisible) {
                AlertDialog(
                    onDismissRequest = { exportDialogVisible = false },
                    title = { Text("导出笔记") },
                    text = {
                        Column {
                            Text("选择格式，然后在系统文件选择器中选择保存位置。")
                            TextButton(onClick = { requestExport(NoteFileFormat.MARKDOWN) }) {
                                Text("Markdown（.md）")
                            }
                            TextButton(onClick = { requestExport(NoteFileFormat.TEXT) }) {
                                Text("TXT（.txt）")
                            }
                            TextButton(onClick = { requestExport(NoteFileFormat.JSON) }) {
                                Text("JSON（.json）")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { exportDialogVisible = false }) { Text("取消") }
                    }
                )
            }
        }
    }
}

@Composable
private fun MarkdownPreviewBlock(
    block: MarkdownBlock,
    foreground: Color,
    onTaskToggled: (Int) -> Unit,
    onNoteLinkClicked: (Long) -> Unit
) {
    val linkColor = MaterialTheme.colorScheme.primary
    when (block) {
        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineLarge
                2 -> MaterialTheme.typography.headlineMedium
                3 -> MaterialTheme.typography.headlineSmall
                4 -> MaterialTheme.typography.titleLarge
                5 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            MarkdownInlineText(block.text, style, foreground, linkColor, onNoteLinkClicked)
        }
        is MarkdownBlock.Paragraph -> MarkdownInlineText(block.text, MaterialTheme.typography.bodyLarge, foreground, linkColor, onNoteLinkClicked)
        is MarkdownBlock.Quote -> Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(3.dp).heightIn(min = 28.dp).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(10.dp))
            MarkdownInlineText(block.text, MaterialTheme.typography.bodyLarge, foreground, linkColor, onNoteLinkClicked)
        }
        is MarkdownBlock.ListItem -> Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(block.marker, modifier = Modifier.width(30.dp), color = foreground)
            MarkdownInlineText(block.text, MaterialTheme.typography.bodyLarge, foreground, linkColor, onNoteLinkClicked)
        }
        is MarkdownBlock.Task -> Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = block.checked,
                onCheckedChange = { onTaskToggled(block.lineIndex) },
                modifier = Modifier.semantics {
                    contentDescription = "${if (block.checked) "取消完成" else "完成"}任务：${block.text.ifBlank { "新任务" }}"
                }
            )
            MarkdownInlineText(block.text, MaterialTheme.typography.bodyLarge, foreground, linkColor, onNoteLinkClicked)
        }
        is MarkdownBlock.Code -> Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                if (block.language.isNotBlank()) {
                    Text(block.language, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    block.text,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        is MarkdownBlock.Blank -> Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun MarkdownInlineText(
    markdown: String,
    style: androidx.compose.ui.text.TextStyle,
    foreground: Color,
    linkColor: Color,
    onNoteLinkClicked: (Long) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val annotated = remember(markdown, linkColor) { inlineMarkdownAnnotatedString(markdown, linkColor) }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = annotated,
        modifier = Modifier.fillMaxWidth().pointerInput(annotated, uriHandler, onNoteLinkClicked) {
            detectTapGestures { position ->
                val offset = layoutResult?.getOffsetForPosition(position) ?: return@detectTapGestures
                if (offset < annotated.length) {
                    val noteId = annotated.getStringAnnotations("NOTE_ID", offset, offset + 1)
                        .firstOrNull()?.item?.toLongOrNull()
                    if (noteId != null) {
                        onNoteLinkClicked(noteId)
                    } else {
                        annotated.getStringAnnotations("URL", offset, offset + 1)
                            .firstOrNull()
                            ?.item
                            ?.let(::safeExternalMarkdownUrl)
                            ?.let { url -> runCatching { uriHandler.openUri(url) } }
                    }
                }
            }
        },
        style = style,
        color = foreground,
        onTextLayout = { layoutResult = it }
    )
}

@Composable
private fun SaveStatusLabel(status: SaveStatus, isLoading: Boolean, onRetry: () -> Unit) {
    when {
        isLoading -> Text("正在打开…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        status == SaveStatus.SAVING -> Row(
            modifier = Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "正在保存" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(5.dp))
            Text("正在保存…", style = MaterialTheme.typography.labelMedium)
        }
        status == SaveStatus.FAILED -> TextButton(
            onClick = onRetry,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "保存失败，点击重试" }
        ) { Text("保存失败 · 重试", style = MaterialTheme.typography.labelMedium) }
        else -> Row(
            modifier = Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "已保存" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(5.dp))
            Text("已保存", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun NoteColorPalette(
    selectedColorKey: Int,
    selectedCustomColorArgb: Long?,
    enabled: Boolean,
    onColorSelected: (Int) -> Unit,
    onCustomColorSelected: (Long) -> Unit
) {
    var showCustomColorDialog by rememberSaveable { mutableStateOf(false) }
    var customHex by rememberSaveable { mutableStateOf("#607D8B") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "颜色",
            modifier = Modifier.width(44.dp),
            style = MaterialTheme.typography.labelLarge,
            color = noteColorSecondaryForeground(selectedColorKey, selectedCustomColorArgb)
        )
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(NoteColor.entries.toList(), key = NoteColor::key) { color ->
                val isSelected = selectedCustomColorArgb == null && color.key == selectedColorKey
                IconButton(
                    enabled = enabled,
                    onClick = { onColorSelected(color.key) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            contentDescription = "笔记颜色：${color.label}"
                            selected = isSelected
                        }
                ) {
                    Box(
                        modifier = Modifier.size(26.dp)
                            .background(noteColorContainer(color.key), CircleShape)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) noteColorForeground(color.key) else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = noteColorForeground(color.key)
                            )
                        }
                    }
                }
            }
            item(key = "custom-note-color") {
                IconButton(
                    enabled = enabled,
                    onClick = {
                        customHex = selectedCustomColorArgb?.let(::formatOpaqueColorHex) ?: "#607D8B"
                        showCustomColorDialog = true
                    },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics {
                            contentDescription = selectedCustomColorArgb?.let {
                                "自定义笔记颜色：${formatOpaqueColorHex(it)}"
                            } ?: "选择自定义笔记颜色"
                            selected = selectedCustomColorArgb != null
                        }
                ) {
                    Box(
                        modifier = Modifier.size(26.dp)
                            .background(
                                selectedCustomColorArgb?.let { Color(it.toInt()) }
                                    ?: MaterialTheme.colorScheme.surfaceContainerLow,
                                CircleShape
                            )
                            .border(
                                width = if (selectedCustomColorArgb != null) 2.dp else 1.dp,
                                color = if (selectedCustomColorArgb != null) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selectedCustomColorArgb == null) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomColorDialog) {
        val parsedColor = parseOpaqueColorHex(customHex)
        AlertDialog(
            onDismissRequest = { showCustomColorDialog = false },
            title = { Text("自定义笔记颜色") },
            text = {
                Column {
                    val previewColor = parsedColor ?: 0xFF607D8BL
                    OutlinedTextField(
                        value = customHex,
                        onValueChange = { value ->
                            val raw = value.trim().uppercase(Locale.ROOT)
                            val hasPrefix = raw.startsWith("#")
                            val digits = raw.removePrefix("#")
                                .filter { it.digitToIntOrNull(16) != null }
                                .take(6)
                            customHex = (if (hasPrefix) "#" else "") + digits
                        },
                        label = { Text("HEX 色值") },
                        placeholder = { Text("#4F46E5") },
                        singleLine = true,
                        isError = parsedColor == null,
                        supportingText = {
                            Text(if (parsedColor == null) "请输入 6 位十六进制颜色，例如 #4F46E5" else "保存为不透明 ARGB 颜色")
                        },
                        leadingIcon = {
                            Box(
                                Modifier.size(20.dp)
                                    .background(Color((parsedColor ?: 0xFF607D8BL).toInt()), CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("预览", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .background(noteColorContainer(selectedColorKey, previewColor), MaterialTheme.shapes.medium)
                            .padding(12.dp)
                    ) {
                        Text(
                            "Aa 示例标题",
                            style = MaterialTheme.typography.titleMedium,
                            color = noteColorForeground(selectedColorKey, previewColor)
                        )
                        Text(
                            "示例正文颜色",
                            style = MaterialTheme.typography.bodySmall,
                            color = noteColorSecondaryForeground(selectedColorKey, previewColor)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsedColor != null,
                    onClick = {
                        parsedColor?.let(onCustomColorSelected)
                        showCustomColorDialog = false
                    }
                ) { Text("应用") }
            },
            dismissButton = { TextButton(onClick = { showCustomColorDialog = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun noteColorContainer(colorKey: Int, customColorArgb: Long? = null): Color {
    if (customColorArgb != null) {
        return Color(customColorArgb.toInt()).copy(alpha = 0.16f)
            .compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    }
    return when (NoteColor.fromKey(colorKey)) {
        NoteColor.DEFAULT -> MaterialTheme.colorScheme.surfaceContainerLow
        NoteColor.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
        NoteColor.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
        NoteColor.TERTIARY -> MaterialTheme.colorScheme.tertiaryContainer
        NoteColor.WARM -> MaterialTheme.colorScheme.errorContainer
    }
}

@Composable
private fun noteColorForeground(colorKey: Int, customColorArgb: Long? = null): Color {
    if (customColorArgb != null) return MaterialTheme.colorScheme.onSurface
    return when (NoteColor.fromKey(colorKey)) {
        NoteColor.DEFAULT -> MaterialTheme.colorScheme.onSurface
        NoteColor.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
        NoteColor.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
        NoteColor.TERTIARY -> MaterialTheme.colorScheme.onTertiaryContainer
        NoteColor.WARM -> MaterialTheme.colorScheme.onErrorContainer
    }
}

@Composable
private fun noteColorSecondaryForeground(colorKey: Int, customColorArgb: Long? = null): Color {
    if (customColorArgb != null) return MaterialTheme.colorScheme.onSurfaceVariant
    return when (NoteColor.fromKey(colorKey)) {
        NoteColor.DEFAULT -> MaterialTheme.colorScheme.onSurfaceVariant
        NoteColor.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
        NoteColor.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
        NoteColor.TERTIARY -> MaterialTheme.colorScheme.onTertiaryContainer
        NoteColor.WARM -> MaterialTheme.colorScheme.onErrorContainer
    }
}

@Composable
private fun editorTextFieldColors(colorKey: Int, customColorArgb: Long? = null) = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    focusedTextColor = noteColorForeground(colorKey, customColorArgb),
    unfocusedTextColor = noteColorForeground(colorKey, customColorArgb),
    disabledTextColor = noteColorForeground(colorKey, customColorArgb)
)
