package app.darkio.data

const val PAGE_COUNT = 5

/** Medier-siden er side 3 (efter i dag, træning, byg). */
const val MEDIA_PAGE = 3

/** Balance-siden (fokus) er side 4, sidst, så gemte genvejsrækker på de andre sider ikke flytter. */
const val BALANCE_PAGE = 4

/** Side-id for arbejdsrækken (-1 så de personlige sider 0..4 ikke berøres). */
const val WORK_SHORTCUTS_PAGE = -1

/** Genvejsrækkens pladser på [page] (id til plads). Rækkens størrelse og pladsernes regler er dockens: [DOCK_SIZE], [dockSlots], [firstFreeSlot] og [reorderedSlots]. */
fun shortcutSlotsOnPage(rows: List<PageShortcut>, page: Int): Map<String, Int> = rows.filter { it.page == page }.associate { appId(it.packageName, it.activity, it.userSerial) to it.slot }
