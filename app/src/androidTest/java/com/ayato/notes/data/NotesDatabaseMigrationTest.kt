package com.ayato.notes.data

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesDatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        instrumentation,
        instrumentation.targetContext.getDatabasePath(DATABASE_NAME),
        AndroidSQLiteDriver(),
        NotesDatabase::class
    )

    @Before
    fun clearDatabase() {
        instrumentation.targetContext.deleteDatabase(DATABASE_NAME)
    }

    @Test
    fun migrationPreservesExistingNotesAndDefaultsThemToUnpinned() = runBlocking {
        migrationTestHelper.createDatabase(1).use { connection ->
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at)
                VALUES (7, 'Pinned candidate', 'Existing body', 900, 100)
                """.trimIndent()
            )
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at)
                VALUES (9, 'Second note', 'Keep this too', 800, 200)
                """.trimIndent()
            )
        }

        migrationTestHelper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { connection ->
            connection.prepare(
                "SELECT id, title, body, updated_at, created_at, is_pinned FROM notes ORDER BY id"
            ).use { statement ->
                assertTrue(statement.step())
                assertEquals(7L, statement.getLong(0))
                assertEquals("Pinned candidate", statement.getText(1))
                assertEquals("Existing body", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertFalse(statement.getBoolean(5))

                assertTrue(statement.step())
                assertEquals(9L, statement.getLong(0))
                assertEquals("Second note", statement.getText(1))
                assertEquals("Keep this too", statement.getText(2))
                assertEquals(800L, statement.getLong(3))
                assertEquals(200L, statement.getLong(4))
                assertFalse(statement.getBoolean(5))
                assertFalse(statement.step())
            }
        }
    }

    @Test
    fun migrationSupportsAnEmptyVersionOneDatabase() = runBlocking {
        migrationTestHelper.createDatabase(1).close()

        migrationTestHelper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "noteflow-migration-test.db"
    }
}
