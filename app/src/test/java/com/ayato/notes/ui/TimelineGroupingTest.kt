package com.ayato.notes.ui

import com.ayato.notes.data.Note
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineGroupingTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun groupsCreationAndRealLaterUpdateByLocalDateAndMonth() {
        val notes = listOf(
            note(
                id = 1,
                title = "稍后修改",
                createdAt = "2026-01-01T23:00:00Z",
                updatedAt = "2026-01-02T01:00:00Z"
            ),
            note(
                id = 2,
                title = "只新建",
                createdAt = "2026-01-02T08:00:00Z",
                updatedAt = "2026-01-02T08:00:00Z"
            ),
            note(
                id = 3,
                title = "同时间戳",
                createdAt = "2026-01-01T09:00:00Z",
                updatedAt = "2026-01-01T09:00:00Z"
            ),
            note(
                id = 4,
                title = "更新早于创建",
                createdAt = "2026-01-01T10:00:00Z",
                updatedAt = "2026-01-01T09:59:00Z"
            )
        )

        val months = groupTimelineByMonth(notes, utc)

        assertEquals(listOf(YearMonth.of(2026, 1)), months.map { it.month })
        val january = months.single()
        assertEquals(
            listOf(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 1)),
            january.days.map { it.date }
        )

        val jan2 = january.days.first()
        assertEquals(
            listOf(TimelineEntryType.CREATED, TimelineEntryType.MODIFIED),
            jan2.entries.map { it.type }
        )
        assertEquals(listOf("只新建", "稍后修改"), jan2.entries.map { it.note.title })

        val jan1 = january.days.last()
        assertEquals(3, jan1.entries.size)
        assertTrue(jan1.entries.all { it.type == TimelineEntryType.CREATED })
    }

    @Test
    fun groupsEventsUsingTheRequestedTimezoneAcrossMonthBoundary() {
        val note = note(
            id = 9,
            title = "跨时区",
            createdAt = "2025-12-31T16:30:00Z",
            updatedAt = "2026-01-01T17:10:00Z"
        )

        val months = groupTimelineByMonth(listOf(note), ZoneId.of("Asia/Shanghai"))

        assertEquals(listOf(YearMonth.of(2026, 1)), months.map { it.month })
        assertEquals(listOf(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 1)), months.single().days.map { it.date })
        assertEquals(TimelineEntryType.MODIFIED, months.single().days.first().entries.single().type)
        assertEquals(TimelineEntryType.CREATED, months.single().days.last().entries.single().type)
    }

    @Test
    fun emptyNotesProduceNoTimelineGroups() {
        assertTrue(groupTimelineByMonth(emptyList(), utc).isEmpty())
    }

    private fun note(id: Long, title: String, createdAt: String, updatedAt: String) = Note(
        id = id,
        title = title,
        body = "正文",
        createdAt = Instant.parse(createdAt).toEpochMilli(),
        updatedAt = Instant.parse(updatedAt).toEpochMilli()
    )
}
