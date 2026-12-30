package app.darkio.data

import android.content.pm.ApplicationInfo
import androidx.annotation.StringRes
import app.darkio.R

enum class AppCategory(val slug: String, @StringRes val labelRes: Int) {
    ALL("alle", R.string.category_all),
    SOCIAL("social", R.string.category_social),
    GAME("spil", R.string.category_game),
    PHOTO("foto", R.string.category_photo),
    WORK("arbejde", R.string.category_work),
    TOOL("værktøj", R.string.category_tool),
    OTHER("andet", R.string.category_other),
}

fun appCategoryOf(category: Int): AppCategory = when (category) {
    ApplicationInfo.CATEGORY_GAME -> AppCategory.GAME
    ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
    ApplicationInfo.CATEGORY_IMAGE, ApplicationInfo.CATEGORY_VIDEO -> AppCategory.PHOTO
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.WORK
    ApplicationInfo.CATEGORY_MAPS, ApplicationInfo.CATEGORY_ACCESSIBILITY -> AppCategory.TOOL
    else -> AppCategory.OTHER
}

fun appCategoryOf(info: ApplicationInfo?): AppCategory =
    if (info == null) AppCategory.OTHER else appCategoryOf(info.category)

/** De redigerbare standardkategorier (F8) i deres oprindelige rækkefølge; "alle" gemmes ikke. */
val DEFAULT_CATEGORIES: List<Category> = AppCategory.entries.filter { it != AppCategory.ALL }.mapIndexed { i, c -> Category(c.slug, null, i) }

/** Effektiv kategori = brugerens valg ([custom]: app-id -> kategori-id), hvis den findes, ellers den automatiske, ellers "andet". */
fun withCustomCategories(apps: List<AppEntry>, custom: Map<String, String>, categories: List<Category> = DEFAULT_CATEGORIES): List<AppEntry> {
    val ids = categories.map { it.id }.toSet()
    return apps.map { app ->
        app.copy(category = custom[app.id]?.takeIf { it in ids } ?: app.category.takeIf { it in ids } ?: AppCategory.OTHER.slug)
    }
}

const val CATEGORY_NAME_MAX = 20

/** Fejltekst for et kategorinavn, eller null når det kan bruges. [taken] er de andre synlige navne, inkl. "Alle". */
@StringRes
fun categoryNameError(name: String, taken: List<String>): Int? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> R.string.category_error_empty
        trimmed.length > CATEGORY_NAME_MAX -> R.string.category_error_long
        taken.any { it.equals(trimmed, ignoreCase = true) } -> R.string.category_error_taken
        else -> null
    }
}

/** [id] byttet med naboen over ([up]) eller under, med pladserne nummereret forfra. */
fun movedCategories(categories: List<Category>, id: String, up: Boolean): List<Category> {
    val list = categories.toMutableList()
    val from = list.indexOfFirst { it.id == id }
    val to = from + if (up) -1 else 1
    if (from >= 0 && to in list.indices) list[from] = list[to].also { list[to] = list[from] }
    return list.mapIndexed { i, c -> c.copy(position = i) }
}
