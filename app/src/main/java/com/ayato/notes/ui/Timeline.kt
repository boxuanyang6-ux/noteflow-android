package com.ayato.notes.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ayato.notes.data.Note
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class TimelineEntryType(val label: String) {
    CREATED("新建"),
    MODIFIED("修改")
}

internal data class TimelineEntry(
    val note: Note,
    val type: TimelineEntryType,
    val timestampMillis: Long,
    val date: LocalDate
) {
    val key: String
        get() = "${note.id ?: 0L}-${type.name}-$timestampMillis"
}

internal data class TimelineDayGroup(
    val date: LocalDate,
    val entries: List<TimelineEntry>
)

internal data class TimelineMonthGroup(
    val month: YearMonth,
    val days: List<TimelineDayGroup>
)

/** Groups the stored creation timestamp and, only when later, the stored last-update timestamp. */
internal fun groupTimelineByMonth(
    notes: List<Note>,
    zoneId: ZoneId
): List<TimelineMonthGroup> {
    val entriesByMonth = mutableMapOf<YearMonth, MutableList<TimelineEntry>>()

    notes.forEach { note ->
        val createdDate = timestampDate(note.createdAt, zoneId) ?: return@forEach
        entriesByMonth.getOrPut(YearMonth.from(createdDate), ::mutableListOf) += TimelineEntry(
            note = note,
            type = TimelineEntryType.CREATED,
            timestampMillis = note.createdAt,
            date = createdDate
        )

        // updatedAt is a single last-update value, not an edit log. Equal or earlier values
        // cannot establish a distinct real edit after creation, so they are not shown as edits.
        if (note.updatedAt > note.createdAt) {
            val updatedDate = timestampDate(note.updatedAt, zoneId) ?: return@forEach
            entriesByMonth.getOrPut(YearMonth.from(updatedDate), ::mutableListOf) += TimelineEntry(
                note = note,
                type = TimelineEntryType.MODIFIED,
                timestampMillis = note.updatedAt,
                date = updatedDate
            )
        }
    }

    return entriesByMonth.entries
        .sortedByDescending { it.key }
        .map { (month, monthEntries) ->
            val days = monthEntries.groupBy(TimelineEntry::date)
                .entries
                .sortedByDescending { it.key }
                .map { (date, dayEntries) ->
                    TimelineDayGroup(
                        date = date,
                        entries = dayEntries.sortedWith(
                            compareByDescending<TimelineEntry> { it.timestampMillis }
                                .thenByDescending { if (it.type == TimelineEntryType.MODIFIED) 1 else 0 }
                                .thenByDescending { it.note.id ?: Long.MIN_VALUE }
                        )
                    )
                }
            TimelineMonthGroup(month = month, days = days)
        }
}

private fun timestampDate(timestampMillis: Long, zoneId: ZoneId): LocalDate? =
    runCatching { Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate() }.getOrNull()

private sealed interface TimelineRow {
    val key: String

    data class DayHeader(val date: LocalDate) : TimelineRow {
        override val key: String = "day-${date.toEpochDay()}"
    }

    data class Event(val entry: TimelineEntry) : TimelineRow {
        override val key: String = "event-${entry.key}"
    }
}

private fun rowsForMonth(group: TimelineMonthGroup?): List<TimelineRow> =
    if (group == null) emptyList() else buildList {
        group.days.forEach { day ->
            add(TimelineRow.DayHeader(day.date))
            day.entries.forEach { entry -> add(TimelineRow.Event(entry)) }
        }
    }

private val monthFormatter = DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA)
private val dayFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE", Locale.CHINA)
private val monthDayFormatter = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

