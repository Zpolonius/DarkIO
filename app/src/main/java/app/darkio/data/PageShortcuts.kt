package app.darkio.data

const val PAGE_COUNT = 6

/** Medier-siden er side 3 (efter i dag, træning, byg). */
const val MEDIA_PAGE = 3

/** Balance-siden (fokus) er side 4, sidst, så gemte genvejsrækker på de andre sider ikke flytter. */
const val BALANCE_PAGE = 4

/** Arbejde-siden er side 5 og kun med i arbejdstiden. Sidst, så de andre sider beholder deres plads, når den kommer og går. */
const val WORK_PAGE = 5

/** Side-id for arbejdsrækken (-1 så siderne 0..5 ikke berøres). */
const val WORK_SHORTCUTS_PAGE = -1

/** Genvejsrækkens pladser på [page] (id til plads). Rækkens størrelse og pladsernes regler er dockens: [DOCK_SIZE], [dockSlots], [firstFreeSlot] og [reorderedSlots]. */
fun shortcutSlotsOnPage(rows: List<PageShortcut>, page: Int): Map<String, Int> = rows.filter { it.page == page }.associate { appId(it.packageName, it.activity, it.userSerial) to it.slot }
