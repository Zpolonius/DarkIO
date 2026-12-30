package app.darkio

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppDatabase
import app.darkio.data.MIGRATION_1_2
import app.darkio.data.MIGRATION_2_3
import app.darkio.data.MIGRATION_3_4
import app.darkio.data.MIGRATION_4_5
import app.darkio.data.MIGRATION_5_6
import app.darkio.data.MIGRATION_6_7
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** F6, F4: migrationstests for databasen. */
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migrate1To2KeepsAllChoicesAndStartsWithNoShortcuts() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO app_choice VALUES ('hid','hid.Main',0,1,NULL,NULL)")
            execSQL("INSERT INTO app_choice VALUES ('cat','cat.Main',10,0,'arbejde',NULL)")
            execSQL("INSERT INTO app_choice VALUES ('all','all.Main',0,1,'spil',3)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test", 2, true, MIGRATION_1_2)
        db.query("SELECT packageName, userSerial, hidden, customCategory, favoriteSlot FROM app_choice ORDER BY packageName").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getString(0), it.getLong(1), it.getInt(2), it.getString(3), if (it.isNull(4)) null else it.getInt(4)) else null }.toList()
            assertEquals(
                listOf(
                    listOf("all", 0L, 1, "spil", 3),
                    listOf("cat", 10L, 0, "arbejde", null),
                    listOf("fav", 0L, 0, null, 2),
                    listOf("hid", 0L, 1, null, null),
                ),
                rows,
            )
        }
        db.query("SELECT COUNT(*) FROM page_shortcut").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate2To3AddsWorkoutDayAndSeedsProgramAndPreservesChoicesAndShortcuts() {
        helper.createDatabase("migration-test-2-3", 2).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO page_shortcut VALUES (1,'shortcut','shortcut.Main',0,0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-2-3", 3, true, MIGRATION_1_2, MIGRATION_2_3)
        db.query("SELECT dayOfWeek, title FROM workout_day ORDER BY dayOfWeek").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getInt(0), it.getString(1)) else null }.toList()
            assertEquals(
                listOf(
                    listOf(2, "tirsdag: spinning, romaskine, styrke og RPE"),
                    listOf(4, "torsdag: spinning, romaskine, styrke og RPE"),
                    listOf(7, "søndag: spinning, romaskine, styrke og RPE"),
                ),
                rows,
            )
        }
        db.query("SELECT packageName, favoriteSlot FROM app_choice WHERE packageName = 'fav'").use {
            it.moveToFirst()
            assertEquals("fav", it.getString(0))
            assertEquals(2, it.getInt(1))
        }
        db.query("SELECT packageName, slot FROM page_shortcut WHERE page = 1").use {
            it.moveToFirst()
            assertEquals("shortcut", it.getString(0))
            assertEquals(0, it.getInt(1))
        }
    }

    @Test
    fun migrate3To4AddsWorkoutRecordAndPreservesCompletedDatesAndExistingData() {
        helper.createDatabase("migration-test-3-4", 3).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO page_shortcut VALUES (1,'shortcut','shortcut.Main',0,0)")
            execSQL("INSERT INTO workout_day VALUES (2, 'tirsdag: spinning, romaskine, styrke og RPE', 'spinning, romaskine, styrke, RPE', '2026-11-10')")
            execSQL("INSERT INTO workout_day VALUES (4, 'torsdag: spinning, romaskine, styrke og RPE', 'spinning, romaskine, styrke, RPE', NULL)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-3-4", 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        db.query("SELECT date FROM workout_record").use {
            val rows = generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
            assertEquals(listOf("2026-11-10"), rows)
        }
        db.query("SELECT dayOfWeek, completedDate FROM workout_day WHERE dayOfWeek = 2").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
            assertEquals("2026-11-10", it.getString(1))
        }
        db.query("SELECT packageName FROM app_choice WHERE packageName = 'fav'").use {
            it.moveToFirst()
            assertEquals("fav", it.getString(0))
        }
        db.query("SELECT packageName, slot FROM page_shortcut WHERE page = 1").use {
            it.moveToFirst()
            assertEquals("shortcut", it.getString(0))
            assertEquals(0, it.getInt(1))
        }
    }

    @Test
    fun migrate1To4KeepsChoicesSeedsWorkoutDaysAndAddsShortcutsAndRecords() {
        helper.createDatabase("migration-test-1-4", 1).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO app_choice VALUES ('hid','hid.Main',0,1,NULL,NULL)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-1-4", 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        db.query("SELECT packageName, hidden, favoriteSlot FROM app_choice ORDER BY packageName").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getString(0), it.getInt(1), if (it.isNull(2)) null else it.getInt(2)) else null }.toList()
            assertEquals(
                listOf(
                    listOf("fav", 0, 2),
                    listOf("hid", 1, null),
                ),
                rows,
            )
        }
        db.query("SELECT COUNT(*) FROM page_shortcut").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        db.query("SELECT dayOfWeek, title FROM workout_day ORDER BY dayOfWeek").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getInt(0), it.getString(1)) else null }.toList()
            assertEquals(
                listOf(
                    listOf(2, "tirsdag: spinning, romaskine, styrke og RPE"),
                    listOf(4, "torsdag: spinning, romaskine, styrke og RPE"),
                    listOf(7, "søndag: spinning, romaskine, styrke og RPE"),
                ),
                rows,
            )
        }
        db.query("SELECT COUNT(*) FROM workout_record").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate2To4KeepsChoicesAndShortcutsSeedsWorkoutDaysAndAddsRecords() {
        helper.createDatabase("migration-test-2-4", 2).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO page_shortcut VALUES (1,'shortcut','shortcut.Main',0,0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-2-4", 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        db.query("SELECT packageName, favoriteSlot FROM app_choice WHERE packageName = 'fav'").use {
            it.moveToFirst()
            assertEquals("fav", it.getString(0))
            assertEquals(2, it.getInt(1))
        }
        db.query("SELECT packageName, slot FROM page_shortcut WHERE page = 1").use {
            it.moveToFirst()
            assertEquals("shortcut", it.getString(0))
            assertEquals(0, it.getInt(1))
        }
        db.query("SELECT dayOfWeek, title FROM workout_day ORDER BY dayOfWeek").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getInt(0), it.getString(1)) else null }.toList()
            assertEquals(
                listOf(
                    listOf(2, "tirsdag: spinning, romaskine, styrke og RPE"),
                    listOf(4, "torsdag: spinning, romaskine, styrke og RPE"),
                    listOf(7, "søndag: spinning, romaskine, styrke og RPE"),
                ),
                rows,
            )
        }
        db.query("SELECT COUNT(*) FROM workout_record").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate4To5AddsRpeCleansUntouchedSeedTextAndKeepsDatesAndRecords() {
        helper.createDatabase("migration-test-4-5", 4).apply {
            execSQL("INSERT INTO workout_day VALUES (2, 'tirsdag: spinning, romaskine, styrke og RPE', 'spinning, romaskine, styrke, RPE', '2026-11-10')")
            execSQL("INSERT INTO workout_day VALUES (4, 'torsdag: spinning, romaskine, styrke og RPE', 'spinning, romaskine, styrke, RPE', NULL)")
            execSQL("INSERT INTO workout_day VALUES (6, 'lørdag: løb', 'løb, RPE', NULL)")
            execSQL("INSERT INTO workout_record VALUES ('2026-11-05')")
            execSQL("INSERT INTO workout_record VALUES ('2026-11-10')")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-4-5", 5, true, MIGRATION_4_5)
        db.query("SELECT dayOfWeek, title, exercises, completedDate, rpe FROM workout_day ORDER BY dayOfWeek").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getInt(0), it.getString(1), it.getString(2), it.getString(3), it.getInt(4)) else null }.toList()
            assertEquals(
                listOf(
                    listOf(2, "tirsdag: spinning, romaskine, styrke", "spinning, romaskine, styrke", "2026-11-10", 7),
                    listOf(4, "torsdag: spinning, romaskine, styrke", "spinning, romaskine, styrke", null, 7),
                    listOf(6, "lørdag: løb", "løb, RPE", null, 7),
                ),
                rows,
            )
        }
        db.query("SELECT date FROM workout_record ORDER BY date").use {
            assertEquals(listOf("2026-11-05", "2026-11-10"), generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList())
        }
    }

    @Test
    fun migrate5To6AddsEmptyMediaAppAndKeepsEveryExistingRow() {
        helper.createDatabase("migration-test-5-6", 5).apply {
            execSQL("INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)")
            execSQL("INSERT INTO app_choice VALUES ('hid','hid.Main',0,1,'spil',NULL)")
            execSQL("INSERT INTO page_shortcut VALUES (1,'shortcut','shortcut.Main',0,3)")
            execSQL("INSERT INTO page_shortcut VALUES (-1,'work','work.Main',0,0)")
            execSQL("INSERT INTO workout_day VALUES (2, 'tirsdag: løb', 'løb', '2026-11-10', 8)")
            execSQL("INSERT INTO workout_record VALUES ('2026-11-10')")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test-5-6", 6, true, MIGRATION_5_6)
        db.query("SELECT COUNT(*) FROM media_app").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        db.query("SELECT packageName, hidden, customCategory, favoriteSlot FROM app_choice ORDER BY packageName").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getString(0), it.getInt(1), it.getString(2), if (it.isNull(3)) null else it.getInt(3)) else null }.toList()
            assertEquals(listOf(listOf("fav", 0, null, 2), listOf("hid", 1, "spil", null)), rows)
        }
        db.query("SELECT page, packageName, slot FROM page_shortcut ORDER BY page").use {
            val rows = generateSequence { if (it.moveToNext()) listOf(it.getInt(0), it.getString(1), it.getInt(2)) else null }.toList()
            assertEquals(listOf(listOf(-1, "work", 0), listOf(1, "shortcut", 3)), rows)
        }
        db.query("SELECT dayOfWeek, completedDate, rpe FROM workout_day").use {
            it.moveToFirst()
            assertEquals(listOf(2, "2026-11-10", 8), listOf(it.getInt(0), it.getString(1), it.getInt(2)))
        }
        db.query("SELECT date FROM workout_record").use {
            it.moveToFirst()
            assertEquals("2026-11-10", it.getString(0))
        }
        db.execSQL("INSERT INTO media_app VALUES ('m','m.Main',0,0)")
    }

    @Test
    fun migrate6To7AddsTheSixDefaultCategoriesAndKeepsEveryExistingRow() {
        val inserts = listOf(
            "INSERT INTO app_choice VALUES ('fav','fav.Main',0,0,NULL,2)",
            "INSERT INTO app_choice VALUES ('hid','hid.Main',0,1,'værktøj',NULL)",
            "INSERT INTO page_shortcut VALUES (-1,'work','work.Main',0,0)",
            "INSERT INTO page_shortcut VALUES (1,'shortcut','shortcut.Main',0,3)",
            "INSERT INTO media_app VALUES ('m','m.Main',0,0)",
            "INSERT INTO workout_day VALUES (2, 'tirsdag: løb', 'løb', '2026-11-10', 8)",
            "INSERT INTO workout_record VALUES ('2026-11-10')",
        )
        val tables = listOf("app_choice", "page_shortcut", "media_app", "workout_day", "workout_record")
        fun SupportSQLiteDatabase.rows(sql: String) = query(sql).use { c ->
            generateSequence { if (c.moveToNext()) (0 until c.columnCount).map { c.getString(it) } else null }.toList()
        }
        fun SupportSQLiteDatabase.everything() = tables.associateWith { rows("SELECT * FROM $it").toSet() }
        val old = helper.createDatabase("migration-test-6-7", 6)
        inserts.forEach(old::execSQL)
        val before = old.everything()
        old.close()

        val db = helper.runMigrationsAndValidate("migration-test-6-7", 7, true, MIGRATION_6_7)

        assertEquals(before, db.everything())
        assertEquals(
            listOf("social", "spil", "foto", "arbejde", "værktøj", "andet").mapIndexed { i, id -> listOf(id, null, "$i") },
            db.rows("SELECT id, name, position FROM category ORDER BY position"),
        )
    }
}
