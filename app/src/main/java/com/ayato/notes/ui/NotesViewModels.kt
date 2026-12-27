package com.ayato.notes.ui
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.ayato.notes.ai.AiApplyResult
import com.ayato.notes.ai.AiAssistantStatus
import com.ayato.notes.ai.AiAssistantUiState
import com.ayato.notes.ai.AiOperation
import com.ayato.notes.ai.AiPromptBuilder
import com.ayato.notes.ai.AiProvider
import com.ayato.notes.ai.AiProviderConfig
import com.ayato.notes.ai.AiResultPlacement
import com.ayato.notes.ai.AiSettingsStore
import com.ayato.notes.ai.EmptyAiSettingsStore
import com.ayato.notes.ai.OpenAiCompatibleProvider
import com.ayato.notes.data.Note
import com.ayato.notes.data.AudioAttachment
import com.ayato.notes.data.ImageAttachment
import com.ayato.notes.data.NoteColor
import com.ayato.notes.data.NoteGraph
import com.ayato.notes.data.NoteLinkInfo
import com.ayato.notes.data.NoteLinkTargetStatus
import com.ayato.notes.data.NoteUnavailableException
import com.ayato.notes.data.PinChange
import com.ayato.notes.data.PinChangeResult
import com.ayato.notes.data.Tag
import com.ayato.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.util.Locale

