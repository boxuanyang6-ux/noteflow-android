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

    @Test
    fun migrationFromVersionTwoPreservesNotesAndDefaultsThemToActive() = runBlocking {
        migrationTestHelper.createDatabase(2).use { connection ->
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned)
                VALUES (42, 'Pinned note', 'Preserve this body', 900, 100, 1)
                """.trimIndent()
            )
        }

        migrationTestHelper.runMigrationsAndValidate(3, listOf(MIGRATION_2_3)).use { connection ->
            connection.prepare(
                "SELECT id, title, body, updated_at, created_at, is_pinned, is_deleted FROM notes"
            ).use { statement ->
                assertTrue(statement.step())
                assertEquals(42L, statement.getLong(0))
                assertEquals("Pinned note", statement.getText(1))
                assertEquals("Preserve this body", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertFalse(statement.getBoolean(6))
                assertFalse(statement.step())
            }
        }
    }

    @Test
    fun migrationFromVersionTwoSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(2).close()

        migrationTestHelper.runMigrationsAndValidate(3, listOf(MIGRATION_2_3)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM notes WHERE is_deleted = 0").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionThreePreservesNotesAndDefaultsColor() = runBlocking {
        migrationTestHelper.createDatabase(3).use { connection ->
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted)
                VALUES (7, 'Active pinned', 'Keep active body', 900, 100, 1, 0)
                """.trimIndent()
            )
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted)
                VALUES (8, 'Deleted', 'Keep deleted body', 800, 200, 0, 1)
                """.trimIndent()
            )
        }

        migrationTestHelper.runMigrationsAndValidate(4, listOf(MIGRATION_3_4)).use { connection ->
            connection.prepare(
                "SELECT id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key FROM notes ORDER BY id"
            ).use { statement ->
                assertTrue(statement.step())
                assertEquals(7L, statement.getLong(0))
                assertEquals("Active pinned", statement.getText(1))
                assertEquals("Keep active body", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertFalse(statement.getBoolean(6))
                assertEquals(NoteColor.DEFAULT.key.toLong(), statement.getLong(7))

                assertTrue(statement.step())
                assertEquals(8L, statement.getLong(0))
                assertEquals("Deleted", statement.getText(1))
                assertEquals("Keep deleted body", statement.getText(2))
                assertEquals(800L, statement.getLong(3))
                assertEquals(200L, statement.getLong(4))
                assertFalse(statement.getBoolean(5))
                assertTrue(statement.getBoolean(6))
                assertEquals(NoteColor.DEFAULT.key.toLong(), statement.getLong(7))
                assertFalse(statement.step())
            }
        }
    }

    @Test
    fun migrationFromVersionThreeSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(3).close()

        migrationTestHelper.runMigrationsAndValidate(4, listOf(MIGRATION_3_4)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionFourCreatesTagTablesAndPreservesNotes() = runBlocking {
        migrationTestHelper.createDatabase(4).use { connection ->
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key)
                VALUES (23, 'Existing note', 'Keep this content', 500, 100, 1, 0, 3)
                """.trimIndent()
            )
        }

        migrationTestHelper.runMigrationsAndValidate(5, listOf(MIGRATION_4_5)).use { connection ->
            connection.prepare("SELECT id, title, body, updated_at, created_at, is_pinned, color_key FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(23L, statement.getLong(0))
                assertEquals("Existing note", statement.getText(1))
                assertEquals("Keep this content", statement.getText(2))
                assertEquals(500L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertEquals(3L, statement.getLong(6))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT COUNT(*) FROM tags").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
            connection.prepare("SELECT COUNT(*) FROM note_tags").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionFourSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(4).close()

        migrationTestHelper.runMigrationsAndValidate(5, listOf(MIGRATION_4_5)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
            connection.prepare("SELECT COUNT(*) FROM tags").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionFivePreservesNotesAndAddsNullableCustomColor() = runBlocking {
        migrationTestHelper.createDatabase(5).use { connection ->
            connection.executeSQL(
                """
                INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key)
                VALUES (31, 'Existing custom-free note', 'Keep this content', 500, 100, 1, 0, 4)
                """.trimIndent()
            )
        }

        migrationTestHelper.runMigrationsAndValidate(6, listOf(MIGRATION_5_6)).use { connection ->
            connection.prepare("SELECT id, title, color_key, custom_color_argb IS NULL FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(31L, statement.getLong(0))
                assertEquals("Existing custom-free note", statement.getText(1))
                assertEquals(NoteColor.WARM.key.toLong(), statement.getLong(2))
                assertTrue(statement.getBoolean(3))
                assertFalse(statement.step())
            }
        }
    }

    @Test
    fun migrationFromVersionFiveSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(5).close()

        migrationTestHelper.runMigrationsAndValidate(6, listOf(MIGRATION_5_6)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionSixAddsAttachmentTableWithoutChangingNotesOrTagLinks() = runBlocking {
        migrationTestHelper.createDatabase(6).use { connection ->
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (71, 'Active', 'Keep active', 900, 100, 1, 0, 3, NULL)"
            )
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (72, 'Deleted', 'Keep deleted', 800, 200, 0, 1, 4, 4278190335)"
            )
            connection.executeSQL("INSERT INTO tags (id, name, color_argb) VALUES (8, 'Existing', 4284960932)")
            connection.executeSQL("INSERT INTO note_tags (note_id, tag_id) VALUES (71, 8)")
        }

        migrationTestHelper.runMigrationsAndValidate(7, listOf(MIGRATION_6_7)).use { connection ->
            connection.prepare("SELECT id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb FROM notes ORDER BY id").use { statement ->
                assertTrue(statement.step())
                assertEquals(71L, statement.getLong(0))
                assertEquals("Active", statement.getText(1))
                assertEquals("Keep active", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertFalse(statement.getBoolean(6))
                assertEquals(3L, statement.getLong(7))
                assertTrue(statement.isNull(8))
                assertTrue(statement.step())
                assertEquals(72L, statement.getLong(0))
                assertEquals("Deleted", statement.getText(1))
                assertTrue(statement.getBoolean(6))
                assertEquals(4L, statement.getLong(7))
                assertEquals(4_278_190_335L, statement.getLong(8))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT note_id, tag_id FROM note_tags").use { statement ->
                assertTrue(statement.step())
                assertEquals(71L, statement.getLong(0))
                assertEquals(8L, statement.getLong(1))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT COUNT(*) FROM audio_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionSixSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(6).close()

        migrationTestHelper.runMigrationsAndValidate(7, listOf(MIGRATION_6_7)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM audio_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionSevenPreservesNotesAndAudioAndAddsAnEmptyLinkTable() = runBlocking {
        migrationTestHelper.createDatabase(7).use { connection ->
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (71, 'Keep note', 'Stable body', 900, 100, 1, 0, 3, NULL)"
            )
            connection.executeSQL(
                "INSERT INTO audio_attachments (id, note_id, relative_path, file_name, mime_type, byte_count, duration_ms, created_at, sha256) VALUES ('audio-71', 71, '71/audio-71.m4a', 'clip.m4a', 'audio/mp4', 17, 1234, 300, 'sha256')"
            )
        }

        migrationTestHelper.runMigrationsAndValidate(8, listOf(MIGRATION_7_8)).use { connection ->
            connection.prepare("SELECT id, title, body, updated_at, created_at, is_pinned, is_deleted FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(71L, statement.getLong(0))
                assertEquals("Keep note", statement.getText(1))
                assertEquals("Stable body", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertFalse(statement.getBoolean(6))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT id, note_id, file_name, byte_count, duration_ms, sha256 FROM audio_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals("audio-71", statement.getText(0))
                assertEquals(71L, statement.getLong(1))
                assertEquals("clip.m4a", statement.getText(2))
                assertEquals(17L, statement.getLong(3))
                assertEquals(1234L, statement.getLong(4))
                assertEquals("sha256", statement.getText(5))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT COUNT(*) FROM note_links").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionSevenSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(7).close()
        migrationTestHelper.runMigrationsAndValidate(8, listOf(MIGRATION_7_8)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM note_links").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionEightPreservesExistingDataAndAddsEmptyImageTable() = runBlocking {
        migrationTestHelper.createDatabase(8).use { connection ->
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (81, 'Keep note', 'Existing body', 900, 100, 1, 0, 3, NULL)"
            )
            connection.executeSQL(
                "INSERT INTO audio_attachments (id, note_id, relative_path, file_name, mime_type, byte_count, duration_ms, created_at, sha256) VALUES ('audio-81', 81, 'audio-81.m4a', 'clip.m4a', 'audio/mp4', 17, 1234, 300, 'sha256')"
            )
            connection.executeSQL("INSERT INTO note_links (source_note_id, target_note_id, target_title) VALUES (81, 999, 'Broken target')")
        }

        migrationTestHelper.runMigrationsAndValidate(9, listOf(MIGRATION_8_9)).use { connection ->
            connection.prepare("SELECT id, title, body, is_pinned FROM notes").use { statement ->
                assertTrue(statement.step())
                assertEquals(81L, statement.getLong(0))
                assertEquals("Keep note", statement.getText(1))
                assertEquals("Existing body", statement.getText(2))
                assertTrue(statement.getBoolean(3))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT id, note_id, file_name, byte_count, duration_ms FROM audio_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals("audio-81", statement.getText(0))
                assertEquals(81L, statement.getLong(1))
                assertEquals("clip.m4a", statement.getText(2))
                assertEquals(17L, statement.getLong(3))
                assertEquals(1234L, statement.getLong(4))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT source_note_id, target_note_id, target_title FROM note_links").use { statement ->
                assertTrue(statement.step())
                assertEquals(81L, statement.getLong(0))
                assertEquals(999L, statement.getLong(1))
                assertEquals("Broken target", statement.getText(2))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT COUNT(*) FROM image_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionEightSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(8).close()

        migrationTestHelper.runMigrationsAndValidate(9, listOf(MIGRATION_8_9)).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM image_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals(0L, statement.getLong(0))
            }
        }
    }

    @Test
    fun migrationFromVersionNineAddsDefaultMetadataAndPreservesNotesAndRelationships() = runBlocking {
        migrationTestHelper.createDatabase(9).use { connection ->
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (901, 'Active', 'Keep active body', 900, 100, 1, 0, 3, 4278190335)"
            )
            connection.executeSQL(
                "INSERT INTO notes (id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb) VALUES (902, 'Deleted', 'Keep deleted body', 800, 200, 0, 1, 4, NULL)"
            )
            connection.executeSQL("INSERT INTO tags (id, name, color_argb) VALUES (77, 'Existing tag', 4284960932)")
            connection.executeSQL("INSERT INTO note_tags (note_id, tag_id) VALUES (901, 77)")
            connection.executeSQL("INSERT INTO note_links (source_note_id, target_note_id, target_title) VALUES (901, 902, 'Deleted')")
            connection.executeSQL(
                "INSERT INTO audio_attachments (id, note_id, relative_path, file_name, mime_type, byte_count, duration_ms, created_at, sha256) VALUES ('audio-v9', 901, 'audio-v9.m4a', 'clip.m4a', 'audio/mp4', 17, 1234, 300, 'sha256-audio')"
            )
            connection.executeSQL(
                "INSERT INTO image_attachments (id, note_id, relative_path, file_name, mime_type, byte_count, created_at, sha256) VALUES ('image-v9', 901, 'image-v9.jpg', 'photo.jpg', 'image/jpeg', 19, 400, 'sha256-image')"
            )
        }

        migrationTestHelper.runMigrationsAndValidate(10, listOf(MIGRATION_9_10)).use { connection ->
            connection.prepare(
                "SELECT id, title, body, updated_at, created_at, is_pinned, is_deleted, color_key, custom_color_argb, is_archived, content_format FROM notes ORDER BY id"
            ).use { statement ->
                assertTrue(statement.step())
                assertEquals(901L, statement.getLong(0))
                assertEquals("Active", statement.getText(1))
                assertEquals("Keep active body", statement.getText(2))
                assertEquals(900L, statement.getLong(3))
                assertEquals(100L, statement.getLong(4))
                assertTrue(statement.getBoolean(5))
                assertFalse(statement.getBoolean(6))
                assertEquals(3L, statement.getLong(7))
                assertEquals(4_278_190_335L, statement.getLong(8))
                assertFalse(statement.getBoolean(9))
                assertEquals("markdown", statement.getText(10))

                assertTrue(statement.step())
                assertEquals(902L, statement.getLong(0))
                assertEquals("Deleted", statement.getText(1))
                assertEquals("Keep deleted body", statement.getText(2))
                assertTrue(statement.getBoolean(6))
                assertFalse(statement.getBoolean(9))
                assertEquals("markdown", statement.getText(10))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT note_id, tag_id FROM note_tags").use { statement ->
                assertTrue(statement.step())
                assertEquals(901L, statement.getLong(0))
                assertEquals(77L, statement.getLong(1))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT source_note_id, target_note_id, target_title FROM note_links").use { statement ->
                assertTrue(statement.step())
                assertEquals(901L, statement.getLong(0))
                assertEquals(902L, statement.getLong(1))
                assertEquals("Deleted", statement.getText(2))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT id, note_id, relative_path FROM audio_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals("audio-v9", statement.getText(0))
                assertEquals(901L, statement.getLong(1))
                assertEquals("audio-v9.m4a", statement.getText(2))
                assertFalse(statement.step())
            }
            connection.prepare("SELECT id, note_id, relative_path FROM image_attachments").use { statement ->
                assertTrue(statement.step())
                assertEquals("image-v9", statement.getText(0))
                assertEquals(901L, statement.getLong(1))
                assertEquals("image-v9.jpg", statement.getText(2))
                assertFalse(statement.step())
            }
        }
    }

    @Test
    fun migrationFromVersionNineSupportsAnEmptyDatabase() = runBlocking {
        migrationTestHelper.createDatabase(9).close()

        migrationTestHelper.runMigrationsAndValidate(10, listOf(MIGRATION_9_10)).use { connection ->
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