@Composable
internal fun TimelineScreen(
    viewModel: NotesViewModel,
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val zoneId = remember { ZoneId.systemDefault() }
    val monthGroups = remember(notes, zoneId) { groupTimelineByMonth(notes, zoneId) }

    var isDayView by rememberSaveable { mutableStateOf(false) }
    var selectedDateEpochDay by rememberSaveable {
        mutableStateOf(LocalDate.now(zoneId).toEpochDay())
    }
    var selectedMonthText by rememberSaveable {
        mutableStateOf(YearMonth.now(zoneId).toString())
    }
    val selectedDate = remember(selectedDateEpochDay) { LocalDate.ofEpochDay(selectedDateEpochDay) }
    val selectedMonth = remember(selectedMonthText) { YearMonth.parse(selectedMonthText) }
    val selectedMonthGroup = remember(monthGroups, selectedMonth) {
        monthGroups.firstOrNull { it.month == selectedMonth }
    }
    val monthRows = remember(selectedMonthGroup) { rowsForMonth(selectedMonthGroup) }
    val selectedDayEntries = remember(selectedMonthGroup, selectedDate) {
        selectedMonthGroup?.days?.firstOrNull { it.date == selectedDate }?.entries.orEmpty()
    }

    fun selectDate(date: LocalDate, switchToDayView: Boolean) {
        selectedDateEpochDay = date.toEpochDay()
        selectedMonthText = YearMonth.from(date).toString()
        if (switchToDayView) isDayView = true
    }

    fun moveSelection(amount: Long) {
        if (isDayView) {
            selectDate(selectedDate.plusDays(amount), switchToDayView = false)
        } else {
            val nextMonth = selectedMonth.plusMonths(amount)
            val nextDate = nextMonth.atDay(selectedDate.dayOfMonth.coerceAtMost(nextMonth.lengthOfMonth()))
            selectedMonthText = nextMonth.toString()
            selectedDateEpochDay = nextDate.toEpochDay()
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("时间轴") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.semantics { contentDescription = "返回笔记列表" }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(contentPadding)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !isDayView,
                    onClick = {
                        isDayView = false
                        selectedMonthText = YearMonth.from(selectedDate).toString()
                    },
                    label = { Text("按月") },
                    modifier = Modifier.semantics {
                        contentDescription = "按月浏览时间轴"
                        selected = !isDayView
                    }
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = isDayView,
                    onClick = { isDayView = true },
                    label = { Text("按日") },
                    modifier = Modifier.semantics {
                        contentDescription = "按日浏览时间轴"
                        selected = isDayView
                    }
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, year, month, day ->
                                selectDate(LocalDate.of(year, month + 1, day), switchToDayView = true)
                            },
                            selectedDate.year,
                            selectedDate.monthValue - 1,
                            selectedDate.dayOfMonth
                        ).show()
                    },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                        .semantics { contentDescription = "跳转到日期" }
                ) {
                    Icon(Icons.Default.DateRange, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("跳转")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { moveSelection(-1) },
                    modifier = Modifier.semantics {
                        contentDescription = if (isDayView) "前一天" else "上个月"
                    }
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = null)
                }
                Text(
                    text = if (isDayView) selectedDate.format(dayFormatter) else selectedMonth.format(monthFormatter),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                IconButton(
                    onClick = { moveSelection(1) },
                    modifier = Modifier.semantics {
                        contentDescription = if (isDayView) "后一天" else "下个月"
                    }
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                }
            }
            HorizontalDivider()

            if (isDayView) {
                if (selectedDayEntries.isEmpty()) {
                    TimelineEmptyState(
                        modifier = Modifier.weight(1f),
                        title = "这一天没有时间轴记录",
                        message = "新建笔记或发生真实修改后，记录会按时间出现在这里。"
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(selectedDayEntries, key = TimelineEntry::key) { entry ->
                            TimelineEventCard(entry, zoneId, onOpenNote)
                        }
                    }
                }
            } else if (monthRows.isEmpty()) {
                TimelineEmptyState(
                    modifier = Modifier.weight(1f),
                    title = "本月没有时间轴记录",
                    message = "笔记创建或发生真实修改后，会按保存的时间显示在这里。"
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(monthRows, key = TimelineRow::key) { row ->
                        when (row) {
                            is TimelineRow.DayHeader -> Text(
                                text = row.date.format(monthDayFormatter),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)
                            )
                            is TimelineRow.Event -> TimelineEventCard(row.entry, zoneId, onOpenNote)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineEventCard(
    entry: TimelineEntry,
    zoneId: ZoneId,
    onOpenNote: (Long) -> Unit
) {
    val note = entry.note
    val title = note.title.ifBlank { "无标题笔记" }
    val noteId = note.id
    Card(
        modifier = Modifier.fillMaxWidth().clickable(
            enabled = noteId != null,
            role = Role.Button
        ) { noteId?.let(onOpenNote) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.type.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.type == TimelineEntryType.CREATED) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = runCatching {
                        Instant.ofEpochMilli(entry.timestampMillis).atZone(zoneId).format(timeFormatter)
                    }.getOrDefault("--:--"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.heightIn(min = 6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val preview = note.body.lineSequence().firstOrNull()?.trim()?.take(120).orEmpty()
            if (preview.isNotEmpty()) {
                Spacer(Modifier.heightIn(min = 4.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.TimelineEmptyState(modifier: Modifier, title: String, message: String) {
    Box(
        modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.heightIn(min = 8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
