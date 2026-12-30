package app.darkio.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Brugerens valg for én app. Rækker slettes aldrig, så en geninstalleret app husker sine valg.
 * [customCategory] er kategoriens [Category.id]; [favoriteSlot] er pladsen (0-3) i docken, null hvis appen ikke er favorit.
 */
@Entity(tableName = "app_choice", primaryKeys = ["packageName", "activity", "userSerial"])
data class AppChoice(
    val packageName: String,
    val activity: String,
    val userSerial: Long,
    val hidden: Boolean = false,
    val customCategory: String? = null,
    val favoriteSlot: Int? = null,
)

/** Genvej på én hjemskærmsside; [slot] (0-3) er pladsen i rækken. Rækken slettes når genvejen fjernes. */
@Entity(tableName = "page_shortcut", primaryKeys = ["page", "packageName", "activity", "userSerial"])
data class PageShortcut(
    val page: Int,
    val packageName: String,
    val activity: String,
    val userSerial: Long,
    val slot: Int,
)

/** Medie-app valgt af brugeren; [position] er rækkefølgen på medier-siden. Rækken slettes når appen fjernes fra siden. */
@Entity(tableName = "media_app", primaryKeys = ["packageName", "activity", "userSerial"])
data class MediaApp(
    val packageName: String,
    val activity: String,
    val userSerial: Long,
    val position: Int,
)

/**
 * Redigerbar app-kategori; "alle" gemmes ikke. [id] ændres aldrig (standardkategorier bruger deres slug), så apps bliver i
 * kategorien ved omdøbning. [name] er null, indtil brugeren omdøber; så vises teksten fra strings.xml.
 */
@Entity(tableName = "category", primaryKeys = ["id"])
data class Category(val id: String, val name: String?, val position: Int)

@Dao
abstract class AppChoiceDao {
    @Query("SELECT * FROM category ORDER BY position")
    abstract fun categories(): Flow<List<Category>>

    @Query("SELECT * FROM category ORDER BY position")
    protected abstract suspend fun categoryList(): List<Category>

    @Upsert
    protected abstract suspend fun upsertCategories(categories: List<Category>)

    @Transaction
    open suspend fun addCategory(id: String, name: String) {
        upsertCategories(listOf(Category(id, name, (categoryList().maxOfOrNull { it.position } ?: -1) + 1)))
    }

    @Query("UPDATE category SET name = :name WHERE id = :id")
    abstract suspend fun renameCategory(id: String, name: String)

    /** "andet" er landingssted og kan ikke slettes. app_choice røres ikke. */
    @Query("DELETE FROM category WHERE id = :id AND id != 'andet'")
    abstract suspend fun deleteCategory(id: String)

    @Transaction
    open suspend fun moveCategory(id: String, up: Boolean) {
        upsertCategories(movedCategories(categoryList(), id, up))
    }

    @Query("DELETE FROM category")
    abstract suspend fun clearAllCategories()

    @Query("SELECT * FROM app_choice")
    abstract fun all(): Flow<List<AppChoice>>

    @Query("SELECT * FROM app_choice WHERE packageName = :packageName AND activity = :activity AND userSerial = :userSerial")
    protected abstract suspend fun find(packageName: String, activity: String, userSerial: Long): AppChoice?

    @Upsert
    protected abstract suspend fun upsert(choice: AppChoice)

    @Transaction
    open suspend fun setHidden(packageName: String, activity: String, userSerial: Long, hidden: Boolean) {
        val choice = find(packageName, activity, userSerial) ?: AppChoice(packageName, activity, userSerial)
        upsert(choice.copy(hidden = hidden))
    }

    /** Sætter [AppChoice.favoriteSlot] for hver ændring (null fjerner favoritten) i én transaktion; skjult og kategori bevares. */
    @Transaction
    open suspend fun setFavoriteSlots(changes: List<AppChoice>) {
        changes.forEach {
            val choice = find(it.packageName, it.activity, it.userSerial) ?: AppChoice(it.packageName, it.activity, it.userSerial)
            upsert(choice.copy(favoriteSlot = it.favoriteSlot))
        }
    }

    @Query("SELECT * FROM page_shortcut")
    abstract fun shortcuts(): Flow<List<PageShortcut>>

    @Upsert
    protected abstract suspend fun upsertShortcuts(shortcuts: List<PageShortcut>)

