package app.darkio

import app.darkio.data.LatestNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.data.NotificationSnapshot
import app.darkio.data.NotificationTarget
import app.darkio.data.extractLatestNotification
import app.darkio.data.performCardTap
import app.darkio.data.resolveNotificationText
import app.darkio.data.selectLatestNotification
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LatestNotificationTest {

    @After
    fun tearDown() {
        LatestNotificationStore.clear()
    }

    @Test
    fun extractsTrimmedNotificationWithTitleAndText() {
        val snapshot = NotificationSnapshot(
            packageName = "com.slack",
            appName = " Slack ",
            title = " Anna ",
            text = " Klar til review ",
            postTime = 1234L,
            isOngoing = false,
            isGroupSummary = false,
        )

        val result = extractLatestNotification(snapshot)

        assertEquals(
            LatestNotification(
                appName = "Slack",
                title = "Anna",
                text = "Klar til review",
                postTime = 1234L,
            ),
            result,
        )
    }

    @Test
    fun keepsTheTapTargetOfTheNotification() {
        val target = NotificationTarget("com.slack", "0|com.slack|1", autoCancel = true)
        val snapshot = NotificationSnapshot("com.slack", "Slack", "Anna", "Hej", 1L, false, false, target = target)

        assertEquals(target, extractLatestNotification(snapshot)?.target)
    }

    /** Kører et tryk og returnerer, hvad der skete, i rækkefølge. [sent] = null betyder ingen contentIntent. */
    private fun tap(sent: Boolean?, autoCancel: Boolean = false, appExists: Boolean = true): List<String> {
        val calls = mutableListOf<String>()
        performCardTap(
            send = sent?.let { ok -> { calls += "send"; ok } },
            autoCancel = autoCancel,
            cancel = { calls += "cancel" },
            findApp = { if (appExists) ({ calls += "open"; Unit }) else null },
        )
        return calls
    }

    @Test
    fun tapSendsTheContentIntentAndOnlyRemovesAutoCancelNotifications() {
        assertEquals(listOf("send"), tap(sent = true))
        assertEquals(listOf("send", "cancel"), tap(sent = true, autoCancel = true))
    }

    @Test
    fun tapOpensTheAppWhenThereIsNoContentIntentOrItIsCancelled() {
        assertEquals(listOf("open"), tap(sent = null, autoCancel = true))
        assertEquals(listOf("send", "open"), tap(sent = false, autoCancel = true))
    }

    @Test
    fun tapDoesNothingWhenTheAppIsGoneToo() {
        assertEquals(emptyList<String>(), tap(sent = null, appExists = false))
        assertEquals(listOf("send"), tap(sent = false, appExists = false))
    }

    /** Medier-kortet (#108) har intet at fjerne: sessionActivity, ellers kildeappen, ellers intet. */
    @Test
    fun mediaTapSendsSessionActivityElseOpensTheAppElseNothing() {
        fun mediaTap(sent: Boolean?, appExists: Boolean = true): List<String> {
            val calls = mutableListOf<String>()
            performCardTap(
                send = sent?.let { ok -> { calls += "send"; ok } },
                findApp = { if (appExists) ({ calls += "open"; Unit }) else null },
            )
            return calls
        }
        assertEquals(listOf("send"), mediaTap(sent = true))
        assertEquals(listOf("open"), mediaTap(sent = null))
        assertEquals(listOf("send", "open"), mediaTap(sent = false))
        assertEquals(emptyList<String>(), mediaTap(sent = null, appExists = false))
    }

    @Test
    fun handlesMissingTitleOrTextCleanly() {
        val textOnly = NotificationSnapshot(
            packageName = "com.example.chat",
            appName = "Chat",
            title = null,
            text = "Hej!",
            postTime = 10L,
            isOngoing = false,
            isGroupSummary = false,
        )
        assertEquals(LatestNotification("Chat", "", "Hej!", 10L), extractLatestNotification(textOnly))

        val titleOnly = NotificationSnapshot(
            packageName = "com.example.chat",
            appName = "  ",
            title = "Påmindelse",
            text = "   ",
            postTime = 20L,
            isOngoing = false,
            isGroupSummary = false,
        )
        assertEquals(LatestNotification("com.example.chat", "Påmindelse", "", 20L), extractLatestNotification(titleOnly))
    }

    @Test
    fun filtersOngoingGroupSummaryMediaAndEmptyNotifications() {
        val base = NotificationSnapshot(
            packageName = "com.example.app",
            appName = "App",
            title = "Titel",
            text = "Tekst",
            postTime = 100L,
            isOngoing = false,
            isGroupSummary = false,
        )

        assertNull(extractLatestNotification(base.copy(isOngoing = true)))
        assertNull(extractLatestNotification(base.copy(isGroupSummary = true)))
        assertNull(extractLatestNotification(base.copy(isMedia = true)))
        assertNull(extractLatestNotification(base.copy(title = null, text = null)))
        assertNull(extractLatestNotification(base.copy(title = "  ", text = "")))
    }

    @Test
    fun selectsMostRecentValidNotification() {
        val snapshots = listOf(
            NotificationSnapshot("a", "Older", "Gammel", "tekst", postTime = 100L, isOngoing = false, isGroupSummary = false),
            NotificationSnapshot("b", "Media", "Sang", "Kunstner", postTime = 999L, isOngoing = true, isGroupSummary = false, isMedia = true),
            NotificationSnapshot("c", "Summary", "3 beskeder", "", postTime = 800L, isOngoing = false, isGroupSummary = true),
            NotificationSnapshot("d", "Signal", "Bo", "Vi ses kl. 14", postTime = 500L, isOngoing = false, isGroupSummary = false),
        )

        val latest = selectLatestNotification(snapshots)

        assertEquals(LatestNotification("Signal", "Bo", "Vi ses kl. 14", 500L), latest)
    }

    @Test
    fun returnsNullWhenAllNotificationsFilteredOut() {
        val snapshots = listOf(
            NotificationSnapshot("a", "Spotify", "Track", "Artist", postTime = 500L, isOngoing = true, isGroupSummary = false, isMedia = true),
            NotificationSnapshot("b", "Empty", null, " ", postTime = 600L, isOngoing = false, isGroupSummary = false),
        )

        assertNull(selectLatestNotification(snapshots))
    }

    @Test
    fun storeHoldsLatestNotificationInMemoryOnlyAndClearsCleanly() {
        assertNull(LatestNotificationStore.latest.value)
        val item = LatestNotification("Beskeder", "Maja", "Hej", 42L)
        LatestNotificationStore.update(item)
        assertEquals(item, LatestNotificationStore.latest.value)
        LatestNotificationStore.clear()
        assertNull(LatestNotificationStore.latest.value)
    }

    @Test
    fun resolveNotificationTextFallsBackToBigTextWhenTextIsNullOrBlank() {
        assertEquals("Lang tekst", resolveNotificationText(null, "Lang tekst"))
        assertEquals("Lang tekst", resolveNotificationText("   ", "Lang tekst"))
        assertEquals("Kort tekst", resolveNotificationText("Kort tekst", "Lang tekst"))
        assertNull(resolveNotificationText(null, null))
    }
}
