package app.darkio.data

import java.text.Collator
import java.util.Locale

private val danish = Collator.getInstance(Locale.forLanguageTag("da-DK"))

/** Dansk sortering af app-navne: æ, ø, å sidst; uafhængig af store/små bogstaver. */
val appOrder: Comparator<AppEntry> = Comparator<AppEntry> { a, b -> danish.compare(a.label, b.label) }.thenBy { it.id }

/** Mindst brugt først, så de mest brugte står nederst i gitteret. Ens forbrug er alfabetisk. [usage] er pr. pakkenavn. */
fun usageOrder(usage: Map<String, Long>): Comparator<AppEntry> = compareBy<AppEntry> { usage[it.packageName] ?: 0L }.then(appOrder)

/** Id for den virtuelle kategori "mest brugte"; gemmes ikke. */
const val MOST_USED_ID = "mest-brugte"

private const val MOST_USED_COUNT = 12

/** De mest brugte apps med brug over 0, mest brugte sidst, så de står nederst. */
fun mostUsedApps(apps: List<AppEntry>, usage: Map<String, Long>): List<AppEntry> =
    apps.filter { (usage[it.packageName] ?: 0L) > 0L }.sortedWith(usageOrder(usage)).takeLast(MOST_USED_COUNT)

/** Kategorien med mest brug i alt først; ens brug beholder brugerens rækkefølge. En pakke tæller én gang pr. kategori. */
fun categoriesByUsage(categories: List<Category>, apps: List<AppEntry>, usage: Map<String, Long>): List<Category> {
    val sums = apps.distinctBy { it.category to it.packageName }.groupBy { it.category }
        .mapValues { (_, inCategory) -> inCategory.sumOf { usage[it.packageName] ?: 0L } }
    return categories.sortedByDescending { sums[it.id] ?: 0L }
}

val AppEntry.packageName: String get() = id.substringBefore('/')