    @Query("DELETE FROM page_shortcut WHERE page = :page AND packageName = :packageName AND activity = :activity AND userSerial = :userSerial")
    protected abstract suspend fun deleteShortcut(page: Int, packageName: String, activity: String, userSerial: Long)

    /** Skriver pladser og fjerner genveje på én side i én transaktion; andre sider og app_choice røres ikke. */
    @Transaction
    open suspend fun setShortcuts(set: List<PageShortcut>, remove: List<PageShortcut>) {
        remove.forEach { deleteShortcut(it.page, it.packageName, it.activity, it.userSerial) }
        upsertShortcuts(set)
    }

    @Query("SELECT * FROM media_app")
    abstract fun mediaApps(): Flow<List<MediaApp>>

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM media_app")
    protected abstract suspend fun nextMediaPosition(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertMediaApp(app: MediaApp)

    /** Lægger appen sidst i medie-listen; er den der allerede, ændres intet. */
    @Transaction
    open suspend fun addMediaApp(packageName: String, activity: String, userSerial: Long) {
        insertMediaApp(MediaApp(packageName, activity, userSerial, nextMediaPosition()))
    }

    @Query("DELETE FROM media_app WHERE packageName = :packageName AND activity = :activity AND userSerial = :userSerial")
    abstract suspend fun removeMediaApp(packageName: String, activity: String, userSerial: Long)

    @Query("DELETE FROM media_app")
    abstract suspend fun clearAllMediaApps()

    @Query("DELETE FROM app_choice")
    abstract suspend fun clearAllChoices()

    @Query("DELETE FROM page_shortcut")
    abstract suspend fun clearAllShortcuts()

    @Transaction
    open suspend fun setCategory(packageName: String, activity: String, userSerial: Long, category: String) {
        val choice = find(packageName, activity, userSerial) ?: AppChoice(packageName, activity, userSerial)
        upsert(choice.copy(customCategory = category))
    }
}

/** Version 2 tilføjer page_shortcut. Eksisterende rækker i app_choice (favoritter, skjulte, kategorier) røres ikke; ingen destruktiv migration. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `page_shortcut` (`page` INTEGER NOT NULL, `packageName` TEXT NOT NULL, `activity` TEXT NOT NULL, `userSerial` INTEGER NOT NULL, `slot` INTEGER NOT NULL, PRIMARY KEY(`page`, `packageName`, `activity`, `userSerial`))")
    }
}

/** Version 6 tilføjer media_app (medier-siden). Kun CREATE TABLE; ingen eksisterende tabeller eller rækker røres. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `media_app` (`packageName` TEXT NOT NULL, `activity` TEXT NOT NULL, `userSerial` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`packageName`, `activity`, `userSerial`))")
    }
}

fun seedCategories(db: SupportSQLiteDatabase) {
    DEFAULT_CATEGORIES.forEach {
        db.execSQL("INSERT OR REPLACE INTO `category` (`id`, `name`, `position`) VALUES (?, NULL, ?)", arrayOf<Any>(it.id, it.position))
    }
}

/** Version 7 tilføjer category med standardkategorierne. Ingen eksisterende tabeller eller rækker røres. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `category` (`id` TEXT NOT NULL, `name` TEXT, `position` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        seedCategories(db)
    }
}

@Database(entities = [AppChoice::class, PageShortcut::class, MediaApp::class, Category::class, WorkoutDay::class, WorkoutRecord::class], version = 7, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun choices(): AppChoiceDao
    abstract fun workouts(): WorkoutDao

    /** Alt eller intet, så appen aldrig står uden kategorier. */
    suspend fun resetAll() = withTransaction {
        choices().clearAllChoices()
        choices().clearAllShortcuts()
        choices().clearAllMediaApps()
        choices().clearAllCategories()
        seedCategories(openHelper.writableDatabase)
        workouts().clearAllRecords()
        workouts().clearAllDays()
        seedWorkoutDays(openHelper.writableDatabase)
    }

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** Indholdet i en ny database. */
        val SEED = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                seedWorkoutDays(db)
                seedCategories(db)
            }
        }

        /** Én database pr. proces, så rotation ikke åbner en ny hver gang. */
        fun open(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "darkio.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .addCallback(SEED)
                .build().also { instance = it }
        }
    }
}
