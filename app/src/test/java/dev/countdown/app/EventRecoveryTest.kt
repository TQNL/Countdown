// SPDX-License-Identifier: GPL-3.0-or-later
package dev.countdown.app

import org.junit.Assert.*
import org.junit.Test

class EventRecoveryTest {
    private val saved = WidgetSelection(9, 500, false, false, true, "s", "u", "home")
    private val event = CalendarEvent(11, 700, 800, false, false, "Event", 1, "Calendar", "s", "u", "home")

    @Test fun legacySelectionBackfillsWithoutChangingOptions() {
        val old = WidgetSelection.decode("""{"eventId":11,"begin":500,"recurring":false}""")!!
        assertTrue(old.showDate)
        assertFalse(old.showHours)
        val resolved = resolveEvent(old, { assertEquals(11L, it); event },
            { _, _ -> error("unexpected fallback") }, { _, _ -> error("not recurring") })!!
        val updated = WidgetSelection.decode(old.resolved(resolved).encode())!!
        assertEquals(saved.copy(eventId = 11, begin = 700, showDate = true, showHours = false), updated)
    }

    @Test fun nullAndBlankIdentifiersNeverBecomeSearchTerms() {
        val old = WidgetSelection.decode("""{"eventId":9,"begin":500,"recurring":false,
            "_sync_id":null,"uid2445":" ","account_name":"home","showDate":false,"showHours":true}""")!!
        assertEquals(saved.copy(syncId = null, uid2445 = null), old)
        assertNull(resolveEvent(old, { null }, { _, _ -> error("no keys") }, { _, _ -> null }))
        assertNull(WidgetSelection.decode("broken"))
    }

    @Test fun recycledIdFallsBackAndPrefersAccountEvenIfSyncIdChanged() {
        val sameAccount = event.copy(syncId = "new")
        val recovered = resolveEvent(saved, { event.copy(id = it, uid2445 = "x", syncId = "y") },
            { where, args ->
                assertEquals("_sync_id = ? OR uid2445 = ?", where)
                assertEquals(listOf("s", "u"), args)
                listOf(event.copy(id = 12, accountName = "work"), sameAccount)
            }, { _, _ -> null })!!
        assertEquals(sameAccount, recovered)
        assertEquals(saved.copy(eventId = 11, begin = 700, syncId = "new"),
            WidgetSelection.decode(saved.resolved(recovered).encode()))
    }

    @Test fun eitherKeyAloneCanRecoverAcrossAccounts() {
        for (selection in listOf(saved.copy(syncId = null), saved.copy(uid2445 = null))) {
            val other = event.copy(accountName = "other")
            assertEquals(other, resolveEvent(selection, { null }, { _, args ->
                assertEquals(1, args.size)
                listOf(other)
            }, { _, _ -> null }))
        }
    }

    @Test fun recurringRecoverySkipsMissingOccurrenceAndUsesChosenBegin() {
        val series = event.copy(recurring = true)
        val other = series.copy(id = 15, accountName = "other")
        val selected = saved.copy(recurring = true)
        val checked = mutableListOf<Long>()
        val recovered = resolveEvent(selected, { null }, { _, _ -> listOf(other, event, series) },
            { candidate, begin ->
                assertEquals(500L, begin)
                checked += candidate.id
                if (candidate == other) candidate.copy(begin = begin) else null
            })!!
        assertEquals(listOf(11L, 15L), checked)
        assertEquals(selected.copy(eventId = 15, accountName = "other"), selected.resolved(recovered))
    }

    @Test fun missingOccurrenceNeverFallsBackToSeriesStartOrSiblingException() {
        val series = event.copy(recurring = true)
        assertNull(resolveEvent(saved.copy(recurring = true), { series.copy(id = it) },
            { _, _ -> listOf(series, event.copy(originalInstance = 400)) }, { _, _ -> null }))
        assertNull(resolveEvent(saved, { null },
            { _, _ -> listOf(event.copy(originalInstance = 400, syncId = "sibling")) }, { _, _ -> null }))
    }

    @Test fun crossAccountUidRecoveryDropsOldProviderKey() {
        val replacement = event.copy(accountName = "other", syncId = null)
        val recovered = resolveEvent(saved, { null }, { _, _ -> listOf(replacement) }, { _, _ -> null })!!
        assertNull(saved.resolved(recovered).syncId)
        assertEquals("u", saved.resolved(recovered).uid2445)
    }

    @Test fun recycledIdForSiblingExceptionIsNotADirectHit() {
        val sibling = event.copy(id = saved.eventId, syncId = "sibling", originalInstance = 400)
        assertEquals(event, resolveEvent(saved, { sibling }, { _, _ -> listOf(event) }, { _, _ -> null }))
    }
}
