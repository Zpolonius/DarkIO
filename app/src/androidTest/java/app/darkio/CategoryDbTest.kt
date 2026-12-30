package app.darkio

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppChoice
import app.darkio.data.AppDatabase
import app.darkio.data.AppRepository
import app.darkio.data.Category
import app.darkio.data.DEFAULT_CATEGORIES
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** F8: lagring af kategorier. */
class CategoryDbTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(AppDatabase.SEED).build()
    private val dao = db.choices()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun close() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    private suspend fun categories() = dao.categories().first()

    @Test
    fun newDatabaseHasTheSixDefaults() = runBlocking {
        assertEquals(DEFAULT_CATEGORIES, categories())
    }

    @Test
    fun addRenameMoveAndDeleteKeepIdsAndAppChoices() = runBlocking {
        dao.setCategory("p", "p.Main", 0, "spil")
        dao.addCategory("egen", "Musik")
        assertEquals(Category("egen", "Musik", 6), categories().last())
        dao.renameCategory("spil", "Leg")
        assertEquals(Category("spil", "Leg", 1), categories()[1])
        dao.moveCategory("egen", true)
        dao.moveCategory("egen", true)
        assertEquals(listOf("social", "spil", "foto", "arbejde", "egen", "værktøj", "andet"), categories().map { it.id })
        dao.deleteCategory("spil")
        assertEquals(listOf("social", "foto", "arbejde", "egen", "værktøj", "andet"), categories().map { it.id })
        // Valget står urørt i app_choice.
        assertEquals(listOf(AppChoice("p", "p.Main", 0, customCategory = "spil")), dao.all().first())
        // Ny kategori efter en sletning lægges stadig sidst.
        dao.addCategory("ny", "Ny")
        assertEquals("ny", categories().last().id)
    }

    @Test
    fun otherCannotBeDeleted() = runBlocking {
        dao.deleteCategory("andet")
        assertEquals(DEFAULT_CATEGORIES, categories())
    }

    @Test
    fun repositoryStartsWithoutCategoriesAndThenShowsTheUsers() = runBlocking {
        dao.renameCategory("social", "Venner")
        lateinit var repo: AppRepository
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            repo = AppRepository(context, scope, dao)
            // Ingen standardkategorier, før Room har svaret.
            assertEquals(emptyList<Category>(), repo.lists.value.categories)
        }
        val first = withTimeout(10_000) { repo.lists.first { it.categories.isNotEmpty() } }
        assertEquals("Venner", first.categories.first().name)
        repo.addCategory("Musik")
        repo.addCategory("Lyd")
        val added = withTimeout(10_000) { repo.lists.first { it.categories.size == 8 } }.categories.takeLast(2)
        assertEquals(2, added.map { it.id }.distinct().size)
    }
}
