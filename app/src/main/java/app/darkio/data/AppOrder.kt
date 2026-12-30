package app.darkio.data

import java.text.Collator
import java.util.Locale

private val danish = Collator.getInstance(Locale.forLanguageTag("da-DK"))

/** Dansk sortering af app-navne: æ, ø, å sidst; uafhængig af store/små bogstaver. */
val appOrder: Comparator<AppEntry> = Comparator<AppEntry> { a, b -> danish.compare(a.label, b.label) }.thenBy { it.id }

/** Mindst brugt først, så de mest brugte står nederst i gitteret. Ens forbrug er alfabetisk. [usage] er pr. pakkenavn. */
fun usageOrder(usage: Map<String, Long>): Comparator<AppEntry> = compareBy<AppEntry> { usage[it.packageName] ?: 0L }.then(appOrder)

val AppEntry.packageName: String get() = id.substringBefore('/')