class NotesViewModel(
    private val repository: NotesRepository,
    private val searchHistoryStore: SearchHistoryStore = EmptySearchHistoryStore
) : ViewModel() {
    val notes: StateFlow<List<Note>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val deletedNotes: StateFlow<List<Note>> = repository.observeDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tags: StateFlow<List<Tag>> = repository.observeTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val noteGraph: StateFlow<NoteGraph> = repository.observeNoteGraph()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoteGraph.EMPTY)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<Note>>(emptyList())
    val searchResults: StateFlow<List<Note>> = _searchResults.asStateFlow()
    private val _searchHistory = MutableStateFlow(
        searchHistoryStore.load()
            .map { it.trim() }
            .filter(String::isNotEmpty)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_SEARCH_HISTORY_ITEMS)
    )
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()
    private var searchJob: Job? = null
    private val pinMutex = Mutex()

    fun onSearchQueryChanged(value: String) {
        _searchQuery.value = value
        searchJob?.cancel()
        if (value.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        searchJob = viewModelScope.launchSafely {
            repository.search(value).collect { results ->
                if (_searchQuery.value == value) _searchResults.value = results
            }
        }
    }

    fun clearSearch() = onSearchQueryChanged("")

    fun recordSearch(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return

        val updated = (listOf(normalized) + _searchHistory.value.filterNot {
            it.equals(normalized, ignoreCase = true)
        }).take(MAX_SEARCH_HISTORY_ITEMS)
        _searchHistory.value = updated
        searchHistoryStore.save(updated)
    }

    fun useRecentSearch(query: String) {
        onSearchQueryChanged(query)
        recordSearch(query)
    }

    fun removeRecentSearch(query: String) {
        val updated = _searchHistory.value.filterNot { it.equals(query, ignoreCase = true) }
        _searchHistory.value = updated
        searchHistoryStore.save(updated)
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        searchHistoryStore.save(emptyList())
    }

    suspend fun setPinned(note: Note, isPinned: Boolean): Boolean {
        val id = checkNotNull(note.id) { "Cannot pin a note without a persisted ID" }
        return pinMutex.withLock { repository.setPinned(id, isPinned) }
    }

    suspend fun changePinned(note: Note, isPinned: Boolean): PinChangeResult {
        val id = checkNotNull(note.id) { "Cannot pin a note without a persisted ID" }
        return pinMutex.withLock { repository.changePinned(id, isPinned) }
    }

    suspend fun undoPinned(change: PinChange): Boolean =
        pinMutex.withLock { repository.undoPinned(change) }

    suspend fun delete(note: Note): Note {
        val id = checkNotNull(note.id) { "Cannot delete a note without a persisted ID" }
        check(repository.softDelete(id)) { "Note is no longer active" }
        return note
    }

    fun undoDelete(note: Note, onFailure: () -> Unit) {
        viewModelScope.launchSafely {
            try {
                val id = checkNotNull(note.id) { "Cannot restore a note without a persisted ID" }
                if (!repository.restoreDeleted(id)) onFailure()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    suspend fun restoreDeleted(note: Note): Boolean {
        val id = checkNotNull(note.id) { "Cannot restore a note without a persisted ID" }
        return repository.restoreDeleted(id)
    }

    suspend fun permanentlyDelete(note: Note): Boolean {
        val id = checkNotNull(note.id) { "Cannot permanently delete a note without a persisted ID" }
        return repository.permanentlyDelete(id)
    }

    suspend fun emptyRecycleBin(): Int = repository.emptyRecycleBin()

    suspend fun setPinnedNotes(noteIds: Collection<Long>, isPinned: Boolean): Int =
        repository.setPinnedNotes(noteIds.distinct(), isPinned)

    suspend fun softDeleteNotes(noteIds: Collection<Long>): Int =
        repository.softDeleteNotes(noteIds.distinct())

    suspend fun createTag(name: String, colorArgb: Long): Tag = repository.createTag(name, colorArgb)

    suspend fun updateTag(tag: Tag): Tag = repository.updateTag(tag)

    suspend fun deleteTag(tag: Tag): Boolean = repository.deleteTag(checkNotNull(tag.id))
}

enum class SaveStatus { SAVING, SAVED, FAILED }

data class EditorUiState(
    val noteId: Long? = null,
    val title: String = "",
    val body: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val colorKey: Int = NoteColor.DEFAULT.key,
    val availableTags: List<Tag> = emptyList(),
    val selectedTagIds: Set<Long> = emptySet(),
    val version: Long = 0,
    val savedVersion: Long = 0,
    val isLoading: Boolean = false,
    val loadFailed: Boolean = false,
    val saveStatus: SaveStatus = SaveStatus.SAVED,
    val customColorArgb: Long? = null,
    val canUndoBody: Boolean = false,
    val canRedoBody: Boolean = false,
    val audioAttachments: List<AudioAttachment> = emptyList(),
    val imageAttachments: List<ImageAttachment> = emptyList(),
    val imageOcrStatus: ImageOcrStatus = ImageOcrStatus.IDLE,
    val ocrAttachmentId: String? = null,
    val recognizedImageText: String = "",
    val imageErrorMessage: String? = null,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingDurationMs: Long = 0,
    val playingAttachmentId: String? = null,
    val voiceErrorMessage: String? = null,
    val outgoingNoteLinks: List<NoteLinkInfo> = emptyList(),
    val noteBacklinks: List<NoteLinkInfo> = emptyList(),
    val aiAssistant: AiAssistantUiState = AiAssistantUiState(),
    val isArchived: Boolean = false,
    val contentFormat: String = "markdown"
)

enum class ImageOcrStatus { IDLE, PROCESSING, READY, NO_TEXT, FAILED }

object EditorSavePolicy {
    fun shouldPersist(
        noteId: Long?,
        title: String,
        body: String,
        colorKey: Int = NoteColor.DEFAULT.key,
        hasTags: Boolean = false,
        customColorArgb: Long? = null
    ): Boolean = noteId != null || title.isNotBlank() || body.isNotBlank() ||
        colorKey != NoteColor.DEFAULT.key || hasTags || customColorArgb != null
}

internal suspend fun flushEditorOnStop(viewModel: EditorViewModel): Boolean = viewModel.flush()

class EditorViewModel(
    private val repository: NotesRepository,
    private val savedStateHandle: SavedStateHandle,
    private val aiSettingsStore: AiSettingsStore = EmptyAiSettingsStore,
    private val aiProvider: AiProvider = OpenAiCompatibleProvider(),
    private val aiIoDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    internal companion object {
        const val NOTE_ID_STATE_KEY = "editor_note_id"
        private const val MAX_AI_ERROR_LENGTH = 500
    }

    private val initialNoteId: Long? = savedStateHandle.get(NOTE_ID_STATE_KEY)
    private val _uiState = MutableStateFlow(
        EditorUiState(noteId = initialNoteId, isLoading = initialNoteId != null)
    )
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val saveMutex = Mutex()
    private val bodyHistory = EditorBodyHistory()
    private var debounceJob: Job? = null
    private var recordingSession: VoiceRecordingSession? = null
    private var recordingTimerJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var noteLinksJob: Job? = null
    private var aiGenerationJob: Job? = null
    private var aiGenerationToken = 0L

    private fun observeNoteLinks(noteId: Long) {
        noteLinksJob?.cancel()
        noteLinksJob = viewModelScope.launchSafely {
            kotlinx.coroutines.flow.combine(
                repository.observeOutgoingNoteLinks(noteId),
                repository.observeNoteBacklinks(noteId)
            ) { outgoing, backlinks -> outgoing to backlinks }.collect { (outgoing, backlinks) ->
                _uiState.value = _uiState.value.copy(
                    outgoingNoteLinks = outgoing,
                    noteBacklinks = backlinks
                )
            }
        }
    }

    init {
        val initialAiState = _uiState.value.aiAssistant
        val aiConfig = runCatching { aiSettingsStore.loadConfig() }.getOrDefault(AiProviderConfig())
        val hasAiKey = runCatching { aiSettingsStore.hasApiKey() }.getOrDefault(false)
        _uiState.value = _uiState.value.copy(
            aiAssistant = initialAiState.copy(config = aiConfig, hasSavedApiKey = hasAiKey)
        )
        viewModelScope.launchSafely {
            repository.observeTags().collect { availableTags ->
                val current = _uiState.value
                val validIds = availableTags.mapNotNull(Tag::id).toSet()
                _uiState.value = current.copy(
                    availableTags = availableTags,
                    selectedTagIds = current.selectedTagIds.intersect(validIds)
                )
            }
        }
        if (initialNoteId != null) {
            viewModelScope.launchSafely {
                try {
                    val note = repository.getById(initialNoteId)
                    if (note == null) {
                        _uiState.value = _uiState.value.copy(isLoading = false, loadFailed = true)
                    } else {
                        _uiState.value = EditorUiState(
                            noteId = note.id,
                            title = note.title,
                            body = note.body,
                            updatedAt = note.updatedAt,
                            createdAt = note.createdAt,
                            isPinned = note.isPinned,
                            colorKey = note.colorKey,
                            customColorArgb = note.customColorArgb,
                            isArchived = note.isArchived,
                            contentFormat = note.contentFormat,
                            availableTags = _uiState.value.availableTags,
                            selectedTagIds = note.tags.mapNotNull(Tag::id).toSet(),
                            isLoading = false,
                            saveStatus = SaveStatus.SAVED,
                            aiAssistant = _uiState.value.aiAssistant
                        )
                        observeNoteLinks(initialNoteId)
                        refreshAudioAttachments(initialNoteId)
                        refreshImageAttachments(initialNoteId)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _uiState.value = _uiState.value.copy(isLoading = false, loadFailed = true)
                }
            }
        }
    }

    fun prepareAiOperation(operation: AiOperation, title: String, body: String): Boolean {
        if (body.isBlank()) return false
        val config = runCatching { aiSettingsStore.loadConfig() }.getOrDefault(AiProviderConfig())
        val hasKey = runCatching { aiSettingsStore.hasApiKey() }.getOrDefault(false)
        _uiState.value = _uiState.value.copy(
            aiAssistant = AiAssistantUiState(
                status = AiAssistantStatus.DISCLOSURE_REQUIRED,
                operation = operation,
                sourceTitle = title,
                sourceBody = body,
                config = config,
                hasSavedApiKey = hasKey
            )
        )
        return true
    }

    fun confirmAiOperation() {
        val request = _uiState.value.aiAssistant
        val operation = request.operation ?: return
        if (request.status != AiAssistantStatus.DISCLOSURE_REQUIRED) return
        request.config.validationError()?.let { message ->
            _uiState.value = _uiState.value.copy(
                aiAssistant = request.copy(status = AiAssistantStatus.FAILED, error = message)
            )
            return
        }

        aiGenerationJob?.cancel()
        val token = ++aiGenerationToken
        _uiState.value = _uiState.value.copy(
            aiAssistant = request.copy(status = AiAssistantStatus.GENERATING, error = null)
        )
        aiGenerationJob = viewModelScope.launchSafely {
            try {
                val apiKey = withContext(aiIoDispatcher) { aiSettingsStore.loadApiKey() }
                val result = aiProvider.generate(
                    request.config,
                    apiKey,
                    AiPromptBuilder.build(operation, request.sourceTitle, request.sourceBody)
                ).trim()
                if (token != aiGenerationToken) return@launchSafely
                if (result.isBlank()) error("AI 服务返回了空结果。")
                _uiState.value = _uiState.value.copy(
                    aiAssistant = request.copy(
                        status = AiAssistantStatus.PREVIEW,
                        result = result,
                        error = null
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (token != aiGenerationToken) return@launchSafely
                _uiState.value = _uiState.value.copy(
                    aiAssistant = request.copy(
                        status = AiAssistantStatus.FAILED,
                        error = error.message?.take(MAX_AI_ERROR_LENGTH)
                            ?.takeIf(String::isNotBlank) ?: "AI 操作失败，请检查配置或网络后重试。"
                    )
                )
            }
        }
    }

    fun retryAiOperation() {
        val current = _uiState.value.aiAssistant
        if (current.status != AiAssistantStatus.FAILED || current.operation == null) return
        _uiState.value = _uiState.value.copy(
            aiAssistant = current.copy(status = AiAssistantStatus.DISCLOSURE_REQUIRED, error = null)
        )
    }

    fun dismissAiAssistant() {
        aiGenerationToken += 1
        aiGenerationJob?.cancel()
        aiGenerationJob = null
        val current = _uiState.value.aiAssistant
        _uiState.value = _uiState.value.copy(
            aiAssistant = AiAssistantUiState(
                config = current.config,
                hasSavedApiKey = current.hasSavedApiKey
            )
        )
    }

    fun saveAiProviderSettings(config: AiProviderConfig, apiKey: String): String? {
        val normalized = AiProviderConfig(config.endpoint.trim(), config.model.trim())
        normalized.validationError()?.let { return it }
        return try {
            if (apiKey.isNotBlank()) aiSettingsStore.saveApiKey(apiKey)
            aiSettingsStore.saveConfig(normalized)
            val current = _uiState.value
            _uiState.value = current.copy(
                aiAssistant = current.aiAssistant.copy(
                    config = normalized,
                    hasSavedApiKey = aiSettingsStore.hasApiKey(),
                    error = null
                )
            )
            null
        } catch (error: Exception) {
            error.message?.takeIf(String::isNotBlank) ?: "无法保存 AI 服务设置。"
        }
    }

    fun clearAiApiKey() {
        runCatching { aiSettingsStore.clearApiKey() }.onSuccess {
            val current = _uiState.value
            _uiState.value = current.copy(
                aiAssistant = current.aiAssistant.copy(hasSavedApiKey = false)
            )
        }
    }

    fun applyAiResult(placement: AiResultPlacement): AiApplyResult {
        val current = _uiState.value
        val request = current.aiAssistant
        if (request.status != AiAssistantStatus.PREVIEW || request.operation == null || request.result.isBlank()) {
            return AiApplyResult.NO_PREVIEW
        }
        if (current.title != request.sourceTitle || current.body != request.sourceBody) {
            _uiState.value = current.copy(
                aiAssistant = request.copy(error = "预览后笔记内容已更改。为避免覆盖新内容，请复制结果或重新生成。")
            )
            return AiApplyResult.SOURCE_CHANGED
        }
        val updatedBody = when (placement) {
            AiResultPlacement.REPLACE -> request.result
            AiResultPlacement.APPEND -> buildString {
                append(current.body.trimEnd())
                if (isNotEmpty()) append("\n\n")
                append("## ")
                append(request.operation.label)
                append("\n\n")
                append(request.result)
            }
        }
        onBodyChanged(updatedBody, coalesceTyping = false)
        dismissAiAssistant()
        return AiApplyResult.APPLIED
    }

    fun onTitleChanged(value: String) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        val current = _uiState.value
        _uiState.value = current.copy(title = value, version = current.version + 1, saveStatus = SaveStatus.SAVING)
        scheduleSave()
    }

    fun onBodyChanged(
        value: String,
        coalesceTyping: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        val current = _uiState.value
        if (current.body == value) return
        bodyHistory.record(current.body, value, nowMillis, coalesceTyping)
        _uiState.value = current.copy(
            body = value,
            version = current.version + 1,
            saveStatus = SaveStatus.SAVING,
            canUndoBody = bodyHistory.availability().canUndo,
            canRedoBody = bodyHistory.availability().canRedo
        )
        scheduleSave()
    }

    internal fun applyBodyEdit(edit: MarkdownEditResult, nowMillis: Long = System.currentTimeMillis()) {
        onBodyChanged(edit.text, coalesceTyping = false, nowMillis = nowMillis)
    }

    fun undoBody(): Boolean {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return false
        return restoreBodyFromHistory(bodyHistory.undo(_uiState.value.body))
    }

    fun redoBody(): Boolean {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return false
        return restoreBodyFromHistory(bodyHistory.redo(_uiState.value.body))
    }

    private fun restoreBodyFromHistory(restoredBody: String?): Boolean {
        if (restoredBody == null) return false
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return false
        val availability = bodyHistory.availability()
        _uiState.value = current.copy(
            body = restoredBody,
            version = current.version + 1,
            saveStatus = SaveStatus.SAVING,
            canUndoBody = availability.canUndo,
            canRedoBody = availability.canRedo
        )
        scheduleSave()
        return true
    }

    fun onChecklistItemInserted() {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return
        onBodyChanged(ChecklistText.appendItem(current.body), coalesceTyping = false)
    }

    fun onChecklistItemToggled(lineIndex: Int) {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return
        ChecklistText.toggleLine(current.body, lineIndex)
            ?.takeIf { it != current.body }
            ?.let { onBodyChanged(it, coalesceTyping = false) }
    }

    fun onColorChanged(colorKey: Int) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        if (NoteColor.fromKey(colorKey).key != colorKey) return
        val current = _uiState.value
        if (current.colorKey == colorKey && current.customColorArgb == null) return
        _uiState.value = current.copy(
            colorKey = colorKey,
            customColorArgb = null,
            version = current.version + 1,
            saveStatus = SaveStatus.SAVING
        )
        scheduleSave()
    }

    fun onCustomColorChanged(colorArgb: Long) {
        if (_uiState.value.isLoading || _uiState.value.loadFailed) return
        if (colorArgb !in 0xFF000000L..0xFFFFFFFFL) return
        val current = _uiState.value
        if (current.customColorArgb == colorArgb) return
        _uiState.value = current.copy(
            colorKey = NoteColor.DEFAULT.key,
            customColorArgb = colorArgb,
            version = current.version + 1,
            saveStatus = SaveStatus.SAVING
        )
        scheduleSave()
    }

    fun onTagToggled(tagId: Long) {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed || current.availableTags.none { it.id == tagId }) return
        val selected = if (tagId in current.selectedTagIds) {
            current.selectedTagIds - tagId
        } else {
            current.selectedTagIds + tagId
        }
        _uiState.value = current.copy(
            selectedTagIds = selected,
            version = current.version + 1,
            saveStatus = SaveStatus.SAVING
        )
        scheduleSave()
    }

    suspend fun setPinned(isPinned: Boolean): Boolean = saveMutex.withLock {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return@withLock false
        val noteId = current.noteId ?: return@withLock false
        if (current.isPinned == isPinned) return@withLock true
        if (!repository.setPinned(noteId, isPinned)) return@withLock false
        _uiState.value = _uiState.value.copy(isPinned = isPinned)
        true
    }

    suspend fun changePinned(isPinned: Boolean): PinChangeResult = saveMutex.withLock {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return@withLock PinChangeResult.Failed
        val noteId = current.noteId ?: return@withLock PinChangeResult.Failed
        when (val result = repository.changePinned(noteId, isPinned)) {
            is PinChangeResult.Changed -> {
                _uiState.value = _uiState.value.copy(isPinned = result.change.isPinned)
                result
            }
            is PinChangeResult.AlreadyInRequestedState -> {
                _uiState.value = _uiState.value.copy(isPinned = result.isPinned)
                result
            }
            PinChangeResult.Failed -> result
        }
    }

    suspend fun undoPinned(change: PinChange): Boolean = saveMutex.withLock {
        val current = _uiState.value
        if (current.noteId != change.noteId || current.isPinned != change.isPinned) return@withLock false
        val restored = repository.undoPinned(change)
        if (restored) _uiState.value = _uiState.value.copy(isPinned = change.previousIsPinned)
        restored
    }

    private fun scheduleSave(delayMillis: Long = 400) {
        debounceJob?.cancel()
        debounceJob = viewModelScope.launchSafely {
            delay(delayMillis)
            saveCurrent()
        }
    }

    fun retrySave() {
        scheduleSave(delayMillis = 0)
    }

    suspend fun flush(): Boolean = withContext(NonCancellable) {
        debounceJob?.cancel()
        debounceJob?.join()
        saveCurrent()
    }

    private suspend fun saveCurrent(): Boolean = saveMutex.withLock {
        val snapshot = _uiState.value
        if (snapshot.isLoading || snapshot.loadFailed) return@withLock false
        if (snapshot.version <= snapshot.savedVersion) return@withLock true

        if (!EditorSavePolicy.shouldPersist(
                snapshot.noteId,
                snapshot.title,
                snapshot.body,
                snapshot.colorKey,
                snapshot.selectedTagIds.isNotEmpty(),
                snapshot.customColorArgb
            )
        ) {
            _uiState.value = snapshot.copy(savedVersion = snapshot.version, saveStatus = SaveStatus.SAVED)
            return@withLock true
        }

        _uiState.value = snapshot.copy(saveStatus = SaveStatus.SAVING)
        try {
            withContext(NonCancellable) {
                val now = System.currentTimeMillis()
                val saved = repository.upsert(
                    Note(
                        id = snapshot.noteId,
                        title = snapshot.title,
                        body = snapshot.body,
                        updatedAt = now,
                        createdAt = snapshot.createdAt,
                        isPinned = snapshot.isPinned,
                        colorKey = snapshot.colorKey,
                        tags = snapshot.availableTags.filter { it.id in snapshot.selectedTagIds },
                        customColorArgb = snapshot.customColorArgb,
                        isArchived = snapshot.isArchived,
                        contentFormat = snapshot.contentFormat
                    )
                )
                val savedId = checkNotNull(saved.id) { "Repository upsert must return a note ID" }
                savedStateHandle[NOTE_ID_STATE_KEY] = savedId
                if (snapshot.noteId == null) observeNoteLinks(savedId)
                val latest = _uiState.value
                _uiState.value = latest.copy(
                    noteId = savedId,
                    body = if (latest.version == snapshot.version) saved.body else latest.body,
                    updatedAt = saved.updatedAt,
                    createdAt = saved.createdAt,
                    isPinned = saved.isPinned,
                    colorKey = saved.colorKey,
                    customColorArgb = saved.customColorArgb,
                    isArchived = saved.isArchived,
                    contentFormat = saved.contentFormat,
                    selectedTagIds = saved.tags.mapNotNull(Tag::id).toSet(),
                    savedVersion = maxOf(latest.savedVersion, snapshot.version),
                    saveStatus = if (latest.version == snapshot.version) SaveStatus.SAVED else SaveStatus.SAVING
                )
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NoteUnavailableException) {
            _uiState.value = _uiState.value.copy(loadFailed = true, saveStatus = SaveStatus.FAILED)
            false
        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(saveStatus = SaveStatus.FAILED)
            false
        }
    }

    suspend fun deleteCurrent(): Note? {
        check(flush()) { "Pending changes could not be saved before deletion" }
        return saveMutex.withLock {
            val current = _uiState.value
            val id = current.noteId ?: return@withLock null
            val deleted = Note(
                id = id,
                title = current.title,
                body = current.body,
                updatedAt = current.updatedAt,
                createdAt = current.createdAt,
                isPinned = current.isPinned,
                colorKey = current.colorKey,
                tags = current.availableTags.filter { it.id in current.selectedTagIds },
                customColorArgb = current.customColorArgb,
                isArchived = current.isArchived,
                contentFormat = current.contentFormat
            )
            val wasDeleted = withContext(NonCancellable) { repository.softDelete(id) }
            check(wasDeleted) { "Note is no longer active" }
            deleted
        }
    }

    suspend fun startVoiceRecording(context: Context) {
        if (recordingSession != null) return
        try {
            val noteId = ensureNoteSavedForAudio()
            recordingSession = VoiceRecordingSession.start(context)
            _uiState.value = _uiState.value.copy(
                isRecording = true,
                isRecordingPaused = false,
                recordingDurationMs = 0,
                voiceErrorMessage = null
            )
            recordingTimerJob = viewModelScope.launchSafely {
                while (recordingSession != null) {
                    val current = recordingSession ?: break
                    _uiState.value = _uiState.value.copy(recordingDurationMs = current.durationMs())
                    delay(250)
                }
            }
            refreshAudioAttachments(noteId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(isRecording = false, voiceErrorMessage = error.message ?: "无法开始录音")
        }
    }

    fun pauseVoiceRecording() {
        try {
            val session = checkNotNull(recordingSession)
            session.pause()
            _uiState.value = _uiState.value.copy(isRecordingPaused = true, recordingDurationMs = session.durationMs())
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(voiceErrorMessage = error.message ?: "无法暂停录音")
        }
    }

    fun onMicrophonePermissionDenied() {
        _uiState.value = _uiState.value.copy(voiceErrorMessage = "未获麦克风权限，其他笔记功能仍可正常使用。")
    }

    fun resumeVoiceRecording() {
        try {
            val session = checkNotNull(recordingSession)
            session.resume()
            _uiState.value = _uiState.value.copy(isRecordingPaused = false, voiceErrorMessage = null)
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(voiceErrorMessage = error.message ?: "无法继续录音")
        }
    }

    suspend fun stopVoiceRecording() {
        val session = recordingSession ?: return
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        recordingSession = null
        _uiState.value = _uiState.value.copy(isRecording = false, isRecordingPaused = false)
        try {
            val duration = session.stop().coerceAtLeast(1L)
            val noteId = checkNotNull(_uiState.value.noteId)
            repository.saveAudioAttachment(noteId, session.file, duration, "录音-${System.currentTimeMillis()}.m4a")
            session.file.delete()
            refreshAudioAttachments(noteId)
            _uiState.value = _uiState.value.copy(voiceErrorMessage = null)
        } catch (cancelled: CancellationException) {
            session.discard()
            throw cancelled
        } catch (error: Exception) {
            session.discard()
            _uiState.value = _uiState.value.copy(voiceErrorMessage = error.message ?: "录音保存失败")
        }
    }

    fun cancelVoiceRecording() {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        recordingSession?.discard()
        recordingSession = null
        _uiState.value = _uiState.value.copy(isRecording = false, isRecordingPaused = false, recordingDurationMs = 0)
    }

    suspend fun playAudioAttachment(id: String) {
        if (_uiState.value.playingAttachmentId == id) {
            stopAudioPlayback()
            return
        }
        stopAudioPlayback()
        try {
            val file = checkNotNull(repository.audioAttachmentFile(id)) { "找不到录音文件" }
            val player = MediaPlayer()
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                it.release()
                if (mediaPlayer === it) mediaPlayer = null
                _uiState.value = _uiState.value.copy(playingAttachmentId = null)
            }
            player.prepare()
            player.start()
            mediaPlayer = player
            _uiState.value = _uiState.value.copy(playingAttachmentId = id, voiceErrorMessage = null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(voiceErrorMessage = error.message ?: "无法播放录音")
        }
    }

    fun stopAudioPlayback() {
        runCatching { mediaPlayer?.stop() }
        mediaPlayer?.release()
        mediaPlayer = null
        _uiState.value = _uiState.value.copy(playingAttachmentId = null)
    }

    suspend fun deleteAudioAttachment(id: String): Boolean {
        if (_uiState.value.playingAttachmentId == id) stopAudioPlayback()
        return try {
            val deleted = repository.deleteAudioAttachment(id)
            val noteId = _uiState.value.noteId
            if (deleted && noteId != null) refreshAudioAttachments(noteId)
            if (!deleted) _uiState.value = _uiState.value.copy(voiceErrorMessage = "录音附件已不存在或文件删除失败")
            deleted
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(voiceErrorMessage = error.message ?: "无法删除录音")
            false
        }
    }

    suspend fun addImageFromUri(context: Context, uri: Uri, fallbackMimeType: String? = null) {
        val current = _uiState.value
        if (current.isLoading || current.loadFailed) return
        _uiState.value = current.copy(
            imageOcrStatus = ImageOcrStatus.PROCESSING,
            ocrAttachmentId = null,
            recognizedImageText = "",
            imageErrorMessage = null
        )
        try {
            val noteId = ensureNoteSavedForAudio()
            val resolver = context.contentResolver
            val providerName = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            val fileName = providerName?.takeIf(String::isNotBlank)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
                ?: "图片"
            val mimeType = resolver.getType(uri) ?: fallbackMimeType ?: "image/jpeg"
            val attachment = withContext(Dispatchers.IO) {
                val input = if (uri.scheme == "file") {
                    FileInputStream(checkNotNull(uri.path))
                } else {
                    resolver.openInputStream(uri) ?: error("无法读取所选图片")
                }
                repository.saveImageAttachment(noteId, input, fileName, mimeType)
            }
            refreshImageAttachments(noteId)
            _uiState.value = _uiState.value.copy(ocrAttachmentId = attachment.id)
            runImageOcr(context, attachment.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(
                imageOcrStatus = ImageOcrStatus.FAILED,
                imageErrorMessage = error.message?.takeIf(String::isNotBlank) ?: "图片导入或识别失败，请重试。"
            )
        }
    }

    fun retryImageOcr(context: Context) {
        val attachmentId = _uiState.value.ocrAttachmentId ?: return
        viewModelScope.launchSafely { runImageOcr(context, attachmentId) }
    }

    private suspend fun runImageOcr(context: Context, attachmentId: String) {
        _uiState.value = _uiState.value.copy(
            imageOcrStatus = ImageOcrStatus.PROCESSING,
            imageErrorMessage = null
        )
        try {
            val imageFile = withContext(Dispatchers.IO) {
                checkNotNull(repository.imageAttachmentFile(attachmentId)) { "找不到已保存的图片附件" }
            }
            val recognizedText = MlKitChineseImageTextRecognizer(context).recognize(imageFile)
            val latest = _uiState.value
            if (latest.ocrAttachmentId != attachmentId) return
            _uiState.value = latest.copy(
                imageOcrStatus = if (recognizedText.isBlank()) ImageOcrStatus.NO_TEXT else ImageOcrStatus.READY,
                recognizedImageText = recognizedText,
                imageErrorMessage = null
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val latest = _uiState.value
            if (latest.ocrAttachmentId == attachmentId) {
                _uiState.value = latest.copy(
                    imageOcrStatus = ImageOcrStatus.FAILED,
                    imageErrorMessage = error.message?.takeIf(String::isNotBlank) ?: "识别失败，请重试。"
                )
            }
        }
    }

    internal fun confirmRecognizedText(selectionStart: Int, selectionEnd: Int): OcrInsertion? {
        val current = _uiState.value
        if (current.imageOcrStatus != ImageOcrStatus.READY) return null
        val insertion = insertRecognizedText(current.body, selectionStart, selectionEnd, current.recognizedImageText)
            ?: return null
        onBodyChanged(insertion.text, coalesceTyping = false)
        _uiState.value = _uiState.value.copy(
            imageOcrStatus = ImageOcrStatus.IDLE,
            recognizedImageText = "",
            imageErrorMessage = null
        )
        return insertion
    }

    suspend fun deleteImageAttachment(id: String): Boolean {
        return try {
            val deleted = repository.deleteImageAttachment(id)
            val noteId = _uiState.value.noteId
            if (deleted && noteId != null) refreshImageAttachments(noteId)
            if (_uiState.value.ocrAttachmentId == id) {
                _uiState.value = _uiState.value.copy(
                    imageOcrStatus = ImageOcrStatus.IDLE,
                    ocrAttachmentId = null,
                    recognizedImageText = "",
                    imageErrorMessage = null
                )
            }
            if (!deleted) _uiState.value = _uiState.value.copy(imageErrorMessage = "图片附件已不存在或文件删除失败")
            deleted
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _uiState.value = _uiState.value.copy(imageErrorMessage = error.message ?: "无法删除图片附件")
            false
        }
    }

    suspend fun createNoteLinkTarget(title: String): Note {
        check(flush()) { "请先保存当前笔记更改" }
        var current = _uiState.value
        check(!current.isLoading && !current.loadFailed) { "当前笔记无法使用" }
        if (current.noteId == null) {
            val now = System.currentTimeMillis()
            val source = repository.upsert(
                Note(
                    title = current.title,
                    body = current.body,
                    updatedAt = now,
                    createdAt = current.createdAt,
                    isPinned = current.isPinned,
                    colorKey = current.colorKey,
                    tags = current.availableTags.filter { it.id in current.selectedTagIds },
                    customColorArgb = current.customColorArgb
                )
            )
            val sourceId = checkNotNull(source.id)
            savedStateHandle[NOTE_ID_STATE_KEY] = sourceId
            observeNoteLinks(sourceId)
            current = current.copy(
                noteId = sourceId,
                updatedAt = source.updatedAt,
                createdAt = source.createdAt,
                savedVersion = current.version,
                saveStatus = SaveStatus.SAVED
            )
            _uiState.value = current
        }
        val now = System.currentTimeMillis()
        return repository.upsert(
            Note(title = title.trim(), body = "", updatedAt = now, createdAt = now)
        )
    }

    suspend fun resolveNoteLinkTarget(targetNoteId: Long): NoteLinkTargetStatus? =
        repository.resolveNoteLinkTarget(targetNoteId)

    private suspend fun refreshAudioAttachments(noteId: Long) {
        _uiState.value = _uiState.value.copy(audioAttachments = repository.audioAttachments(noteId))
    }

    private suspend fun refreshImageAttachments(noteId: Long) {
        _uiState.value = _uiState.value.copy(imageAttachments = repository.imageAttachments(noteId))
    }

    private suspend fun ensureNoteSavedForAudio(): Long {
        val current = _uiState.value
        current.noteId?.let { id ->
            check(flush()) { "请先保存笔记更改后再录音" }
            return id
        }
        val now = System.currentTimeMillis()
        val saved = repository.upsert(
            Note(
                title = current.title,
                body = current.body,
                updatedAt = now,
                createdAt = current.createdAt,
                colorKey = current.colorKey,
                tags = current.availableTags.filter { it.id in current.selectedTagIds },
                customColorArgb = current.customColorArgb
            )
        )
        val id = checkNotNull(saved.id)
        savedStateHandle[NOTE_ID_STATE_KEY] = id
        _uiState.value = _uiState.value.copy(
            noteId = id,
            updatedAt = saved.updatedAt,
            createdAt = saved.createdAt,
            savedVersion = _uiState.value.version,
            saveStatus = SaveStatus.SAVED
        )
        return id
    }

    override fun onCleared() {
        cancelVoiceRecording()
        stopAudioPlayback()
        aiGenerationToken += 1
        aiGenerationJob?.cancel()
        super.onCleared()
    }
}

class NotesViewModelFactory(
    private val repository: NotesRepository,
    private val searchHistoryStore: SearchHistoryStore = EmptySearchHistoryStore
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(NotesViewModel::class.java)) error("Unknown ViewModel: ${modelClass.name}")
        return NotesViewModel(repository, searchHistoryStore) as T
    }
}

class EditorViewModelFactory(
    private val repository: NotesRepository,
    private val noteId: Long?,
    private val aiSettingsStore: AiSettingsStore = EmptyAiSettingsStore,
    private val aiProvider: AiProvider = OpenAiCompatibleProvider()
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val savedStateHandle = SavedStateHandle()
        noteId?.let { savedStateHandle[EditorViewModel.NOTE_ID_STATE_KEY] = it }
        return createEditor(modelClass, savedStateHandle)
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val savedStateHandle = extras.createSavedStateHandle()
        if (savedStateHandle.get<Long>(EditorViewModel.NOTE_ID_STATE_KEY) == null && noteId != null) {
            savedStateHandle[EditorViewModel.NOTE_ID_STATE_KEY] = noteId
        }
        return createEditor(modelClass, savedStateHandle)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : ViewModel> createEditor(modelClass: Class<T>, savedStateHandle: SavedStateHandle): T {
        if (!modelClass.isAssignableFrom(EditorViewModel::class.java)) error("Unknown ViewModel: ${modelClass.name}")
        return EditorViewModel(repository, savedStateHandle, aiSettingsStore, aiProvider) as T
    }
}

private fun CoroutineScope.launchSafely(block: suspend CoroutineScope.() -> Unit): Job =
    launch(context = Dispatchers.Main.immediate, block = block)
